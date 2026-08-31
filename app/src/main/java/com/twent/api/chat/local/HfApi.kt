package com.twent.api.chat.local

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Phase 2: HuggingFace GGUF search + resolve, ported from PocketPal
 * `hf.ts` + `hfResolve.ts` (filter sharded GGUF, add resolve URLs).
 *
 * Endpoints mirror PocketPal faithfully:
 * - search: GET https://huggingface.co/api/models?search=<q>&limit=50&filter=gguf
 * - file list: GET https://huggingface.co/api/models/<repoId>/tree/main?recursive=true
 * - download: https://huggingface.co/<repoId>/resolve/main/<filename>
 */
object HfApi {
    private const val HF_API = "https://huggingface.co/api"
    private const val HF_DOMAIN = "https://huggingface.co"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val RE_GGUF_SHARD = Regex("""^.*-\d{5}-of-\d{5}\.gguf$""", RegexOption.IGNORE_CASE)

    fun isValidGguf(filename: String): Boolean {
        val lower = filename.lowercase()
        return lower.endsWith(".gguf") && !RE_GGUF_SHARD.matches(lower)
    }

    fun downloadUrl(repoId: String, filename: String): String =
        "$HF_DOMAIN/$repoId/resolve/main/$filename"

    data class HfFileInfo(
        val path: String,
        val size: Long,
        val oid: String?,
        val lfsOid: String?
    )

    data class HfSibling(
        val rfilename: String,
        val size: Long?,
        val url: String,
        val oid: String? = null
    )

    suspend fun searchModels(query: String, limit: Int = 50, hfToken: String? = null): Result<List<JSONObject>> =
        withContext(Dispatchers.IO) {
            try {
                val url = "$HF_API/models?search=${query.encodeUrl()}&limit=$limit&filter=gguf&sort=downloads&direction=-1"
                val req = Request.Builder().url(url).get()
                    .addHeader("Accept", "application/json")
                    .apply { if (!hfToken.isNullOrBlank()) addHeader("Authorization", "Bearer $hfToken") }
                    .build()
                val resp = client.newCall(req).execute()
                if (!resp.isSuccessful) {
                    val body = resp.body?.string() ?: ""
                    resp.close()
                    return@withContext Result.failure(Exception("HF search failed ${resp.code}: $body"))
                }
                val body = resp.body?.string() ?: "[]"
                resp.close()
                val arr = JSONArray(body)
                val out = mutableListOf<JSONObject>()
                for (i in 0 until arr.length()) out += arr.getJSONObject(i)
                Result.success(out)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun fetchFileDetails(repoId: String, hfToken: String? = null): Result<List<HfFileInfo>> =
        withContext(Dispatchers.IO) {
            try {
                val url = "$HF_API/models/$repoId/tree/main?recursive=true"
                val req = Request.Builder().url(url).get()
                    .addHeader("Accept", "application/json")
                    .apply { if (!hfToken.isNullOrBlank()) addHeader("Authorization", "Bearer $hfToken") }
                    .build()
                val resp = client.newCall(req).execute()
                if (!resp.isSuccessful) {
                    val body = resp.body?.string() ?: ""
                    resp.close()
                    return@withContext Result.failure(Exception("HF tree failed ${resp.code}: $body"))
                }
                val body = resp.body?.string() ?: "[]"
                resp.close()
                val arr = JSONArray(body)
                val out = mutableListOf<HfFileInfo>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    if (o.optString("type") != "file") continue
                    val path = o.optString("path")
                    if (!isValidGguf(path)) continue
                    val size = o.optLong("size", -1).let { if (it < 0) null else it }
                    val oid = o.optString("oid", null)
                    val lfs = o.optJSONObject("lfs")?.optString("oid")
                    out += HfFileInfo(path, size ?: 0L, oid, lfs)
                }
                Result.success(out)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun resolveRepo(repoId: String, hfToken: String? = null): Result<List<HfSibling>> =
        withContext(Dispatchers.IO) {
            val res = fetchFileDetails(repoId, hfToken)
            if (res.isFailure) return@withContext Result.failure(res.exceptionOrNull()!!)
            val files = res.getOrNull() ?: emptyList()
            val siblings = files.map {
                HfSibling(it.path, it.size, downloadUrl(repoId, it.path), it.oid)
            }
            Result.success(siblings)
        }

    private fun String.encodeUrl(): String = java.net.URLEncoder.encode(this, "UTF-8")
}
