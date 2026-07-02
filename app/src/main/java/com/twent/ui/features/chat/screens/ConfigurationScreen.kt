package com.twent.ui.features.chat.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.twent.R
import com.twent.data.model.ApiProviderType
import com.twent.data.preferences.ApiPreferences
import com.twent.ui.features.chat.components.config.TokenInfoDialog
import kotlinx.coroutines.CoroutineScope

@Composable
fun ConfigurationScreen(
        apiEndpoint: String,
        apiKey: String,
        modelName: String,
        onApiEndpointChange: (String) -> Unit,
        onApiKeyChange: (String) -> Unit,
        onModelNameChange: (String) -> Unit,
        onApiProviderTypeChange: (ApiProviderType) -> Unit,
        onSaveConfig: () -> Unit,
        onError: (String) -> Unit,
        coroutineScope: CoroutineScope,
        onUseDefault: () -> Unit = {},
        isUsingDefault: Boolean = false,
        onNavigateToChat: () -> Unit = {},
        onNavigateToTokenConfig: () -> Unit = {},
        onNavigateToSettings: () -> Unit = {},
        onNavigateToModelConfig: () -> Unit = {}
) {
        // getContext
        val context = LocalContext.current

        var apiKeyInput by remember { mutableStateOf(if (isUsingDefault) "" else apiKey) }
        var showTokenInfoDialog by remember { mutableStateOf(false) }

        val isUsingDefaultApiKey by
                remember(apiKeyInput) {
                        derivedStateOf {
                                apiKeyInput == ApiPreferences.DEFAULT_API_KEY ||
                                        (apiKeyInput.isBlank() && isUsingDefault)
                        }
                }

        val hasEnteredToken =
                apiKeyInput.isNotBlank() && apiKeyInput != ApiPreferences.DEFAULT_API_KEY

        LaunchedEffect(isUsingDefault) {
                if (!isUsingDefault) {
                        onNavigateToChat()
                }
        }

        if (showTokenInfoDialog) {
                TokenInfoDialog(
                        onDismiss = { showTokenInfoDialog = false },
                        onConfirm = {
                                showTokenInfoDialog = false
                                onNavigateToTokenConfig()
                        }
                )
        }

        Box(
                modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
        ) {
                Column(
                        modifier =
                                Modifier.fillMaxWidth()
                                        .padding(horizontal = 4.dp)
                                        .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                ) {
                        Text(
                                text = stringResource(id = R.string.config_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 20.sp
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                                text = stringResource(id = R.string.config_description),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                fontSize = 14.sp
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        OutlinedTextField(
                                value = apiKeyInput,
                                onValueChange = { apiKeyInput = it },
                                label = {
                                        Text(
                                                stringResource(id = R.string.config_api_key_label),
                                                fontSize = 12.sp
                                        )
                                },
                                placeholder = {
                                        Text(
                                                stringResource(
                                                        id = R.string.config_api_key_placeholder
                                                ),
                                                fontSize = 12.sp
                                        )
                                },
                                leadingIcon = {
                                        Icon(
                                                imageVector = Icons.Default.Key,
                                                contentDescription =
                                                        stringResource(
                                                                id = R.string.config_api_key_label
                                                        ),
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                        )
                                },
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(6.dp),
                                colors =
                                        OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor =
                                                        MaterialTheme.colorScheme.primary,
                                                unfocusedBorderColor =
                                                        MaterialTheme.colorScheme.outline.copy(
                                                                alpha = 0.7f
                                                        )
                                        ),
                                textStyle =
                                        MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                singleLine = true
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        Button(
                                onClick = {
                                        if (hasEnteredToken) {
                                                onApiKeyChange(apiKeyInput)
                                                onApiEndpointChange(
                                                        ApiPreferences.DEFAULT_API_ENDPOINT
                                                )
                                                onModelNameChange(ApiPreferences.DEFAULT_MODEL_NAME)
                                                onApiProviderTypeChange(ApiProviderType.DEEPSEEK)
                                                onSaveConfig()
                                        } else {
                                                showTokenInfoDialog = true
                                        }
                                },
                                modifier = Modifier.fillMaxWidth().height(40.dp),
                                shape = RoundedCornerShape(6.dp),
                                colors =
                                        ButtonDefaults.buttonColors(
                                                containerColor =
                                                        if (hasEnteredToken)
                                                                MaterialTheme.colorScheme
                                                                        .primaryContainer
                                                        else MaterialTheme.colorScheme.primary
                                        )
                        ) {
                                Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                ) {
                                        if (hasEnteredToken) {
                                                Icon(
                                                        imageVector = Icons.Default.Save,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                        }
                                        Text(
                                                if (hasEnteredToken)
                                                        stringResource(
                                                                id = R.string.config_save_button
                                                        )
                                                else stringResource(id = R.string.config_get_token),
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 14.sp,
                                                color =
                                                        if (hasEnteredToken)
                                                                MaterialTheme.colorScheme
                                                                        .onPrimaryContainer
                                                        else MaterialTheme.colorScheme.onPrimary
                                        )
                                }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center
                        ) {
                                TextButton(
                                        onClick = { onNavigateToModelConfig() }
                                ) {
                                        Text(
                                                stringResource(id = R.string.config_custom),
                                                color = MaterialTheme.colorScheme.tertiary,
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 12.sp
                                        )
                                }
                        }
                }
        }
}
