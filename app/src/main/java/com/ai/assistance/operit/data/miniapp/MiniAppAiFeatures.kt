package com.ai.assistance.operit.data.miniapp

import kotlinx.serialization.Serializable

/**
 * Declares which AI capabilities a mini-app uses.
 *
 * The LLM agent passes these booleans when calling `create_mini_app` and
 * `refine_mini_app`. The mini-app's JavaScript runtime then exposes only the
 * AI methods that are enabled — `OperitMiniApp.ai.sendMessage` is always
 * available when `textGen=true`, `OperitMiniApp.ai.speak` requires `tts=true`,
 * `OperitMiniApp.ai.listen` requires `stt=true`, and `OperitMiniApp.ai.sendMessage`
 * will accept images only when `vision=true`.
 *
 * The model/provider/API key are NOT stored here. They are read at call-time
 * from the user's AI Chat configuration via `MultiServiceManager` — the
 * mini-app's AI bridge auto-routes to whatever LLM the user has configured.
 *
 * LLM-facing field names (used as tool parameter names) are the values below
 * (`text_gen`, `vision`, `tts`, `stt`). The strings must remain stable.
 */
@Serializable
data class MiniAppAiFeatures(
    val textGen: Boolean = true,
    val vision: Boolean = false,
    val tts: Boolean = false,
    val stt: Boolean = false
) {
    /** Total number of enabled features (used for UI badges). */
    val enabledCount: Int
        get() = (if (textGen) 1 else 0) + (if (vision) 1 else 0) + (if (tts) 1 else 0) + (if (stt) 1 else 0)

    /** Returns true if at least one AI feature is enabled. */
    val anyEnabled: Boolean
        get() = textGen || vision || tts || stt

    /** Returns a list of enabled feature names (used for the AI-bridge methods). */
    val enabledFeatures: List<String>
        get() = buildList {
            if (textGen) add("text_gen")
            if (vision) add("vision")
            if (tts) add("tts")
            if (stt) add("stt")
        }

    /**
     * Add a feature by name. Accepts the canonical names
     * (`text_gen`, `vision`, `tts`, `stt`) plus common aliases
     * (`text`, `image`, `image-to-text`, `multimodal`, `speech`, `listen`).
     * Returns a new instance. Unknown feature names are silently dropped.
     */
    fun with(feature: String): MiniAppAiFeatures = when (feature.lowercase().trim()) {
        "text_gen", "text", "text-gen" -> copy(textGen = true)
        "vision", "image", "images", "image-to-text", "multimodal", "vision-language" -> copy(vision = true)
        "tts", "speech", "speak" -> copy(tts = true)
        "stt", "listen", "speech-to-text" -> copy(stt = true)
        else -> this
    }

    /**
     * Remove a feature by name. Same aliases as [with]. Returns a new
     * instance. `textGen` cannot be fully removed — it defaults back to
     * true if no other features are set.
     */
    fun without(feature: String): MiniAppAiFeatures = when (feature.lowercase().trim()) {
        "text_gen", "text", "text-gen" -> copy(textGen = false)
        "vision", "image", "images", "image-to-text", "multimodal" -> copy(vision = false)
        "tts", "speech", "speak" -> copy(tts = false)
        "stt", "listen", "speech-to-text" -> copy(stt = false)
        else -> this
    }

    /**
     * Apply a batch of add/remove operations. The CSV is split on `,` or `;`.
     * Items prefixed with `-` or `~` are removed; everything else is added.
     * Examples:
     *   "vision,tts"        → enable both
     *   "vision,-tts"       → enable vision, disable tts
     *   "~stt,~vision"      → disable both
     */
    fun applyCsv(csv: String?): MiniAppAiFeatures {
        if (csv.isNullOrBlank()) return this
        var current = this
        csv.split(",", ";").forEach { raw ->
            val token = raw.trim()
            if (token.isEmpty()) return@forEach
            current = if (token.startsWith("-") || token.startsWith("~")) {
                current.without(token.substring(1))
            } else {
                current.with(token)
            }
        }
        return current
    }

    /**
     * Serialize the booleans as 4 CSV values (always in the order
     * text_gen, vision, tts, stt). Used for the tool parameter value.
     */
    fun toCsv(): String = listOf(textGen, vision, tts, stt).joinToString(",")

    companion object {
        /** The default feature set: text-gen only, no vision/tts/stt. */
        val DEFAULT = MiniAppAiFeatures(textGen = true, vision = false, tts = false, stt = false)

        /** All features enabled. */
        val ALL = MiniAppAiFeatures(textGen = true, vision = true, tts = true, stt = true)

        /** No features — for the rare case where a mini-app has no AI use at all. */
        val NONE = MiniAppAiFeatures(textGen = false, vision = false, tts = false, stt = false)

        /**
         * Build a `MiniAppAiFeatures` from the 4 booleans passed by the LLM
         * as separate tool parameters. Each param defaults to false.
         */
        fun fromBooleans(textGen: Boolean, vision: Boolean, tts: Boolean, stt: Boolean): MiniAppAiFeatures =
            MiniAppAiFeatures(textGen = textGen, vision = vision, tts = tts, stt = stt)

        /**
         * Build a `MiniAppAiFeatures` from a CSV of feature tokens.
         *
         * Accepts the canonical names (`text-gen`, `vision`, `tts`, `stt`)
         * as well as common aliases the LLM might use (`text`, `image`,
         * `image-to-text`, `multimodal`, `speech`, `listen`).
         *
         * Returns the default (text-gen only) if csv is blank.
         */
        fun fromCsv(csv: String?): MiniAppAiFeatures = DEFAULT.applyCsv(csv)
    }
}
