package com.twent.ui.features.settings.sections

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

class ApiKeyVisualTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val originalText = text.text
        val length = originalText.length

        val maskedText = if (length > 8) {
            val middleCount = length - 8
            buildString(length) {
                append(originalText.substring(0, 4))
                repeat(middleCount) { append('*') }
                append(originalText.substring(length - 4))
            }
        } else {
            originalText
        }

        return TransformedText(
            text = AnnotatedString(maskedText),
            offsetMapping = object : OffsetMapping {
                override fun originalToTransformed(offset: Int): Int {
                    return offset
                }

                override fun transformedToOriginal(offset: Int): Int {
                    return offset
                }
            }
        )
    }
}
