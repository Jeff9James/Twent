package com.twent.ui.features.benchmark

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ai.assistance.llama.LlamaSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Phase 4: Benchmark runner, ported from PocketPal BenchmarkRunnerScreen.
 * Warmup + measured run, reports tokens/sec, first-token latency, peak RSS estimate.
 */
class BenchmarkViewModel : ViewModel() {
    data class Result(
        val tokensPerSec: Double = 0.0,
        val firstTokenMs: Long = 0L,
        val totalTokens: Int = 0,
        val totalMs: Long = 0L,
        val peakRssMb: Long = 0L,
        val error: String? = null
    )
    data class State(
        val running: Boolean = false,
        val warmupDone: Boolean = false,
        val result: Result? = null
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    fun runBenchmark(modelPath: String, nThreads: Int = 4, nCtx: Int = 1024) {
        if (_state.value.running) return
        _state.value = State(running = true)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val session = LlamaSession.create(modelPath, nThreads, nCtx)
                    ?: throw IllegalStateException(LlamaSession.getUnavailableReason())
                try {
                    // Warmup: 16 tokens, discard
                    session.generateStream("Benchmark warmup. ", 16) { true }
                    withContext(Dispatchers.Main) { _state.value = _state.value.copy(warmupDone = true) }

                    val prompt = "Write a short paragraph about benchmarking language models."
                    var firstMs = 0L
                    var total = 0
                    val t0 = System.nanoTime()
                    var tFirst = 0L
                    val ok = session.generateStream(prompt, 128) { token ->
                        if (total == 0) {
                            tFirst = System.nanoTime()
                            firstMs = (tFirst - t0) / 1_000_000
                        }
                        total++
                        true
                    }
                    val t1 = System.nanoTime()
                    val totalMs = (t1 - t0) / 1_000_000
                    val tps = if (totalMs > 0) total * 1000.0 / totalMs else 0.0
                    val rss = Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / (1024 * 1024) }
                    val res = Result(
                        tokensPerSec = tps,
                        firstTokenMs = firstMs,
                        totalTokens = total,
                        totalMs = totalMs,
                        peakRssMb = rss
                    )
                    withContext(Dispatchers.Main) { _state.value = State(running = false, warmupDone = true, result = res) }
                } finally {
                    session.release()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _state.value = State(running = false, result = Result(error = e.message))
                }
            }
        }
    }
}
