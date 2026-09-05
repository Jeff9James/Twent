package com.twent.data.auth

import android.content.Context
import android.os.Build
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CreateRestoreCredentialRequest
import androidx.credentials.CreateRestoreCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetRestoreCredentialOption
import androidx.credentials.RestoreCredential
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialException
import com.twent.data.api.GitHubApiService
import com.twent.data.preferences.GitHubAuthPreferences
import com.twent.data.preferences.SupabaseAuthPreferences
import com.twent.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Supplies the server-issued WebAuthn JSON for restore-key creation/retrieval.
 *
 * Restore keys are passkey-shaped credentials minted from
 * PublicKeyCredentialCreationOptionsJSON produced by a relying-party server.
 * [SupabaseRestoreOptionsProvider] implements this against the
 * `supabase/functions/restore-credentials` Edge Function; assign it to
 * [SignInRestoreManager.restoreOptionsProvider] to activate the server path.
 * Until then the default [NoOpRestoreOptionsProvider] skips server calls and
 * sign-in restore rides on backup + silent refresh.
 */
interface RestoreOptionsProvider {
    /** Creation options JSON for [accountId], or null when unavailable. */
    suspend fun creationOptions(context: Context, accountId: String): String?

    /** Send the creation response to the server; true when the key is stored. */
    suspend fun submitRegistration(context: Context, accountId: String, registrationJson: String): Boolean

    /** Retrieval options JSON, or null when unavailable. */
    suspend fun retrievalOptions(): String?

    /** Send the assertion to the server; the verified session, or null. */
    suspend fun submitAssertion(assertionJson: String): RestoreSession?
}

/** Default provider: no relying-party server is configured, so a no-op. */
object NoOpRestoreOptionsProvider : RestoreOptionsProvider {
    override suspend fun creationOptions(context: Context, accountId: String): String? = null
    override suspend fun submitRegistration(context: Context, accountId: String, registrationJson: String): Boolean = false
    override suspend fun retrievalOptions(): String? = null
    override suspend fun submitAssertion(assertionJson: String): RestoreSession? = null
}

/**
 * Zero-Tap Sign-In via the Android Restore Credentials API
 * (Google Play requirement, enforcement from April 2027).
 *
 * - [ensureRestoreKey]: call after every successful sign-in. Creates the
 *   restore key once per install (tracked via [KEY_SYNCED]); no-ops on
 *   API < 28, when already synced, or when no server options exist yet.
 * - [onAppFirstLaunch]: call once on first launch (MainActivity). Attempts a
 *   silent restore-credential sign-in, then silently revalidates any migrated
 *   Supabase session via refresh token so the user stays signed in with zero
 *   taps. Never throws; never clears local state on failure.
 * - [clearRestoreKey]: call on every sign-out so a signed-out user stays
 *   signed out on this device.
 *
 * All CredentialManager calls are wrapped in runCatching-style handling:
 * missing/obsolete Play services, absent backup enrollment, or user-cleared
 * data surface as logged exceptions, never crashes.
 */
object SignInRestoreManager {

    private const val TAG = "SignInRestore"
    private const val FLAGS_PREFS = "twent_restore_credentials"
    private const val KEY_SYNCED = "has_synced_restore_credential"
    private const val KEY_ATTEMPTED = "restore_attempted_on_install"

    /** Override with a server-backed implementation when one exists. */
    var restoreOptionsProvider: RestoreOptionsProvider = NoOpRestoreOptionsProvider

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun flags(context: Context) =
        context.applicationContext.getSharedPreferences(FLAGS_PREFS, Context.MODE_PRIVATE)

    // ── Create ──────────────────────────────────────────────────────────

    /**
     * Fire-and-forget restore-key creation after a successful sign-in.
     * Safe to call from any thread, including non-suspend contexts.
     */
    fun ensureRestoreKey(context: Context, accountId: String) {
        scope.launch {
            try {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return@launch
                val appContext = context.applicationContext
                if (flags(appContext).getBoolean(KEY_SYNCED, false)) return@launch
                val options = restoreOptionsProvider.creationOptions(appContext, accountId)
                if (options.isNullOrBlank()) {
                    AppLogger.d(TAG, "no restore creation options (no RP server); skipped")
                    return@launch
                }
                val manager = CredentialManager.create(appContext)
                val created = manager.createCredential(
                    appContext,
                    CreateRestoreCredentialRequest(
                        requestJson = options,
                        isCloudBackupEnabled = true
                    )
                )
                val registrationJson = (created as? CreateRestoreCredentialResponse)?.responseJson
                if (registrationJson.isNullOrBlank()) {
                    AppLogger.w(TAG, "unexpected create response type; key not registered server-side")
                    return@launch
                }
                // Only mark synced once the server holds the public key — otherwise
                // a later restore would fail verification and we want a retry.
                val stored = restoreOptionsProvider.submitRegistration(appContext, accountId, registrationJson)
                if (!stored) {
                    AppLogger.w(TAG, "server rejected restore-key registration; will retry next login")
                    return@launch
                }
                flags(appContext).edit().putBoolean(KEY_SYNCED, true).apply()
                AppLogger.d(TAG, "restore key created and registered for account $accountId")
            } catch (e: CreateCredentialException) {
                AppLogger.w(TAG, "create restore key failed: ${e.message}", e)
            } catch (e: Exception) {
                AppLogger.w(TAG, "create restore key failed: ${e.message}", e)
            }
        }
    }

    // ── Restore (first launch) ──────────────────────────────────────────

    /**
     * First-launch flow: attempt zero-tap restore, then silently revalidate a
     * migrated Supabase session. Idempotent per install. Never throws.
     */
    suspend fun onAppFirstLaunch(context: Context) {
        val appContext = context.applicationContext
        try {
            if (flags(appContext).getBoolean(KEY_ATTEMPTED, false)) return
            flags(appContext).edit().putBoolean(KEY_ATTEMPTED, true).apply()

            val restored = tryRestoreCredential(context)
            if (restored != null) {
                AppLogger.d(TAG, "restore credential returned for a previous install")
                when (val outcome = restoreOptionsProvider.submitAssertion(restored.authenticationResponseJson)) {
                    null -> AppLogger.d(TAG, "server could not verify restore assertion")
                    else -> handleRestoreOutcome(appContext, outcome)
                }
            }

            val prefs = SupabaseAuthPreferences.getInstance(appContext)
            if (prefs.isLoggedIn && !prefs.refreshToken.isNullOrBlank()) {
                when (val result = SupabaseAuthRepository(prefs).refreshSession()) {
                    is AuthResult.Success ->
                        AppLogger.d(TAG, "migrated Supabase session revalidated silently")
                    is AuthResult.EmailSent ->
                        AppLogger.w(TAG, "unexpected EmailSent during session refresh")
                    is AuthResult.Error ->
                        AppLogger.w(TAG, "silent session refresh failed: ${result.message}")
                }
            } else if (restored == null) {
                AppLogger.d(TAG, "no migrated session and no restore credential; normal login applies")
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "first-launch restore flow failed: ${e.message}", e)
        }
    }

    /**
     * Persist a server-verified restore outcome. GitHub sessions rebuild
     * fully (stored token → fetch user → save). Supabase-native restores are
     * identity-only until server-side session minting lands (phase 2) — the
     * backup-restored refresh token below still covers the common case.
     * Never throws.
     */
    private suspend fun handleRestoreOutcome(appContext: Context, outcome: RestoreSession) {
        try {
            val token = outcome.githubToken
            if (!token.isNullOrBlank()) {
                val githubPrefs = GitHubAuthPreferences.getInstance(appContext)
                githubPrefs.updateAccessToken(token, outcome.githubTokenType ?: "bearer")
                val user = GitHubApiService(appContext).getCurrentUser().getOrNull()
                if (user != null) {
                    githubPrefs.saveAuthInfo(
                        accessToken = token,
                        tokenType = outcome.githubTokenType ?: "bearer",
                        userInfo = user
                    )
                    AppLogger.d(TAG, "GitHub session restored for ${user.login} via restore key")
                } else {
                    AppLogger.w(TAG, "restore token rejected by GitHub API; session not rebuilt")
                }
            } else if (outcome.supabaseUserId != null) {
                AppLogger.d(
                    TAG,
                    "Supabase identity restored (${outcome.supabaseEmail}); live session " +
                        "still needs backup tokens or fresh login"
                )
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "persisting restore outcome failed: ${e.message}", e)
        }
    }

    /**
     * Request the restore key from Credential Manager. Returns the
     * [RestoreCredential] when one exists, null otherwise (including when no
     * relying-party server is configured yet).
     */
    suspend fun tryRestoreCredential(context: Context): RestoreCredential? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return try {
            val options = restoreOptionsProvider.retrievalOptions()
            if (options.isNullOrBlank()) {
                AppLogger.d(TAG, "no restore retrieval options (no RP server); skipped")
                return null
            }
            val manager = CredentialManager.create(context)
            val request = GetCredentialRequest(listOf(GetRestoreCredentialOption(options)))
            val response = manager.getCredential(context, request)
            response.credential as? RestoreCredential
        } catch (e: GetCredentialException) {
            AppLogger.w(TAG, "get restore credential failed: ${e.message}", e)
            null
        } catch (e: Exception) {
            AppLogger.w(TAG, "get restore credential failed: ${e.message}", e)
            null
        }
    }

    // ── Delete ──────────────────────────────────────────────────────────

    /**
     * Delete the restore key. Must be called on every sign-out so the next
     * launch on this device correctly shows a signed-out state.
     */
    suspend fun clearRestoreKey(context: Context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val manager = CredentialManager.create(context.applicationContext)
                manager.clearCredentialState(
                    // Literal replaces ClearCredentialStateRequest.TYPE_CLEAR_RESTORE_CREDENTIAL:
                    // the constant's location differs across credentials 1.5/1.6/1.7,
                    // but the wire value is stable public API.
                    ClearCredentialStateRequest("androidx.credentials.TYPE_CLEAR_RESTORE_CREDENTIAL")
                )
                AppLogger.d(TAG, "restore key cleared on sign-out")
            }
        } catch (e: ClearCredentialException) {
            AppLogger.w(TAG, "clear restore key failed: ${e.message}", e)
        } catch (e: Exception) {
            AppLogger.w(TAG, "clear restore key failed: ${e.message}", e)
        } finally {
            flags(context).edit().putBoolean(KEY_SYNCED, false).apply()
        }
    }
}
