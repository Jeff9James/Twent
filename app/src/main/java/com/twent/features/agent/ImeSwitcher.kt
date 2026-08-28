package com.twent.features.agent

import android.content.Context
import android.provider.Settings

/**
 * Transient IME switching for the opt-in [AgentInputMethodService] typing path.
 *
 * Switching the device keyboard requires `WRITE_SECURE_SETTINGS` (granted via
 * ADB/Shizuku, or pre-granted on some ROMs). Without it, [enableTwentIme]
 * returns false and the caller must fall back to the SET_TEXT path — this class
 * never throws on missing permission.
 *
 * The flow is: remember the user's current default IME, switch the device
 * keyboard to Twent's IME, let the agent type, then [restorePrevious] puts the
 * user's keyboard back. The switch is intentionally NOT persisted.
 */
object ImeSwitcher {

    private const val TWENT_IME_PACKAGE = "com.twent.features.agent"
    private const val TWENT_IME_CLASS = "com.twent.features.agent.AgentInputMethodService"

    /** The user's IME captured before we switched, so we can restore it. */
    @Volatile
    private var previousIme: String? = null

    /** True if Twent's agent IME is the currently selected default. */
    fun isTwentImeActive(context: Context): Boolean =
        runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        }.getOrNull()?.contains(TWENT_IME_CLASS) == true

    /**
     * Records the current default IME and switches to Twent's agent IME.
     * Returns true if the switch succeeded (permission present), false if the
     * caller should fall back to SET_TEXT.
     */
    fun enableTwentIme(context: Context): Boolean {
        val current = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        }.getOrNull() ?: return false
        if (current.contains(TWENT_IME_CLASS)) {
            previousIme = current
            return true // already active
        }
        previousIme = current
        val fullId = "$TWENT_IME_PACKAGE/.AgentInputMethodService"
        return runCatching {
            Settings.Secure.putString(
                context.contentResolver,
                Settings.Secure.DEFAULT_INPUT_METHOD,
                fullId,
            )
            // Ensure Twent's IME is in the enabled set so the switch is accepted.
            val enabledKey = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_INPUT_METHODS,
            ) ?: ""
            if (!enabledKey.contains(TWENT_IME_CLASS)) {
                val appended = if (enabledKey.isBlank()) fullId else "$enabledKey:$fullId"
                Settings.Secure.putString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_INPUT_METHODS,
                    appended,
                )
            }
            isTwentImeActive(context)
        }.getOrElse { false }
    }

    /**
     * Restores the previously captured IME. Best-effort; ignores failures
     * (e.g. permission revoked mid-run).
     */
    fun restorePrevious(context: Context) {
        val prev = previousIme ?: return
        runCatching {
            Settings.Secure.putString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD, prev)
        }
        previousIme = null
    }
}
