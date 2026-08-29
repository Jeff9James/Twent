package com.twent.features

import android.content.Context
import com.twent.features.agent.AgentOrchestrator
import com.twent.features.agent.apps.InstalledApp
import com.twent.features.agent.apps.InstalledAppsRepository
import com.twent.features.data.ChatDatabase
import com.twent.features.data.ChatRepository
import com.twent.features.settings.AgentSettings
import com.twent.features.voice.VoiceSessionController
import com.twent.features.voice.VoiceSessionService
import com.twent.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

import com.twent.data.model.ChatHistory
import com.twent.data.model.ChatMessage
import com.twent.data.repository.ChatHistoryManager
import java.util.UUID

/**
 * Process-wide wiring for the agent + voice assistant. Replaces Tappy's DI
 * graph: keeps the agent orchestrator, its repository, the installed-apps
 * catalog and the voice-session controller as singletons so ask_user pauses
 * and the floating-pill voice UI share state.
 */
object AppGraph {

    lateinit var repository: ChatRepository; private set
    lateinit var settings: AgentSettings; private set
    lateinit var appsRepository: InstalledAppsRepository; private set
    lateinit var orchestrator: AgentOrchestrator; private set
    lateinit var voiceController: VoiceSessionController; private set

    private val _installedApps = MutableStateFlow<List<InstalledApp>>(emptyList())
    val installedApps = _installedApps.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var initialized = false

    /** True once [init] has completed — safe to touch the singletons. */
    val isInitialized: Boolean get() = initialized

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        VoiceSessionService.attach(app)

        repository = ChatRepository(ChatDatabase.getInstance(app).messageDao())
        settings = AgentSettings(app)
        appsRepository = InstalledAppsRepository(app)
        orchestrator = AgentOrchestrator(
            context = app,
            repository = repository,
            settings = settings,
            installedAppsProvider = { _installedApps.value },
        )
        // System-wide voice sessions must never yank the user to the chat screen.
        orchestrator.bringChatForwardOnFinish = false

        voiceController = VoiceSessionController(
            context = app,
            repository = repository,
            settings = settings,
            orchestrator = orchestrator,
        )

        initialized = true
        scope.launch { _installedApps.value = appsRepository.loadApps() }
    }

    fun saveOverlayChatHistory(task: String, reply: String) {
        saveOverlayChatHistory(task, reply, emptyList())
    }

    fun saveOverlayChatHistory(task: String, reply: String, progressLines: List<String>) {
        if (!isInitialized) return
        scope.launch {
            try {
                val manager = ChatHistoryManager.getInstance(voiceController.context)
                val chatId = UUID.randomUUID().toString()
                val now = System.currentTimeMillis()
                val userMsg = ChatMessage(sender = "user", content = task, timestamp = now)
                val aiMsgs = mutableListOf<ChatMessage>()
                val seen = mutableSetOf<String>()
                progressLines.map { it.trim() }.filter { it.isNotBlank() && seen.add(it) }
                    .forEachIndexed { idx, line ->
                        aiMsgs.add(ChatMessage(sender = "ai", content = line, timestamp = now + 2 + idx))
                    }
                aiMsgs.add(ChatMessage(sender = "ai", content = reply, timestamp = now + 1))
                manager.saveChatHistory(
                    ChatHistory(
                        id = chatId,
                        title = task.take(80).replace("\n", " ").trim(),
                        messages = listOf(userMsg) + aiMsgs,
                        source = "overlay_voice",
                        group = "On-screen AI",
                    )
                )
                manager.setCurrentChatId(chatId)
                AppLogger.d("AppGraph", "Overlay chat saved: $chatId with ${aiMsgs.size} ai msgs")
            } catch (e: Exception) {
                AppLogger.e("AppGraph", "Failed to save overlay chat history", e)
            }
        }
    }
}
