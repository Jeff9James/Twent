package com.twent.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.twent.R

/** 
 */
@Composable
fun ErrorDialog(
        errorMessage: String,
        onDismiss: () -> Unit,
        properties: DialogProperties =
                DialogProperties(
                    dismissOnBackPress = true, 
                    dismissOnClickOutside = true
                )
) {
    val scrollState = rememberScrollState()
    val clipboardManager = LocalClipboardManager.current
    val displayMessage = errorMessage.ifBlank { stringResource(R.string.unknown_error) }

    AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.request_failed)) },
            text = {
                Box(
                        modifier =
                                Modifier.padding(vertical = 8.dp)
                                        .heightIn(max = 350.dp) // resumewhenmostlargehigh
                                        .verticalScroll(scrollState) // addfeature
                ) {
                    SelectionContainer {
                        Text(
                                text = displayMessage,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = FontFamily.Monospace // etc.wide，atheapstackinformation
                                ),
                                textAlign = TextAlign.Start,
                                color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { clipboardManager.setText(AnnotatedString(displayMessage)) }
                ) {
                    Text(stringResource(android.R.string.copy))
                }
            },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.confirm)) }
            },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(16.dp),
            properties = properties
    )
}
