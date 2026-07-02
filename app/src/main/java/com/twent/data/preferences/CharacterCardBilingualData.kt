package com.twent.data.preferences

import android.content.Context

/**
 */
object CharacterCardBilingualData {

    /**
     */
    fun getDefaultDescription(context: Context): String {
        return if (isChineseLocale(context)) {
            "systemdefaultroleconfiguration"
        } else {
            "System default character card configuration"
        }
    }

    /**
     */
    fun getDefaultCharacterSetting(context: Context): String {
        return if (isChineseLocale(context)) {
            "youyesOperit，allcanAIassistant，inresolveuserouttask。"
        } else {
            "You are Operit, an all-purpose AI assistant designed to help users solve any task."
        }
    }

    /**
     * getdefaultothercontent
     */
    fun getDefaultOtherContent(context: Context): String {
        return if (isChineseLocale(context)) {
            "，clearclear。"
        } else {
            "Maintain a helpful tone and clearly communicate limitations."
        }
    }

    /**
     * getroledescriptiontag
     */
    fun getCharacterDescriptionLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "roledescription："
        } else {
            "Character Description:"
        }
    }

    /**
     */
    fun getPersonalityLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "："
        } else {
            "Personality:"
        }
    }

    /**
     */
    fun getScenarioLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "："
        } else {
            "Scenario Setting:"
        }
    }

    /**
     */
    fun getDialogueExampleLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "chat："
        } else {
            "Dialogue Examples:"
        }
    }

    /**
     */
    fun getSystemPromptLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "system："
        } else {
            "System Prompt:"
        }
    }

    /**
     */
    fun getPostHistoryInstructionsLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "history："
        } else {
            "Post-History Instructions:"
        }
    }

    /**
     */
    fun getAlternateGreetingsLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "："
        } else {
            "Alternate Greetings:"
        }
    }

    /**
     */
    fun getDepthPromptLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "deep："
        } else {
            "Depth Prompt:"
        }
    }

    /**
     */
    fun getWorldBookTagName(context: Context, characterName: String): String {
        return if (isChineseLocale(context)) {
            ": $characterName"
        } else {
            "World Book: $characterName"
        }
    }

    /**
     */
    fun getWorldBookTagDescription(context: Context, characterName: String): String {
        return if (isChineseLocale(context)) {
            "forrole'$characterName'autodone。"
        } else {
            "World book auto-generated for character '$characterName'."
        }
    }

    /**
     */
    fun getSourceLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "：role\n"
        } else {
            "Source: Tavern Character Card\n"
        }
    }

    /**
     */
    fun getAuthorLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "："
        } else {
            "Author:"
        }
    }

    /**
     */
    fun getAuthorNotesLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "：\n\n"
        } else {
            "Author Notes:\n\n"
        }
    }

    /**
     * getversiontag
     */
    fun getVersionLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "version："
        } else {
            "Version:"
        }
    }

    /**
     * getoriginaltagtag
     */
    fun getOriginalTagsLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "originaltag："
        } else {
            "Original Tags:"
        }
    }

    /**
     * getformattag
     */
    fun getFormatLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "format："
        } else {
            "Format:"
        }
    }

    /**
     * gettagtag
     */
    fun getTagsLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "tag："
        } else {
            "Tags:"
        }
    }

    /**
     */
    fun getEtAlLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "etc."
        } else {
            " et al."
        }
    }

    /**
     */
    fun getNotFoundLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "notto"
        } else {
            "not found"
        }
    }

    /**
     */
    private fun isChineseLocale(context: Context): Boolean {
        val locale = context.resources.configuration.locales.get(0)
        return locale.language == "zh" || locale.language == "zho"
    }
}
