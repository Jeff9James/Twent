package com.twent.api.chat.llmprovider

import android.content.Context
import com.twent.util.AppLogger
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * Resolves model capabilities (vision/audio/video/toolCall) via OpenRouter's
 * public catalog — https://openrouter.ai/api/v1/models
 *
 * Per https://openrouter.ai/docs/api/api-reference/models/list-all-models-and-their-properties
 * and https://openrouter.ai/docs/guides/overview/models :
 *  GET https://openrouter.ai/api/v1/models?limit=500  (or without limit = full list)
 *  Authorization: Bearer <token>  — but endpoint works without auth for public listing
 *  Response: { "data": [ { "id": "openai/gpt-4o", "canonical_slug": "...", "architecture": { "input_modalities": ["text","image"], "output_modalities": ["text"], "modality": "text->text" }, "supported_parameters": ["tools","temperature"] } ] }
 *
 * Mapping (per docs):
 *  - supportsVision  := architecture.input_modalities contains "image"
 *  - supportsAudio   := architecture.input_modalities contains "audio"
 *  - supportsVideo   := architecture.input_modalities contains "video" (fallback: "file" + heuristics)
 *  - supportsToolCall:= supported_parameters contains "tools"
 *
 * Used as unified aggregator for ALL providers — match by model id suffix,
 * so direct OpenAI / Anthropic / Google model names still resolve via OpenRouter catalog.
 */
object OpenRouterCapabilitiesResolver {

    private const val TAG = "OpenRouterCaps"
    private const val CATALOG_URL = "https://openrouter.ai/api/v1/models"
    private const val CACHE_FILE = "openrouter_model_caps.json"
    private const val CACHE_TTL_MS = 24 * 60 * 60 * 1000L // 24h

    data class ResolvedCaps(
        val supportsVision: Boolean,
        val supportsAudio: Boolean,
        val supportsVideo: Boolean,
        val supportsToolCall: Boolean,
        val source: String // "openrouter" | "heuristic" | "fallback"
    )

    private data class RawCaps(
        val inputModalities: List<String>,
        val supportedParameters: List<String>
    )

    @Volatile
    private var memoryCache: Map<String, RawCaps>? = null
    @Volatile
    private var memoryCacheTime: Long = 0L

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun cacheFile(context: Context): File = File(context.cacheDir, CACHE_FILE)

    private fun isMemoryCacheValid(): Boolean =
        memoryCache != null && System.currentTimeMillis() - memoryCacheTime < CACHE_TTL_MS

    private fun isDiskCacheValid(context: Context): Boolean {
        val f = cacheFile(context)
        return f.exists() && System.currentTimeMillis() - f.lastModified() < CACHE_TTL_MS
    }

    /**
     * Fetch catalog from network (or disk cache if fresh), parse into map.
     * Never throws — returns empty map on failure so callers can use heuristic fallback.
     */
    suspend fun ensureCatalog(context: Context, apiKey: String? = null, forceRefresh: Boolean = false) {
        if (!forceRefresh && isMemoryCacheValid()) return
        if (!forceRefresh && isDiskCacheValid(context)) {
            try {
                val json = cacheFile(context).readText()
                val parsed = parseFlatCache(json) ?: parseCatalogJson(json)
                if (parsed.isNotEmpty()) {
                    memoryCache = parsed
                    memoryCacheTime = cacheFile(context).lastModified()
                    AppLogger.d(TAG, "loaded catalog from disk cache: ${parsed.size} models")
                    return
                }
            } catch (e: Exception) {
                AppLogger.w(TAG, "disk cache parse failed: ${e.message}")
            }
        }
        // Network fetch
        val result = fetchFromNetwork(apiKey)
        if (result != null) {
            memoryCache = result
            memoryCacheTime = System.currentTimeMillis()
            // Persist to disk
            withContext(Dispatchers.IO) {
                try {
                    val json = buildCacheJson(result)
                    cacheFile(context).writeText(json)
                    AppLogger.d(TAG, "cached catalog to disk: ${result.size} models")
                } catch (e: Exception) {
                    AppLogger.w(TAG, "failed to write cache: ${e.message}")
                }
            }
        } else if (memoryCache == null) {
            // Try stale disk cache as last resort
            try {
                val f = cacheFile(context)
                if (f.exists()) {
                    val stale = parseFlatCache(f.readText()) ?: parseCatalogJson(f.readText())
                    if (stale.isNotEmpty()) {
                        memoryCache = stale
                        memoryCacheTime = f.lastModified()
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private suspend fun fetchFromNetwork(apiKey: String?): Map<String, RawCaps>? = withContext(Dispatchers.IO) {
        // Per docs: GET https://openrouter.ai/api/v1/models  — Authorization optional for public list
        // Try without auth first, then with apiKey if 401
        val urls = listOf(CATALOG_URL)
        for (url in urls) {
            var lastCode = -1
            for (tryAuth in listOf(false, true)) {
                if (tryAuth && apiKey.isNullOrBlank()) continue
                try {
                    val reqBuilder = Request.Builder().url(url).get()
                        .addHeader("Accept", "application/json")
                    if (tryAuth) reqBuilder.addHeader("Authorization", "Bearer $apiKey")
                    val resp = client.newCall(reqBuilder.build()).execute()
                    lastCode = resp.code
                    if (!resp.isSuccessful) {
                        val body = resp.body?.string()?.take(300)
                        AppLogger.w(TAG, "catalog fetch failed: $lastCode $body (auth=$tryAuth)")
                        resp.close()
                        if (resp.code == 401 && !tryAuth) continue else continue
                    } else {
                        val body = resp.body?.string()
                        resp.close()
                        if (body.isNullOrBlank()) continue
                        val parsed = parseCatalogJson(body)
                        if (parsed.isNotEmpty()) {
                            AppLogger.d(TAG, "fetched catalog from network: ${parsed.size} models (auth=$tryAuth)")
                            return@withContext parsed
                        }
                    }
                } catch (e: Exception) {
                    AppLogger.w(TAG, "catalog fetch exception (auth=$tryAuth): ${e.message}")
                }
            }
            AppLogger.w(TAG, "all auth attempts failed for $url lastCode=$lastCode")
        }
        null
    }

    private fun parseCatalogJson(jsonStr: String): Map<String, RawCaps> {
        val map = mutableMapOf<String, RawCaps>()
        try {
            val root = JSONObject(jsonStr)
            // Docs: root.data is array; also support single-model lookup {data: {id:...}}
            val dataArray = when {
                root.has("data") && root.optJSONArray("data") != null -> root.getJSONArray("data")
                root.has("data") && root.optJSONObject("data") != null -> {
                    // Single model lookup wraps in object
                    val single = root.getJSONObject("data")
                    // Wrap into array-like handling
                    org.json.JSONArray().apply { put(single) }
                }
                else -> {
                    AppLogger.w(TAG, "catalog JSON missing 'data'")
                    return emptyMap()
                }
            }
            for (i in 0 until dataArray.length()) {
                val obj = dataArray.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                val canonical = obj.optString("canonical_slug", "").trim()
                if (id.isEmpty()) continue
                val arch = obj.optJSONObject("architecture")
                val inputMods = mutableListOf<String>()
                if (arch != null && arch.has("input_modalities")) {
                    val arr = arch.optJSONArray("input_modalities")
                    if (arr != null) for (j in 0 until arr.length()) inputMods.add(arr.optString(j).lowercase())
                }
                val supportedParams = mutableListOf<String>()
                if (obj.has("supported_parameters")) {
                    val arr = obj.optJSONArray("supported_parameters")
                    if (arr != null) for (j in 0 until arr.length()) supportedParams.add(arr.optString(j).lowercase())
                }
                val raw = RawCaps(inputMods, supportedParams)
                // Store under full id, canonical_slug, and short suffix
                map[id.lowercase()] = raw
                if (canonical.isNotEmpty()) map[canonical.lowercase()] = raw
                val short = id.substringAfterLast("/").lowercase()
                if (short.isNotEmpty() && short != id.lowercase()) {
                    // Don't overwrite if already exists (prefer full match), but add alias
                    map.putIfAbsent(short, raw)
                }
                // Also store id without :free / :beta variant suffix
                val baseId = id.substringBefore(":").lowercase()
                if (baseId != id.lowercase()) map.putIfAbsent(baseId, raw)
                val baseShort = baseId.substringAfterLast("/").lowercase()
                if (baseShort != short) map.putIfAbsent(baseShort, raw)
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "parseCatalogJson failed: ${e.message}", e)
        }
        return map
    }

    private fun buildCacheJson(map: Map<String, RawCaps>): String {
        val flat = JSONObject()
        map.forEach { (k, v) ->
            val o = JSONObject()
            o.put("input_modalities", org.json.JSONArray(v.inputModalities))
            o.put("supported_parameters", org.json.JSONArray(v.supportedParameters))
            flat.put(k, o)
        }
        val out = JSONObject()
        out.put("flat", flat)
        out.put("ts", System.currentTimeMillis())
        return out.toString()
    }

    // Overloaded parse to handle our flat cache format
    private fun parseFlatCache(jsonStr: String): Map<String, RawCaps>? {
        try {
            val root = JSONObject(jsonStr)
            if (!root.has("flat")) return null
            val flat = root.getJSONObject("flat")
            val map = mutableMapOf<String, RawCaps>()
            val keys = flat.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val o = flat.getJSONObject(k)
                val im = mutableListOf<String>()
                val sp = mutableListOf<String>()
                o.optJSONArray("input_modalities")?.let { arr -> for (i in 0 until arr.length()) im.add(arr.optString(i)) }
                o.optJSONArray("supported_parameters")?.let { arr -> for (i in 0 until arr.length()) sp.add(arr.optString(i)) }
                map[k] = RawCaps(im, sp)
            }
            return map
        } catch (_: Exception) { return null }
    }

    private fun lookupRaw(modelId: String): RawCaps? {
        val cache = memoryCache ?: return null
        val key = modelId.trim().lowercase()
        if (key.isEmpty()) return null
        // Exact, canonical, short, base variants
        cache[key]?.let { return it }
        val short = key.substringAfterLast("/").substringBefore(":").lowercase()
        cache[short]?.let { return it }
        val base = key.substringBefore(":").lowercase()
        cache[base]?.let { return it }
        // Try suffix match: any entry ending with /short
        for ((k, v) in cache) {
            if (k.endsWith("/$short") || k == short) return v
        }
        return null
    }

    /**
     * Resolve capabilities for a single model id. Returns null if catalog not loaded
     * or model not found — caller should fall back to heuristic.
     */
    fun resolveFromCatalog(modelId: String): ResolvedCaps? {
        val raw = lookupRaw(modelId) ?: return null
        val vision = raw.inputModalities.contains("image")
        val audio = raw.inputModalities.contains("audio")
        // Per docs architecture.input_modalities is ["text","image","file"] etc.
        // No explicit "video" yet — check "video" if present, else heuristic on modality string
        val video = raw.inputModalities.contains("video")
        val tool = raw.supportedParameters.contains("tools")
        return ResolvedCaps(vision, audio, video, tool, "openrouter")
    }

    /**
     * Heuristic fallback when model not in catalog (private / local / new model).
     * Conservative: defaults vision/audio/video false, toolCall true (Twent XML fallback).
     */
    fun heuristicFallback(modelId: String, provider: com.twent.data.model.ApiProviderType? = null): ResolvedCaps {
        val m = modelId.lowercase()
        // Vision heuristics
        val vision = m.contains("vision") || m.contains("vl") || m.contains("multimodal") ||
            Regex("gpt-4o|gpt-4.*vision|claude-3|claude-4|gemini.*flash|gemini.*pro|qwen.*vl|qwen.*vision|internvl|llava|pixtral|mistral.*pixtral").containsMatchIn(m)
        // Audio heuristics
        val audio = m.contains("whisper") || m.contains("audio") || m.contains("transcribe") ||
            Regex("gemini.*audio|gpt-4o.*audio|audio").containsMatchIn(m)
        // Video heuristics — rare, check explicit
        val video = m.contains("video") || m.contains("lumiere") || m.contains("veo")
        // ToolCall: local MNN/LLAMA don't support native tools
        val isLocal = provider == com.twent.data.model.ApiProviderType.MNN || provider == com.twent.data.model.ApiProviderType.LLAMA_CPP
        val tool = !isLocal
        return ResolvedCaps(vision, audio, video, tool, "heuristic")
    }

    /**
     * Public entry: best-effort resolve, catalog first then heuristic.
     */
    fun resolve(modelId: String, provider: com.twent.data.model.ApiProviderType? = null): ResolvedCaps {
        if (modelId.isBlank()) return ResolvedCaps(false, false, false, true, "fallback")
        resolveFromCatalog(modelId)?.let { return it }
        // Try short name
        val short = modelId.substringAfterLast("/").substringBefore(":").trim()
        if (short != modelId) resolveFromCatalog(short)?.let { return it }
        return heuristicFallback(modelId, provider)
    }

    /**
     * Suspend variant that ensures catalog is loaded (from disk/network) first.
     */
    suspend fun resolveWithCatalog(context: Context, modelId: String, provider: com.twent.data.model.ApiProviderType? = null, apiKey: String? = null): ResolvedCaps {
        ensureCatalog(context, apiKey)
        return resolve(modelId, provider)
    }
}
