package com.twent.features.overlay

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

/**
 * Minimal [LifecycleOwner] for a view hierarchy attached directly via
 * [android.view.WindowManager] (an overlay window has no Activity, so nothing
 * provides a `ViewTreeLifecycleOwner` for Compose to read at attach time).
 *
 * Without one, a [androidx.compose.ui.platform.ComposeView] crashes when it
 * attaches with:
 *   `IllegalStateException: ViewTreeLifecycleOwner not found from ...`
 *
 * The owner is pinned to RESUMED the moment the window is shown and driven to
 * DESTROYED on removal, so Compose effects resolve `LocalLifecycleOwner` and
 * their coroutines/`DisposableEffect`s are cleaned up when the island is
 * dismissed.
 */
class OverlayLifecycleOwner : LifecycleOwner {

    private val registry = LifecycleRegistry(this)

    init {
        // The overlay is live the instant it's on screen.
        registry.currentState = Lifecycle.State.RESUMED
    }

    override val lifecycle: Lifecycle get() = registry

    /** Progress the registry to DESTROYED so attached scopes clean up. */
    fun destroy() {
        if (registry.currentState != Lifecycle.State.DESTROYED) {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }
}