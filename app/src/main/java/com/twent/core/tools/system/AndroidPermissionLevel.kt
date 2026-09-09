package com.twent.core.tools.system

/**
 * Defines the permission level for the app.
 * - ACCESSIBILITY: Accessibility service permissions (default)
 * - SHIZUKU: ADB-level shell via the Shizuku service. Powers the elevated
 *   overlay-agent automation path ([com.twent.features.agent.ShellUiDriver]):
 *   observation stays on accessibility, physical actions go through Shizuku.
 */
enum class AndroidPermissionLevel {
    ACCESSIBILITY, // Accessibility service permissions (default)
    SHIZUKU; // ADB-level shell via Shizuku (opt-in elevated automation)

    companion object {
        /**
         * From string to permission level
         * @param value Permission level string
         * @return Corresponding permission level, defaults to ACCESSIBILITY if unrecognized
         */
        fun fromString(value: String?): AndroidPermissionLevel {
            return when (value?.uppercase()) {
                "SHIZUKU" -> SHIZUKU
                else -> ACCESSIBILITY
            }
        }
    }
}
