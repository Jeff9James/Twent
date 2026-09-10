package com.twent.features.agent

import android.graphics.BitmapFactory
import android.graphics.Rect
import android.util.Base64

/**
 * Grounding layer 2 (Artemis "Dynamic-First" layer 1.5, on-device edition):
 * when the accessibility tree is sparse (Canvas/Compose/Flutter/custom
 * rendering), run local ML Kit OCR over the already-captured screenshot and
 * turn recognized lines into tappable targets with real coordinates.
 *
 * Unlike the plain OCR-text fallback, every target carries its center in the
 * model's image space, so the agent can act on it via the `tap_ocr` tool —
 * the same index→action contract as a11y elements, just sourced from pixels.
 * Fully local and provider-agnostic.
 */
object OcrGrounding {

    /** One OCR-derived tap target, coordinates in model image space. */
    data class OcrTarget(
        val id: Int,
        val text: String,
        val imageX: Int,
        val imageY: Int,
    )

    const val MAX_TARGETS = 20
    private const val MIN_BOX_PX = 8

    /**
     * Decodes [shotBase64] (the exact bytes already attached to the turn — no
     * re-capture), runs ML Kit, and maps line boxes from bitmap pixels into
     * image space ([imageW]x[imageH]). Returns full text plus targets.
     * Never throws; null text means OCR found nothing usable.
     */
    suspend fun extractTargets(
        shotBase64: String,
        imageW: Int,
        imageH: Int,
        idBase: Int = 900,
    ): Pair<String?, List<OcrTarget>> {
        return try {
            val bytes = Base64.decode(shotBase64, Base64.DEFAULT)
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: return null to emptyList()
            try {
                if (bmp.width <= 0 || bmp.height <= 0) return null to emptyList()
                val fx = if (imageW > 0) imageW.toFloat() / bmp.width else 1f
                val fy = if (imageH > 0) imageH.toFloat() / bmp.height else 1f
                val result = com.twent.util.OCRUtils.recognizeTextFromBitmap(
                    bmp,
                    com.twent.util.OCRUtils.Language.LATIN,
                    com.twent.util.OCRUtils.Quality.LOW,
                )
                if (result !is com.twent.util.OCRUtils.OCRResult.Success) {
                    return null to emptyList()
                }
                val full = result.getFullText().takeIf { it.isNotBlank() }
                val targets = mutableListOf<OcrTarget>()
                // Top-to-bottom, left-to-right so indices read naturally.
                val lines = result.text.textBlocks
                    .flatMap { it.lines }
                    .sortedWith(compareBy({ it.boundingBox?.centerY() ?: 0 }, { it.boundingBox?.centerX() ?: 0 }))
                for (line in lines) {
                    if (targets.size >= MAX_TARGETS) break
                    val box: Rect = line.boundingBox ?: continue
                    if (box.width() < MIN_BOX_PX || box.height() < MIN_BOX_PX) continue
                    val label = line.text.replace('\n', ' ').trim().take(60)
                    if (label.isEmpty()) continue
                    targets.add(
                        OcrTarget(
                            id = idBase + targets.size,
                            text = label,
                            imageX = ((box.centerX() * fx).toInt()).coerceIn(0, imageW),
                            imageY = ((box.centerY() * fy).toInt()).coerceIn(0, imageH),
                        ),
                    )
                }
                full to targets
            } finally {
                runCatching { bmp.recycle() }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null to emptyList()
        }
    }

    /** Renders targets as model-readable lines for the observation note. */
    fun formatTargets(targets: List<OcrTarget>): String =
        targets.joinToString("\n") { "[${it.id}] \"${it.text}\" @(${it.imageX},${it.imageY})" }
}
