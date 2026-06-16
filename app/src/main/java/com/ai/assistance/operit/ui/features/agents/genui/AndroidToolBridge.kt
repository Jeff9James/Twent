package com.ai.assistance.operit.ui.features.agents.genui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.ai.assistance.operit.core.tools.AIToolHandler
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult as ModelToolResult
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Adapter that exposes the 100+ Android tools registered in
 * [AIToolHandler] as a [ToolProvider] for the in-chat GenUI renderer.
 *
 * Each `Query("tool", ...)` / `Mutation("tool", ...)` call in a GenUI
 * Lang program is dispatched to [AIToolHandler.executeTool] with an
 * [AITool] constructed from the rendered args. Results are normalized:
 * success → the `result` field; error → a [ToolResult.err] with the
 * tool's error string.
 *
 * A small set of local helper tools (`genui_show_toast`,
 * `genui_copy_to_clipboard`, `genui_open_url`, `genui_share_text`,
 * `genui_vibrate`) are handled here directly — they don't need to
 * round-trip through the LLM's tool registry.
 *
 * Naming convention: tools in the LLM system are the standard Android
 * tool names (e.g. `get_device_location`, `send_notification`, `toast`,
 * `read_file`, `text_to_speech`, etc.). The `create_mini_app` LLM tool
 * is NOT routed through this bridge — the `create_mini_app` tool is
 * registered in `ToolRegistration.kt` and writes HTML/CSS/JS directly
 * to `MiniAppManager` (data/miniapp/). This adapter is used by the
 * in-chat GenUI renderer only.
 */
class AndroidToolBridge(
    private val context: Context,
    private val toolHandler: AIToolHandler = AIToolHandler.getInstance(context)
) : ToolProvider {

    companion object {
        private const val TAG = "AndroidToolBridge"

        @Volatile private var INSTANCE: AndroidToolBridge? = null

        /**
         * Singleton accessor. Used by the in-chat GenUI renderer to obtain
         * a shared bridge instance for Query/Mutation tool calls. The
         * mini-app LLM tools (`create_mini_app` etc.) live in
         * `ToolRegistration.kt` and write directly to `MiniAppManager` —
         * they do NOT route through this bridge.
         */
        fun getInstance(context: Context): AndroidToolBridge {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AndroidToolBridge(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    override suspend fun call(tool: String, args: Map<String, Any?>): ToolResult {
        // Local-only convenience tools (no AIToolHandler round-trip).
        when (tool) {
            "genui_copy_to_clipboard" -> return withContext(Dispatchers.Main) {
                val text = args["text"]?.toString() ?: ""
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("GenUI", text))
                ToolResult.ok(mapOf("copied" to true, "length" to text.length))
            }
            "genui_show_toast" -> return withContext(Dispatchers.Main) {
                val msg = args["message"]?.toString() ?: ""
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                ToolResult.ok(mapOf("shown" to true))
            }
            "genui_open_url" -> return withContext(Dispatchers.Main) {
                val url = args["url"]?.toString() ?: return@withContext ToolResult.err("missing url")
                runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }.onFailure { return@withContext ToolResult.err("open_url failed: ${it.message}") }
                ToolResult.ok(mapOf("opened" to url))
            }
            "genui_share_text" -> return withContext(Dispatchers.Main) {
                val text = args["text"]?.toString() ?: ""
                val title = args["title"]?.toString() ?: "Share"
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                    putExtra(Intent.EXTRA_SUBJECT, title)
                }
                context.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                ToolResult.ok(mapOf("shared" to true))
            }
            "genui_vibrate" -> return withContext(Dispatchers.Main) {
                val ms = (args["ms"] as? Number)?.toLong() ?: 100L
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    vibrator?.vibrate(android.os.VibrationEffect.createOneShot(ms, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(ms)
                }
                ToolResult.ok(mapOf("vibrated" to true))
            }
        }

        // Default path: dispatch to the AIToolHandler.
        val params = args.map { (k, v) -> ToolParameter(k, stringifyForTool(v)) }
        val toolObj = AITool(
            name = tool,
            parameters = params,
            description = args["_description"]?.toString() ?: ""
        )
        val result = withContext(Dispatchers.IO) {
            try {
                toolHandler.executeTool(toolObj)
            } catch (e: Throwable) {
                AppLogger.e(TAG, "Tool $tool threw", e)
                return@withContext ModelToolResult(
                    toolName = tool,
                    success = false,
                    result = StringResultData(""),
                    error = e.message ?: e.javaClass.simpleName
                )
            }
        }
        if (!result.success) {
            return ToolResult.err(result.error ?: "tool $tool returned an error")
        }
        val raw = when (val r = result.result) {
            is StringResultData -> r.value
            else -> r.toString()
        }
        // Try to parse JSON if it looks like JSON; otherwise return raw.
        val value: Any? = if (raw.isBlank()) emptyMap<String, Any?>() else tryParseJson(raw)
        return ToolResult.ok(value)
    }

    private fun stringifyForTool(v: Any?): String = when (v) {
        null -> ""
        is String -> v
        is Number, is Boolean -> v.toString()
        is List<*> -> v.joinToString(",") { stringifyForTool(it) }
        is Map<*, *> -> v.entries.joinToString(";") { "${it.key}=${stringifyForTool(it.value)}" }
        else -> v.toString()
    }

    private fun tryParseJson(s: String): Any? {
        val trimmed = s.trim()
        if (trimmed.isEmpty()) return emptyMap<String, Any?>()
        val first = trimmed.firstOrNull() ?: return trimmed
        if (first !in "{[") return trimmed
        return try {
            val parser = org.json.JSONTokener(trimmed)
            var v: Any? = parser.nextValue()
            // Drop JSONArray/JSONObject wrappers by going through a Map/List
            when (v) {
                is org.json.JSONObject -> jsonObjToMap(v)
                is org.json.JSONArray -> jsonArrToList(v)
                else -> v
            }
        } catch (_: Throwable) {
            trimmed
        }
    }

    private fun jsonObjToMap(o: org.json.JSONObject): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        val it = o.keys()
        while (it.hasNext()) {
            val k = it.next()
            val raw = o.opt(k)
            out[k] = when (raw) {
                is org.json.JSONObject -> jsonObjToMap(raw)
                is org.json.JSONArray -> jsonArrToList(raw)
                org.json.JSONObject.NULL -> null
                else -> raw
            }
        }
        return out
    }

    private fun jsonArrToList(a: org.json.JSONArray): List<Any?> {
        val out = ArrayList<Any?>(a.length())
        for (i in 0 until a.length()) {
            val raw = a.opt(i)
            out.add(when (raw) {
                is org.json.JSONObject -> jsonObjToMap(raw)
                is org.json.JSONArray -> jsonArrToList(raw)
                org.json.JSONObject.NULL -> null
                else -> raw
            })
        }
        return out
    }
}
