package com.twent.ui.common.displays

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnit.Companion.Unspecified
import com.twent.ui.common.markdown.StreamMarkdownRenderer
import com.twent.util.stream.stream
import androidx.compose.material3.LocalContentColor
import com.twent.ui.common.markdown.StreamMarkdownRenderer
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import android.net.Uri

@Composable
fun MarkdownTextComposable(
        text: String,
        textColor: Color,
        modifier: Modifier = Modifier,
        fontSize: TextUnit = Unspecified,
        textAlign: TextAlign? = null,
        isSelectable: Boolean = true, // parameters，notprocess
        onLinkClicked: ((String) -> Unit)? = null
) {
        val context = LocalContext.current
        StreamMarkdownRenderer(
                content = text,
                modifier = modifier,
                textColor = textColor,
                onLinkClick = { url ->
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    context.startActivity(intent)
                }
        )
}
