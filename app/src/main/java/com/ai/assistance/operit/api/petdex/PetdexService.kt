package com.ai.assistance.operit.api.petdex

import android.content.Context
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Service for fetching PetDex pet data from petdex.dev
 */
class PetdexService private constructor() {

    companion object {
        private const val TAG = "PetdexService"
        private const val BASE_URL = "https://petdex.dev"
        private const val MANIFEST_URL = "$BASE_URL/api/manifest"

        @Volatile
        private var INSTANCE: PetdexService? = null

        fun getInstance(): PetdexService {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: PetdexService().also { INSTANCE = it }
            }
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private var cachedManifest: List<ManifestPet>? = null

    /**
     * Fetch the full manifest of approved pets
     */
    suspend fun fetchManifest(): Result<List<ManifestPet>> = withContext(Dispatchers.IO) {
        try {
            cachedManifest?.let { return@withContext Result.success(it) }

            val request = Request.Builder()
                .url(MANIFEST_URL)
                .header("Accept", "application/json")
                .header("User-Agent", "PetdexAndroid/1.0")
                .get()
                .build()

            val response = client.newCall(request).execute()
            if (!response.isSuccessful) {
                return@withContext Result.failure(Exception("HTTP ${response.code}: ${response.message}"))
            }

            val body = response.body?.string() ?: return@withContext Result.failure(Exception("Empty response body"))
            val manifestResponse = json.decodeFromString<ManifestResponse>(body)
            val manifest = manifestResponse.pets
            cachedManifest = manifest
            AppLogger.d(TAG, "Fetched ${manifest.size} pets from manifest")
            Result.success(manifest)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to fetch manifest", e)
            Result.failure(e)
        }
    }

    /**
     * Fetch pet.json for a specific pet
     */
    suspend fun fetchPetJson(petJsonUrl: String): Result<PetJson> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(petJsonUrl)
                .header("Accept", "application/json")
                .header("User-Agent", "PetdexAndroid/1.0")
                .get()
                .build()

            val response = client.newCall(request).execute()
            if (!response.isSuccessful) {
                return@withContext Result.failure(Exception("HTTP ${response.code}: ${response.message}"))
            }

            val body = response.body?.string() ?: return@withContext Result.failure(Exception("Empty response body"))
            val petJson = json.decodeFromString<PetJson>(body)
            Result.success(petJson)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to fetch pet.json: $petJsonUrl", e)
            Result.failure(e)
        }
    }

    /**
     * Get the spritesheet URL for a pet, trying WebP first then PNG
     */
    fun getSpritesheetUrl(spritesheetBaseUrl: String): String {
        // The base URL from manifest typically points to the spritesheet directly
        // Try .webp first as it's smaller
        return if (spritesheetBaseUrl.contains(".")) {
            spritesheetBaseUrl
        } else {
            "$spritesheetBaseUrl.webp"
        }
    }

    /**
     * Get pet detail page URL
     */
    fun getPetPageUrl(slug: String): String = "$BASE_URL/pets/$slug"
}
