package com.twent.api.chat.llmprovider

import android.content.Context
import com.twent.R
import com.twent.util.AppLogger
import com.twent.data.model.ApiProviderType
import com.twent.data.model.ModelOption
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject

object ModelListFetcher {
    private const val TAG = "ModelListFetcher"
    private const val ANTHROPIC_VERSION = "2023-06-01"

    private val client =
            OkHttpClient.Builder()
                    .connectTimeout(30, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .writeTimeout(30, TimeUnit.SECONDS)
                    .build()

    /**
     *
     */
    fun getModelsListUrl(apiEndpoint: String, apiProviderType: ApiProviderType): String {
        AppLogger.d(TAG, "donemodellistURL，APIendpoint: $apiEndpoint, type: $apiProviderType")

        val modelsUrl =
                when (apiProviderType) {
                    ApiProviderType.OPENAI,
                    ApiProviderType.OPENAI_RESPONSES,
                    ApiProviderType.OPENAI_GENERIC -> "${extractBaseUrl(apiEndpoint)}/v1/models"
                    ApiProviderType.ANTHROPIC,
                    ApiProviderType.ANTHROPIC_GENERIC -> "${extractBaseUrl(apiEndpoint)}/v1/models"
                    ApiProviderType.GOOGLE,
                    ApiProviderType.GEMINI_GENERIC -> {
                        if (apiEndpoint.contains("generativelanguage.googleapis.com")) {
                            if (apiEndpoint.endsWith("/models")) {
                                apiEndpoint
                            } else {
                                val version = if (apiEndpoint.contains("/v1/")) "v1" else "v1beta"
                                "https://generativelanguage.googleapis.com/$version/models"
                            }
                        } else if (apiEndpoint.contains("aiplatform.googleapis.com") ||
                                        apiEndpoint.contains("vertex")
                        ) {
                            // Vertex AIformat
                            val projectMatch = Regex("projects/([^/]+)").find(apiEndpoint)
                            val locationMatch = Regex("locations/([^/]+)").find(apiEndpoint)

                            if (projectMatch != null && locationMatch != null) {
                                val project = projectMatch.groupValues[1]
                                val location = locationMatch.groupValues[1]
                                "https://$location-aiplatform.googleapis.com/v1/projects/$project/locations/$location/publishers/google/models"
                            } else {
                                "https://generativelanguage.googleapis.com/v1beta/models"
                            }
                        } else {
                            "https://generativelanguage.googleapis.com/v1beta/models"
                        }
                    }
                    ApiProviderType.DEEPSEEK -> "${extractBaseUrl(apiEndpoint)}/v1/models"
                    ApiProviderType.OPENROUTER -> "${extractBaseUrl(apiEndpoint)}/v1/models"
                    ApiProviderType.MOONSHOT -> "${extractBaseUrl(apiEndpoint)}/v1/models"
                    ApiProviderType.SILICONFLOW -> "${extractBaseUrl(apiEndpoint)}/v1/models"
                    ApiProviderType.BAICHUAN -> "${extractBaseUrl(apiEndpoint)}/v1/models"
                    ApiProviderType.INFINIAI -> "${extractBaseUrl(apiEndpoint)}/maas/v1/models"
                    ApiProviderType.ALIPAY_BAILING -> "${extractBaseUrl(apiEndpoint)}/llm/v1/models"
                    ApiProviderType.LMSTUDIO -> "${extractBaseUrl(apiEndpoint)}/v1/models"
                    ApiProviderType.PPINFRA -> "${extractBaseUrl(apiEndpoint)}/v1/models"
                    ApiProviderType.KILO_GATEWAY -> {
                        val baseUrl = extractBaseUrl(apiEndpoint)
                        "$baseUrl/api/gateway/models"
                    }
                    ApiProviderType.OPENCODE_ZEN, ApiProviderType.OPENCODE_GO -> "${extractBaseUrl(apiEndpoint)}/v1/models"
                    ApiProviderType.NVIDIA_NIMS_GATEWAY -> {
                        "${extractBaseUrl(apiEndpoint)}/v1/models"
                    }
                    ApiProviderType.NOUS -> {
                        // Nous Research Inference API: https://inference-api.nousresearch.com/v1/models
                        "${extractBaseUrl(apiEndpoint)}/v1/models"
                    }
                    else -> "${extractBaseUrl(apiEndpoint)}/v1/models" // defaultOpenAIformat
                }

        AppLogger.d(TAG, "donemodellistURL: $modelsUrl")
        return modelsUrl
    }

    private fun extractBaseUrl(fullUrl: String): String {
        return try {
            val url = URL(fullUrl)
            val path = url.path

            val versionPathRegex = Regex("/v\\d+")
            val match = versionPathRegex.find(path)

            if (match != null) {
                val pathBeforeVersion = path.substring(0, match.range.first)
                val finalUrl = "${url.protocol}://${url.authority}$pathBeforeVersion"
                AppLogger.d(TAG, "from $fullUrl URL: $finalUrl (toversionpath ${match.value})")
                finalUrl
            } else {
                val finalUrl = "${url.protocol}://${url.authority}"
                AppLogger.d(TAG, "from $fullUrl URL: $finalUrl (nottoversionpath)")
                finalUrl
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "URLparseerror: $e")
            fullUrl
        }
    }

    /**
     * getmodellist
     *
     * @param context Android Context
     * @param apiKey APIkey
     * @return modellistresult
     */
    suspend fun getModelsList(
            context: Context,
            apiKey: String,
            apiEndpoint: String,
            apiProviderType: ApiProviderType = ApiProviderType.OPENAI
    ): Result<List<ModelOption>> {
        AppLogger.d(TAG, "startgetmodellist: endpoint=$apiEndpoint, =${apiProviderType.name}")

        return withContext(Dispatchers.IO) {
            val maxRetries = 2
            var retryCount = 0
            var lastException: Exception? = null

            while (retryCount <= maxRetries) {
                try {
                    val modelsUrl = getModelsListUrl(EndpointCompleter.completeEndpoint(apiEndpoint, apiProviderType), apiProviderType)
                    AppLogger.d(TAG, "sendrequestto: $modelsUrl, next: ${retryCount + 1}/${maxRetries + 1}")

                    val requestBuilder =
                            Request.Builder()
                                    .url(modelsUrl)
                                    .addHeader("Content-Type", "application/json")

                    when (apiProviderType) {
                        ApiProviderType.GOOGLE,
                        ApiProviderType.GEMINI_GENERIC -> {
                            val urlWithKey =
                                    if (modelsUrl.contains("?")) {
                                        "$modelsUrl&key=$apiKey"
                                    } else {
                                        "$modelsUrl?key=$apiKey"
                                    }
                            AppLogger.d(
                                    TAG,
                                    "addGoogle APIkey，completeURL: ${urlWithKey.replace(apiKey, "API_KEY_HIDDEN")}"
                            )
                            requestBuilder.url(urlWithKey)
                        }
                        ApiProviderType.OPENROUTER -> {
                            AppLogger.d(TAG, "usingBearerauthenticateaddOpenRouterrequest")
                            requestBuilder.addHeader("Authorization", "Bearer $apiKey")
                            requestBuilder.addHeader("HTTP-Referer", "ai.assistance.twent")
                            requestBuilder.addHeader("X-Title", "Assistance App")
                        }
                        ApiProviderType.ANTHROPIC,
                        ApiProviderType.ANTHROPIC_GENERIC -> {
                            AppLogger.d(TAG, "usingAnthropic x-api-keyauthenticate")
                            requestBuilder.addHeader("x-api-key", apiKey)
                            requestBuilder.addHeader("anthropic-version", ANTHROPIC_VERSION)
                        }
                        else -> {
                            if (apiKey.isNotBlank()) {
                                AppLogger.d(TAG, "usingBearerauthenticate")
                                requestBuilder.addHeader("Authorization", "Bearer $apiKey")
                            } else {
                                // Keyless mode (e.g. OpenAI Generic against a keyless relay):
                                // omit Authorization — relays 401 any unrecognized bearer.
                                AppLogger.d(TAG, "keylessmodeomitAuthorization")
                                if (modelsUrl.contains("opencode.ai", ignoreCase = true)) {
                                    requestBuilder.addHeader("x-opencode-session", java.util.UUID.randomUUID().toString())
                                }
                            }
                        }
                    }

                    val request = requestBuilder.get().build()

                    AppLogger.d(TAG, "sendHTTPrequest: ${request.url}")
                    val response = client.newCall(request).execute()

                    if (!response.isSuccessful) {
                        val errorBody = response.body?.string() ?: context.getString(R.string.model_fetch_no_error_details)
                        val responseCode = response.code
                        response.close()
                        if ((apiProviderType == ApiProviderType.OPENAI || apiProviderType == ApiProviderType.OPENAI_RESPONSES || apiProviderType == ApiProviderType.OPENAI_GENERIC) &&
                                        modelsUrl.endsWith("/v1/models")) {
                            val fallbackUrl = modelsUrl.removeSuffix("/v1/models") + "/models"
                            AppLogger.w(TAG, "APIrequest failed，path: $fallbackUrl")
                            val fallbackRequest = request.newBuilder().url(fallbackUrl).get().build()
                            val fallbackResponse = client.newCall(fallbackRequest).execute()
                            if (fallbackResponse.isSuccessful) {
                                val fallbackBody = fallbackResponse.body?.string()
                                if (fallbackBody.isNullOrEmpty()) {
                                    fallbackResponse.close()
                                    return@withContext Result.failure(IOException(context.getString(R.string.model_fetch_response_empty)))
                                }
                                fallbackResponse.close()
                                val modelOptions = parseOpenAIModelResponse(context, fallbackBody)
                                AppLogger.d(TAG, "successparsemodellist，get ${modelOptions.size} model")
                                return@withContext Result.success(modelOptions)
                            } else {
                                val fallbackErrorBody = fallbackResponse.body?.string() ?: context.getString(R.string.model_fetch_no_error_details)
                                AppLogger.e(
                                        TAG,
                                        "APIrequest failed: state=${fallbackResponse.code}, error=$fallbackErrorBody"
                                )
                                fallbackResponse.close()
                                return@withContext Result.failure(
                                        IOException(
                                                context.getString(R.string.model_fetch_api_failed, fallbackResponse.code, fallbackErrorBody)
                                        )
                                )
                            }
                        }

                        AppLogger.e(TAG, "APIrequest failed: state=$responseCode, error=$errorBody")
                        return@withContext Result.failure(IOException(context.getString(R.string.model_fetch_api_failed, responseCode, errorBody)))
                    }

                    val responseBody = response.body?.string()
                    response.close()
                    if (responseBody == null) {
                        AppLogger.e(TAG, "responsefornull")
                        return@withContext Result.failure(IOException(context.getString(R.string.model_fetch_response_empty)))
                    }

                    AppLogger.d(
                            TAG,
                            "toresponse: ${responseBody.take(200)}${if (responseBody.length > 200) "..." else ""}"
                    )

                    val modelOptions =
                            try {
                                when (apiProviderType) {
                                    ApiProviderType.OPENAI,
                                    ApiProviderType.OPENAI_RESPONSES,
                                    ApiProviderType.OPENAI_GENERIC,
                                    ApiProviderType.DEEPSEEK,
                                    ApiProviderType.MOONSHOT,
                                    ApiProviderType.SILICONFLOW,
                                    ApiProviderType.BAICHUAN,
                                    ApiProviderType.OPENROUTER,
                                    ApiProviderType.INFINIAI,
                                    ApiProviderType.ALIPAY_BAILING,
                                    ApiProviderType.LMSTUDIO,
                                    ApiProviderType.PPINFRA,
                                    ApiProviderType.KILO_GATEWAY,
                                    ApiProviderType.OPENCODE_ZEN,
                                    ApiProviderType.OPENCODE_GO,
                                    ApiProviderType.NVIDIA_NIMS_GATEWAY,
                                    ApiProviderType.NOUS -> parseOpenAIModelResponse(context, responseBody)
                                    ApiProviderType.ANTHROPIC,
                                    ApiProviderType.ANTHROPIC_GENERIC -> parseAnthropicModelResponse(context, responseBody)
                                    ApiProviderType.GOOGLE,
                                    ApiProviderType.GEMINI_GENERIC -> parseGoogleModelResponse(context, responseBody)

                                    else -> parseOpenAIModelResponse(context, responseBody) // defaultOpenAIformat
                                }
                            } catch (e: Exception) {
                                AppLogger.e(TAG, "parseresponsefailed: ${e.message}")
                                return@withContext Result.failure(e)
                            }

                    AppLogger.d(TAG, "successparsemodellist，get ${modelOptions.size} model")
                    return@withContext Result.success(modelOptions)
                } catch (e: SocketTimeoutException) {
                    lastException = e
                    retryCount++
                    AppLogger.e(TAG, "timeout: ${e.message}", e)
                    AppLogger.d(TAG, "timeout，retry $retryCount/$maxRetries")

                    if (retryCount <= maxRetries) {
                        val delayTime = 1000L * retryCount
                        AppLogger.d(TAG, " ${delayTime}ms backretry")
                        delay(delayTime)
                    }
                } catch (e: IOException) {
                    lastException = e
                    retryCount++
                    AppLogger.e(TAG, "IOexception: ${e.message}", e)
                    AppLogger.d(TAG, "IOexception，retry $retryCount/$maxRetries")

                    if (retryCount <= maxRetries) {
                        val delayTime = 1000L * retryCount
                        AppLogger.d(TAG, " ${delayTime}ms backretry")
                        delay(delayTime)
                    }
                } catch (e: UnknownHostException) {
                    AppLogger.e(TAG, "nonetoservice，domainparsefailed", e)
                    return@withContext Result.failure(IOException(context.getString(R.string.modellist_error_cannot_connect), e))
                } catch (e: Exception) {
                    lastException = e
                    retryCount++
                    AppLogger.e(TAG, "getmodellistfailed: ${e.message}", e)

                    if (retryCount <= maxRetries) {
                        val delayTime = 1000L * retryCount
                        AppLogger.d(TAG, " ${delayTime}ms backretry")
                        delay(delayTime)
                    }
                }
            }

            AppLogger.e(TAG, "throughmostlargeretrynext，getmodellistfailed")
            Result.failure(lastException ?: IOException(context.getString(R.string.modellist_error_fetch_failed)))
        }
    }

    private fun parseOpenAIModelResponse(context: Context, jsonResponse: String): List<ModelOption> {
        val modelList = mutableListOf<ModelOption>()

        try {
            val jsonObject = JSONObject(jsonResponse)
            if (!jsonObject.has("data")) {
                AppLogger.e(TAG, "OpenAIresponseformaterror: missingmissing'data'field")
                throw JSONException(context.getString(R.string.modellist_error_missing_data))
            }

            val dataArray = jsonObject.getJSONArray("data")
            AppLogger.d(TAG, "parseOpenAIformatresponse: now ${dataArray.length()} model")

            for (i in 0 until dataArray.length()) {
                val modelObj = dataArray.getJSONObject(i)
                val id = modelObj.getString("id")
                modelList.add(ModelOption(id = id, name = id))
            }
        } catch (e: JSONException) {
            AppLogger.e(TAG, "parseOpenAIformatJSONfailed: ${e.message}", e)
            throw e
        }

        return modelList.sortedBy { it.id }
    }

    private fun parseAnthropicModelResponse(context: Context, jsonResponse: String): List<ModelOption> {
        val modelList = mutableListOf<ModelOption>()

        try {
            val jsonObject = JSONObject(jsonResponse)
            val modelsArray = when {
                jsonObject.has("data") -> jsonObject.getJSONArray("data")
                jsonObject.has("models") -> jsonObject.getJSONArray("models")
                else -> {
                    AppLogger.e(TAG, "Anthropicresponseformaterror: missingmissing'data'or'models'field")
                    throw JSONException(context.getString(R.string.modellist_error_missing_data_or_models))
                }
            }

            AppLogger.d(TAG, "parseAnthropicformatresponse: now ${modelsArray.length()} model")

            for (i in 0 until modelsArray.length()) {
                val modelObj = modelsArray.getJSONObject(i)

                val id = when {
                    modelObj.has("id") -> modelObj.getString("id")
                    modelObj.has("name") -> modelObj.getString("name")
                    else -> continue
                }
                val displayName = modelObj.optString("display_name", id)
                modelList.add(ModelOption(id = id, name = displayName))
            }
        } catch (e: JSONException) {
            AppLogger.e(TAG, "parseAnthropicmodelJSONfailed: ${e.message}", e)
            throw e
        }

        return modelList.sortedBy { it.id }
    }

    /**
     * 2. Vertex AIformat: {"models" or "publisher_models": [{modelobject}, ...]}
     */
    private fun parseGoogleModelResponse(context: Context, jsonResponse: String): List<ModelOption> {
        val modelList = mutableListOf<ModelOption>()

        try {
            val jsonObject = JSONObject(jsonResponse)

            // checkyesnoincluding"models"field（Gemini APIformat）
            if (jsonObject.has("models")) {
                val modelsArray = jsonObject.getJSONArray("models")
                AppLogger.d(TAG, "parseGoogle Gemini APIformatresponse: now ${modelsArray.length()} model")

                for (i in 0 until modelsArray.length()) {
                    val modelObj = modelsArray.getJSONObject(i)
                    val id = modelObj.getString("name").split("/").last()
                    val displayName = modelObj.optString("displayName", id)
                    val baseModelId = modelObj.optString("baseModelId", "")

                    val supportedMethods =
                            try {
                                if (modelObj.has("supportedGenerationMethods")) {
                                    val methods =
                                            modelObj.getJSONArray("supportedGenerationMethods")
                                    val methodsList = mutableListOf<String>()
                                    for (j in 0 until methods.length()) {
                                        methodsList.add(methods.getString(j))
                                    }
                                    methodsList
                                } else {
                                    listOf("generateContent") // falsesupport
                                }
                            } catch (e: Exception) {
                                listOf("generateContent") // outwrongwhendefaultsupport
                            }

                    if (supportedMethods.contains("generateContent")) {
                        val finalId = if (baseModelId.isNotEmpty()) baseModelId else id
                        modelList.add(ModelOption(id = finalId, name = displayName))
                    }
                }
            }
            // checkVertex AIformat
            else if (jsonObject.has("models") || jsonObject.has("publisher_models")) {
                val modelsArray =
                        if (jsonObject.has("models")) {
                            jsonObject.getJSONArray("models")
                        } else {
                            jsonObject.getJSONArray("publisher_models")
                        }

                AppLogger.d(TAG, "parseVertex AIformatresponse: now ${modelsArray.length()} model")

                for (i in 0 until modelsArray.length()) {
                    val modelObj = modelsArray.getJSONObject(i)
                    val fullName = modelObj.getString("name")
                    val id = fullName.split("/").last()
                    val displayName = modelObj.optString("displayName", id)

                    if (id.contains("gemini")) {
                        modelList.add(ModelOption(id = id, name = displayName))
                    }
                }
            } else {
                AppLogger.e(TAG, "Googleresponseformaterror: notto'models'field")
                throw JSONException(context.getString(R.string.modellist_error_missing_models))
            }
        } catch (e: JSONException) {
            AppLogger.e(TAG, "parseGooglemodelJSONfailed: ${e.message}", e)
            throw e
        }

        return modelList.sortedBy { it.id }
    }

    /**
     * getlocalMNNmodellist
     */
    suspend fun getMnnLocalModels(context: Context): Result<List<ModelOption>> {
        return withContext(Dispatchers.IO) {
            try {
                val modelsDir = File(
                    com.twent.util.TwentPaths.downloadsDir(),
                    "models/mnn"
                )
                
                AppLogger.d(TAG, "MNNmodeldirectory: ${modelsDir.absolutePath}")
                
                if (!modelsDir.exists()) {
                    AppLogger.w(TAG, "MNNmodeldirectorynotin")
                    return@withContext Result.success(emptyList())
                }
                
                val models = modelsDir.listFiles { file -> 
                    file.isDirectory
                }?.mapNotNull { folder ->
                    val mnnFile = File(folder, "llm.mnn")
                    val mnnWeightFile = File(folder, "llm.mnn.weight")
                    
                    if (mnnFile.exists()) {
                        val totalSize = folder.listFiles()?.sumOf { it.length() } ?: 0L
                        
                        AppLogger.d(TAG, "toMNNmodel: ${folder.name}, file: ${mnnFile.exists()}, file: ${mnnWeightFile.exists()}, largesmall: ${formatFileSize(totalSize)}")
                        
                        ModelOption(
                            id = folder.name,  // usingfilenameforID（andother）
                            name = "${folder.name} (${formatFileSize(totalSize)})"
                        )
                    } else {
                        AppLogger.w(TAG, "file ${folder.name} mediumnotto llm.mnn file")
                        null
                    }
                }?.sortedBy { it.name } ?: emptyList()
                
                AppLogger.d(TAG, "to ${models.size} availableMNNmodel")
                Result.success(models)
            } catch (e: Exception) {
                AppLogger.e(TAG, "MNNmodellistfailed", e)
                Result.failure(e)
            }
        }
    }

    suspend fun getLlamaLocalModels(context: Context): Result<List<ModelOption>> {
        return withContext(Dispatchers.IO) {
            try {
                val modelsDir = File(
                    com.twent.util.TwentPaths.downloadsDir(),
                    "models/llama"
                )

                AppLogger.d(TAG, "llama.cppmodeldirectory: ${modelsDir.absolutePath}")

                if (!modelsDir.exists()) {
                    AppLogger.w(TAG, "llama.cppmodeldirectorynotin")
                    return@withContext Result.success(emptyList())
                }

                val models = modelsDir.listFiles { file ->
                    file.isFile && file.name.lowercase().endsWith(".gguf")
                }?.map { file ->
                    ModelOption(
                        id = file.name,
                        name = "${file.name} (${formatFileSize(file.length())})"
                    )
                }?.sortedBy { it.name } ?: emptyList()

                AppLogger.d(TAG, "to ${models.size} availablellama.cppmodel")
                Result.success(models)
            } catch (e: Exception) {
                AppLogger.e(TAG, "llama.cppmodellistfailed", e)
                Result.failure(e)
            }
        }
    }

    /**
     * formatfilelargesmall
     */
    private fun formatFileSize(sizeBytes: Long): String {
        return when {
            sizeBytes < 1024 -> "$sizeBytes B"
            sizeBytes < 1024 * 1024 -> "${sizeBytes / 1024} KB"
            sizeBytes < 1024 * 1024 * 1024 -> "${sizeBytes / (1024 * 1024)} MB"
            else -> String.format("%.2f GB", sizeBytes / (1024.0 * 1024.0 * 1024.0))
        }
    }
}
