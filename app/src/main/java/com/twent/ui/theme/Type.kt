package com.twent.ui.theme

import android.content.Context
import android.net.Uri
import com.twent.util.AppLogger
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.net.toFile
import com.twent.data.preferences.UserPreferencesManager
import java.io.File
import com.twent.R

// Define custom font families
val OxaniumFamily = FontFamily(
    Font(R.font.oxanium, FontWeight.Normal),
    Font(R.font.oxanium, FontWeight.Medium),
    Font(R.font.oxanium, FontWeight.SemiBold),
    Font(R.font.oxanium, FontWeight.Bold)
)

val OxaniumExtraLightFamily = FontFamily(
    Font(R.font.oxanium_extralight, FontWeight.ExtraLight)
)

val MegrimFamily = FontFamily(
    Font(R.font.megrim, FontWeight.Normal)
)

val PlayfairDisplayFamily = FontFamily(
    Font(R.font.playfair_display, FontWeight.Normal),
    Font(R.font.playfair_display, FontWeight.Medium),
    Font(R.font.playfair_display, FontWeight.SemiBold),
    Font(R.font.playfair_display, FontWeight.Bold)
)

val RobotoFamily = FontFamily(
    Font(R.font.roboto, FontWeight.Normal),
    Font(R.font.roboto, FontWeight.Medium),
    Font(R.font.roboto, FontWeight.SemiBold),
    Font(R.font.roboto, FontWeight.Bold)
)

val CalivePixelFamily = FontFamily(
    Font(R.font.calive_pixel, FontWeight.Normal),
    Font(R.font.calivepixelregulardemo_og8p8, FontWeight.Normal)
)

// Set of Material typography styles with custom fonts
val Typography = Typography(
    displayLarge = TextStyle(
        fontFamily = OxaniumFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 57.sp,
        lineHeight = 64.sp,
        letterSpacing = (-0.25).sp
    ),
    displayMedium = TextStyle(
        fontFamily = OxaniumFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 45.sp,
        lineHeight = 52.sp,
        letterSpacing = 0.sp
    ),
    displaySmall = TextStyle(
        fontFamily = OxaniumFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = 0.sp
    ),
    headlineLarge = TextStyle(
        fontFamily = OxaniumFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = 0.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = OxaniumFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = 0.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = OxaniumFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = 0.sp
    ),
    titleLarge = TextStyle(
        fontFamily = OxaniumFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp
    ),
    titleMedium = TextStyle(
        fontFamily = OxaniumFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp
    ),
    titleSmall = TextStyle(
        fontFamily = OxaniumFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = RobotoFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = RobotoFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.25.sp
    ),
    bodySmall = TextStyle(
        fontFamily = RobotoFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp
    ),
    labelLarge = TextStyle(
        fontFamily = OxaniumFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = OxaniumFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    ),
    labelSmall = TextStyle(
        fontFamily = OxaniumFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    )
)

/**
 */
fun getSystemFontFamily(systemFontName: String): FontFamily {
    return when (systemFontName) {
        UserPreferencesManager.SYSTEM_FONT_SERIF -> FontFamily.Serif
        UserPreferencesManager.SYSTEM_FONT_SANS_SERIF -> FontFamily.SansSerif
        UserPreferencesManager.SYSTEM_FONT_MONOSPACE -> FontFamily.Monospace
        UserPreferencesManager.SYSTEM_FONT_CURSIVE -> FontFamily.Cursive
        else -> FontFamily.Default
    }
}

/**
 */
fun loadCustomFontFamily(context: Context, fontPath: String): FontFamily? {
    return try {
        val file = if (fontPath.startsWith("file://")) {
            Uri.parse(fontPath).toFile()
        } else {
            File(fontPath)
        }

        if (!file.exists()) {
            AppLogger.e("TypeKt", "Font file does not exist: $fontPath")
            return null
        }

        FontFamily(
            Font(file)
        )
    } catch (e: Exception) {
        AppLogger.e("TypeKt", "Error loading custom font from $fontPath", e)
        null
    }
}

/**
 * according tousersettingscreatecustom Typography
 */
fun createCustomTypography(
    context: Context,
    useCustomFont: Boolean,
    fontType: String,
    systemFontName: String,
    customFontPath: String?,
    fontScale: Float
): Typography {
    if (!useCustomFont && fontScale == 1.0f) {
        return Typography
    }

    val fontFamily: FontFamily = if (useCustomFont) {
        when (fontType) {
            UserPreferencesManager.FONT_TYPE_SYSTEM -> {
                getSystemFontFamily(systemFontName)
            }
            UserPreferencesManager.FONT_TYPE_FILE -> {
                if (!customFontPath.isNullOrEmpty()) {
                    loadCustomFontFamily(context, customFontPath) ?: FontFamily.Default
                } else {
                    FontFamily.Default
                }
            }
            else -> FontFamily.Default
        }
    } else {
        FontFamily.Default
    }

    // Helper to apply scale. It will be applied to every style.
    fun TextStyle.withScale(): TextStyle = if (fontScale != 1.0f) {
        copy(fontSize = fontSize * fontScale, lineHeight = lineHeight * fontScale)
    } else {
        this
    }

    return Typography(
        displayLarge = Typography.displayLarge.copy(fontFamily = fontFamily).withScale(),
        displayMedium = Typography.displayMedium.copy(fontFamily = fontFamily).withScale(),
        displaySmall = Typography.displaySmall.copy(fontFamily = fontFamily).withScale(),
        headlineLarge = Typography.headlineLarge.copy(fontFamily = fontFamily).withScale(),
        headlineMedium = Typography.headlineMedium.copy(fontFamily = fontFamily).withScale(),
        headlineSmall = Typography.headlineSmall.copy(fontFamily = fontFamily).withScale(),
        titleLarge = Typography.titleLarge.copy(fontFamily = fontFamily).withScale(),
        titleMedium = Typography.titleMedium.copy(fontFamily = fontFamily).withScale(),
        titleSmall = Typography.titleSmall.copy(fontFamily = fontFamily).withScale(),
        bodyLarge = Typography.bodyLarge.copy(fontFamily = fontFamily).withScale(),
        bodyMedium = Typography.bodyMedium.copy(fontFamily = fontFamily).withScale(),
        bodySmall = Typography.bodySmall.copy(fontFamily = fontFamily).withScale(),
        labelLarge = Typography.labelLarge.copy(fontFamily = fontFamily).withScale(),
        labelMedium = Typography.labelMedium.copy(fontFamily = fontFamily).withScale(),
        labelSmall = Typography.labelSmall.copy(fontFamily = fontFamily).withScale()
    )
}
