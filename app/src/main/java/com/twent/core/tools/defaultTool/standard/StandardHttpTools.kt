package com.twent.core.tools.defaultTool.standard

import android.content.Context
import com.twent.util.AppLogger
import com.twent.core.tools.HttpResponseData
import com.twent.core.tools.StringResultData
import com.twent.data.model.AITool
import com.twent.data.model.ToolResult
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.util.concurrent.TimeUnit
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject

class StandardHttpTools(private val context: Context) {

    companion object {
        private const val TAG = "HttpTools"
        private const val USER_AGENT =
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
    }

    private val cookieStore = mutableMapOf<String, List<Cookie>>()

    private val cookieJar =
            object : CookieJar {
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                    cookieStore[url.host] = cookies
                }

                override fun loadForRequest(url: HttpUrl): List<Cookie> {
                    return cookieStore[url.host] ?: emptyList()
                }
            }

    private val defaultClient =
            OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(20, TimeUnit.SECONDS)
                    .followRedirects(true)
                    .cookieJar(cookieJar)
                    .build()

    private fun buildConfigurableClient(
            connectTimeout: Long = 15,
            readTimeout: Long = 20,
            writeTimeout: Long = 15,
            followRedirects: Boolean = true,
            followSslRedirects: Boolean = true,
            useCookies: Boolean = true,
            proxyHost: String? = null,
            proxyPort: Int = 0
    ): OkHttpClient {
        val builder =
                OkHttpClient.Builder()
                        .connectTimeout(connectTimeout, TimeUnit.SECONDS)
                        .readTimeout(readTimeout, TimeUnit.SECONDS)
                        .writeTimeout(writeTimeout, TimeUnit.SECONDS)
                        .followRedirects(followRedirects)
                        .followSslRedirects(followSslRedirects)

        // configurationCookiesupport
        if (useCookies) {
            builder.cookieJar(cookieJar)
        }

        if (!proxyHost.isNullOrBlank() && proxyPort > 0) {
            val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress(proxyHost, proxyPort))
            builder.proxy(proxy)
        }

        return builder.build()
    }

    private fun readResponseBody(responseBody: ResponseBody, contentType: String): String {
        return try {
            AppLogger.d(TAG, "usingOkHttpbuilt-instring()methodresponsecontent")
            responseBody.string()
        } catch (e: Exception) {
            AppLogger.e(TAG, "responsewhenerror", e)
            ""
        }
    }

    private fun readResponseBodyAsBase64(responseBody: ResponseBody): String {
        return try {
            val bytes = responseBody.bytes()
            android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        } catch (e: Exception) {
            AppLogger.e(TAG, "responseforBase64whenerror", e)
            ""
        }
    }

    suspend fun httpRequest(tool: AITool): ToolResult {
        val url = tool.parameters.find { it.name == "url" }?.value ?: ""
        val methodParam = tool.parameters.find { it.name == "method" }?.value
        val method = methodParam?.uppercase() ?: "GET"
        val headersParam = tool.parameters.find { it.name == "headers" }?.value ?: "{}"
        val bodyParam = tool.parameters.find { it.name == "body" }?.value ?: ""
        val bodyTypeParam = tool.parameters.find { it.name == "body_type" }?.value
        val bodyType = bodyTypeParam?.lowercase() ?: "json"

        val connectTimeoutParam = tool.parameters.find { it.name == "connect_timeout" }?.value
        val readTimeoutParam = tool.parameters.find { it.name == "read_timeout" }?.value
        val writeTimeoutParam = tool.parameters.find { it.name == "write_timeout" }?.value
        val followRedirectsParam = tool.parameters.find { it.name == "follow_redirects" }?.value
        val useCookiesParam = tool.parameters.find { it.name == "use_cookies" }?.value
        val proxyHostParam = tool.parameters.find { it.name == "proxy_host" }?.value
        val proxyPortParam = tool.parameters.find { it.name == "proxy_port" }?.value
        val customCookiesParam = tool.parameters.find { it.name == "custom_cookies" }?.value

        if (url.isBlank()) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "URL parameter cannot be empty"
            )
        }

        // verifyURLformat
        if (!isValidUrl(url)) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Invalid URL format: $url"
            )
        }

        // verifyHTTPmethod
        if (method !in listOf("GET", "POST", "PUT", "DELETE", "HEAD", "OPTIONS", "PATCH", "TRACE")
        ) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Unsupported HTTP method: $method"
            )
        }

        return try {
            val headers = parseHeaders(headersParam)

            // parsecustomCookie
            val customCookies =
                    if (!customCookiesParam.isNullOrBlank()) {
                        parseCookies(customCookiesParam, url)
                    } else null

            val client =
                    buildConfigurableClient(
                            connectTimeout = connectTimeoutParam?.toLongOrNull() ?: 15,
                            readTimeout = readTimeoutParam?.toLongOrNull() ?: 20,
                            writeTimeout = writeTimeoutParam?.toLongOrNull() ?: 15,
                            followRedirects = followRedirectsParam?.lowercase() != "false",
                            followSslRedirects = followRedirectsParam?.lowercase() != "false",
                            useCookies = useCookiesParam?.lowercase() != "false",
                            proxyHost = proxyHostParam,
                            proxyPort = proxyPortParam?.toIntOrNull() ?: 0
                    )

            if (customCookies != null) {
                val requestCookieUrl = url.toHttpUrlOrNull()
                if (requestCookieUrl != null && useCookiesParam?.lowercase() != "false") {
                    cookieStore[requestCookieUrl.host] = customCookies
                }
            }

            // buildrequest
            val requestBuilder = Request.Builder().url(url).header("User-Agent", USER_AGENT)

            headers.forEach { (name, value) -> requestBuilder.header(name, value) }

            if (method != "GET" && method != "HEAD" && bodyParam.isNotBlank()) {
                val requestBody =
                        when (bodyType) {
                            "json" -> {
                                val mediaType =
                                        "application/json; charset=utf-8".toMediaTypeOrNull()
                                bodyParam.toRequestBody(mediaType)
                            }
                            "form" -> {
                                try {
                                    val formBodyBuilder = FormBody.Builder()
                                    val jsonObj = JSONObject(bodyParam)
                                    val keys = jsonObj.keys()
                                    while (keys.hasNext()) {
                                        val key = keys.next()
                                        formBodyBuilder.add(key, jsonObj.getString(key))
                                    }
                                    formBodyBuilder.build()
                                } catch (e: Exception) {
                                    return ToolResult(
                                            toolName = tool.name,
                                            success = false,
                                            result = StringResultData(""),
                                            error = "Invalid form data format: ${e.message}"
                                    )
                                }
                            }
                            "text" -> {
                                val mediaType = "text/plain; charset=utf-8".toMediaTypeOrNull()
                                bodyParam.toRequestBody(mediaType)
                            }
                            "xml" -> {
                                val mediaType = "application/xml; charset=utf-8".toMediaTypeOrNull()
                                bodyParam.toRequestBody(mediaType)
                            }
                            "multipart" -> {
                                return ToolResult(
                                        toolName = tool.name,
                                        success = false,
                                        result = StringResultData(""),
                                        error = "multipart request body type requires dedicated multipart_request tool"
                                )
                            }
                            else -> {
                                return ToolResult(
                                        toolName = tool.name,
                                        success = false,
                                        result = StringResultData(""),
                                        error = "Unsupported request body type: $bodyType"
                                )
                            }
                        }

                requestBuilder.method(method, requestBody)
            } else {
                requestBuilder.method(method, null)
            }

            val request = requestBuilder.build()

            val logSB = StringBuilder("\n====== HTTP Request Details Start ======")
            logSB.append("\nURL: $url")
            logSB.append("\nMethod: $method")
            logSB.append("\nRequest headers:")
            request.headers.forEach { header ->
                logSB.append("\n  ${header.first}: ${header.second}")
            }
            if (method != "GET" && method != "HEAD" && bodyParam.isNotBlank()) {
                logSB.append("\nRequest body type: $bodyType")
                logSB.append("\nRequest body content: $bodyParam")
            }

            val requestCookieUrl = url.toHttpUrlOrNull()
            if (requestCookieUrl != null && useCookiesParam?.lowercase() != "false") {
                logSB.append("\nCookies:")
                val cookies = cookieJar.loadForRequest(requestCookieUrl)
                if (cookies.isEmpty()) {
                    logSB.append("\n  No Cookie")
                } else {
                    cookies.forEach { cookie ->
                        logSB.append("\n  ${cookie.name}: ${cookie.value}")
                    }
                }
            }

            logSB.append("\n====== HTTP Request Details End ======")
            AppLogger.d(TAG, logSB.toString())

            val response = client.newCall(request).execute()

            // checkresponsetype
            val contentType = response.header("Content-Type") ?: ""

            // processresponse
            val responseHeadersMap =
                    response.headers.names().associateWith { name ->
                        response.headers.get(name) ?: ""
                    }

            val responseCookieUrl =
                    url.toHttpUrlOrNull() ?: throw IllegalArgumentException("Invalid URL: $url")
            val responseCookies = cookieJar.loadForRequest(responseCookieUrl)
            val cookiesMap = responseCookies.associate { it.name to it.value }

            val responseBody =
                    response.body
                            ?: return ToolResult(
                                    toolName = tool.name,
                                    success = false,
                                    result = StringResultData(""),
                                    error = "Response body is empty"
                            )

            var responseBodyString: String? = null
            var responseBodyBase64: String?

            val bodyBytes = responseBody.bytes()
            responseBodyBase64 = android.util.Base64.encodeToString(bodyBytes, android.util.Base64.NO_WRAP)

            try {
                val charset = response.body?.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
                responseBodyString = String(bodyBytes, charset)
            } catch (e: Exception) {
                AppLogger.w(TAG, "Failed to decode response body as text for content-type $contentType", e)
                responseBodyString = "[Binary Content, decoding failed]"
            }
            AppLogger.i(TAG, "responseBodyString: $responseBodyString")

            // backoriginalcontent
            val httpResponseData =
                    HttpResponseData(
                            url = url,
                            statusCode = response.code,
                            statusMessage = response.message,
                            headers = responseHeadersMap,
                            contentType = contentType,
                            content = responseBodyString ?: "[Binary Content]",
                            contentBase64 = responseBodyBase64,
                            size = bodyBytes.size,
                            cookies = cookiesMap
                    )

            ToolResult(toolName = tool.name, success = true, result = httpResponseData, error = "")
        } catch (e: Exception) {
            AppLogger.e(TAG, "HTTPrequestwhenoutwrong", e)
            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error executing HTTP request: ${e.message}"
            )
        }
    }

    /** verifyURLformat */
    private fun isValidUrl(urlString: String): Boolean {
        return try {
            val url = URL(urlString)
            val protocol = url.protocol.lowercase()
            protocol == "http" || protocol == "https"
        } catch (e: Exception) {
            false
        }
    }

    private fun parseHeaders(headersJson: String): Map<String, String> {
        return try {
            val result = mutableMapOf<String, String>()
            val jsonObj = JSONObject(headersJson)
            val keys = jsonObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                result[key] = jsonObj.getString(key)
            }
            result
        } catch (e: Exception) {
            AppLogger.e(TAG, "parserequestwhenoutwrong", e)
            emptyMap()
        }
    }

    /** parseCookiestring */
    private fun parseCookies(cookiesJson: String, urlString: String): List<Cookie>? {
        return try {
            val cookieList = mutableListOf<Cookie>()
            val jsonObj = JSONObject(cookiesJson)
            val keys = jsonObj.keys()

            val requestCookieUrl =
                    urlString.toHttpUrlOrNull()
                            ?: throw IllegalArgumentException("Invalid URL: $urlString")

            while (keys.hasNext()) {
                val name = keys.next()
                val value = jsonObj.get(name)

                if (value is String) {
                    val cookie =
                            Cookie.Builder()
                                    .name(name)
                                    .value(value)
                                    .domain(requestCookieUrl.host)
                                    .build()
                    cookieList.add(cookie)
                }
                else if (value is JSONObject) {
                    val cookieBuilder =
                            Cookie.Builder().name(name).value(value.optString("value", ""))

                    val domain = value.optString("domain", "")
                    if (domain.isNotBlank()) {
                        cookieBuilder.domain(domain)
                    } else {
                        cookieBuilder.domain(requestCookieUrl.host)
                    }

                    // otheroptionalproperty
                    val path = value.optString("path", "")
                    if (path.isNotBlank()) cookieBuilder.path(path)

                    val expiresAt = value.optLong("expiresAt", 0)
                    if (expiresAt > 0) cookieBuilder.expiresAt(expiresAt)

                    if (value.optBoolean("secure", false)) cookieBuilder.secure()
                    if (value.optBoolean("httpOnly", false)) cookieBuilder.httpOnly()

                    cookieList.add(cookieBuilder.build())
                }
            }

            cookieList
        } catch (e: Exception) {
            AppLogger.e(TAG, "parseCookiewhenoutwrong", e)
            null
        }
    }

    suspend fun manageCookies(tool: AITool): ToolResult {
        val action = tool.parameters.find { it.name == "action" }?.value?.lowercase() ?: "get"
        val domain = tool.parameters.find { it.name == "domain" }?.value ?: ""
        val cookiesJson = tool.parameters.find { it.name == "cookies" }?.value ?: "{}"

        return try {
            when (action) {
                "get" -> {
                    val cookies =
                            if (domain.isNotBlank()) {
                                cookieStore[domain] ?: emptyList()
                            } else {
                                cookieStore.values.flatten()
                            }

                    val cookiesMap =
                            cookies.associate {
                                it.name to
                                        mapOf(
                                                "value" to it.value,
                                                "domain" to it.domain,
                                                "path" to it.path,
                                                "expires" to
                                                        (if (it.expiresAt != 0L) it.expiresAt
                                                        else null),
                                                "secure" to it.secure,
                                                "httpOnly" to it.httpOnly
                                        )
                            }

                    val jsonResult = JSONObject(cookiesMap as Map<*, *>).toString(2)
                    ToolResult(
                            toolName = tool.name,
                            success = true,
                            result = StringResultData("Current cookie status:\n$jsonResult")
                    )
                }
                "set" -> {
                    if (domain.isBlank()) {
                        return ToolResult(
                                toolName = tool.name,
                                success = false,
                                result = StringResultData(""),
                                error = "setCookie requires domain parameter"
                        )
                    }

                    // parseCookiedata
                    val cookies = parseCookies(cookiesJson, "https://$domain")
                    if (cookies != null) {
                        cookieStore[domain] = cookies
                        ToolResult(
                                toolName = tool.name,
                                success = true,
                                result = StringResultData("Successfully set ${cookies.size} cookies to domain $domain")
                        )
                    } else {
                        ToolResult(
                                toolName = tool.name,
                                success = false,
                                result = StringResultData(""),
                                error = "Cookie format error, cannot parse"
                        )
                    }
                }
                "clear" -> {
                    if (domain.isBlank()) {
                        cookieStore.clear()
                        ToolResult(
                                toolName = tool.name,
                                success = true,
                                result = StringResultData("Cleared all cookies")
                        )
                    } else {
                        cookieStore.remove(domain)
                        ToolResult(
                                toolName = tool.name,
                                success = true,
                                result = StringResultData("Cleared cookies for domain $domain")
                        )
                    }
                }
                else -> {
                    ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = "Unsupported action: $action, supported actions are: get, set, clear"
                    )
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Cookiewhenoutwrong", e)
            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error managing cookies: ${e.message}"
            )
        }
    }

    suspend fun multipartRequest(tool: AITool): ToolResult {
        val url = tool.parameters.find { it.name == "url" }?.value ?: ""
        val methodParam = tool.parameters.find { it.name == "method" }?.value
        val method = methodParam?.uppercase() ?: "POST"
        val headersParam = tool.parameters.find { it.name == "headers" }?.value ?: "{}"
        val formDataParam = tool.parameters.find { it.name == "form_data" }?.value ?: "{}"
        val filesParam = tool.parameters.find { it.name == "files" }?.value ?: "[]"

        val connectTimeoutParam = tool.parameters.find { it.name == "connect_timeout" }?.value
        val readTimeoutParam = tool.parameters.find { it.name == "read_timeout" }?.value
        val writeTimeoutParam = tool.parameters.find { it.name == "write_timeout" }?.value
        val followRedirectsParam = tool.parameters.find { it.name == "follow_redirects" }?.value
        val useCookiesParam = tool.parameters.find { it.name == "use_cookies" }?.value
        val proxyHostParam = tool.parameters.find { it.name == "proxy_host" }?.value
        val proxyPortParam = tool.parameters.find { it.name == "proxy_port" }?.value
        val customCookiesParam = tool.parameters.find { it.name == "custom_cookies" }?.value

        if (url.isBlank()) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "URL parameter cannot be empty"
            )
        }

        // verifyURLformat
        if (!isValidUrl(url)) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Invalid URL format: $url"
            )
        }

        if (method !in listOf("POST", "PUT")) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Multipart form requests only support POST and PUT methods, not supported: $method"
            )
        }

        return try {
            val headers = parseHeaders(headersParam)

            // parsecustomCookie
            val customCookies =
                    if (!customCookiesParam.isNullOrBlank()) {
                        parseCookies(customCookiesParam, url)
                    } else null

            val client =
                    buildConfigurableClient(
                            connectTimeout = connectTimeoutParam?.toLongOrNull() ?: 15,
                            readTimeout = readTimeoutParam?.toLongOrNull() ?: 20,
                            writeTimeout = writeTimeoutParam?.toLongOrNull() ?: 15,
                            followRedirects = followRedirectsParam?.lowercase() != "false",
                            followSslRedirects = followRedirectsParam?.lowercase() != "false",
                            useCookies = useCookiesParam?.lowercase() != "false",
                            proxyHost = proxyHostParam,
                            proxyPort = proxyPortParam?.toIntOrNull() ?: 0
                    )

            if (customCookies != null) {
                val requestCookieUrl = url.toHttpUrlOrNull()
                if (requestCookieUrl != null && useCookiesParam?.lowercase() != "false") {
                    cookieStore[requestCookieUrl.host] = customCookies
                }
            }

            val multipartBodyBuilder = MultipartBody.Builder().setType(MultipartBody.FORM)

            try {
                val formData = JSONObject(formDataParam)
                val formKeys = formData.keys()
                while (formKeys.hasNext()) {
                    val key = formKeys.next()
                    val value = formData.getString(key)
                    multipartBodyBuilder.addFormDataPart(key, value)
                }
            } catch (e: Exception) {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Error parsing form data: ${e.message}"
                )
            }

            try {
                val filesArray = JSONArray(filesParam)
                for (i in 0 until filesArray.length()) {
                    val fileObj = filesArray.getJSONObject(i)
                    val fieldName = fileObj.getString("field_name")
                    val filePath = fileObj.getString("file_path")
                    val contentType = fileObj.optString("content_type", "application/octet-stream")
                    val fileName = fileObj.optString("file_name", File(filePath).name)

                    val file = File(filePath)
                    if (!file.exists() || !file.canRead()) {
                        return ToolResult(
                                toolName = tool.name,
                                success = false,
                                result = StringResultData(""),
                                error = "File does not exist or cannot be read: $filePath"
                        )
                    }

                    val fileBody = file.asRequestBody(contentType.toMediaType())
                    multipartBodyBuilder.addFormDataPart(fieldName, fileName, fileBody)
                }
            } catch (e: Exception) {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Error parsing file data: ${e.message}"
                )
            }

            // buildrequest
            val requestBuilder = Request.Builder().url(url).header("User-Agent", USER_AGENT)

            headers.forEach { (name, value) -> requestBuilder.header(name, value) }

            val requestBody = multipartBodyBuilder.build()
            requestBuilder.method(method, requestBody)

            val request = requestBuilder.build()
            val response = client.newCall(request).execute()

            // checkresponsetype
            val contentType = response.header("Content-Type") ?: ""

            // processresponse
            val responseHeadersMap =
                    response.headers.names().associateWith { name ->
                        response.headers.get(name) ?: ""
                    }

            val responseCookieUrl =
                    url.toHttpUrlOrNull() ?: throw IllegalArgumentException("Invalid URL: $url")
            val responseCookies = cookieJar.loadForRequest(responseCookieUrl)
            val cookiesMap = responseCookies.associate { it.name to it.value }

            val responseBody =
                    response.body
                            ?: return ToolResult(
                                    toolName = tool.name,
                                    success = false,
                                    result = StringResultData(""),
                                    error = "Response body is empty"
                            )

            var responseBodyString: String? = null
            var responseBodyBase64: String?

            val bodyBytes = responseBody.bytes()
            responseBodyBase64 = android.util.Base64.encodeToString(bodyBytes, android.util.Base64.NO_WRAP)
            try {
                val charset = response.body?.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
                responseBodyString = String(bodyBytes, charset)
            } catch (e: Exception) {
                AppLogger.w(TAG, "Failed to decode response body as text for content-type $contentType", e)
                responseBodyString = "[Binary Content, decoding failed]"
            }
            
            // backoriginalcontent
            val httpResponseData =
                    HttpResponseData(
                            url = url,
                            statusCode = response.code,
                            statusMessage = response.message,
                            headers = responseHeadersMap,
                            contentType = contentType,
                            content = responseBodyString ?: "[Binary Content]",
                            contentBase64 = responseBodyBase64,
                            size = bodyBytes.size,
                            cookies = cookiesMap
                    )

            ToolResult(toolName = tool.name, success = true, result = httpResponseData, error = "")
        } catch (e: Exception) {
            AppLogger.e(TAG, "manypartialsimplerequestwhenoutwrong", e)
            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error executing multipart form request: ${e.message}"
            )
        }
    }
}
