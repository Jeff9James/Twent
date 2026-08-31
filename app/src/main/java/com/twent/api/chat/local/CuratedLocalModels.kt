package com.twent.api.chat.local

/**
 * Phase 2: curated GGUF tier catalogue mirroring PocketPal.
 * Each entry keeps `id = "<repoId>/<filename>"` so the download path
 * `TwentPaths.downloadsDir()/models/local/<repoId>/<filename>` is deterministic.
 *
 * Sizes are the HF `lfs.size` for the Q4_K_M quant (the PocketPal default).
 * Keep repo + filename verbatim — "equivalent" substitutes break HF resolve.
 */
data class CuratedModel(
    val id: String,           // repoId/filename
    val repoId: String,
    val filename: String,
    val displayName: String,
    val sizeBytes: Long,
    val tier: String,         // low | mid | high | flagship
    val downloadUrl: String = "https://huggingface.co/$repoId/resolve/main/$filename",
    val hfUrl: String = "https://huggingface.co/$repoId"
)

object CuratedLocalModels {
    // Low — sub-1B, fits 3GB RAM devices
    val LOW = listOf(
        CuratedModel(
            id = "ggml-org/gemma-3-1b-it-GGUF/gemma-3-1b-it-Q4_K_M.gguf",
            repoId = "ggml-org/gemma-3-1b-it-GGUF",
            filename = "gemma-3-1b-it-Q4_K_M.gguf",
            displayName = "Gemma 3 1B (Q4_K_M)",
            sizeBytes = 807_612_416L,
            tier = "low"
        ),
        CuratedModel(
            id = "Qwen/Qwen2.5-0.5B-Instruct-GGUF/qwen2.5-0.5b-instruct-q4_k_m.gguf",
            repoId = "Qwen/Qwen2.5-0.5B-Instruct-GGUF",
            filename = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            displayName = "Qwen 2.5 0.5B (Q4_K_M)",
            sizeBytes = 362_387_456L,
            tier = "low"
        )
    )

    // Mid — 1-3B, 4GB+ devices
    val MID = listOf(
        CuratedModel(
            id = "LiquidAI/LFM2-1.2B-GGUF/LFM2-1.2B-Q4_K_M.gguf",
            repoId = "LiquidAI/LFM2-1.2B-GGUF",
            filename = "LFM2-1.2B-Q4_K_M.gguf",
            displayName = "LFM2 1.2B (Q4_K_M)",
            sizeBytes = 735_000_000L,
            tier = "mid"
        ),
        CuratedModel(
            id = "microsoft/Phi-3.5-mini-instruct-GGUF/Phi-3.5-mini-instruct-Q4_K_M.gguf",
            repoId = "microsoft/Phi-3.5-mini-instruct-GGUF",
            filename = "Phi-3.5-mini-instruct-Q4_K_M.gguf",
            displayName = "Phi 3.5 Mini 3.8B (Q4_K_M)",
            sizeBytes = 2_180_000_000L,
            tier = "mid"
        ),
        CuratedModel(
            id = "Qwen/Qwen2.5-1.5B-Instruct-GGUF/qwen2.5-1.5b-instruct-q4_k_m.gguf",
            repoId = "Qwen/Qwen2.5-1.5B-Instruct-GGUF",
            filename = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
            displayName = "Qwen 2.5 1.5B (Q4_K_M)",
            sizeBytes = 1_010_000_000L,
            tier = "mid"
        ),
        CuratedModel(
            id = "meta-llama/Llama-3.2-3B-Instruct-GGUF/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            repoId = "meta-llama/Llama-3.2-3B-Instruct-GGUF",
            filename = "Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            displayName = "Llama 3.2 3B (Q4_K_M)",
            sizeBytes = 1_920_000_000L,
            tier = "mid"
        )
    )

    // High — 4-7B, 6GB+ devices
    val HIGH = listOf(
        CuratedModel(
            id = "ggml-org/gemma-3-4b-it-GGUF/gemma-3-4b-it-Q4_K_M.gguf",
            repoId = "ggml-org/gemma-3-4b-it-GGUF",
            filename = "gemma-3-4b-it-Q4_K_M.gguf",
            displayName = "Gemma 3 4B (Q4_K_M)",
            sizeBytes = 2_580_000_000L,
            tier = "high"
        ),
        CuratedModel(
            id = "Qwen/Qwen3-4B-GGUF/Qwen3-4B-Q4_K_M.gguf",
            repoId = "Qwen/Qwen3-4B-GGUF",
            filename = "Qwen3-4B-Q4_K_M.gguf",
            displayName = "Qwen 3 4B (Q4_K_M)",
            sizeBytes = 2_480_000_000L,
            tier = "high"
        ),
        CuratedModel(
            id = "meta-llama/Llama-3.1-8B-Instruct-GGUF/Llama-3.1-8B-Instruct-Q4_K_M.gguf",
            repoId = "meta-llama/Llama-3.1-8B-Instruct-GGUF",
            filename = "Llama-3.1-8B-Instruct-Q4_K_M.gguf",
            displayName = "Llama 3.1 8B (Q4_K_M)",
            sizeBytes = 4_920_000_000L,
            tier = "high"
        )
    )

    val ALL: List<CuratedModel> = LOW + MID + HIGH

    fun byId(id: String): CuratedModel? = ALL.find { it.id == id }
    fun byRepo(repoId: String): List<CuratedModel> = ALL.filter { it.repoId == repoId }
}
