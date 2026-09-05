package com.twent.data.preferences

import android.content.Context
import android.content.SharedPreferences
import com.twent.data.auth.SignInRestoreManager

/**
 * Manages Supabase auth session persistence.
 * Stores access/refresh tokens and user info in SharedPreferences.
 */
class SupabaseAuthPreferences(private val appContext: Context) {

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("supabase_auth", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_USER_EMAIL = "user_email"
        private const val KEY_IS_LOGGED_IN = "is_logged_in"
        private const val KEY_CODE_VERIFIER = "pkce_code_verifier"

        @Volatile
        private var instance: SupabaseAuthPreferences? = null

        fun getInstance(context: Context): SupabaseAuthPreferences {
            return instance ?: synchronized(this) {
                instance ?: SupabaseAuthPreferences(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }

    val isLoggedIn: Boolean
        get() = prefs.getBoolean(KEY_IS_LOGGED_IN, false)

    val accessToken: String?
        get() = prefs.getString(KEY_ACCESS_TOKEN, null)

    val refreshToken: String?
        get() = prefs.getString(KEY_REFRESH_TOKEN, null)

    val userId: String?
        get() = prefs.getString(KEY_USER_ID, null)

    val userEmail: String?
        get() = prefs.getString(KEY_USER_EMAIL, null)

    fun saveSession(
        accessToken: String,
        refreshToken: String,
        userId: String,
        email: String
    ) {
        prefs.edit()
            .putString(KEY_ACCESS_TOKEN, accessToken)
            .putString(KEY_REFRESH_TOKEN, refreshToken)
            .putString(KEY_USER_ID, userId)
            .putString(KEY_USER_EMAIL, email)
            .putBoolean(KEY_IS_LOGGED_IN, true)
            .apply()
        // Zero-Tap Sign-In: mint/update the restore key after every login.
        SignInRestoreManager.ensureRestoreKey(appContext, userId.ifBlank { email })
    }

    suspend fun clearSession() {
        prefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_USER_ID)
            .remove(KEY_USER_EMAIL)
            .putBoolean(KEY_IS_LOGGED_IN, false)
            .apply()
        // Zero-Tap Sign-In: a signed-out user must stay signed out on this device.
        SignInRestoreManager.clearRestoreKey(appContext)
    }

    // ── PKCE code verifier ─────────────────────────────────────

    fun saveCodeVerifier(verifier: String) {
        // Must use commit() (sync) not apply() (async) — Android can kill the app
        // process during the OAuth browser flow, losing the async write.
        prefs.edit().putString(KEY_CODE_VERIFIER, verifier).commit()
    }

    fun getCodeVerifier(): String? {
        return prefs.getString(KEY_CODE_VERIFIER, null)
    }

    fun clearCodeVerifier() {
        prefs.edit().remove(KEY_CODE_VERIFIER).apply()
    }
}
