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
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLDecoder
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
            val body = FormBody.Builder()
                .add("grant_type", "password")
                .add("email", email)
                .add("password", password)
                .build()

            val request = Request.Builder()
                .url("$baseUrl/auth/v1/token?grant_type=password")
                .addHeader("apikey", anonKey)
                .addHeader("Content-Type", "application/x-www-form-urlencoded")
                .post(body)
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
            val body = FormBody.Builder()
                .add("email", email)
                .add("password", password)
                .build()

            val request = Request.Builder()
                .url("$baseUrl/auth/v1/signup")
                .addHeader("apikey", anonKey)
                .addHeader("Content-Type", "application/x-www-form-urlencoded")
                .post(body)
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
            val body = FormBody.Builder()
                .add("email", email)
                .build()

            val request = Request.Builder()
                .url("$baseUrl/auth/v1/recover")
                .addHeader("apikey", anonKey)
                .addHeader("Content-Type", "application/x-www-form-urlencoded")
                .post(body)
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

    /** Build the Google OAuth URL for Supabase. Opens in Chrome Custom Tab. */
    fun getGoogleAuthUrl(): String {
        return "$baseUrl/auth/v1/authorize?provider=google&redirect_to=twent://auth-callback"
    }

    /** Handle the OAuth callback — extract tokens from the redirect URL fragment. */
    fun handleOAuthCallback(uri: Uri): AuthResult {
        return try {
            // Supabase redirects with tokens in the fragment: twent://auth-callback#access_token=...&refresh_token=...
            val fragment = uri.fragment ?: return AuthResult.Error("No tokens in callback")
            val params = fragment.split("&").associate {
                val (key, value) = it.split("=", limit = 2)
                key to URLDecoder.decode(value, "UTF-8")
            }

            val accessToken = params["access_token"] ?: return AuthResult.Error("No access_token")
            val refreshToken = params["refresh_token"] ?: return AuthResult.Error("No refresh_token")

            // Decode JWT to extract user_id (sub claim) and email — fragment doesn't include these
            val payload = decodeJwtPayload(accessToken)
            val userId = payload["sub"] ?: ""
            val email = payload["email"] ?: ""

            // Save session (synchronous — must complete before checkSubscription reads userId)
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

    // ── Subscription Check ─────────────────────────────────────────────

    suspend fun checkSubscription(userId: String): SubscriptionStatus = withContext(Dispatchers.IO) {
        try {
            val body = gson.toJson(mapOf("p_user_id" to userId))
            val mediaType = "application/json; charset=utf-8".toMediaType()
            val requestBody = body.toRequestBody(mediaType)
            val request = Request.Builder()
                .url("$baseUrl/rest/v1/rpc/check_subscription")
                .addHeader("apikey", anonKey)
                .addHeader("Content-Type", "application/json")
                .post(requestBody)
                .build()

            val response = client.newCall(request).execute()
            val responseBody = response.body?.string() ?: ""

            if (response.isSuccessful) {
                val status = gson.fromJson(responseBody, SubscriptionStatus::class.java)
                status
            } else {
                SubscriptionStatus(tier = "free", active = false, isPaid = false)
            }
        } catch (e: Exception) {
            SubscriptionStatus(tier = "free", active = false, isPaid = false)
        }
    }

    data class SubscriptionStatus(
        @SerializedName("tier") val tier: String = "free",
        @SerializedName("active") val active: Boolean = false,
        @SerializedName("is_paid") val isPaid: Boolean = false
    )
}

// ── Result sealed class ─────────────────────────────────────────────

sealed class AuthResult {
    data class Success(val userId: String, val email: String, val accessToken: String) : AuthResult()
    data class EmailSent(val message: String) : AuthResult()
    data class Error(val message: String) : AuthResult()
}
