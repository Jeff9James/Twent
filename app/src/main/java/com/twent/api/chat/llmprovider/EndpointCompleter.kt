package com.twent.api.chat.llmprovider

import com.twent.data.model.ApiProviderType
import java.net.URL

/**
 */
object EndpointCompleter {

    /**
     *
     */
    fun completeEndpoint(endpoint: String): String {
        val trimmedEndpoint = endpoint.trim()
        if (trimmedEndpoint.endsWith("#")) {
            return trimmedEndpoint.removeSuffix("#")
        }

        val endpointWithoutSlash = trimmedEndpoint.removeSuffix("/")

        try {
            val url = URL(trimmedEndpoint)
            val path = url.path.removeSuffix("/")

            if (path.isNullOrEmpty()) {
                return "$endpointWithoutSlash/v1/chat/completions"
            }

            if (path.endsWith("/v1", ignoreCase = true)) {
                return "$endpointWithoutSlash/chat/completions"
            }
        } catch (e: Exception) {
        }
        
        return endpoint
    }

    private fun completeResponsesEndpoint(endpoint: String): String {
        val trimmedEndpoint = endpoint.trim()
        if (trimmedEndpoint.endsWith("#")) {
            return trimmedEndpoint.removeSuffix("#")
        }

        val endpointWithoutSlash = trimmedEndpoint.removeSuffix("/")

        try {
            val url = URL(trimmedEndpoint)
            val path = url.path.removeSuffix("/")

            if (path.isEmpty()) {
                return "$endpointWithoutSlash/v1/responses"
            }

            if (path.endsWith("/v1", ignoreCase = true)) {
                return "$endpointWithoutSlash/responses"
            }
        } catch (_: Exception) {
        }

        return endpoint
    }

    fun completeEndpoint(endpoint: String, providerType: ApiProviderType): String {
        val trimmedEndpoint = endpoint.trim()
        if (trimmedEndpoint.endsWith("#")) {
            return trimmedEndpoint.removeSuffix("#")
        }

        val endpointWithoutSlash = trimmedEndpoint.removeSuffix("/")

        when (providerType) {
            ApiProviderType.OPENAI_RESPONSES -> {
                return completeResponsesEndpoint(endpoint)
            }

            ApiProviderType.ANTHROPIC,
            ApiProviderType.ANTHROPIC_GENERIC -> {
                try {
                    val url = URL(trimmedEndpoint)
                    val path = url.path.removeSuffix("/")

                    if (path.isEmpty()) {
                        return "$endpointWithoutSlash/v1/messages"
                    }

                    if (path.endsWith("/anthropic", ignoreCase = true)) {
                        return "$endpointWithoutSlash/v1/messages"
                    }

                    if (path.endsWith("/v1", ignoreCase = true)) {
                        return "$endpointWithoutSlash/messages"
                    }
                } catch (e: Exception) {
                }

                return endpoint
            }

            ApiProviderType.GOOGLE,
            ApiProviderType.GEMINI_GENERIC,
            ApiProviderType.MNN -> {
                return endpoint
            }

            ApiProviderType.OPENCODE_ZEN -> {
                return completeEndpoint(endpoint)
            }

            // Nous Research Inference API: OpenAI-compatible at
            // https://inference-api.nousresearch.com/v1/chat/completions.
            ApiProviderType.NOUS -> {
                try {
                    val url = URL(trimmedEndpoint)
                    val path = url.path.removeSuffix("/")

                    if (path.isEmpty()) {
                        return "$endpointWithoutSlash/v1/chat/completions"
                    }

                    if (path.endsWith("/v1", ignoreCase = true)) {
                        return "$endpointWithoutSlash/chat/completions"
                    }

                    if (path.endsWith("/chat/completions", ignoreCase = true)) {
                        return endpoint
                    }
                } catch (e: Exception) {
                }
                return completeEndpoint(endpoint)
            }

            ApiProviderType.OPENCODE_GO -> {
                return completeEndpoint(endpoint)
            }

            ApiProviderType.KILO_GATEWAY -> {
                val trimmedEndpoint = endpoint.trim()
                if (trimmedEndpoint.endsWith("#")) {
                    return trimmedEndpoint.removeSuffix("#")
                }

                val endpointWithoutSlash = trimmedEndpoint.removeSuffix("/")

                try {
                    val url = URL(trimmedEndpoint)
                    val path = url.path.removeSuffix("/")

                    if (path.isEmpty()) {
                        return "$endpointWithoutSlash/api/gateway/chat/completions"
                    }

                    if (path.endsWith("/api/gateway", ignoreCase = true)) {
                        return "$endpointWithoutSlash/chat/completions"
                    }

                    if (path.endsWith("/chat/completions", ignoreCase = true)) {
                        return endpoint
                    }
                } catch (e: Exception) {
                }

                return endpoint
            }

            else -> {
                return completeEndpoint(endpoint)
            }
        }
    }
}