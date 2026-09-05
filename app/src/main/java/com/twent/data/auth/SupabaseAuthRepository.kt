package com.twent.data.auth

import android.net.Uri
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.twent.BuildConfig
import com.twent.data.preferences.SupabaseAuthPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Lightweight Supabase GoTrue REST client.
 * Uses OkHttp (already a project dependency) — no extra SDK needed.
 */
class SupabaseAuthRepository(
    private val prefs: SupabaseAuthPreferences
) {
    private val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val anonKey = BuildConfig.SUPABASE_ANON_KEY
    private val gson = Gson()
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // ── Email / Password Auth ───────────────────────────────────────

    suspend fun signIn(email: String, password: String): AuthResult = withContext(Dispatchers.IO) {
        try {
            val jsonBody = gson.toJson(mapOf(
                "grant_type" to "password",
                "email" to email,
                "password" to password
            )).toRequestBody("application/json".toMediaType())

            val request = Request.Builder()
                .url("$baseUrl/auth/v1/token?grant_type=password")
                .addHeader("apikey", anonKey)
                .addHeader("Content-Type", "application/json")
                .post(jsonBody)
                .build()

            val response = client.newCall(request).execute()
            val raw = response.body?.string() ?: ""

            if (response.isSuccessful) {
                val session = gson.fromJson(raw, SessionResponse::class.java)
                if (session != null && session.accessToken != null) {
                    prefs.saveSession(
                        accessToken = session.accessToken,
                        refreshToken = session.refreshToken ?: "",
                        userId = session.user?.id ?: "",
                        email = session.user?.email ?: email
                    )
                    AuthResult.Success(
                        userId = session.user?.id ?: "",
                        email = session.user?.email ?: email,
                        accessToken = session.accessToken
                    )
                } else {
                    AuthResult.Error("Invalid response from server")
                }
            } else {
                val err = gson.fromJson(raw, ErrorResponse::class.java)
                AuthResult.Error(err.errorDescription ?: err.msg ?: "Sign in failed")
            }
        } catch (e: Exception) {
            AuthResult.Error(e.localizedMessage ?: "Network error")
        }
    }

    suspend fun signUp(email: String, password: String): AuthResult = withContext(Dispatchers.IO) {
        try {
            val jsonBody = gson.toJson(mapOf(
                "email" to email,
                "password" to password
            )).toRequestBody("application/json".toMediaType())

            val request = Request.Builder()
                .url("$baseUrl/auth/v1/signup")
                .addHeader("apikey", anonKey)
                .addHeader("Content-Type", "application/json")
                .post(jsonBody)
                .build()

            val response = client.newCall(request).execute()
            val raw = response.body?.string() ?: ""

            if (response.isSuccessful) {
                val session = gson.fromJson(raw, SessionResponse::class.java)
                if (session?.accessToken != null) {
                    // Auto-confirmed — session returned
                    prefs.saveSession(
                        accessToken = session.accessToken,
                        refreshToken = session.refreshToken ?: "",
                        userId = session.user?.id ?: "",
                        email = session.user?.email ?: email
                    )
                    AuthResult.Success(
                        userId = session.user?.id ?: "",
                        email = session.user?.email ?: email,
                        accessToken = session.accessToken
                    )
                } else {
                    // Confirmation email sent — no session yet
                    AuthResult.EmailSent("Check your email to confirm your account")
                }
            } else {
                val err = gson.fromJson(raw, ErrorResponse::class.java)
                AuthResult.Error(err.errorDescription ?: err.msg ?: "Sign up failed")
            }
        } catch (e: Exception) {
            AuthResult.Error(e.localizedMessage ?: "Network error")
        }
    }

    suspend fun resetPassword(email: String): AuthResult = withContext(Dispatchers.IO) {
        try {
            val jsonBody = gson.toJson(mapOf(
                "email" to email
            )).toRequestBody("application/json".toMediaType())

            val request = Request.Builder()
                .url("$baseUrl/auth/v1/recover")
                .addHeader("apikey", anonKey)
                .addHeader("Content-Type", "application/json")
                .post(jsonBody)
                .build()

            val response = client.newCall(request).execute()
            val raw = response.body?.string() ?: ""

            if (response.isSuccessful) {
                AuthResult.EmailSent("Password reset email sent")
            } else {
                val err = gson.fromJson(raw, ErrorResponse::class.java)
                AuthResult.Error(err.errorDescription ?: err.msg ?: "Reset failed")
            }
        } catch (e: Exception) {
            AuthResult.Error(e.localizedMessage ?: "Network error")
        }
    }

    suspend fun signOut() {
        prefs.clearSession()
    }

    // ── Google OAuth ────────────────────────────────────────────────

    /** Generate a PKCE code_verifier (RFC 7636 §4.1). */
    private fun generateCodeVerifier(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    /** SHA-256 hash of verifier → code_challenge (RFC 7636 §4.2). */
    private fun generateCodeChallenge(verifier: String): String {
        val bytes = verifier.toByteArray(Charsets.US_ASCII)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    /** Build the Google OAuth URL for Supabase with PKCE. Opens in Chrome Custom Tab. */
    fun getGoogleAuthUrl(): String {
        val verifier = generateCodeVerifier()
        val challenge = generateCodeChallenge(verifier)
        // Persist verifier so handleOAuthCallback can exchange the code
        prefs.saveCodeVerifier(verifier)
        val encodedRedirect = URLEncoder.encode("twent://auth-callback", "UTF-8")
        return "$baseUrl/auth/v1/authorize?provider=google" +
            "&redirect_to=$encodedRedirect" +
            "&code_challenge=$challenge" +
            "&code_challenge_method=S256"
    }

    /** Handle the OAuth callback — supports both PKCE (?code=) and implicit (#access_token=) flows. */
    suspend fun handleOAuthCallback(uri: Uri): AuthResult = withContext(Dispatchers.IO) {
        // ── PKCE flow: code in query parameter ──────────────────────
        val code = uri.getQueryParameter("code")
        if (code != null) {
            return@withContext exchangeCodeForSession(code)
        }

        // ── Implicit flow: tokens in fragment ───────────────────────
        try {
            val fragment = uri.fragment ?: return@withContext AuthResult.Error("No tokens in callback")
            val params = fragment.split("&").associate {
                val (key, value) = it.split("=", limit = 2)
                key to URLDecoder.decode(value, "UTF-8")
            }

            val accessToken = params["access_token"] ?: return@withContext AuthResult.Error("No access_token")
            val refreshToken = params["refresh_token"] ?: return@withContext AuthResult.Error("No refresh_token")

            val payload = decodeJwtPayload(accessToken)
            val userId = payload["sub"] ?: ""
            val email = payload["email"] ?: ""

            prefs.saveSession(
                accessToken = accessToken,
                refreshToken = refreshToken,
                userId = userId,
                email = email
            )

            AuthResult.Success(
                userId = userId,
                email = email,
                accessToken = accessToken
            )
        } catch (e: Exception) {
            AuthResult.Error("Failed to parse OAuth callback: ${e.message}")
        }
    }

    /** Exchange PKCE authorization code for tokens via GoTrue. */
    private suspend fun exchangeCodeForSession(code: String): AuthResult = withContext(Dispatchers.IO) {
        try {
            val codeVerifier = prefs.getCodeVerifier()
            if (codeVerifier.isNullOrBlank()) {
                return@withContext AuthResult.Error("Missing PKCE code_verifier — cannot exchange code")
            }

            // GoTrue PKCE endpoint: JSON body with auth_code + code_verifier
            // NOTE: GoTrue expects "auth_code" NOT "code" in the JSON body!
            // grant_type=pkce goes in URL query (routes to PKCE handler)
            val bodyJson = org.json.JSONObject().apply {
                put("auth_code", code)
                put("code_verifier", codeVerifier)
            }
            val requestBody = bodyJson.toString()
                .toRequestBody("application/json; charset=utf-8".toMediaType())

            val request = Request.Builder()
                .url("$baseUrl/auth/v1/token?grant_type=pkce")
                .addHeader("apikey", anonKey)
                .addHeader("Content-Type", "application/json")
                .post(requestBody)
                .build()

            val response = client.newCall(request).execute()
            val raw = response.body?.string() ?: ""

            if (response.isSuccessful) {
                val session = gson.fromJson(raw, SessionResponse::class.java)
                if (session != null && session.accessToken != null) {
                    prefs.saveSession(
                        accessToken = session.accessToken,
                        refreshToken = session.refreshToken ?: "",
                        userId = session.user?.id ?: "",
                        email = session.user?.email ?: ""
                    )
                    prefs.clearCodeVerifier()
                    AuthResult.Success(
                        userId = session.user?.id ?: "",
                        email = session.user?.email ?: "",
                        accessToken = session.accessToken
                    )
                } else {
                    AuthResult.Error("Invalid response from token exchange")
                }
            } else {
                val err = gson.fromJson(raw, ErrorResponse::class.java)
                AuthResult.Error(err.errorDescription ?: err.msg ?: "Token exchange failed")
            }
        } catch (e: Exception) {
            AuthResult.Error("Token exchange error: ${e.message}")
        }
    }

    /**
     * Silently mint a fresh access token from the stored refresh token.
     * Used on first launch (e.g. after device migration) so a migrated
     * session keeps working with zero taps. Never clears local state —
     * the caller decides what a failure means.
     */
    suspend fun refreshSession(): AuthResult = withContext(Dispatchers.IO) {
        val refreshToken = prefs.refreshToken
        if (refreshToken.isNullOrBlank()) {
            return@withContext AuthResult.Error("No refresh token stored")
        }
        try {
            val jsonBody = gson.toJson(mapOf(
                "grant_type" to "refresh_token",
                "refresh_token" to refreshToken
            )).toRequestBody("application/json".toMediaType())

            val request = Request.Builder()
                .url("$baseUrl/auth/v1/token?grant_type=refresh_token")
                .addHeader("apikey", anonKey)
                .addHeader("Content-Type", "application/json")
                .post(jsonBody)
                .build()

            val response = client.newCall(request).execute()
            val raw = response.body?.string() ?: ""

            if (response.isSuccessful) {
                val session = gson.fromJson(raw, SessionResponse::class.java)
                if (session != null && session.accessToken != null) {
                    prefs.saveSession(
                        accessToken = session.accessToken,
                        refreshToken = session.refreshToken ?: refreshToken,
                        userId = session.user?.id ?: prefs.userId ?: "",
                        email = session.user?.email ?: prefs.userEmail ?: ""
                    )
                    AuthResult.Success(
                        userId = session.user?.id ?: "",
                        email = session.user?.email ?: "",
                        accessToken = session.accessToken
                    )
                } else {
                    AuthResult.Error("Invalid response from token refresh")
                }
            } else {
                val err = gson.fromJson(raw, ErrorResponse::class.java)
                AuthResult.Error(err.errorDescription ?: err.msg ?: "Session refresh failed")
            }
        } catch (e: Exception) {
            AuthResult.Error(e.localizedMessage ?: "Network error")
        }
    }

    /** Decode JWT payload (base64url) to extract claims like sub (user_id) and email. */
    private fun decodeJwtPayload(token: String): Map<String, String> {
        return try {
            val parts = token.split(".")
            if (parts.size < 2) return emptyMap()
            val payloadBytes = android.util.Base64.decode(parts[1], android.util.Base64.URL_SAFE)
            val payloadJson = String(payloadBytes, Charsets.UTF_8)
            val map = mutableMapOf<String, String>()
            val json = org.json.JSONObject(payloadJson)
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = json.optString(key, "")
            }
            map
        } catch (e: Exception) {
            emptyMap()
        }
    }

    // ── JSON models (GoTrue responses) ───────────────────────────────

    data class SessionResponse(
        @SerializedName("access_token") val accessToken: String? = null,
        @SerializedName("refresh_token") val refreshToken: String? = null,
        @SerializedName("token_type") val tokenType: String? = null,
        @SerializedName("expires_in") val expiresIn: Long? = null,
        @SerializedName("user") val user: UserResponse? = null
    )

    data class UserResponse(
        @SerializedName("id") val id: String? = null,
        @SerializedName("email") val email: String? = null,
        @SerializedName("created_at") val createdAt: String? = null
    )

    data class ErrorResponse(
        @SerializedName("error") val error: String? = null,
        @SerializedName("error_description") val errorDescription: String? = null,
        @SerializedName("msg") val msg: String? = null
    )
}

// ── Result sealed class ─────────────────────────────────────────────

sealed class AuthResult {
    data class Success(val userId: String, val email: String, val accessToken: String) : AuthResult()
    data class EmailSent(val message: String) : AuthResult()
    data class Error(val message: String) : AuthResult()
}
