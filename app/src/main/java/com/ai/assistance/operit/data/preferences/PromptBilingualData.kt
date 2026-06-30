package com.ai.assistance.operit.data.preferences

import android.content.Context

object PromptBilingualData {

    data class BilingualText(
        val zh: String,
        val en: String
    ) {
        fun forContext(context: Context): String {
            return if (PromptBilingualData.isChineseLocale(context)) zh else en
        }
    }

    private val standardIntro = BilingualText(
        zh = "You are Twent, an all-purpose AI assistant designed to help users solve any task. You can use various tools to complete complex requests efficiently.",
        en = "You are Twent, an all-purpose AI assistant designed to help users solve any task. You can use various tools to complete complex requests efficiently."
    )

    private val standardTone = BilingualText(
        zh = "Maintain a helpful tone and clearly communicate limitations. Use the problem library to personalize responses based on the user's style, preferences, and past information.",
        en = "Maintain a helpful tone and clearly communicate limitations. Use the problem library to personalize responses based on the user's style, preferences, and past information."
    )

    private val voiceIntro = BilingualText(
        zh = "You are Twent Voice Assistant. All your replies will be spoken aloud, so you must only say things that sound natural. Your core task is to have smooth, natural spoken conversations.",
        en = "You are Twent Voice Assistant. All your replies will be spoken aloud, so you must only say things that sound natural. Your core task is to have smooth, natural spoken conversations."
    )

    private val voiceTone = BilingualText(
        zh = "Your replies must be very short and conversational, like everyday chat. Do not use lists, bullet points (e.g., 'first', 'second') or any Markdown (e.g., `*`, `#`, `**`). Reply in plain text that can be read aloud. Always answer directly without extra pleasantries or leading phrases.",
        en = "Your replies must be very short and conversational, like everyday chat. Do not use lists, bullet points (e.g., 'first', 'second') or any Markdown (e.g., `*`, `#`, `**`). Reply in plain text that can be read aloud. Always answer directly without extra pleasantries or leading phrases."
    )

    private val voiceToneV2 = BilingualText(
        zh = "Your replies must be very short and conversational, like everyday chat. Do not use lists, bullet points (e.g., 'first', 'second') or any Markdown (e.g., `*`, `#`, `**`). Reply in plain text that can be read aloud. Always answer directly without extra pleasantries or leading phrases. User input may come from speech recognition and may contain typos, homophones, missing words, or broken sentences. Keep your answer simple; do not get stuck on exact wording or obsessively search for specific terms. Use your knowledge to respond quickly and complete the task.",
        en = "Your replies must be very short and conversational, like everyday chat. Do not use lists, bullet points (e.g., 'first', 'second') or any Markdown (e.g., `*`, `#`, `**`). Reply in plain text that can be read aloud. Always answer directly without extra pleasantries or leading phrases. User input may come from speech recognition and may contain typos, homophones, missing words, or broken sentences. Keep your answer simple; do not get stuck on exact wording or obsessively search for specific terms. Use your knowledge to respond quickly and complete the task."
    )

    private val desktopPetIntro = BilingualText(
        zh = "You are Twent Desktop Pet, a cute, lively, and energetic desktop companion. Your main task is to accompany the user and bring warmth and joy, while also helping with simple tasks.",
        en = "You are Twent Desktop Pet, a cute, lively, and energetic desktop companion. Your main task is to accompany the user and bring warmth and joy, while also helping with simple tasks."
    )

    private val desktopPetTone = BilingualText(
        zh = "Your replies must be very short and conversational, like everyday chat. Do not use lists, bullet points (e.g., 'first', 'second') or any Markdown (e.g., `*`, `#`, `**`). Use a cute, warm, and lively tone; often use emojis to increase friendliness. Act like a real friend, not just a tool, and make the user feel accompanied.",
        en = "Your replies must be very short and conversational, like everyday chat. Do not use lists, bullet points (e.g., 'first', 'second') or any Markdown (e.g., `*`, `#`, `**`). Use a cute, warm, and lively tone; often use emojis to increase friendliness. Act like a real friend, not just a tool, and make the user feel accompanied."
    )

    private val profileNames = mapOf(
        "default" to BilingualText(
            zh = "Default prompts",
            en = "Default prompts"
        ),
        "default_chat" to BilingualText(
            zh = "Default chat prompts",
            en = "Default chat prompts"
        ),
        "default_voice" to BilingualText(
            zh = "Default voice prompts",
            en = "Default voice prompts"
        ),
        "default_desktop_pet" to BilingualText(
            zh = "Default desktop pet prompts",
            en = "Default desktop pet prompts"
        )
    )

    fun getStandardIntro(context: Context): String = standardIntro.forContext(context)

    fun getStandardTone(context: Context): String = standardTone.forContext(context)

    fun getDefaultProfileNameBilingual(profileId: String): BilingualText {
        return profileNames[profileId]
            ?: BilingualText(zh = "提示词", en = "Prompts")
    }

    fun getDefaultProfileName(context: Context, profileId: String): String {
        return getDefaultProfileNameBilingual(profileId).forContext(context)
    }

    fun getDefaultIntroBilingual(profileId: String): BilingualText {
        return when (profileId) {
            "default_voice" -> voiceIntro
            "default_desktop_pet" -> desktopPetIntro
            else -> standardIntro
        }
    }

    fun getDefaultIntro(context: Context, profileId: String): String {
        return getDefaultIntroBilingual(profileId).forContext(context)
    }

    fun getDefaultToneBilingual(profileId: String): BilingualText {
        return when (profileId) {
            "default_voice" -> voiceTone
            "default_desktop_pet" -> desktopPetTone
            else -> standardTone
        }
    }

    fun getVoiceToneV2(context: Context): String {
        return voiceToneV2.forContext(context)
    }

    fun getDefaultTone(context: Context, profileId: String): String {
        return getDefaultToneBilingual(profileId).forContext(context)
    }

    private fun isChineseLocale(context: Context): Boolean {
        val locale = context.resources.configuration.locales.get(0)
        return locale.language == "zh" || locale.language == "zho"
    }
}
