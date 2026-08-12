package com.twent.ui.features.chat.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.twent.R
import com.twent.core.tools.ClarifyRequest
import com.twent.core.tools.ClarifyRequestManager

/**
 * A card shown in the chat when the AI agent calls the `clarify` tool.
 *
 * Displays the agent's question as a title plus an answer text field. When the
 * user submits, the answer is handed back to the suspended tool executor via
 * [ClarifyRequestManager.submitAnswer], so the AI continues its response —
 * the response is NOT terminated. A "Skip" action lets the user dismiss the
 * question without answering.
 *
 * Slot-table safety: the wrapper only collects state; all early-exit logic
 * happens in [ClarifyCardContent]'s caller via `?.let`, avoiding early
 * `return` after composable calls.
 */
@Composable
fun ClarifyCard(
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    val request by ClarifyRequestManager.activeRequest.collectAsState()
    request?.let { activeRequest ->
        ClarifyCardContent(
            request = activeRequest,
            modifier = modifier,
            textColor = textColor,
        )
    }
}

@Composable
private fun ClarifyCardContent(
    request: ClarifyRequest,
    modifier: Modifier = Modifier,
    textColor: Color,
) {
    var answer by remember(request.id) { mutableStateOf("") }
    var submitting by remember(request.id) { mutableStateOf(false) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            // Header: clarify icon + title
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.HelpOutline,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.clarify_card_title),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Question title from the agent
            Text(
                text = request.question,
                style = MaterialTheme.typography.bodyMedium,
                color = textColor,
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Answer text field
            OutlinedTextField(
                value = answer,
                onValueChange = { answer = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        text = stringResource(R.string.clarify_card_answer_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = textColor.copy(alpha = 0.5f),
                    )
                },
                minLines = 2,
                maxLines = 4,
                enabled = !submitting,
                shape = RoundedCornerShape(10.dp),
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Actions: skip + submit
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = {
                        submitting = true
                        ClarifyRequestManager.skip(request.id)
                    },
                    enabled = !submitting,
                ) {
                    Text(stringResource(R.string.clarify_card_skip))
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        submitting = true
                        ClarifyRequestManager.submitAnswer(request.id, answer.trim())
                    },
                    enabled = answer.isNotBlank() && !submitting,
                ) {
                    Text(stringResource(R.string.clarify_card_submit))
                }
            }
        }
    }
}
