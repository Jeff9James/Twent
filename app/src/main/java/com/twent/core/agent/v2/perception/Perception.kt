package com.twent.core.agent.v2.perception

import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.twent.api.automation.Eyes
import com.twent.services.automation.RawScreenData
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async

/**
 * The Perception module observes the device screen and creates a structured
 * analysis using the NeuralBridge-inspired UiTreeWalker for compact output.
 */
@RequiresApi(Build.VERSION_CODES.R)
class Perception(
    private val eyes: Eyes,
    private val uiTreeWalker: UiTreeWalker
) {
    suspend fun analyze(previousState: Set<String>? = null, all: Boolean? = false): ScreenAnalysis {
        Log.d("Perception", "Starting screen analysis...")
        return coroutineScope {
            val rawDataDeferred = async { eyes.getAllRawScreenData() }
            val keyboardStatusDeferred = async { eyes.getKeyBoardStatus() }
            val currentActivity = async { eyes.getCurrentActivityName() }

            val rawTree = rawDataDeferred.await() ?: RawScreenData(
                rootNode = null, activityName = null,
                pixelsAbove = 0, pixelsBelow = 0,
                screenWidth = 0, screenHeight = 0
            )
            val isKeyboardOpen = keyboardStatusDeferred.await()
            val activityName = currentActivity.await() ?: "Unknown"

            val rootNode = rawTree.rootNode
            if (rootNode != null) {
                val walkResult = uiTreeWalker.walk(rootNode, interactiveOnly = true)
                val map = walkResult.elementMap

                val uiRepresentation = if (walkResult.compactText.isNotEmpty()) {
                    walkResult.compactText
                } else {
                    "⚠️ No interactive elements found on screen."
                }

                ScreenAnalysis(
                    uiRepresentation = uiRepresentation,
                    isKeyboardOpen = isKeyboardOpen,
                    activityName = activityName,
                    elementMap = map,
                    scrollUp = rawTree.pixelsAbove,
                    scrollDown = rawTree.pixelsBelow,
                    isLikelyEmpty = map.isEmpty(),
                    compactTree = walkResult.compactText,
                    interactiveCount = walkResult.interactiveCount,
                    totalCount = walkResult.totalCount
                )
            } else {
                ScreenAnalysis(
                    uiRepresentation = "⚠️ Screen analysis returned no data.",
                    isKeyboardOpen = isKeyboardOpen,
                    activityName = activityName,
                    elementMap = emptyMap(),
                    scrollUp = null, scrollDown = null,
                    isLikelyEmpty = true
                )
            }
        }
    }
}
