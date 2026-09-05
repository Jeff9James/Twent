package com.twent.data.auth

import android.content.Context
import com.google.gson.Gson
import com.twent.BuildConfig
import com.twent.data.preferences.GitHubAuthPreferences
import com.twent.data.preferences.SupabaseAuthPreferences
import com.twent.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * What the server returned for a restore-key assertion.
 *
 * - GitHub path: the stored OAuth token comes back, so the client can
 *   genuinely rebuild the session (token → fetch user → saveAuthInfo).
 * - Supabase-native path: identity only (user id + email). A live GoTrue
 *   session still needs the backup-restored refresh token; minting sessions
 *   server-side is tracked as phase-2 work, not implemented here.
 */
data class RestoreSession(
    val supabaseUserId: String?,
    val supabaseEmail: String?,
    val githubLogin: String?,
    val githubToken: String?,
    val githubTokenType: String?
)

/**
 * Server-backed [RestoreOptionsProvider] against the
 * `supabase/functions/restorecredentials` Edge Function.
 *
 * Function URL is derived from BuildConfig.SUPABASE_URL — no extra config.
 * Every method degrades to null/false on any failure; the manager treats
 * that as "provider unavailable" and falls back to backup-based restore.
 */
object SupabaseRestoreOptionsProvider : RestoreOptionsProvider {

    private const val TAG = "SignInRestore"

    private val gson = Gson()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun functionsUrl(): String =
        BuildConfig.SUPABASE_URL.trimEnd('/') + "/functions/v1/restorecredentials"

    private fun post(path: String, userAccessToken: String?, payload: Map<String, Any?>): JSONObject? {
        return try {
            val url = functionsUrl() + path
            val body = gson.toJson(payload).toRequestBody("application/json".toMediaType())
            val builder = Request.Builder()
                .url(url)
                .addHeader("apikey", BuildConfig.SUPABASE_ANON_KEY)
                .addHeader("Content-Type", "application/json")
                // Gateway verify-jwt is ON: fresh devices have no user session,
                // so fall back to the anon key (a valid JWT) to pass the gateway.
                // Register-* endpoints additionally validate the user token
                // server-side; auth-* relies on private-key possession instead.
                .addHeader(
                    "Authorization",
                    "Bearer ${if (!userAccessToken.isNullOrBlank()) userAccessToken else BuildConfig.SUPABASE_ANON_KEY}"
                )
                .post(body)
            client.newCall(builder.build()).execute().use { response ->
                val raw = response.body?.string() ?: return null
                if (!response.isSuccessful) {
                    AppLogger.w(TAG, "restore function $path -> HTTP ${response.code}")
                    return null
                }
                JSONObject(raw)
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "restore function $path failed: ${e.message}", e)
            null
        }
    }

    override suspend fun creationOptions(context: Context, accountId: String): String? =
        withContext(Dispatchers.IO) {
            val prefs = SupabaseAuthPreferences.getInstance(context.applicationContext)
            val accessToken = prefs.accessToken
            val userId = prefs.userId?.takeIf { it.isNotBlank() } ?: accountId
            if (accessToken.isNullOrBlank()) {
                AppLogger.d(TAG, "no Supabase session; skipping restore creation options")
                return@withContext null
            }
            val res = post(
                "/register-options", accessToken,
                mapOf("user_id" to userId, "email" to (prefs.userEmail ?: ""))
            ) ?: return@withContext null
            if (!res.has("challenge")) {
                AppLogger.w(TAG, "register-options missing challenge")
                return@withContext null
            }
            res.toString()
        }

    override suspend fun submitRegistration(
        context: Context,
        accountId: String,
        registrationJson: String
    ): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val prefs = SupabaseAuthPreferences.getInstance(appContext)
        val accessToken = prefs.accessToken
        val userId = prefs.userId?.takeIf { it.isNotBlank() } ?: accountId
        if (accessToken.isNullOrBlank()) return@withContext false
        val githubPrefs = GitHubAuthPreferences.getInstance(appContext)
        val githubToken = githubPrefs.getCurrentAccessToken()
        val githubBody: Map<String, Any?>? = if (!githubToken.isNullOrBlank()) {
            val user = githubPrefs.getCurrentUserInfo()
            mapOf(
                "login" to (user?.login ?: ""),
                "token" to githubToken,
                "token_type" to "bearer"
            )
        } else {
            null
        }
        val payload = mutableMapOf<String, Any?>(
            "user_id" to userId,
            "email" to (prefs.userEmail ?: ""),
            "credential" to JSONObject(registrationJson).toMap()
        )
        if (githubBody != null) payload["github"] = githubBody
        val res = post("/register-verify", accessToken, payload) ?: return@withContext false
        val ok = res.optBoolean("verified", false)
        AppLogger.d(TAG, "restore key registration verified=$ok")
        ok
    }

    override suspend fun retrievalOptions(): String? = withContext(Dispatchers.IO) {
        val res = post("/auth-options", null, emptyMap<String, Any?>()) ?: return@withContext null
        if (!res.has("challenge")) {
            AppLogger.w(TAG, "auth-options missing challenge")
            return@withContext null
        }
        res.toString()
    }

    override suspend fun submitAssertion(assertionJson: String): RestoreSession? =
        withContext(Dispatchers.IO) {
            val res = post(
                "/auth-verify", null,
                mapOf("assertion" to JSONObject(assertionJson).toMap())
            ) ?: return@withContext null
            if (!res.optBoolean("verified", false)) return@withContext null
            val github = res.optJSONObject("github")
            RestoreSession(
                supabaseUserId = res.optString("user_id").ifBlank { null },
                supabaseEmail = res.optString("email").ifBlank { null },
                githubLogin = github?.optString("login")?.ifBlank { null },
                githubToken = github?.optString("token")?.ifBlank { null },
                githubTokenType = github?.optString("token_type", "bearer")
            )
        }

    private fun JSONObject.toMap(): Map<String, Any?> {
        val out = mutableMapOf<String, Any?>()
        val keys = keys()
        while (keys.hasNext()) {
            val key = keys.next()
            out[key] = when (val v = opt(key)) {
                is JSONObject -> v.toMap()
                is org.json.JSONArray -> (0 until v.length()).map { i ->
                    val e = v.opt(i)
                    if (e is JSONObject) e.toMap() else e
                }
                else -> v
            }
        }
        return out
    }
}
