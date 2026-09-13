package com.twent.ui.features.settings.sections

import android.annotation.SuppressLint
import android.os.Build
import com.twent.util.AppLogger
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Api
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.input.VisualTransformation
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.twent.R
import com.twent.api.chat.llmprovider.EndpointCompleter
import com.twent.api.chat.EnhancedAIService
import com.twent.api.chat.llmprovider.LlamaProvider
import com.twent.api.chat.llmprovider.ModelListFetcher
import com.twent.api.chat.llmprovider.OpenRouterCapabilitiesResolver
import com.twent.data.model.ApiProviderType
import com.twent.data.model.ModelConfigData
import com.twent.data.model.ModelOption
import com.twent.data.model.getModelByIndex
import com.twent.data.preferences.ApiPreferences
import com.twent.data.preferences.ModelConfigManager
import com.twent.util.LocationUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

val TAG = "ModelApiSettings"

private val modelApiSettingsSaveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private val modelApiSettingsSaveMutex = Mutex()

@OptIn(ExperimentalLayoutApi::class)
@Composable
@SuppressLint("MissingPermission")
fun ModelApiSettingsSection(
        config: ModelConfigData,
        configManager: ModelConfigManager,
        showNotification: (String) -> Unit,
        onSaveRequested: (() -> Unit) -> Unit = {},
        navigateToMnnModelDownload: (() -> Unit)? = null,
        navigateToLocalModelDownload: (() -> Unit)? = navigateToMnnModelDownload
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var showRegionWarning by remember { mutableStateOf(false) }

    fun getDefaultModelName(providerType: ApiProviderType): String {
        return when (providerType) {
            ApiProviderType.OPENAI -> "gpt-4o"
            ApiProviderType.OPENAI_RESPONSES -> "gpt-4o"
            ApiProviderType.OPENAI_GENERIC -> ""
            ApiProviderType.ANTHROPIC -> "claude-3-opus-20240229"
            ApiProviderType.ANTHROPIC_GENERIC -> ""
            ApiProviderType.GOOGLE -> "gemini-2.0-flash"
            ApiProviderType.GEMINI_GENERIC -> "gemini-2.0-flash"
            ApiProviderType.DEEPSEEK -> "deepseek-chat"
            ApiProviderType.BAIDU -> "ernie-bot-4"
            ApiProviderType.ALIYUN -> "qwen-max"
            ApiProviderType.XUNFEI -> "spark3.5"
            ApiProviderType.ZHIPU -> "glm-4.5"
            ApiProviderType.BAICHUAN -> "baichuan4"
            ApiProviderType.MOONSHOT -> "moonshot-v1-128k"
            ApiProviderType.MISTRAL -> "codestral-latest"
            ApiProviderType.SILICONFLOW -> "yi-1.5-34b"
            ApiProviderType.OPENROUTER -> "google/gemini-pro"
            ApiProviderType.INFINIAI -> "infini-mini"
            ApiProviderType.ALIPAY_BAILING -> "Ling-1T"
            ApiProviderType.DOUBAO -> "Doubao-pro-4k"
            ApiProviderType.LMSTUDIO -> "meta-llama-3.1-8b-instruct"
            ApiProviderType.MNN -> ""
            ApiProviderType.LLAMA_CPP -> ""
            ApiProviderType.PPINFRA -> "gpt-4o-mini"
            ApiProviderType.KILO_GATEWAY -> "kilo-auto/free"
            ApiProviderType.OPENCODE_ZEN -> "mimo-v2.5-free"
            ApiProviderType.OPENCODE_GO -> "mimo-v2.5-free"
            ApiProviderType.NVIDIA_NIMS_GATEWAY -> "meta/llama-3.1-405b-instruct"
            ApiProviderType.NOUS -> "stepfun/step-3.7-flash:free"
            ApiProviderType.OTHER -> ""
        }
    }

    fun getEndpointOptions(providerType: ApiProviderType): List<Pair<String, String>>? {
        return when (providerType) {
            ApiProviderType.MOONSHOT -> listOf(
                "https://api.moonshot.cn/v1/chat/completions" to "China (moonshot.cn)",
                "https://api.moonshot.ai/v1/chat/completions" to "International (moonshot.ai)"
            )
            ApiProviderType.ZHIPU -> listOf(
                "https://open.bigmodel.cn/api/paas/v4/chat/completions" to "CN standard",
                "https://open.bigmodel.cn/api/coding/paas/v4/chat/completions" to "CN coding",
                "https://api.z.ai/api/paas/v4/chat/completions" to "International standard",
                "https://api.z.ai/api/coding/paas/v4/chat/completions" to "International coding"
            )
            else -> null
        }
    }

    fun isDefaultModelName(modelName: String): Boolean {
        return ApiProviderType.values().any { getDefaultModelName(it) == modelName }
    }

    // APIeditstate
    var apiEndpointInput by remember(config.id) { mutableStateOf(config.apiEndpoint) }
    var apiKeyInput by remember(config.id) { mutableStateOf(config.apiKey) }
    var modelNameInput by remember(config.id) { mutableStateOf(config.modelName) }
    var selectedApiProvider by remember(config.id) { mutableStateOf(config.apiProviderType) }
    
    var mnnForwardTypeInput by remember(config.id) { mutableStateOf(config.mnnForwardType) }
    var mnnThreadCountInput by remember(config.id) { mutableStateOf(config.mnnThreadCount.toString()) }

    var llamaThreadCountInput by remember(config.id) { mutableStateOf(config.llamaThreadCount.toString()) }
    var llamaContextSizeInput by remember(config.id) { mutableStateOf(config.llamaContextSize.toString()) }
    var llamaGpuLayersInput by remember(config.id) { mutableStateOf(config.llamaGpuLayers.toString()) }
    var llamaUseMmapInput by remember(config.id) { mutableStateOf(config.llamaUseMmap) }
    var llamaUseMlockInput by remember(config.id) { mutableStateOf(config.llamaUseMlock) }
    var llamaContextShiftInput by remember(config.id) { mutableStateOf(config.llamaContextShift) }
    var llamaDraftModelInput by remember(config.id) { mutableStateOf(config.llamaDraftModel) }
    var hfTokenInput by remember(config.id) { mutableStateOf(config.hfToken) }
    
    // Capabilities auto-detected via OpenRouter catalog (unified aggregator).
    // Manual toggles removed — resolve on model/provider change.
    var resolvedCaps by remember(config.id) {
        mutableStateOf(
            OpenRouterCapabilitiesResolver.resolve(
                getModelByIndex(config.modelName, 0).ifBlank { config.modelName },
                config.apiProviderType
            )
        )
    }
    var capsSourceLabel by remember(config.id) { mutableStateOf(resolvedCaps.source) }
    var enableGoogleSearchInput by remember(config.id) { mutableStateOf(config.enableGoogleSearch) }

    // Keep resolved caps in sync with catalog when available; refresh catalog in background
    LaunchedEffect(modelNameInput, selectedApiProvider) {
        val modelId = getModelByIndex(modelNameInput, 0).ifBlank { modelNameInput }
        // Fast heuristic immediately
        resolvedCaps = OpenRouterCapabilitiesResolver.resolve(modelId, selectedApiProvider)
        capsSourceLabel = resolvedCaps.source
        // Background network refresh for more accurate result
        try {
            OpenRouterCapabilitiesResolver.ensureCatalog(context, apiKeyInput.takeIf { it.isNotBlank() && it != ApiPreferences.DEFAULT_API_KEY })
            val refreshed = OpenRouterCapabilitiesResolver.resolve(modelId, selectedApiProvider)
            if (refreshed.source == "openrouter") {
                resolvedCaps = refreshed
                capsSourceLabel = refreshed.source
            }
        } catch (_: Exception) {}
    }

    // Auto-sync persisted booleans when resolver changes (so stored config stays current)
    LaunchedEffect(resolvedCaps, selectedApiProvider) {
        // Don't auto-sync for local providers where toolCall is forced false
        val isLocal = selectedApiProvider == ApiProviderType.MNN || selectedApiProvider == ApiProviderType.LLAMA_CPP
        val targetTool = if (isLocal) false else resolvedCaps.supportsToolCall
        // Only write if different from current persisted values to avoid loop
        if (config.enableDirectImageProcessing != resolvedCaps.supportsVision ||
            config.enableDirectAudioProcessing != resolvedCaps.supportsAudio ||
            config.enableDirectVideoProcessing != resolvedCaps.supportsVideo ||
            config.enableToolCall != targetTool) {
            // Update via manager but debounce via existing persist flow — set snapshot state
            // We set the would-be persisted values implicitly via next auto-save cycle
            // For immediate service refresh, call manager directly
            try {
                // Update in DataStore so next service creation sees correct values (kept for migration)
                // and AIServiceFactory also resolves directly, so this is best-effort sync
                configManager.updateApiSettingsFull(
                    configId = config.id,
                    apiKey = apiKeyInput,
                    apiEndpoint = apiEndpointInput,
                    modelName = modelNameInput,
                    apiProviderType = selectedApiProvider,
                    mnnForwardType = mnnForwardTypeInput,
                    mnnThreadCount = mnnThreadCountInput.toIntOrNull() ?: 4,
                    llamaThreadCount = llamaThreadCountInput.toIntOrNull() ?: 4,
                    llamaContextSize = llamaContextSizeInput.toIntOrNull() ?: 4096,
                    enableDirectImageProcessing = resolvedCaps.supportsVision,
                    enableDirectAudioProcessing = resolvedCaps.supportsAudio,
                    enableDirectVideoProcessing = resolvedCaps.supportsVideo,
                    enableGoogleSearch = enableGoogleSearchInput,
                    enableToolCall = targetTool
                )
            } catch (_: Exception) {}
        }
    }

    data class ApiAutoSaveState(
        val apiEndpoint: String,
        val apiKey: String,
        val modelName: String,
        val provider: ApiProviderType,
        val mnnForwardType: Int,
        val mnnThreadCount: Int,
        val llamaThreadCount: Int,
        val llamaContextSize: Int,
        val enableGoogleSearch: Boolean,
        val llamaGpuLayers: Int = 0,
        val llamaUseMmap: Boolean = true,
        val llamaUseMlock: Boolean = false,
        val llamaContextShift: Boolean = false,
        val llamaDraftModel: String = "",
        val hfToken: String = "",
    )

    suspend fun persist(state: ApiAutoSaveState) {
        modelApiSettingsSaveMutex.withLock {
            withContext(Dispatchers.IO) {
                configManager.updateApiSettingsFull(
                    configId = config.id,
                    apiKey = state.apiKey,
                    apiEndpoint = state.apiEndpoint,
                    modelName = state.modelName,
                    apiProviderType = state.provider,
                    mnnForwardType = state.mnnForwardType,
                    mnnThreadCount = state.mnnThreadCount,
                    llamaThreadCount = state.llamaThreadCount,
                    llamaContextSize = state.llamaContextSize,
                    enableDirectImageProcessing = resolvedCaps.supportsVision,
                    enableDirectAudioProcessing = resolvedCaps.supportsAudio,
                    enableDirectVideoProcessing = resolvedCaps.supportsVideo,
                    enableGoogleSearch = state.enableGoogleSearch,
                    enableToolCall = if (state.provider == ApiProviderType.MNN || state.provider == ApiProviderType.LLAMA_CPP) false else resolvedCaps.supportsToolCall,
                )

                EnhancedAIService.refreshAllServices(
                    configManager.appContext
                )
            }
        }
    }

    fun flushSettings(showSuccess: Boolean) {
        val state = ApiAutoSaveState(
            apiEndpoint = apiEndpointInput,
            apiKey = apiKeyInput,
            modelName = modelNameInput,
            provider = selectedApiProvider,
            mnnForwardType = mnnForwardTypeInput,
            mnnThreadCount = mnnThreadCountInput.toIntOrNull() ?: 4,
            llamaThreadCount = llamaThreadCountInput.toIntOrNull() ?: 4,
            llamaContextSize = llamaContextSizeInput.toIntOrNull() ?: 4096,
            enableGoogleSearch = enableGoogleSearchInput,
        )

        modelApiSettingsSaveScope.launch {
            try {
                AppLogger.d(
                    TAG,
                    "saveAPIsettings: apiKey=${state.apiKey.take(5)}..., endpoint=${state.apiEndpoint}, model=${state.modelName}, providerType=${state.provider.name}"
                )
                persist(state)
                AppLogger.d(TAG, "APIsettingssavedonerefreshservice")
                if (showSuccess) {
                    withContext(Dispatchers.Main) {
                        showNotification(context.getString(R.string.api_settings_saved))
                    }
                }
            } catch (e: Exception) {
                if (showSuccess) {
                    withContext(Dispatchers.Main) {
                        showNotification((e.message ?: context.getString(R.string.save_failed)))
                    }
                } else {
                    AppLogger.e(TAG, "APIsettingsautosavefailed: ${e.message}", e)
                }
            }
        }
    }

    val saveSettings: () -> Unit = {
        flushSettings(showSuccess = true)
    }

    LaunchedEffect(Unit) {
        onSaveRequested(saveSettings)
    }

    LaunchedEffect(config.id) {
        snapshotFlow {
            ApiAutoSaveState(
                apiEndpoint = apiEndpointInput,
                apiKey = apiKeyInput,
                modelName = modelNameInput,
                provider = selectedApiProvider,
                mnnForwardType = mnnForwardTypeInput,
                mnnThreadCount = mnnThreadCountInput.toIntOrNull() ?: 4,
                llamaThreadCount = llamaThreadCountInput.toIntOrNull() ?: 4,
                llamaContextSize = llamaContextSizeInput.toIntOrNull() ?: 4096,
                enableGoogleSearch = enableGoogleSearchInput,
            )
        }
            .drop(1)
            .debounce(700)
            .distinctUntilChanged()
            .collectLatest { state ->
                try {
                    persist(state)
                } catch (e: Exception) {
                    showNotification((e.message ?: context.getString(R.string.auto_save_failed)))
                }
            }
    }

    DisposableEffect(lifecycleOwner, config.id) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    flushSettings(showSuccess = false)
                }
            }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            flushSettings(showSuccess = false)
        }
    }

    fun getDefaultApiEndpoint(providerType: ApiProviderType): String {
        return when (providerType) {
            ApiProviderType.OPENAI -> "https://api.openai.com/v1/chat/completions"
            ApiProviderType.OPENAI_RESPONSES -> "https://api.openai.com/v1/responses"
            ApiProviderType.ANTHROPIC -> "https://api.anthropic.com/v1/messages"
            ApiProviderType.ANTHROPIC_GENERIC -> ""
            ApiProviderType.GOOGLE -> "https://generativelanguage.googleapis.com/v1beta/models"
            ApiProviderType.GEMINI_GENERIC -> ""
            ApiProviderType.DEEPSEEK -> "https://api.deepseek.com/v1/chat/completions"
            ApiProviderType.BAIDU ->
                    "https://aip.baidubce.com/rpc/2.0/ai_custom/v1/wenxinworkshop/chat/completions"
            ApiProviderType.ALIYUN ->
                    "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"
            ApiProviderType.XUNFEI -> "https://spark-api-open.xf-yun.com/v2/chat/completions"
            ApiProviderType.ZHIPU ->
                    "https://open.bigmodel.cn/api/paas/v4/chat/completions"
            ApiProviderType.BAICHUAN -> "https://api.baichuan-ai.com/v1/chat/completions"
            ApiProviderType.MOONSHOT -> "https://api.moonshot.cn/v1/chat/completions"
            ApiProviderType.MISTRAL -> "https://codestral.mistral.ai/v1/chat/completions"
            ApiProviderType.SILICONFLOW -> "https://api.siliconflow.cn/v1/chat/completions"
            ApiProviderType.OPENROUTER -> "https://openrouter.ai/api/v1/chat/completions"
            ApiProviderType.INFINIAI -> "https://cloud.infini-ai.com/maas/v1/chat/completions"
            ApiProviderType.ALIPAY_BAILING -> "https://api.tbox.cn/api/llm/v1/chat/completions"
            ApiProviderType.DOUBAO -> "https://ark.cn-beijing.volces.com/api/v3/chat/completions"
            ApiProviderType.LMSTUDIO -> "http://localhost:1234/v1/chat/completions"
            ApiProviderType.MNN -> "" // MNNlocalnotneedwantendpoint
            ApiProviderType.LLAMA_CPP -> "" // llama.cpplocalnotneedwantendpoint
            ApiProviderType.PPINFRA -> "https://api.ppinfra.com/openai/v1/chat/completions"
            ApiProviderType.KILO_GATEWAY -> "https://api.kilo.ai/api/gateway/chat/completions"
            ApiProviderType.OPENCODE_ZEN -> "https://opencode.ai/zen/v1/chat/completions"
            ApiProviderType.OPENCODE_GO -> "https://opencode.ai/zen/go/v1/chat/completions"
            ApiProviderType.NVIDIA_NIMS_GATEWAY -> "https://integrate.api.nvidia.com/v1/chat/completions"
            ApiProviderType.NOUS -> "https://inference-api.nousresearch.com/v1/chat/completions"
            ApiProviderType.OPENAI_GENERIC -> ""
            ApiProviderType.OTHER -> ""
        }
    }

    fun isDefaultApiEndpoint(endpoint: String): Boolean {
        return ApiProviderType.values().any { getDefaultApiEndpoint(it) == endpoint }
    }

    LaunchedEffect(selectedApiProvider) {
        AppLogger.d("ModelApiSettingsSection", "API")
        if (selectedApiProvider == ApiProviderType.OPENAI || selectedApiProvider == ApiProviderType.OPENAI_RESPONSES || selectedApiProvider == ApiProviderType.OPENAI_GENERIC || selectedApiProvider == ApiProviderType.GOOGLE
            || selectedApiProvider == ApiProviderType.GEMINI_GENERIC
            || selectedApiProvider == ApiProviderType.ANTHROPIC || selectedApiProvider == ApiProviderType.ANTHROPIC_GENERIC || selectedApiProvider == ApiProviderType.MISTRAL || selectedApiProvider == ApiProviderType.NOUS) {
            val inChina = LocationUtils.isDeviceInMainlandChina(context)
            showRegionWarning = inChina
            if (inChina) {
                AppLogger.d("ModelApiSettingsSection", "toatmediumlarge")
                showNotification(context.getString(R.string.overseas_provider_warning))
            } else {
                AppLogger.d("ModelApiSettingsSection", "toatouter")
            }
        } else {
            showRegionWarning = false
        }

        // OPENAI_RESPONSES is endpoint-editable (like generic providers): the
        // Responses API shape is served by non-OpenAI relays too (OpenCode Zen
        // free tier serves muse-spark-* models ONLY via /v1/responses), so a
        // user override must survive provider re-selection instead of being
        // reset to api.openai.com.
        val isGenericProviderForEndpoint =
            selectedApiProvider == ApiProviderType.OPENAI_GENERIC ||
            selectedApiProvider == ApiProviderType.OTHER ||
            selectedApiProvider == ApiProviderType.GEMINI_GENERIC ||
            selectedApiProvider == ApiProviderType.ANTHROPIC_GENERIC ||
            selectedApiProvider == ApiProviderType.OPENAI_RESPONSES

        if (isGenericProviderForEndpoint) {
            if (apiEndpointInput.isEmpty() || isDefaultApiEndpoint(apiEndpointInput)) {
                apiEndpointInput = getDefaultApiEndpoint(selectedApiProvider)
            }
        } else {
            apiEndpointInput = getDefaultApiEndpoint(selectedApiProvider)
        }
    }

    // modelliststate
    var isLoadingModels by remember { mutableStateOf(false) }
    var showModelsDialog by remember { mutableStateOf(false) }
    var modelsList by remember { mutableStateOf<List<ModelOption>>(emptyList()) }
    var modelLoadError by remember { mutableStateOf<String?>(null) }

    val isUsingDefaultApiKey = apiKeyInput == ApiPreferences.DEFAULT_API_KEY


    Card(
            modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SettingsSectionHeader(
                    icon = Icons.Default.Api,
                    title = stringResource(R.string.api_settings)
            )

            var showApiProviderDialog by remember { mutableStateOf(false) }

            SettingsSelectorRow(
                    title = stringResource(R.string.api_provider),
                    subtitle = stringResource(R.string.select_api_provider),
                    value = getProviderDisplayName(selectedApiProvider, context),
                    onClick = { showApiProviderDialog = true }
            )

            if (showApiProviderDialog) {
                ApiProviderDialog(
                        onDismissRequest = { showApiProviderDialog = false },
                        onProviderSelected = { provider ->
                            selectedApiProvider = provider

                            val hasForcedModelName = getDefaultModelName(provider).isNotEmpty()
                            if (hasForcedModelName) {
                                modelNameInput = getDefaultModelName(provider)
                            } else if (modelNameInput.isEmpty() || isDefaultModelName(modelNameInput)) {
                                modelNameInput = getDefaultModelName(provider)
                            }

                            showApiProviderDialog = false
                        }
                )
            }

            AnimatedVisibility(visible = showRegionWarning) {
                SettingsInfoBanner(text = stringResource(R.string.overseas_provider_warning))
            }

            // Endpoint field is editable for generic providers AND the
            // Responses API provider (custom /v1/responses relays, e.g.
            // OpenCode Zen: https://opencode.ai/zen/v1).
            val isGenericProvider =
                selectedApiProvider == ApiProviderType.OPENAI_GENERIC ||
                selectedApiProvider == ApiProviderType.OTHER ||
                selectedApiProvider == ApiProviderType.GEMINI_GENERIC ||
                selectedApiProvider == ApiProviderType.ANTHROPIC_GENERIC ||
                selectedApiProvider == ApiProviderType.OPENAI_RESPONSES

            val isMnnProvider = selectedApiProvider == ApiProviderType.MNN
            val isLlamaProvider = selectedApiProvider == ApiProviderType.LLAMA_CPP
            val endpointOptions = getEndpointOptions(selectedApiProvider)
            if (isMnnProvider) {
                MnnSettingsBlock(
                        mnnForwardTypeInput = mnnForwardTypeInput,
                        onForwardTypeSelected = { mnnForwardTypeInput = it },
                        mnnThreadCountInput = mnnThreadCountInput,
                        onThreadCountChange = { input ->
                            if (input.isEmpty() || input.toIntOrNull() != null) {
                                mnnThreadCountInput = input
                            }
                        },
                        navigateToMnnModelDownload = navigateToMnnModelDownload
                )
            } else if (isLlamaProvider) {
                LlamaSettingsBlock(
                    llamaThreadCountInput = llamaThreadCountInput,
                    onThreadCountChange = { input ->
                        if (input.isEmpty() || input.toIntOrNull() != null) {
                            llamaThreadCountInput = input
                        }
                    },
                    llamaContextSizeInput = llamaContextSizeInput,
                    onContextSizeChange = { input ->
                        if (input.isEmpty() || input.toIntOrNull() != null) {
                            llamaContextSizeInput = input
                        }
                    },
                    navigateToLocalModelDownload = navigateToLocalModelDownload
                )
            } else {
                if (endpointOptions != null) {
                    var showEndpointDialog by remember { mutableStateOf(false) }

                    SettingsTextField(
                        title = stringResource(R.string.api_endpoint),
                        subtitle = stringResource(R.string.api_endpoint_placeholder),
                        value = apiEndpointInput,
                        onValueChange = {},
                        enabled = true,
                        readOnly = true,
                        onClick = { showEndpointDialog = true },
                        trailingContent = {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    )

                    if (showEndpointDialog) {
                        Dialog(onDismissRequest = { showEndpointDialog = false }) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        text = stringResource(R.string.api_endpoint),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    endpointOptions.forEach { (endpoint, label) ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    apiEndpointInput = endpoint
                                                    showEndpointDialog = false
                                                }
                                                .padding(vertical = 10.dp, horizontal = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = endpoint,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                SettingsTextField(
                        title = stringResource(R.string.api_endpoint),
                        subtitle = stringResource(R.string.api_endpoint_placeholder),
                    value = apiEndpointInput,
                    onValueChange = { 
                        apiEndpointInput = it.replace("\n", "").replace("\r", "").replace(" ", "")
                    },
                        enabled = isGenericProvider,
                        keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Next
                        )
                )
                }

            val completedEndpoint = EndpointCompleter.completeEndpoint(apiEndpointInput, selectedApiProvider)
            if (completedEndpoint != apiEndpointInput) {
                Text(
                    text = stringResource(R.string.actual_request_url, completedEndpoint),
                    style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.endpoint_completion_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                val apiKeyInteractionSource = remember { MutableInteractionSource() }
                val isApiKeyFocused by apiKeyInteractionSource.collectIsFocusedAsState()

                SettingsTextField(
                        title = stringResource(R.string.api_key),
                        subtitle =
                                if (isUsingDefaultApiKey)
                                        stringResource(R.string.api_key_placeholder_default)
                                else
                                        stringResource(R.string.api_key_placeholder_custom),
                        value = if (isUsingDefaultApiKey) "" else apiKeyInput,
                        onValueChange = {
                            val filteredInput = it.replace("\n", "").replace("\r", "").replace(" ", "")
                            apiKeyInput = filteredInput
                        },
                        keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Text,
                                imeAction = ImeAction.Next
                        ),
                        visualTransformation = if (isApiKeyFocused || apiKeyInput.isEmpty()) VisualTransformation.None else ApiKeyVisualTransformation(),
                        interactionSource = apiKeyInteractionSource
                )
            }
            SettingsTextField(
                    title = stringResource(R.string.model_name),
                    subtitle = when {
                        isMnnProvider -> stringResource(R.string.mnn_select_downloaded_model)
                        isLlamaProvider -> stringResource(R.string.llama_select_downloaded_model)
                        else -> stringResource(R.string.model_name_placeholder) + stringResource(R.string.model_name_multiple_hint)
                    },
                        value = modelNameInput,
                        onValueChange = {
                        if (!isMnnProvider && !isLlamaProvider && !isUsingDefaultApiKey) {
                                modelNameInput = it.replace("\n", "").replace("\r", "")
                            }
                        },
                    enabled = if (isMnnProvider || isLlamaProvider) false else !isUsingDefaultApiKey,
                    trailingContent = {
                IconButton(
                        onClick = {
                                    if (isMnnProvider || isLlamaProvider) {
                                        AppLogger.d(TAG, "getlocalmodellist")
                                        val gettingModelsText =
                                                context.getString(R.string.getting_models_list)
                                        val modelsListSuccessText =
                                                context.getString(R.string.models_list_success)
                                        showNotification(gettingModelsText)

                                        scope.launch {
                                            isLoadingModels = true
                                            modelLoadError = null

                                            try {
                                                val result = if (isMnnProvider) {
                                                    ModelListFetcher.getMnnLocalModels(context)
                                                } else {
                                                    ModelListFetcher.getLlamaLocalModels(context)
                                                }
                                                if (result.isSuccess) {
                                                    val models = result.getOrThrow()
                                                    AppLogger.d(TAG, "localmodellistgetsuccess， ${models.size} model")
                                                    modelsList = models
                                                    showModelsDialog = true
                                                    showNotification(modelsListSuccessText.format(models.size))
                                                } else {
                                                    val errorMsg =
                                                            result.exceptionOrNull()?.message
                                                                    ?: context.getString(R.string.unknown_error)
                                                    AppLogger.e(TAG, "localmodellistgetfailed: $errorMsg")
                                                    modelLoadError =
                                                            context.getString(
                                                                    R.string.get_models_list_failed,
                                                                    errorMsg
                                                            )
                                                    showNotification(modelLoadError!!)
                                                }
                                            } catch (e: Exception) {
                                                AppLogger.e(TAG, "getlocalmodellistexception", e)
                                                modelLoadError =
                                                        context.getString(
                                                                R.string.get_models_list_failed,
                                                                e.message ?: ""
                                                        )
                                                showNotification(modelLoadError!!)
                                            } finally {
                                                isLoadingModels = false
                                            }
                                        }
                                    } else {
                            AppLogger.d(
                                    TAG,
                                    "modellistperby - APIendpoint: $apiEndpointInput, APItype: ${selectedApiProvider.name}"
                            )
                            val gettingModelsText = context.getString(R.string.getting_models_list)
                            val unknownErrorText = context.getString(R.string.unknown_error)
                            val getModelsFailedText = context.getString(R.string.get_models_list_failed)
                            val defaultConfigNoModelsText = context.getString(R.string.default_config_no_models_list)
                            val fillEndpointKeyText = context.getString(R.string.fill_endpoint_and_key)
                            val modelsListSuccessText = context.getString(R.string.models_list_success)
                            val refreshModelsFailedText = context.getString(R.string.refresh_models_failed)
                            
                            showNotification(gettingModelsText)

                            scope.launch {
                                // Keyless allowed for OpenAI Generic (e.g. keyless relays);
                                // every other keyed provider still requires a key here.
                                val keyOkForFetch = apiKeyInput.isNotBlank() ||
                                        selectedApiProvider == ApiProviderType.OPENAI_GENERIC
                                if (apiEndpointInput.isNotBlank() &&
                                                keyOkForFetch &&
                                                !isUsingDefaultApiKey
                                ) {
                                    isLoadingModels = true
                                    modelLoadError = null
                                    AppLogger.d(
                                            TAG,
                                            "startgetmodellist: endpoint=$apiEndpointInput, APItype=${selectedApiProvider.name}"
                                    )

                                    try {
                                        val result =
                                                ModelListFetcher.getModelsList(
                                                        context,
                                                        apiKeyInput,
                                                        apiEndpointInput,
                                                        selectedApiProvider
                                                )
                                        if (result.isSuccess) {
                                            val models = result.getOrThrow()
                                            AppLogger.d(TAG, "modellistgetsuccess， ${models.size} model")
                                            modelsList = models
                                            showModelsDialog = true
                                            showNotification(modelsListSuccessText.format(models.size))
                                        } else {
                                            val errorMsg =
                                                    result.exceptionOrNull()?.message ?: unknownErrorText
                                            AppLogger.e(TAG, "modellistgetfailed: $errorMsg")
                                            modelLoadError = getModelsFailedText.format(errorMsg)
                                            showNotification(modelLoadError ?: getModelsFailedText.format(""))
                                        }
                                    } catch (e: Exception) {
                                        AppLogger.e(TAG, "getmodellistexception", e)
                                        modelLoadError = getModelsFailedText.format(e.message ?: "")
                                        showNotification(modelLoadError ?: getModelsFailedText.format(""))
                                    } finally {
                                        isLoadingModels = false
                                        AppLogger.d(TAG, "modellistgetstreamdone")
                                    }
                                } else if (isUsingDefaultApiKey) {
                                    AppLogger.d(TAG, "usingdefaultconfiguration，notgetmodellist")
                                    showNotification(defaultConfigNoModelsText)
                                } else {
                                    AppLogger.d(TAG, "APIendpointorkeyfornull")
                                    showNotification(fillEndpointKeyText)
                                }
                                }
                            }
                        },
                        modifier = Modifier.size(48.dp),
                        colors =
                                IconButtonDefaults.iconButtonColors(
                                        contentColor = MaterialTheme.colorScheme.primary
                                ),
                                enabled = if (isMnnProvider || isLlamaProvider) true else !isUsingDefaultApiKey
                ) {
                    if (isLoadingModels) {
                        CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                                imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                                contentDescription = stringResource(R.string.get_models_list),
                                tint =
                                                if (!isMnnProvider && !isLlamaProvider && isUsingDefaultApiKey)
                                                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                                else MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
            )


            // Capabilities auto-detected via OpenRouter catalog — replaces manual toggles.
            // Per https://openrouter.ai/docs/guides/overview/models#architecture-object
            // architecture.input_modalities / supported_parameters
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = stringResource(R.string.model_capabilities_title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (capsSourceLabel == "openrouter") "· OpenRouter" else "· heuristic",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = stringResource(R.string.model_capabilities_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        CapabilityChip(label = "Vision", enabled = resolvedCaps.supportsVision)
                        CapabilityChip(label = "Audio", enabled = resolvedCaps.supportsAudio)
                        CapabilityChip(label = "Video", enabled = resolvedCaps.supportsVideo)
                        CapabilityChip(label = "ToolCall", enabled = if (selectedApiProvider == ApiProviderType.MNN || selectedApiProvider == ApiProviderType.LLAMA_CPP) false else resolvedCaps.supportsToolCall)
                    }
                    if (modelNameInput.isBlank()) {
                        Text(
                            text = stringResource(R.string.model_capabilities_empty_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            
            if (selectedApiProvider == ApiProviderType.GOOGLE ||
                selectedApiProvider == ApiProviderType.GEMINI_GENERIC) {
                SettingsSwitchRow(
                        title = stringResource(R.string.enable_google_search),
                        subtitle = stringResource(R.string.enable_google_search_desc),
                            checked = enableGoogleSearchInput,
                            onCheckedChange = { enableGoogleSearchInput = it }
                    )
            }
            
        }
    }

    if (showModelsDialog) {
        var searchQuery by remember { mutableStateOf("") }
        val selectedModels = remember {
            mutableStateOf(
                modelNameInput.split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toSet()
            )
        }
        val filteredModelsList =
                remember(searchQuery, modelsList) {
                    if (searchQuery.isEmpty()) modelsList
                    else modelsList.filter { it.id.contains(searchQuery, ignoreCase = true) }
                }

        Dialog(onDismissRequest = { showModelsDialog = false }) {
            Surface(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                    shape = MaterialTheme.shapes.extraLarge,
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                                stringResource(R.string.available_models_list),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                        )

                        FilledIconButton(
                                onClick = {
                                    scope.launch {
                                        if (apiEndpointInput.isNotBlank() &&
                                                        apiKeyInput.isNotBlank() &&
                                                        !isUsingDefaultApiKey
                                        ) {
                                            isLoadingModels = true
                                            try {
                                                val result =
                                                        ModelListFetcher.getModelsList(
                                                                context,
                                                                apiKeyInput,
                                                                apiEndpointInput,
                                                                selectedApiProvider
                                                        )
                                                if (result.isSuccess) {
                                                    modelsList = result.getOrThrow()
                                                } else {
                                                    val errorMsg = result.exceptionOrNull()?.message ?: context.getString(R.string.unknown_error)
                                                    modelLoadError = context.getString(R.string.refresh_models_list_failed, errorMsg)
                                                    showNotification(modelLoadError ?: context.getString(R.string.refresh_models_failed))
                                                }
                                            } catch (e: Exception) {
                                                val errorMsg = e.message ?: context.getString(R.string.unknown_error)
                                                modelLoadError = context.getString(R.string.refresh_models_list_failed, errorMsg)
                                                showNotification(modelLoadError ?: context.getString(R.string.refresh_models_failed))
                                            } finally {
                                                isLoadingModels = false
                                            }
                                        }
                                    }
                                },
                                colors =
                                        IconButtonDefaults.filledIconButtonColors(
                                                containerColor =
                                                        MaterialTheme.colorScheme.primaryContainer,
                                                contentColor =
                                                        MaterialTheme.colorScheme.onPrimaryContainer
                                        ),
                                modifier = Modifier.size(36.dp)
                        ) {
                            if (isLoadingModels) {
                                CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            } else {
                                Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = stringResource(R.string.refresh_models_list),
                                        modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text(stringResource(R.string.search_models), fontSize = 14.sp) },
                            leadingIcon = {
                                Icon(
                                        Icons.Default.Search,
                                        contentDescription = stringResource(R.string.search),
                                        modifier = Modifier.size(18.dp)
                                )
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(
                                            onClick = { searchQuery = "" },
                                            modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                                Icons.Default.Clear,
                                                contentDescription = stringResource(R.string.clear),
                                                modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            modifier =
                                    Modifier.fillMaxWidth().padding(bottom = 12.dp).height(48.dp),
                            colors =
                                    OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                                            unfocusedBorderColor =
                                                    MaterialTheme.colorScheme.outline,
                                            focusedLeadingIconColor =
                                                    MaterialTheme.colorScheme.primary,
                                            unfocusedLeadingIconColor =
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp)
                    )

                    // modellist
                    if (modelsList.isEmpty()) {
                        Box(
                                modifier = Modifier.fillMaxWidth().height(200.dp),
                                contentAlignment = Alignment.Center
                        ) {
                            Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                        imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                                        contentDescription = null,
                                        modifier = Modifier.size(48.dp),
                                        tint =
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                                        alpha = 0.6f
                                                )
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                        text = modelLoadError ?: stringResource(R.string.no_models_found),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(
                                modifier = Modifier.fillMaxWidth().weight(1f)
                        ) {
                            items(filteredModelsList.size) { index ->
                                val model = filteredModelsList[index]
                                val isSelected = selectedModels.value.contains(model.id)
                                
                                Row(
                                        modifier =
                                                Modifier.fillMaxWidth()
                                                        .clickable {
                                                            val newSelection = selectedModels.value.toMutableSet()
                                                            if (isSelected) {
                                                                newSelection.remove(model.id)
                                                            } else {
                                                                newSelection.add(model.id)
                                                            }
                                                            selectedModels.value = newSelection
                                                        }
                                                        .padding(
                                                                horizontal = 12.dp,
                                                                vertical = 6.dp
                                                        ),
                                        verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                            checked = isSelected,
                                            onCheckedChange = { checked ->
                                                val newSelection = selectedModels.value.toMutableSet()
                                                if (checked) {
                                                    newSelection.add(model.id)
                                                } else {
                                                    newSelection.remove(model.id)
                                                }
                                                selectedModels.value = newSelection
                                            },
                                            colors = CheckboxDefaults.colors(
                                                    checkedColor = MaterialTheme.colorScheme.primary
                                            )
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                            text = model.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f),
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isSelected) 
                                                    MaterialTheme.colorScheme.primary 
                                                else 
                                                    MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                if (index < filteredModelsList.size - 1) {
                                    HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color =
                                                    MaterialTheme.colorScheme.outlineVariant.copy(
                                                            alpha = 0.5f
                                                    ),
                                            modifier = Modifier.padding(horizontal = 12.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (filteredModelsList.isNotEmpty()) {
                        Text(
                                text =
                                        stringResource(R.string.models_displayed, filteredModelsList.size) +
                                                (if (searchQuery.isNotEmpty()) stringResource(R.string.models_displayed_filtered) else "") +
                                                (if (selectedModels.value.isNotEmpty()) " • ${selectedModels.value.size}" + stringResource(R.string.models_selected_suffix) else ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
                                fontSize = 12.sp
                        )
                    }

                    Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        FilledTonalButton(
                                onClick = { showModelsDialog = false },
                                modifier = Modifier.height(36.dp)
                        ) { Text(stringResource(R.string.close), fontSize = 14.sp) }
                        
                        Button(
                                onClick = {
                                    val orderedSelection = modelsList.map { it.id }
                                        .filter { selectedModels.value.contains(it) }
                                    modelNameInput = orderedSelection.joinToString(",")
                                    if (selectedApiProvider == ApiProviderType.MNN) {
                                        AppLogger.d(TAG, "selectMNNmodel: $modelNameInput")
                                    }
                                    showModelsDialog = false
                                },
                                modifier = Modifier.height(36.dp),
                                enabled = selectedModels.value.isNotEmpty()
                        ) { 
                            Text(
                                stringResource(R.string.confirm_action) + 
                                    if (selectedModels.value.isNotEmpty()) " (${selectedModels.value.size})" else "",
                                fontSize = 14.sp
                            ) 
                        }
                    }
                }
            }
        }
    }
}

private fun getProviderDisplayName(provider: ApiProviderType, context: android.content.Context): String {
    return when (provider) {
        ApiProviderType.OPENAI -> context.getString(R.string.provider_openai)
        ApiProviderType.OPENAI_RESPONSES -> context.getString(R.string.provider_openai_responses)
        ApiProviderType.OPENAI_GENERIC -> context.getString(R.string.provider_openai_generic)
        ApiProviderType.ANTHROPIC -> context.getString(R.string.provider_anthropic)
        ApiProviderType.ANTHROPIC_GENERIC -> context.getString(R.string.provider_anthropic_generic)
        ApiProviderType.GOOGLE -> context.getString(R.string.provider_google)
        ApiProviderType.GEMINI_GENERIC -> context.getString(R.string.provider_gemini_generic)
        ApiProviderType.BAIDU -> context.getString(R.string.provider_baidu)
        ApiProviderType.ALIYUN -> context.getString(R.string.provider_aliyun)
        ApiProviderType.XUNFEI -> context.getString(R.string.provider_xunfei)
        ApiProviderType.ZHIPU -> context.getString(R.string.provider_zhipu)
        ApiProviderType.BAICHUAN -> context.getString(R.string.provider_baichuan)
        ApiProviderType.MOONSHOT -> context.getString(R.string.provider_moonshot)
        ApiProviderType.DEEPSEEK -> context.getString(R.string.provider_deepseek)
        ApiProviderType.MISTRAL -> context.getString(R.string.provider_mistral)
        ApiProviderType.SILICONFLOW -> context.getString(R.string.provider_siliconflow)
        ApiProviderType.OPENROUTER -> context.getString(R.string.provider_openrouter)
        ApiProviderType.INFINIAI -> context.getString(R.string.provider_infiniai)
        ApiProviderType.ALIPAY_BAILING -> context.getString(R.string.provider_alipay_bailing)
        ApiProviderType.DOUBAO -> context.getString(R.string.provider_doubao)
        ApiProviderType.LMSTUDIO -> context.getString(R.string.provider_lmstudio)
        ApiProviderType.MNN -> context.getString(R.string.provider_mnn)
        ApiProviderType.LLAMA_CPP -> context.getString(R.string.provider_llama_cpp)
        ApiProviderType.PPINFRA -> context.getString(R.string.provider_ppinfra)
        ApiProviderType.KILO_GATEWAY -> context.getString(R.string.provider_kilo_gateway)
        ApiProviderType.OPENCODE_ZEN -> context.getString(R.string.provider_opencode_zen)
        ApiProviderType.OPENCODE_GO -> context.getString(R.string.provider_opencode_go)
        ApiProviderType.NVIDIA_NIMS_GATEWAY -> context.getString(R.string.provider_nvidia_nims_gateway)
        ApiProviderType.NOUS -> context.getString(R.string.provider_nous)
        ApiProviderType.OTHER -> context.getString(R.string.provider_other)
    }
}


@Composable
internal fun SettingsSectionHeader(
        icon: ImageVector,
        title: String,
        subtitle: String? = null
) {
    Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
            )
            subtitle?.let {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun SettingsInfoBanner(text: String) {
    Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer
    ) {
        Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
            )
        }
    }
}

@Composable
internal fun SettingsTextField(
    title: String,
    subtitle: String? = null,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    interactionSource: MutableInteractionSource? = null,
    valueFilter: ((String) -> String)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    unitText: String? = null,
    onClick: (() -> Unit)? = null
) {
    val focusManager = LocalFocusManager.current
    val backgroundColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    val resolvedInteractionSource = interactionSource ?: remember { MutableInteractionSource() }
    val inputEnabled = enabled && !readOnly

    Surface(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (onClick != null) {
                        Modifier.clickable { onClick() }
                    } else {
                        Modifier
                    }
                ),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
            )
            subtitle?.let {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(6.dp),
                        color = backgroundColor,
                        tonalElevation = 0.dp
                ) {
                    BasicTextField(
                            value = value,
                            onValueChange = { newValue ->
                                if (!inputEnabled) return@BasicTextField
                                val filtered = valueFilter?.invoke(newValue) ?: newValue
                                onValueChange(filtered)
                            },
                            singleLine = singleLine,
                            enabled = inputEnabled,
                            keyboardOptions = keyboardOptions,
                            keyboardActions = keyboardActions,
                            visualTransformation = visualTransformation,
                            interactionSource = resolvedInteractionSource,
                            textStyle =
                                    TextStyle(
                                            color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold
                                    ),
                            decorationBox = { innerTextField ->
                                Row(
                                        modifier =
                                                Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(modifier = Modifier.weight(1f)) {
                                        if (value.isEmpty()) {
                                            Text(
                                                    text = placeholder,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        innerTextField()
                                    }
                                    unitText?.let {
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                                text = it,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                    )
                }
                trailingContent?.invoke()
            }
        }
    }
}

@Composable
private fun SettingsSelectorRow(
        title: String,
        subtitle: String,
        value: String,
        onClick: () -> Unit
) {
    Surface(
            modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onClick() },
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                            .padding(end = 8.dp)
                            .weight(0.5f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
            )
            Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
internal fun SettingsSwitchRow(
        title: String,
        subtitle: String,
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit,
        enabled: Boolean = true
) {
    Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Row(
                modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        }
    }
}

@Composable
private fun MnnSettingsBlock(
        mnnForwardTypeInput: Int,
        onForwardTypeSelected: (Int) -> Unit,
        mnnThreadCountInput: String,
        onThreadCountChange: (String) -> Unit,
        navigateToMnnModelDownload: (() -> Unit)?
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsInfoBanner(text = stringResource(R.string.mnn_local_model_tip))

        navigateToMnnModelDownload?.let { navigate ->
            Button(
                    onClick = navigate,
                    modifier = Modifier.fillMaxWidth(),
                    colors =
                            ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
            ) {
                Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.mnn_model_download))
            }
        }

        var showForwardTypeDialog by remember { mutableStateOf(false) }

        SettingsSelectorRow(
                title = stringResource(R.string.mnn_forward_type),
                subtitle = stringResource(R.string.select),
                value = forwardTypeName(mnnForwardTypeInput),
                onClick = { showForwardTypeDialog = true }
        )

        if (showForwardTypeDialog) {
            Dialog(onDismissRequest = { showForwardTypeDialog = false }) {
                Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                                text = stringResource(R.string.mnn_forward_type),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(bottom = 12.dp)
                        )
                        listOf(
                                0 to "CPU",
                                3 to "OpenCL",
                                4 to "Auto",
                                6 to "OpenGL",
                                7 to "Vulkan"
                        ).forEach { (type, name) ->
                            Surface(
                                    modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
                                            .clickable {
                                                onForwardTypeSelected(type)
                                                showForwardTypeDialog = false
                                            },
                                    shape = RoundedCornerShape(8.dp),
                                    color =
                                            if (mnnForwardTypeInput == type)
                                                    MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surface
                            ) {
                                Text(
                                        text = name,
                                        modifier = Modifier.padding(14.dp),
                                        style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }
                }
            }
        }

        SettingsTextField(
                title = stringResource(R.string.mnn_thread_count),
                value = mnnThreadCountInput,
                onValueChange = onThreadCountChange,
                placeholder = "4",
                keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                ),
                valueFilter = { input -> input.filter { it.isDigit() } }
        )
    }
}

@Composable
private fun LlamaSettingsBlock(
        llamaThreadCountInput: String,
        onThreadCountChange: (String) -> Unit,
        llamaContextSizeInput: String,
        onContextSizeChange: (String) -> Unit,
        llamaGpuLayersInput: String = "0",
        onGpuLayersChange: (String) -> Unit = {},
        llamaUseMmap: Boolean = true,
        onUseMmapChange: (Boolean) -> Unit = {},
        llamaUseMlock: Boolean = false,
        onUseMlockChange: (Boolean) -> Unit = {},
        llamaContextShift: Boolean = false,
        onContextShiftChange: (Boolean) -> Unit = {},
        llamaDraftModel: String = "",
        onDraftModelChange: (String) -> Unit = {},
        hfToken: String = "",
        onHfTokenChange: (String) -> Unit = {},
        navigateToLocalModelDownload: (() -> Unit)? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Runtime gate: <29 still installs via overrideLibrary but native gguf/sherpa/sd require 29
        if (Build.VERSION.SDK_INT < 29) {
            SettingsInfoBanner(text = "Local Intelligence requires Android 9+. this device is Android ${Build.VERSION.SDK_INT} — cloud providers work, but local models are disabled on this device.")
        } else {
            SettingsInfoBanner(text = "NOT RECOMMENDED FOR LOW-END PHONES. Local AI Models run on your phone. Smarter models are more intensive on your phone and need more MB/GB RAM. Ensure your phone can handle it before downloading these models. All local models have access to no tools and no memory , as they aren't that capable.")

            navigateToLocalModelDownload?.let { navigate ->
                Button(
                    onClick = navigate,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.llama_model_download))
                }
            }
        }

        SettingsTextField(
                title = stringResource(R.string.llama_thread_count),
                value = llamaThreadCountInput,
                onValueChange = onThreadCountChange,
                placeholder = "4",
                keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                ),
                valueFilter = { input -> input.filter { it.isDigit() } }
        )

        SettingsTextField(
                title = stringResource(R.string.llama_context_size),
                value = llamaContextSizeInput,
                onValueChange = onContextSizeChange,
                placeholder = "4096",
                keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                ),
                valueFilter = { input -> input.filter { it.isDigit() } }
        )
    }
}

private fun forwardTypeName(type: Int): String {
    return when (type) {
        0 -> "CPU"
        3 -> "OpenCL"
        4 -> "Auto"
        6 -> "OpenGL"
        7 -> "Vulkan"
        else -> "CPU"
    }
}

@Composable
private fun ApiProviderDialog(
        onDismissRequest: () -> Unit,
        onProviderSelected: (ApiProviderType) -> Unit
) {
    // Unified local inference: hide legacy MNN entry — LLAMA_CPP is the single "Local Inference".
    // MNN configs remain functional via factory/migration, but new picks go through LLAMA_CPP.
    val providers = ApiProviderType.values().filter { it != ApiProviderType.MNN }
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    
    val filteredProviders = remember(searchQuery) {
        if (searchQuery.isEmpty()) {
            providers.toList()
        } else {
            providers.filter { provider ->
                getProviderDisplayName(provider, context).contains(searchQuery, ignoreCase = true)
            }
        }
    }

    Dialog(onDismissRequest = onDismissRequest) {
        Surface(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                shape = MaterialTheme.shapes.extraLarge,
                tonalElevation = 6.dp,
                shadowElevation = 8.dp
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                        stringResource(R.string.select_api_provider_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 12.dp)
                )
                
                OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(stringResource(R.string.search_providers), fontSize = 14.sp) },
                        leadingIcon = {
                            Icon(
                                    Icons.Default.Search,
                                    contentDescription = stringResource(R.string.search),
                                    modifier = Modifier.size(18.dp)
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                        onClick = { searchQuery = "" },
                                        modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                            Icons.Default.Clear,
                                            contentDescription = stringResource(R.string.clear),
                                            modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        shape = RoundedCornerShape(8.dp)
                )

                androidx.compose.foundation.lazy.LazyColumn(
                        modifier = Modifier.weight(1f)
                ) {
                    items(filteredProviders.size) { index ->
                        val provider = filteredProviders[index]
                        Surface(
                                modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .clickable { onProviderSelected(provider) },
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        ) {
                            Row(
                                    modifier = Modifier.padding(vertical = 12.dp, horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                        modifier = Modifier
                                                .size(32.dp)
                                                .background(
                                                        getProviderColor(provider),
                                                        CircleShape
                                                ),
                                        contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                            text = getProviderDisplayName(provider, context).first().toString(),
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Bold
                                    )
                                }
                                
                                Spacer(modifier = Modifier.width(16.dp))
                                
                                Text(
                                        text = getProviderDisplayName(provider, context),
                                        style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }
                }
                
                Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                        horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismissRequest) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
        }
    }
}

@Composable
private fun getProviderColor(provider: ApiProviderType): androidx.compose.ui.graphics.Color {
    return when (provider) {
        ApiProviderType.OPENAI -> MaterialTheme.colorScheme.primary
        ApiProviderType.OPENAI_RESPONSES -> MaterialTheme.colorScheme.primary.copy(alpha = 0.92f)
        ApiProviderType.OPENAI_GENERIC -> MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
        ApiProviderType.ANTHROPIC -> MaterialTheme.colorScheme.tertiary
        ApiProviderType.ANTHROPIC_GENERIC -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.85f)
        ApiProviderType.GOOGLE -> MaterialTheme.colorScheme.secondary
        ApiProviderType.GEMINI_GENERIC -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.9f)
        ApiProviderType.BAIDU -> MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
        ApiProviderType.ALIYUN -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.8f)
        ApiProviderType.XUNFEI -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.8f)
        ApiProviderType.ZHIPU -> MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
        ApiProviderType.BAICHUAN -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f)
        ApiProviderType.MOONSHOT -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)
        ApiProviderType.DEEPSEEK -> MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
        ApiProviderType.MISTRAL -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f)
        ApiProviderType.SILICONFLOW -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)
        ApiProviderType.OPENROUTER -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
        ApiProviderType.INFINIAI -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        ApiProviderType.ALIPAY_BAILING -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
        ApiProviderType.DOUBAO -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)
        ApiProviderType.LMSTUDIO -> MaterialTheme.colorScheme.tertiary
        ApiProviderType.MNN -> MaterialTheme.colorScheme.secondary
        ApiProviderType.LLAMA_CPP -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.9f)
        ApiProviderType.PPINFRA -> MaterialTheme.colorScheme.primaryContainer
        ApiProviderType.KILO_GATEWAY -> MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
        ApiProviderType.OPENCODE_ZEN -> MaterialTheme.colorScheme.secondary
        ApiProviderType.OPENCODE_GO -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.85f)
        ApiProviderType.NVIDIA_NIMS_GATEWAY -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.85f)
        ApiProviderType.NOUS -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.75f)
        ApiProviderType.OTHER -> MaterialTheme.colorScheme.surfaceVariant
    }
}

@Composable
private fun CapabilityChip(label: String, enabled: Boolean) {
    val bg = if (enabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (enabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(shape = RoundedCornerShape(8.dp), color = bg, tonalElevation = if (enabled) 1.dp else 0.dp) {
        Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = if (enabled) "✓" else "✗", style = MaterialTheme.typography.labelSmall, color = fg, fontWeight = FontWeight.Bold)
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = fg, fontWeight = FontWeight.Medium)
        }
    }
}

