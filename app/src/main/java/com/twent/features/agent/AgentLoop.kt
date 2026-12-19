package com.twent.features.agent

import android.os.SystemClock
import android.util.Log
import com.twent.features.agent.llm.AgentClient
import com.twent.features.agent.llm.AgentCallResult
import com.twent.features.agent.llm.ApiMessage
import com.twent.features.agent.llm.CacheControl
import com.twent.features.agent.llm.ContentBlock
import com.twent.features.agent.llm.ToolDef
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import com.twent.features.agent.pip.PipSession

/**
 * The universal computer-use loop. Each step it observes the screen, asks the
 * model for one action via tool use, executes it, waits for the UI to settle, and
 * feeds the new screen back — repeating until the model calls task_complete,
 * asks the user something, or the step/time budget is exhausted.
 *
 * State (the running conversation) lives on the instance so an `ask_user` pause
 * can be resumed with the user's chat reply via [resume].
 */
class AgentLoop(
    private val client: AgentClient,
    private val observer: ScreenObserver,
    private val service: AgentAccessibilityService,
    private val onProgress: suspend (String) -> Unit,
    private val initialProfile: AgentProfile = AgentProfile.FLASH,
    private val onProfileChange: suspend (AgentProfile) -> Unit = {},
    /**
     * Pip's interaction model: preview each action, stop for approval when it
     * changes something, and verify the result afterwards. Null keeps the
     * pre-port behaviour exactly, so a caller can run without it.
     */
    private val pip: PipSession? = null,
) {
    private val messages = mutableListOf<ApiMessage>()
    private val systemBlocks = listOf(ContentBlock.text(SYSTEM_PROMPT, cache = true))
    private val tools: List<ToolDef> = AgentTools.definitions.mapIndexed { i, t ->
        if (i == AgentTools.definitions.lastIndex) t.copy(cacheControl = CacheControl()) else t
    }

    private var executor: ActionExecutor? = null
    private var pendingAsk: List<ContentBlock>? = null
    private var lastObservationText: String? = null
    private var lastStructureHash: Int = Int.MIN_VALUE
    private var noChangeStreak = 0
    private var steps = 0
    private val loopDetector = LoopDetector()

    // ---- Flash/Pro hybrid (Artemis Execution Pipeline port) ----
    private var profile: AgentProfile = initialProfile
    private val checkpoints = CheckpointStore()
    private var sparseStreak = 0
    private var revertsUsed = 0
    private var proPlanInjected = false
    private var lastCheckpointPkg: String? = null
    // ---- Full-parity state ----
    private var plan = TaskPlan()
    private var ocrTargets: Map<Int, OcrGrounding.OcrTarget> = emptyMap()
    private var traceRunId: Long = -1L
    private var provisionalComplete: ActionOutcome.Complete? = null
    private var lastStablePkg: String? = null
    /** Sparseness of the most recent observation; seeds predictive screenshot capture. */
    private var lastWasSparse = false

    /** Reset per-run hybrid state. Called from start() and continueTask(). */
    private fun resetHybridState(routed: AgentProfile) {
        profile = routed
        checkpoints.clear()
        sparseStreak = 0
        revertsUsed = 0
        proPlanInjected = false
        lastCheckpointPkg = null
        plan = TaskPlan()
        ocrTargets = emptyMap()
        provisionalComplete = null
        lastStablePkg = null
        lastWasSparse = false
    }

    private fun freshExecutor(observation: ScreenObserver.Observation): ActionExecutor =
        ActionExecutor(service.driver, observation, plan, ocrTargets)

    val isAwaitingUser: Boolean get() = pendingAsk != null

    /** Cancels the in-flight model request (tap-to-stop). */
    fun cancelLlm() {
        client.cancel()
        // A stop must not leave the cursor or a review card on the screen.
        pip?.stop()
    }

    suspend fun start(
        task: String,
        mentionedPackage: String?,
        mentionedUrl: String? = null,
        appCatalog: String? = null,
        appLaunchConfirmed: Boolean = false,
    ): LoopResult {
        messages.clear()
        steps = 0
        loopDetector.reset()
        resetHybridState(initialProfile)
        AgentLog.startRun(task)
        AgentLog.log("PROFILE", "routed=$profile")
        traceRunId = TraceDb.startRun(service.applicationContext, task, profile.name)

        // Apps with splash screens (Flutter/React Native) expose an empty a11y
        // tree for a while after launch. Re-observe until content appears or the
        // readiness budget runs out, then fall back to a screenshot so the model
        // sees the real pixels instead of a blank element list.
        var observation = observer.observe()
        if (observation.isSparse) {
            val readyDeadline = SystemClock.uptimeMillis() + FIRST_SCREEN_WAIT_MS
            while (observation.isSparse && SystemClock.uptimeMillis() < readyDeadline) {
                AgentLog.log(
                    "WAIT_FIRST_SCREEN",
                    "sparse tree (interactive=${observation.interactiveCount}), re-observing",
                )
                delay(FIRST_SCREEN_RETRY_MS)
                observation = observer.observe()
            }
        }
        val introShot = if (observation.isSparse) observer.screenshotBase64() else null

        executor = freshExecutor(observation)
        lastObservationText = observation.text
        lastWasSparse = observation.isSparse
        AgentLog.log("OBSERVATION step=0", observation.text)
        if (introShot != null) AgentLog.log("SCREENSHOT step=0", "attached (${introShot.length / 1024} KB base64)")

        // One-shot task decomposition (mobile-use PlannerNode port): the
        // planner runs ONCE per task — not per step — before the loop starts.
        // PRO-profile runs only (Flash stays zero-overhead for trivial goals;
        // AndroidWorld-parity tasks are exactly what AgentRouter sends to PRO).
        // Subgoals seed the TaskPlan, so the checker gate (evidence-cited
        // completion) and the FAILED-milestone REPLAN directive govern them
        // with no further LLM calls. Any planner failure degrades silently to
        // a plan-less run (mobile-use falls back to hardcoded config too).
        if (profile == AgentProfile.PRO) {
            try {
                val subgoals = planTask(task, mentionedPackage)
                if (subgoals.size >= 2) {
                    plan.replace(subgoals)
                    // Plan exists; suppress the generic "restate milestones" ask.
                    proPlanInjected = true
                    AgentLog.log("PLANNER", "seeded ${subgoals.size} subgoals:\n" + plan.summary())
                } else {
                    AgentLog.log("PLANNER", "no plan ($subgoals.size subgoals parsed); running plan-less")
                }
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (e: Exception) {
                AgentLog.log("PLANNER", "skipped (${e.message})")
            }
        }

        val intro = buildString {
            append("Task: ").append(task).append('\n')
            if (mentionedPackage != null) {
                append("The user @-mentioned the app package: ").append(mentionedPackage)
                if (appLaunchConfirmed) {
                    append(" — it is ALREADY OPEN in the foreground (launched and verified by the system).")
                    append(" Do NOT open it again with open_app/open_url and do NOT navigate away from it;")
                    append(" start with the first action INSIDE this app.\n")
                } else {
                    append(" (the system tried to open it; check the screen and open it yourself only if it is NOT visible).\n")
                }
            }
            if (mentionedUrl != null) {
                append("The user @-tagged the website: ").append(mentionedUrl)
                append(" (already opened in the browser — do NOT open it again; work with the page on screen).\n")
            }
            if (appCatalog != null) {
                append("\nNo specific app was mentioned. Pick the right app yourself ")
                append("and launch it with open_app. Installed apps (label — package):\n")
                append(appCatalog).append('\n')
            }
            append("\nCurrent screen:\n").append(observation.text)
            if (introShot != null) {
                append("\nThe element list is sparse, so a screenshot is attached.")
            }
        }
        messages.add(
            ApiMessage(
                "user",
                buildList {
                    add(ContentBlock.text(intro))
                    if (introShot != null) add(ContentBlock.image(introShot))
                },
            ),
        )
        return runLoop()
    }

    suspend fun resume(userReply: String): LoopResult {
        val asks = pendingAsk ?: return LoopResult.Failure("No pending question to resume.")
        pendingAsk = null
        AgentLog.log("RESUME", "user reply: $userReply")
        val observation = observer.observe()
        executor = freshExecutor(observation)
        lastObservationText = observation.text
        lastWasSparse = observation.isSparse
        AgentLog.log("OBSERVATION resume", observation.text)

        val replyBlock = ContentBlock.text(
            "User replied: \"$userReply\".\n\nCurrent screen:\n" + observation.text,
        )
        messages.add(ApiMessage("user", toolResultsFor(asks, asks.first(), listOf(replyBlock))))
        return runLoop()
    }

    /**
     * Continues the SAME conversation with a follow-up task after a previous
     * run finished (completed, failed, or stopped). Unlike [start], the
     * message history is kept so the model remembers the previous task and the
     * user's earlier messages; only the per-run step budget resets.
     *
     * The agent stays on the current screen (no home press): a follow-up
     * refers to wherever the last task left the phone.
     */
    suspend fun continueTask(
        task: String,
        mentionedPackage: String?,
        mentionedUrl: String? = null,
        appCatalog: String? = null,
    ): LoopResult {
        // A run stopped mid-action (tap-to-stop / exception) can leave an
        // assistant tool_use with no following tool_result. Drop that dangling
        // turn so the conversation stays well-formed and the follow-up doesn't
        // inherit a ghost action.
        val last = messages.lastOrNull()
        if (last?.role == "assistant" && last.content.any { it.type == "tool_use" }) {
            AgentLog.log(
                "CONTINUE",
                "dropping dangling tool_use turn (${last.content.count { it.type == "tool_use" }} blocks)",
            )
            messages.removeAt(messages.lastIndex)
        }
        steps = 0
        noChangeStreak = 0
        loopDetector.reset()
        // Follow-ups keep the escalated profile but get a fresh revert budget.
        sparseStreak = 0
        revertsUsed = 0
        AgentLog.startRun(task)

        // Same readiness wait + screenshot fallback as start(): the screen may
        // still be settling after the previous run's final action.
        var observation = observer.observe()
        if (observation.isSparse) {
            val readyDeadline = SystemClock.uptimeMillis() + FIRST_SCREEN_WAIT_MS
            while (observation.isSparse && SystemClock.uptimeMillis() < readyDeadline) {
                AgentLog.log(
                    "WAIT_FIRST_SCREEN",
                    "sparse tree (interactive=${observation.interactiveCount}), re-observing",
                )
                delay(FIRST_SCREEN_RETRY_MS)
                observation = observer.observe()
            }
        }
        val introShot = if (observation.isSparse) observer.screenshotBase64() else null

        executor = freshExecutor(observation)
        lastObservationText = observation.text
        lastWasSparse = observation.isSparse
        AgentLog.log("OBSERVATION continue", observation.text)
        if (introShot != null) AgentLog.log("SCREENSHOT continue", "attached (${introShot.length / 1024} KB base64)")

        val intro = buildString {
            append("The user is following up on the previous task. Follow-up: ").append(task).append('\n')
            if (mentionedPackage != null) {
                append("The user @-mentioned the app package: ").append(mentionedPackage)
                append(" (already opened for you if installed).\n")
            }
            if (mentionedUrl != null) {
                append("The user @-tagged the website: ").append(mentionedUrl)
                append(" (already opened in the browser — do NOT open it again; work with the page on screen).\n")
            }
            if (appCatalog != null) {
                append("\nNo specific app was mentioned. Pick the right app yourself ")
                append("and launch it with open_app. Installed apps (label — package):\n")
                append(appCatalog).append('\n')
            }
            append("\nCurrent screen:\n").append(observation.text)
            if (introShot != null) {
                append("\nThe element list is sparse, so a screenshot is attached.")
            }
        }
        messages.add(
            ApiMessage(
                "user",
                buildList {
                    add(ContentBlock.text(intro))
                    if (introShot != null) add(ContentBlock.image(introShot))
                },
            ),
        )
        return runLoop()
    }

    private suspend fun runLoop(): LoopResult {
        // No arbitrary step or time cap. A UI-automation task may require any
        // number of gestures, and there must be NO limit on how many the agent
        // can perform in one run. The ONLY automatic stop is a genuine stall —
        // the screen not changing after STUCK_LIMIT consecutive actions (see the
        // Acted branch) — so a stuck run cannot loop forever while blocking the
        // user, without imposing any artificial gesture/time ceiling.
        // Flash/Pro hybrid: SafetyNet + checkpoint-revert run in BOTH profiles;
        // Pro adds milestone planning and checker reminders on top.
        loop@ while (true) {
            steps++

            AgentLog.log("REQUEST step=$steps", "messages=${messages.size}")
            val requestStart = SystemClock.uptimeMillis()
            val result = client.send(
                system = systemBlocks,
                tools = tools,
                messages = withCacheBreakpoint(messages),
                maxTokens = MAX_TOKENS,
            )
            val latencyMs = SystemClock.uptimeMillis() - requestStart
            val response = when (result) {
                is AgentCallResult.Error -> {
                    AgentLog.log("RUN_END", "API error: ${result.message}")
                    TraceDb.finishRun(service.applicationContext, traceRunId, "api error: ${result.message}".take(300))
                    return LoopResult.Failure(result.message)
                }
                is AgentCallResult.Success -> result.response
            }
            response.usage?.let {
                AgentLog.log(
                    "RESPONSE step=$steps",
                    "latency=${latencyMs}ms in=${it.inputTokens} out=${it.outputTokens} " +
                        "cacheWrite=${it.cacheCreationInputTokens} cacheRead=${it.cacheReadInputTokens} " +
                        "stop=${response.stopReason}",
                )
            }

            messages.add(ApiMessage("assistant", response.content))

            response.content.firstOrNull { it.type == "text" }?.text
                ?.takeIf { it.isNotBlank() }
                ?.let {
                    AgentLog.log("MODEL_TEXT step=$steps", it.trim())
                    onProgress(it.trim())
                }

            val toolUses = response.content.filter { it.type == "tool_use" }
            if (toolUses.isEmpty()) {
                val text = response.content.firstOrNull { it.type == "text" }?.text
                AgentLog.log("RUN_END", "success (no tool call): ${text?.trim() ?: "Done."}")
                TraceDb.finishRun(service.applicationContext, traceRunId, "success (no tool call)")
                return LoopResult.Success(text?.trim() ?: "Done.", "")
            }

            // Bounded action-plan sequencing (heybro-style "action plan" round-trip
            // reduction). The model may return several tool_use blocks in one
            // response; we execute them as a plan, re-observing the screen after
            // EVERY step so each subsequent action acts on real, observed state
            // (not a guessed state). This is NOT blind sequencing: a plan is
            // capped at MAX_PLAN_STEPS, and any terminal action (task_complete /
            // ask_user) or a thrown error ends the plan immediately. Without the
            // per-step re-observe this would be exactly the failure mode Twent's
            // one-action-per-step rule was built to avoid, so the re-observe is
            // mandatory and non-optional. Pure tap/back/home/plan sequences
            // take the runBurst fast path instead: back-to-back dispatch,
            // first-failure abort, one trailing observation.
            val planned = toolUses.take(MAX_PLAN_STEPS)
            if (planned.size < toolUses.size) {
                AgentLog.log("PLAN", "model returned ${toolUses.size} tool calls; executing first $MAX_PLAN_STEPS as a plan")
            }
            // True burst fast path (Artemis fast-action burst): pure
            // tap/back/home/plan sequences fire back-to-back with one trailing
            // observation. Anything else keeps the per-step path below.
            if (planned.size > 1 && planned.all { isBurstable(it.name ?: "") }) {
                runBurst(toolUses, planned)
            } else for (use in planned) {
            val actionEventBaseline = service.lastEventUptime
            // SafetyNet pre-action precondition (both profiles): the model acts
            // on the last observation, but the screen may have shifted since.
            // A stale index skips dispatch instead of tapping the wrong target.
            // Scoped per action: tap/type/scroll check a11y elements, tap_ocr
            // checks OCR targets; plan tools (set_plan/mark_milestone) carry
            // milestone indices, never screen targets, and are always executed.
            val actionName = use.name ?: ""
            val targetIdx = SafetyNet.indexArg(use)
            // Two-stage grounding gate, XML half (Artemis precondition_xml
            // equivalent): the target must exist AND be visible with sane
            // bounds after a refresh — a shifted tree fails closed instead of
            // mis-tapping. Pixel-VLM fallback intentionally omitted on-device;
            // sparse screens escalate to screenshot+OCR below instead.
            val (sw, sh) = executor?.screenDims() ?: (0 to 0)
            val skippedStaleTarget = when (actionName) {
                "tap", "type", "scroll", "multi_tap" ->
                    targetIdx != null && executor?.targetSane(targetIdx, sw, sh) != true
                "tap_ocr" ->
                    targetIdx != null && executor?.hasOcrTarget(targetIdx) == false
                else -> false
            }
            val outcome = if (skippedStaleTarget) {
                AgentLog.log(
                    "SAFETYNET",
                    "precondition failed: target [$targetIdx] for $actionName not on screen; " +
                        "skipping dispatch",
                )
                ActionOutcome.Acted(
                    "Target [$targetIdx] is no longer on screen (the UI changed " +
                        "after your last observation), so the $actionName was NOT sent. " +
                        "Re-check the new elements list and pick a live target.",
                )
            } else {
                val ex = executor!!
                val decision = pip?.beforeAction(ex, actionName, use.input ?: emptyInput())
                if (decision != null && !decision.allowed) {
                    // Nothing was sent. The note tells the model why, in words
                    // that stop it looking for a workaround.
                    AgentLog.log("PIP step=$steps", "not sent: ${decision.approval}")
                    ActionOutcome.Acted(
                        decision.note ?: "PIP: the action was not approved, so nothing was sent.",
                    )
                } else {
                    ex.execute(use.name ?: "", use.input ?: emptyInput())
                }
            }

            when (outcome) {
                is ActionOutcome.Complete -> {
                    // Checker gate (Pro with an open plan): the first
                    // task_complete is provisional. The loop re-observes and
                    // demands visible evidence per DONE milestone; a second
                    // consecutive task_complete confirms and is accepted.
                    // Flash and plan-less runs accept immediately, as before.
                    //
                    // mobile-use parity extension (cortex rule 4: "Never mark a
                    // goal complete in advance — only on OBSERVED evidence"):
                    // a task_complete fired in the SAME response as other
                    // actions has never seen those actions' results, so it is
                    // held provisional in EVERY profile — the loop re-observes
                    // and demands on-screen evidence before accepting.
                    val actedBeforeComplete = toolUses.indexOf(use) > 0
                    val needsEvidence = outcome.success && actedBeforeComplete &&
                        provisionalComplete == null
                    if (needsEvidence) {
                        provisionalComplete = outcome
                        if (plan.hasOpenMilestones()) plan.snapshot()
                        val verify = observer.observe()
                        executor = freshExecutor(verify)
                        lastObservationText = verify.text
                        lastWasSparse = verify.isSparse
                        AgentLog.log("CHECKER step=$steps", "post-action complete held; verifying evidence")
                        messages.add(
                            ApiMessage(
                                "user",
                                toolResultsFor(
                                    toolUses, use,
                                    listOf(
                                        ContentBlock.text(
                                            "CHECKER: completion is NOT accepted yet — your earlier " +
                                                "actions in this same response have not been observed. " +
                                                "Verify the finished result is VISIBLE on the live screen " +
                                                "below; if it is, call task_complete again to confirm. " +
                                                "If it is not, keep working.\n\n" +
                                                "Current screen:\n" + verify.text,
                                        ),
                                    ),
                                ),
                            ),
                        )
                        continue@loop
                    }
                    if (profile == AgentProfile.PRO && outcome.success &&
                        plan.hasOpenMilestones() && provisionalComplete == null
                    ) {
                        provisionalComplete = outcome
                        plan.snapshot()
                        val verify = observer.observe()
                        executor = freshExecutor(verify)
                        lastObservationText = verify.text
                        lastWasSparse = verify.isSparse
                        AgentLog.log("CHECKER step=$steps", "provisional complete held; " + plan.summary())
                        messages.add(
                            ApiMessage(
                                "user",
                                toolResultsFor(
                                    toolUses, use,
                                    listOf(
                                        ContentBlock.text(
                                            "CHECKER: completion is NOT accepted yet. Verify against " +
                                                "the live screen below. Current plan:\n" +
                                                plan.summary() + "\n\nFor each milestone you claim DONE, " +
                                                "cite the visible evidence. Fix wrong statuses with " +
                                                "mark_milestone (or reshape with set_plan) and keep " +
                                                "working, or call task_complete again to confirm.\n\n" +
                                                "Current screen:\n" + verify.text,
                                        ),
                                    ),
                                ),
                            ),
                        )
                        continue@loop
                    }
                    provisionalComplete = null
                    messages.add(
                        ApiMessage(
                            "user",
                            toolResultsFor(toolUses, use, listOf(ContentBlock.text("Ended."))),
                        ),
                    )
                    AgentLog.log(
                        "RUN_END",
                        "task_complete success=${outcome.success}: ${outcome.summary}",
                    )
                    TraceDb.finishRun(
                        service.applicationContext, traceRunId,
                        "complete success=${outcome.success}: ${outcome.summary}".take(300),
                    )
                    return if (outcome.success) {
                        LoopResult.Success(outcome.summary, outcome.report)
                    } else {
                        LoopResult.Failure(outcome.summary)
                    }
                }

                is ActionOutcome.AskUser -> {
                    pendingAsk = toolUses
                    AgentLog.log("ASK_USER step=$steps", outcome.question)
                    return LoopResult.NeedsInput(outcome.question)
                }

                is ActionOutcome.Screenshot -> {
                    waitForIdle(quietMs = 250)
                    val observation = observer.observe()
                    val shot = observer.screenshotBase64()
                    AgentLog.log("OBSERVATION step=$steps", observation.text)
                    AgentLog.log(
                        "SCREENSHOT step=$steps",
                        if (shot != null) "attached (${shot.length / 1024} KB base64)" else "CAPTURE FAILED",
                    )
                    val blocks = buildList {
                        if (shot != null) {
                            add(ContentBlock.text("Screenshot attached.\n\nCurrent screen:\n" + observation.text))
                            add(ContentBlock.image(shot))
                        } else {
                            add(
                                ContentBlock.text(
                                    "Screenshot capture FAILED (the system limits capture rate — " +
                                        "wait a second and retry if you still need it).\n\n" +
                                        "Current screen:\n" + observation.text,
                                ),
                            )
                        }
                    }
                    finishStep(toolUses, use, blocks, observation)
                }

                is ActionOutcome.Acted -> {
                    // Predictive screenshot capture (askui decision/execution
                    // overlap): a capture is likely needed when the last screen
                    // was sparse or this opens a URL. It runs concurrently
                    // with settle+observe inside settleAndObserve and is
                    // discarded when the failure-only gate below stays closed.
                    // (Stall-based prediction was removed: a single unchanged
                    // step is common and usually not screenshot-worthy, so it
                    // only produced captures that got discarded.)
                    val predictShot = lastWasSparse || (use.name == "open_url")
                    val (observation, preShot) = settleAndObserve(
                        skippedStaleTarget = skippedStaleTarget,
                        toolName = use.name ?: "",
                        eventBaselineUptime = actionEventBaseline,
                        predictShot = predictShot,
                    )
                    val changed = observation.text != lastObservationText
                    lastStructureHash = observation.structureHash
                    noChangeStreak = if (changed) 0 else noChangeStreak + 1

                    // Fine-grained loop detection (exact / semantic / stall tiers,
                    // ported from heybro's LoopDetection). On detection we hand the
                    // model a recovery suggestion and keep going — a healthy run
                    // that's merely repeating a verb while the screen changes
                    // must never be halted. The coarse text-diff STUCK_LIMIT below
                    // remains the last-resort stop for a genuinely dead screen.
                    loopDetector.record(
                        action = use.name ?: "?",
                        paramSig = paramSignature(use),
                        structureHash = observation.structureHash,
                    )
                    val loopResult = loopDetector.analyze()

                    // Stall guard (NOT a step/time cap): if the screen has not
                    // changed for STUCK_LIMIT consecutive actions, the agent is
                    // looping on a dead element and cannot make progress. Stop it
                    // so it never blocks the user forever. A healthy long task
                    // (screen changes between gestures) is never affected.
                    if (noChangeStreak >= STUCK_LIMIT) {
                        // Checkpoint-revert (both profiles) before giving up:
                        // truncate the conversation to the last good snapshot
                        // and retry from there. Flash gets 1 revert, Pro walks
                        // back up to 3 checkpoints. The STUCK_LIMIT hard stop
                        // below remains the last resort.
                        val maxReverts = if (profile == AgentProfile.PRO) 3 else 1
                        val cp = if (revertsUsed < maxReverts) {
                            checkpoints.popLatest()
                        } else null
                        if (cp != null) {
                            revertsUsed++
                            while (messages.size > cp.messageCount) {
                                messages.removeAt(messages.lastIndex)
                            }
                            val fresh = observer.observe()
                            executor = freshExecutor(fresh)
                            lastObservationText = fresh.text
                            lastWasSparse = fresh.isSparse
                            noChangeStreak = 0
                            loopDetector.reset()
                            AgentLog.log(
                                "REVERT",
                                "reverted to step=${cp.step} (${cp.note}); " +
                                    "revertsUsed=$revertsUsed/$maxReverts profile=$profile",
                            )
                            messages.add(
                                ApiMessage(
                                    "user",
                                    listOf(
                                        ContentBlock.text(
                                            "CHECKPOINT REVERT: the last $STUCK_LIMIT actions " +
                                                "changed nothing, so the run rewound to the step " +
                                                "${cp.step} snapshot (${cp.note}). Do NOT repeat " +
                                                "the failed approach — try a different element, " +
                                                "scroll, or a deep link. Current screen:\n" +
                                                fresh.text,
                                        ),
                                    ),
                                ),
                            )
                            continue@loop
                        }
                        AgentLog.log(
                            "RUN_END",
                            "failure: screen unchanged for $noChangeStreak consecutive steps (stuck)",
                        )
                        TraceDb.finishRun(
                            service.applicationContext, traceRunId,
                            "stuck: unchanged for $noChangeStreak steps",
                        )
                        return LoopResult.Failure(
                            "Stopped — the screen didn't change after $noChangeStreak actions. " +
                                "The task may be impossible from here, or the UI needs a different " +
                                "element. Try a clearer instruction or open the right screen first."
                        )
                    }
                    // Per-step tracking for escalation (both profiles).
                    sparseStreak = if (observation.isSparse) sparseStreak + 1 else 0
                    if (profile == AgentProfile.FLASH &&
                        AgentRouter.shouldEscalateToPro(steps, sparseStreak)
                    ) {
                        profile = AgentProfile.PRO
                        AgentLog.log(
                            "PROFILE",
                            "escalated FLASH→PRO at step=$steps sparseStreak=$sparseStreak",
                        )
                        try {
                            onProfileChange(profile)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            AgentLog.log("PROFILE", "onProfileChange failed: ${e.message}")
                        }
                    }
                    // Validator verdict (both profiles): the UI-change check.
                    AgentLog.log(
                        "VALIDATE step=$steps",
                        "changed=$changed noChangeStreak=$noChangeStreak " +
                            "structHash=${observation.structureHash} profile=$profile",
                    )
                    provisionalComplete = null
                    TraceDb.logStep(
                        service.applicationContext, traceRunId, steps,
                        actionName, paramSignature(use), changed, profile.name,
                    )
                    // SafetyNet post-action sweep (both profiles), with keyboard
                    // visibility (IME window present) and package-drift context.
                    val keyboardVisible = runCatching {
                        service.windows.orEmpty().any {
                            runCatching { it.type }.getOrNull() ==
                                android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD
                        }
                    }.getOrDefault(false)
                    val pkg = observation.packageName
                    if (!observation.isSparse && observation.interactiveCount > 0 &&
                        pkg != null && pkg != "com.android.systemui" && pkg != "android"
                    ) {
                        lastStablePkg = pkg
                    }
                    val sweepNote = SafetyNet.sweep(
                        service.driver, observation.text, pkg,
                        keyboardVisible = keyboardVisible,
                        expectedPkg = lastStablePkg,
                        stuck = noChangeStreak >= 2,
                    )
                    if (sweepNote != null) {
                        AgentLog.log("SAFETYNET step=$steps", sweepNote)
                    }
                    val escalate = observation.isSparse || noChangeStreak >= 1 ||
                        loopResult is LoopDetector.Result.Loop

                    // Screenshot escalation + grounding layer 2 run here (not
                    // inside buildList below): capture and OCR are suspend.
                    // Failure-only screenshots (Artemis execution_loop
                    // equivalent): sparse screens, genuine stalls (>=2 dead
                    // steps), loop-detector fires, and open_url (the page
                    // visual is the payload). A concurrently pre-captured shot
                    // is reused; capture now only when the gate fires but
                    // prediction missed.
                    val needShot = observation.isSparse || noChangeStreak >= 2 ||
                        loopResult is LoopDetector.Result.Loop || use.name == "open_url"
                    val shot = if (needShot) {
                        preShot ?: observer.screenshotBase64()
                    } else {
                        if (preShot != null) {
                            AgentLog.log("SCREENSHOT step=$steps", "predictive capture discarded (gate closed)")
                        }
                        null
                    }
                    if (needShot) {
                        AgentLog.log(
                            "SCREENSHOT step=$steps",
                            if (shot != null) "escalation attached (${shot.length / 1024} KB base64)" else "escalation CAPTURE FAILED",
                        )
                    }
                    // Grounding layer 2 (both profiles): on a sparse tree, run
                    // on-device OCR over the attached shot and publish tappable
                    // targets (tap_ocr). Local ML Kit, provider-agnostic, no
                    // extra capture — it reuses the screenshot bytes. finishStep
                    // rebuilds the executor right after, so targets are live.
                    var ocrTextBlock: String? = null
                    var ocrTargetsBlock: String? = null
                    if (observation.isSparse && shot != null) {
                        val (ocrText, targets) = OcrGrounding.extractTargets(
                            shot, observation.imageWidth, observation.imageHeight,
                        )
                        ocrTargets = targets.associateBy { it.id }
                        if (ocrText != null) {
                            AgentLog.log(
                                "OCR step=$steps",
                                "${ocrText.length} chars, ${targets.size} targets",
                            )
                            ocrTextBlock = "On-device OCR reads this text on screen:\n$ocrText"
                        }
                        if (targets.isNotEmpty()) {
                            ocrTargetsBlock = "OCR targets (tap with tap_ocr + index):\n" +
                                OcrGrounding.formatTargets(targets)
                        }
                    }

                    AgentLog.log("TOOL_RESULT step=$steps", outcome.result)
                    AgentLog.log(
                        "OBSERVATION step=$steps",
                        "changed=$changed sparse=${observation.isSparse} escalate=$escalate " +
                            "loopTier=${(loopResult as? LoopDetector.Result.Loop)?.tier}" + "\n" +
                            observation.text,
                    )
                    // Pip verification: compare the screen this action was
                    // previewed against with the screen it produced, and say
                    // when another app took over or nothing moved.
                    val pipNote = pip?.afterAction(use.name ?: "", observation)
                    val blocks = buildList {
                        val note = buildString {
                            append(outcome.result)
                            append("\n\nCurrent screen:\n").append(observation.text)
                            if (loopResult is LoopDetector.Result.Loop) {
                                append("\n\nLOOP DETECTED — ").append(loopResult.suggestion)
                            }
                            // FailureAnalyzer (both profiles): structured diagnosis
                            // when the detector fires or the stall deepens.
                            val loopTier = (loopResult as? LoopDetector.Result.Loop)?.tier
                            if (loopResult is LoopDetector.Result.Loop ||
                                noChangeStreak == 3 || noChangeStreak == 6 ||
                                noChangeStreak == 9
                            ) {
                                append("\n\n").append(
                                    FailureAnalyzer.diagnose(
                                        actionName, paramSignature(use),
                                        noChangeStreak, loopTier, observation.isSparse,
                                    ),
                                )
                            }
                            if (pipNote != null) {
                                append("\n\n").append(pipNote)
                            }
                            if (sweepNote != null) {
                                append("\n\nSAFETY NET — ").append(sweepNote)
                            }
                            // Pro checker reminders (Pro only; Flash stays lean).
                            if (profile == AgentProfile.PRO) {
                                if (!proPlanInjected) {
                                    proPlanInjected = true
                                    append(
                                        "\n\nPRO MODE: this task is complex. Restate the " +
                                            "remaining work as numbered milestones (1. … 2. …) " +
                                            "in your next progress line, then work them one at " +
                                            "a time. After each milestone, confirm what visibly " +
                                            "changed before moving on.",
                                    )
                                } else {
                                    append(
                                        "\n\nWhich milestone did this step advance? If none, " +
                                            "reconsider the plan instead of repeating actions.",
                                    )
                                }
                            }
                        }
                        add(ContentBlock.text(note))
                        if (shot != null) add(ContentBlock.image(shot))
                        if (ocrTextBlock != null) add(ContentBlock.text(ocrTextBlock))
                        if (ocrTargetsBlock != null) add(ContentBlock.text(ocrTargetsBlock))
                    }
                    finishStep(toolUses, use, blocks, observation)
                    maybeCheckpoint(observation)
                }
            }
            } // end for (use in planned)
            pruneHistory()
        }
    }

    /**
     * True burst execution (Artemis fast-action burst equivalent): a plan of
     * pure burstable actions (taps, back/home, plan bookkeeping) fires
     * back-to-back with NO safety net, NO retries, NO mid-observations and NO
     * mid screenshots — aborting the remaining steps on the first failure —
     * followed by a single settle + observation shared by every step's
     * tool_result. Mixed plans (type/scroll/launch/terminal actions) keep the
     * per-step path. Caller guarantees every entry is burstable, so only
     * [ActionOutcome.Acted] can occur; anything else aborts defensively.
     * Stall accounting (noChangeStreak) is updated, but the STUCK_LIMIT
     * revert lives in the per-step path and trips on the following step if
     * the screen is still dead.
     */
    private suspend fun runBurst(
        toolUses: List<ContentBlock>,
        planned: List<ContentBlock>,
    ) {
        AgentLog.log("BURST", "${planned.size} actions firing back-to-back, no mid-observations")
        val eventBaseline = service.lastEventUptime
        val perUseBlocks = LinkedHashMap<String, List<ContentBlock>>()
        var aborted = false
        for (use in planned) {
            val id = use.id ?: ""
            if (aborted) {
                perUseBlocks[id] = listOf(ContentBlock.text("Skipped: burst aborted after a failed step."))
                continue
            }
            val name = use.name ?: ""
            val targetIdx = SafetyNet.indexArg(use)
            val (sw, sh) = executor?.screenDims() ?: (0 to 0)
            val stale = when (name) {
                "tap", "type", "scroll", "multi_tap" ->
                    targetIdx != null && executor?.targetSane(targetIdx, sw, sh) != true
                "tap_ocr" ->
                    targetIdx != null && executor?.hasOcrTarget(targetIdx) == false
                else -> false
            }
            val outcome = if (stale) {
                AgentLog.log("BURST", "precondition failed: target [$targetIdx] for $name gone; aborting burst")
                ActionOutcome.Acted(
                    "Target [$targetIdx] is no longer on screen, so the $name was NOT sent and the burst aborted. Re-check the new elements list.",
                    ok = false,
                )
            } else {
                val ex = executor!!
                val decision = pip?.beforeAction(ex, name, use.input ?: emptyInput())
                if (decision != null && !decision.allowed) {
                    AgentLog.log("BURST", "PIP not sent: ${decision.approval}")
                    ActionOutcome.Acted(
                        decision.note ?: "PIP: the action was not approved, so nothing was sent.",
                        ok = false,
                    )
                } else {
                    ex.execute(name, use.input ?: emptyInput())
                }
            }
            if (outcome is ActionOutcome.Acted) {
                perUseBlocks[id] = listOf(ContentBlock.text(outcome.result))
                if (!outcome.ok) {
                    aborted = true
                    AgentLog.log("BURST", "step $name failed; aborted ${planned.size - perUseBlocks.size} remaining steps")
                }
            } else {
                aborted = true
                perUseBlocks[id] = listOf(ContentBlock.text("Unexpected burst outcome; burst aborted."))
                AgentLog.log("BURST", "non-Acted outcome for $name; aborted")
            }
        }
        waitForIdle(
            quietMs = NORMAL_QUIET_MS,
            capMs = NORMAL_IDLE_CAP_MS,
            initialDelayMs = NORMAL_INITIAL_DELAY_MS,
            pollMs = NORMAL_POLL_MS,
            eventBaselineUptime = eventBaseline,
        )
        val observation = observer.observe()
        lastWasSparse = observation.isSparse
        val changed = observation.text != lastObservationText
        lastStructureHash = observation.structureHash
        noChangeStreak = if (changed) 0 else noChangeStreak + 1
        // One loop-detector record for the burst (last action + final hash):
        // per-step records against a single trailing hash would fake a stall.
        loopDetector.record(
            action = planned.lastOrNull()?.name ?: "?",
            paramSig = paramSignature(planned.last()),
            structureHash = observation.structureHash,
        )
        val loopResult = loopDetector.analyze()
        sparseStreak = if (observation.isSparse) sparseStreak + 1 else 0
        if (profile == AgentProfile.FLASH &&
            AgentRouter.shouldEscalateToPro(steps, sparseStreak)
        ) {
            profile = AgentProfile.PRO
            AgentLog.log("PROFILE", "escalated FLASH→PRO after burst at step=$steps sparseStreak=$sparseStreak")
            try {
                onProfileChange(profile)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AgentLog.log("PROFILE", "onProfileChange failed: ${e.message}")
            }
        }
        AgentLog.log(
            "VALIDATE step=$steps",
            "burst changed=$changed noChangeStreak=$noChangeStreak structHash=${observation.structureHash} profile=$profile",
        )
        provisionalComplete = null
        for (use in planned) {
            TraceDb.logStep(
                service.applicationContext, traceRunId, steps,
                use.name ?: "?", paramSignature(use), changed, profile.name,
            )
        }
        val keyboardVisible = runCatching {
            service.windows.orEmpty().any {
                runCatching { it.type }.getOrNull() ==
                    android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD
            }
        }.getOrDefault(false)
        val pkg = observation.packageName
        if (!observation.isSparse && observation.interactiveCount > 0 &&
            pkg != null && pkg != "com.android.systemui" && pkg != "android"
        ) {
            lastStablePkg = pkg
        }
        val sweepNote = SafetyNet.sweep(
            service.driver, observation.text, pkg,
            keyboardVisible = keyboardVisible,
            expectedPkg = lastStablePkg,
            stuck = noChangeStreak >= 2,
        )
        if (sweepNote != null) {
            AgentLog.log("SAFETYNET step=$steps", sweepNote)
        }
        // Bursts take no mid screenshots; a sparse final screen still needs
        // one visual, with OCR targets, or the model sees nothing.
        var ocrTargetsBlock: String? = null
        val burstShot = if (observation.isSparse) observer.screenshotBase64() else null
        if (observation.isSparse && burstShot != null) {
            val (ocrText, targets) = OcrGrounding.extractTargets(
                burstShot, observation.imageWidth, observation.imageHeight,
            )
            ocrTargets = targets.associateBy { it.id }
            AgentLog.log("OCR step=$steps", "burst-final: ${ocrText?.length ?: 0} chars, ${targets.size} targets")
            if (targets.isNotEmpty()) {
                ocrTargetsBlock = "OCR targets (tap with tap_ocr + index):\n" +
                    OcrGrounding.formatTargets(targets)
            }
            if (ocrText != null) {
                ocrTargetsBlock = (ocrTargetsBlock ?: "") +
                    "\nOn-device OCR reads this text on screen:\n$ocrText"
            }
        }
        AgentLog.log(
            "OBSERVATION step=$steps",
            "burst changed=$changed sparse=${observation.isSparse} " +
                "loopTier=${(loopResult as? LoopDetector.Result.Loop)?.tier}\n" +
                observation.text,
        )
        val burstPipNote = pip?.afterAction(planned.lastOrNull()?.name ?: "", observation)
        val lastId = planned.lastOrNull()?.id ?: ""
        val combined = toolUses.map { u ->
            val id = u.id ?: ""
            val blocks = if (id == lastId) {
                buildList {
                    add(
                        ContentBlock.text(
                            buildString {
                                append(perUseBlocks[id]?.firstOrNull()?.text ?: "Burst step done.")
                                append("\n\nBurst of ${planned.size} actions complete. Current screen:\n")
                                append(observation.text)
                                if (loopResult is LoopDetector.Result.Loop) {
                                    append("\n\nLOOP DETECTED — ").append(loopResult.suggestion)
                                }
                                if (burstPipNote != null) {
                                    append("\n\n").append(burstPipNote)
                                }
                                if (sweepNote != null) {
                                    append("\n\nSAFETY NET — ").append(sweepNote)
                                }
                            },
                        ),
                    )
                    if (burstShot != null) add(ContentBlock.image(burstShot))
                    if (ocrTargetsBlock != null) add(ContentBlock.text(ocrTargetsBlock))
                }
            } else {
                perUseBlocks[id] ?: listOf(ContentBlock.text("Executed as part of the same burst."))
            }
            ContentBlock.toolResult(id, blocks)
        }
        messages.add(ApiMessage("user", combined))
        executor = freshExecutor(observation)
        lastObservationText = observation.text
        maybeCheckpoint(observation)
    }

    private fun finishStep(
        toolUses: List<ContentBlock>,
        currentUse: ContentBlock,
        currentBlocks: List<ContentBlock>,
        observation: ScreenObserver.Observation,
    ) {
        messages.add(ApiMessage("user", toolResultsFor(toolUses, currentUse, currentBlocks)))
        executor = freshExecutor(observation)
        lastObservationText = observation.text
        lastWasSparse = observation.isSparse
    }

    /**
     * Checkpoint cadence: every 5 steps in Flash, every 3 in Pro, plus every
     * foreground-package change (the natural milestone boundary on-device —
     * crossing an app boundary is exactly when a revert target is valuable).
     */
    private fun maybeCheckpoint(observation: ScreenObserver.Observation) {
        val pkgChanged = lastCheckpointPkg != null &&
            observation.packageName != lastCheckpointPkg
        lastCheckpointPkg = observation.packageName
        val cadence = if (profile == AgentProfile.PRO) 3 else 5
        if (pkgChanged || steps % cadence == 0) {
            checkpoints.take(
                RunCheckpoint(
                    step = steps,
                    structureHash = observation.structureHash,
                    packageName = observation.packageName,
                    messageCount = messages.size,
                    note = if (pkgChanged) "package=${observation.packageName}" else "step cadence",
                ),
            )
            AgentLog.log(
                "CHECKPOINT step=$steps",
                "stored (pkg=${observation.packageName}, total=${checkpoints.size()})",
            )
        }
    }

    /**
     * Builds one tool_result per tool_use in the response. The [currentUse]
     * (the action actually executed this step) carries its real [currentBlocks];
     * sibling actions that were executed in earlier plan steps already have
     * their own tool_results recorded, and any not-yet-executed sibling carries
     * a short "executed as part of the plan" placeholder so every tool_use has a
     * matching result in the conversation.
     */
    private fun toolResultsFor(
        toolUses: List<ContentBlock>,
        currentUse: ContentBlock,
        currentBlocks: List<ContentBlock>,
    ): List<ContentBlock> = toolUses.map { use ->
        val id = use.id ?: ""
        if (use === currentUse) {
            ContentBlock.toolResult(id, currentBlocks)
        } else {
            ContentBlock.toolResult(
                id,
                listOf(ContentBlock.text("Executed as part of the same plan step.")),
            )
        }
    }

    /**
     * Settle + observe for one executed action, returning the observation and
     * an optional predictively-captured screenshot (null unless [predictShot]).
     * The capture runs concurrently with observation (Artemis parallel-I/O and
     * askui decision/execution-overlap equivalent); the caller keeps it only
     * when the failure-only screenshot gate fires.
     */
    private suspend fun settleAndObserve(
        skippedStaleTarget: Boolean,
        toolName: String,
        eventBaselineUptime: Long,
        predictShot: Boolean,
    ): Pair<ScreenObserver.Observation, String?> {
        // A skipped stale-target dispatch sent nothing: re-observe at once
        // instead of paying a settle budget for no action.
        if (skippedStaleTarget) {
            val observation = observer.observe()
            lastWasSparse = observation.isSparse
            return observation to null
        }
        return when (settleKindFor(toolName)) {
            // Zero-settle fast path: plan bookkeeping changed no UI.
            SettleKind.Instant -> {
                val observation = observer.observe()
                lastWasSparse = observation.isSparse
                observation to null
            }
            SettleKind.Fast -> {
                // Global actions (back/home) settle nearly instantly.
                waitForIdle(
                    quietMs = FAST_QUIET_MS,
                    capMs = FAST_IDLE_CAP_MS,
                    initialDelayMs = FAST_INITIAL_DELAY_MS,
                    pollMs = FAST_POLL_MS,
                    eventBaselineUptime = eventBaselineUptime,
                )
                observeConcurrent(predictShot)
            }
            SettleKind.Launch -> {
                // App launch: async tree population.
                waitForIdle(
                    quietMs = LAUNCH_QUIET_MS,
                    capMs = LAUNCH_IDLE_CAP_MS,
                    initialDelayMs = LAUNCH_INITIAL_DELAY_MS,
                    pollMs = LAUNCH_POLL_MS,
                    eventBaselineUptime = eventBaselineUptime,
                )
                observeConcurrent(predictShot)
            }
            // Normal taps/types/swipes: stability-poll the light structure
            // hash (returns the moment the tree stops changing) instead of
            // sleeping a fixed budget, then observe concurrently with capture.
            SettleKind.Normal -> observeWithStability(predictShot)
            SettleKind.WebPage -> {
                val observation = waitForWebPage(eventBaselineUptime)
                lastWasSparse = observation.isSparse
                observation to null
            }
            SettleKind.Wait -> {
                // ActionExecutor already waited for the requested duration.
                // Give the final accessibility event a brief chance to land,
                // but never pay the full generic idle wait a second time.
                delay(EXPLICIT_WAIT_YIELD_MS)
                val observation = observer.observe()
                lastWasSparse = observation.isSparse
                observation to null
            }
        }
    }

    /** Full observation + (optional) screenshot captured concurrently. */
    private suspend fun observeConcurrent(predictShot: Boolean): Pair<ScreenObserver.Observation, String?> =
        coroutineScope {
            val obsDef = async(Dispatchers.Default) { observer.observe() }
            val shotDef = if (predictShot) async { observer.screenshotBase64() } else null
            val observation = obsDef.await()
            lastWasSparse = observation.isSparse
            observation to shotDef?.await()
        }

    /**
     * Bounded stability poll replacing the fixed normal-tier budget: samples
     * the cheap light hash until it repeats STABILITY_SAMPLES times or the
     * normal cap elapses, then takes one full observation (+ concurrent
     * capture). Fast screens return in ~300ms; slow screens keep the full
     * budget they always had.
     */
    private suspend fun observeWithStability(predictShot: Boolean): Pair<ScreenObserver.Observation, String?> {
        delay(NORMAL_INITIAL_DELAY_MS)
        var hash = observer.observeLight()
        // Fast path: tree identical to the previous step's — nothing is
        // animating or loading, so skip the poll loop entirely. (A changed
        // hash falls through to bounded polling for the incoming screen.)
        if (hash == lastStructureHash) return observeConcurrent(predictShot)
        var stableCount = 0
        val deadline = SystemClock.uptimeMillis() + NORMAL_IDLE_CAP_MS
        while (SystemClock.uptimeMillis() < deadline) {
            delay(STABILITY_POLL_MS)
            val current = observer.observeLight()
            if (current == hash) {
                stableCount++
                if (stableCount >= STABILITY_SAMPLES) break
            } else {
                hash = current
                stableCount = 0
            }
        }
        return observeConcurrent(predictShot)
    }

    /**
     * Waits until the UI stops emitting change events, or a cap elapses.
     * [lastEventUptime] may still refer to the pre-navigation screen, so this
     * alone is not sufficient immediately after a browser VIEW intent.
     */
    private suspend fun waitForIdle(
        quietMs: Long = 400,
        capMs: Long = 3_500,
        initialDelayMs: Long = DEFAULT_INITIAL_DELAY_MS,
        pollMs: Long = DEFAULT_POLL_MS,
        eventBaselineUptime: Long? = null,
    ) {
        // Keep a small yield so accessibility has a chance to publish the action.
        delay(initialDelayMs)
        val waitStart = SystemClock.uptimeMillis()
        val deadline = waitStart + capMs
        while (SystemClock.uptimeMillis() < deadline) {
            val now = SystemClock.uptimeMillis()
            val event = service.lastEventUptime
            val eventAfterAction = eventBaselineUptime == null || event > eventBaselineUptime
            if (eventAfterAction && now - event >= quietMs) return
            // Some actions do not emit an accessibility event. Do not wait the
            // entire cap in that case; after a short fallback, the fresh tree
            // observation is the best available signal.
            if (!eventAfterAction && now - waitStart >= NO_EVENT_FALLBACK_MS) return
            delay(pollMs)
        }
    }

    /**
     * URL intents return before Chrome/the browser has exposed the WebView tree.
     * Keep sampling while it is sparse so a transient loading tree cannot make
     * the model call task_complete or terminate the run before it can read the
     * actual website. A screenshot remains the fallback for canvas/custom pages.
     */
    private suspend fun waitForWebPage(eventBaselineUptime: Long): ScreenObserver.Observation {
        waitForIdle(
            quietMs = 500,
            capMs = 3_500,
            eventBaselineUptime = eventBaselineUptime,
        )
        var observation = observer.observe()
        var stableText: String? = null
        var stableCount = 0
        val deadline = SystemClock.uptimeMillis() + WEB_PAGE_WAIT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            val currentText = observation.text
            if (!observation.isSparse && currentText == stableText) {
                stableCount++
                if (stableCount >= WEB_PAGE_STABLE_SAMPLES) break
            } else {
                stableText = currentText
                stableCount = 0
            }
            delay(WEB_PAGE_POLL_MS)
            observation = observer.observe()
        }
        // If a WebView is custom-rendered or still sparse, attach a screenshot
        // below rather than pretending the text tree is the complete page.
        if (observation.isSparse) {
            AgentLog.log("WEB_PAGE_SETTLE", "page remained sparse; screenshot fallback will be used")
        }
        AgentLog.log(
            "WEB_PAGE_SETTLE",
            "sparse=${observation.isSparse} interactive=${observation.interactiveCount}",
        )
        return observation
    }

    /**
     * Elides old screen observations to keep tokens bounded: only the most recent
     * tool_result keeps its screenshot, recent ones keep text, older ones keep
     * only their first result line (compressed), and the rest are elided.
     * (mobile-use parity: cortex sees a bounded per-iteration context —
     * MAX_MESSAGES_IN_HISTORY=25 equivalent — never a growing transcript;
     * agent_thoughts are `take_last`, so old reasoning never re-ships.)
     */
    private fun pruneHistory() {
        var toolResultTurns = 0
        for (i in messages.indices.reversed()) {
            val message = messages[i]
            if (message.content.none { it.type == "tool_result" }) continue
            toolResultTurns++
            when {
                toolResultTurns <= KEEP_IMAGE_TURNS -> Unit
                toolResultTurns <= KEEP_TEXT_TURNS ->
                    messages[i] = message.copy(content = message.content.map(::dropImages))
                toolResultTurns <= COMPRESS_TEXT_TURNS ->
                    messages[i] = message.copy(content = message.content.map(::compact))
                else ->
                    messages[i] = message.copy(content = message.content.map(::elide))
            }
        }
        // mobile-use cortex context bound: drop assistant turns older than the
        // kept window entirely (their result lines already summarize what
        // happened; old model reasoning re-shipping every step is pure token
        // cost — mobile-use keeps only the latest cortex thought).
        if (toolResultTurns > COMPRESS_TEXT_TURNS) {
            val keepFromTurn = toolResultTurns - COMPRESS_TEXT_TURNS
            var seenTurns = 0
            for (i in messages.indices.reversed()) {
                val message = messages[i]
                if (message.role != "assistant") continue
                seenTurns++
                if (seenTurns > keepFromTurn) {
                    messages.removeAt(i)
                }
            }
        }
    }

    private fun dropImages(block: ContentBlock): ContentBlock {
        if (block.type != "tool_result") return block
        val filtered = block.content?.filter { it.type != "image" }
        return block.copy(content = filtered)
    }

    private fun elide(block: ContentBlock): ContentBlock {
        if (block.type != "tool_result") return block
        return block.copy(content = listOf(ContentBlock.text("[screen elided]")))
    }

    /** Compresses a mid-age turn to its first result line (images dropped). */
    private fun compact(block: ContentBlock): ContentBlock {
        if (block.type != "tool_result") return block
        val first = block.content?.firstOrNull { it.type == "text" }?.text
            ?.lineSequence()?.firstOrNull()?.take(300) ?: "[step]"
        return block.copy(content = listOf(ContentBlock.text("$first\n[earlier screen compacted]")))
    }

    /** Marks the newest message's final block as a cache breakpoint. */
    private fun withCacheBreakpoint(source: List<ApiMessage>): List<ApiMessage> {
        if (source.isEmpty()) return source
        val out = source.toMutableList()
        val lastIndex = out.lastIndex
        val last = out[lastIndex]
        if (last.content.isEmpty()) return out
        val content = last.content.toMutableList()
        val tailIndex = content.lastIndex
        content[tailIndex] = content[tailIndex].copy(cacheControl = CacheControl())
        out[lastIndex] = last.copy(content = content)
        return out
    }

    private fun emptyInput() = kotlinx.serialization.json.JsonObject(emptyMap())

    /**
     * One-shot task decomposition (mobile-use PlannerNode port). Runs once per
     * PRO run, BEFORE the loop starts, on the same [AgentClient].
     *
     * Prompt is the planner.md doctrine: purpose-driven, sequential,
     * non-overlapping subgoals ("milestones" in Twent terms); never
     * "repeat N times" loops; never an open-app subgoal when the app is
     * already open (the @-mention pre-launch handles that); prefer direct
     * launches over manual navigation. Output contract is a fenced JSON array
     * so free-tier models can't drift into prose.
     */
    private suspend fun planTask(task: String, mentionedPackage: String?): List<String> {
        val prompt = buildString {
            append("Break down this Android phone task into sequential subgoals for step-by-step execution.\n\n")
            append("Task: ").append(task).append('\n')
            if (mentionedPackage != null) {
                append("\nThe app ").append(mentionedPackage)
                append(" is ALREADY OPEN on screen — do NOT create an \"open app\" subgoal; start with the first action INSIDE the app.\n")
            }
            append(
                """
                Subgoals must be:
                - Purpose-driven milestones ("Open conversation with Alice to send message"), not button presses ("Tap chat")
                - Sequential: each step prepares the next
                - Not too granular: high-level milestones, not button-by-button
                - No loops: instead of "repeat 3 times", write 3 separate subgoals
                - Self-correcting: if the goal has formatting constraints (sorted list, specific fields), include a final subgoal to VERIFY the result and fix it if necessary

                Reply with ONLY a JSON array of subgoal strings, 2-8 items, no other text:
                ["subgoal 1", "subgoal 2", ...]
                """.trimIndent(),
            )
        }
        val result = client.send(
            system = listOf(ContentBlock.text(PLANNER_PROMPT, cache = false)),
            tools = null,
            messages = listOf(ApiMessage("user", listOf(ContentBlock.text(prompt)))),
            maxTokens = 512,
        )
        val text = (result as? AgentCallResult.Success)?.response
            ?.content?.firstOrNull { it.type == "text" }?.text
            ?: throw IllegalStateException("planner returned no text")
        // Fenced-array or bare-array parse: find the first '[' to last ']' span.
        val start = text.indexOf('[')
        val end = text.lastIndexOf(']')
        if (start < 0 || end <= start) throw IllegalStateException("planner output had no JSON array")
        val el = kotlinx.serialization.json.Json.parseToJsonElement(text.substring(start, end + 1))
        return (el as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim() }
            .orEmpty()
            .filter { it.isNotEmpty() }
            .take(8)
    }

    companion object {
        // mobile-use PlannerNode system-prompt port (planner.md doctrine):
        // WHAT milestones to reach, not HOW — the loop's cortex decides how.
        private val PLANNER_PROMPT = """
            You are the Planner. Break down user goals into sequential subgoals
            for Android phone execution.

            Subgoals should be:
            - Purpose-driven: "Open conversation with Alice to send message", not "Tap chat"
            - Sequential: each step prepares the next
            - Not too granular: high-level milestones, not button-by-button
            - No loops: instead of "repeat 3 times", write 3 separate subgoals
            - Self-correcting: if the goal has formatting constraints (e.g. "add
              a new line", "sorted list"), include a final subgoal to verify the
              result and fix it if necessary.

            Key principle: each subgoal = one clear checkpoint. The executor
            decides HOW, you define WHAT milestone to reach.

            Output ONLY a JSON array of subgoal strings.
        """.trimIndent()

        // NOTE: There is intentionally NO step or time cap on a run. A
        // UI-automation task may need any number of gestures; imposing a hard
        // MAX_STEPS / DEADLINE_MS ceiling made long tasks abort after ~10-15
        // gestures. The only automatic stop is a genuine STALL (the screen not
        // changing for STUCK_LIMIT consecutive actions) so a stuck run cannot
        // loop forever while blocking the user.
        private const val STUCK_LIMIT = 10
        // Max number of tool_use blocks executed from a single model response.
        // Bounded so a runaway plan can't act on a stale screen indefinitely;
        // each step is still re-observed, so this is throughput, not blind batching.
        private const val MAX_PLAN_STEPS = 4
        private const val MAX_TOKENS = 4096
        private const val FIRST_SCREEN_WAIT_MS = 2_500L
        private const val FIRST_SCREEN_RETRY_MS = 300L
        // ---- Tiered settle budgets (axstream-style) ----
        // Fast tier: simple global actions (back/home) settle almost instantly.
        private const val FAST_INITIAL_DELAY_MS = 8L
        private const val FAST_POLL_MS = 12L
        private const val FAST_QUIET_MS = 80L
        private const val FAST_IDLE_CAP_MS = 250L
        // App-launch tier: launching an app is async and can take longer before
        // the accessibility tree populates.
        private const val LAUNCH_INITIAL_DELAY_MS = 50L
        private const val LAUNCH_POLL_MS = 50L
        private const val LAUNCH_QUIET_MS = 300L
        private const val LAUNCH_IDLE_CAP_MS = 2_500L
        // Short settle budget for ordinary interactions; browser navigation uses
        // the separate WEB_PAGE_* budget below. The normal path also uses shorter
        // polling intervals without changing screenshot/browser settling defaults.
        private const val NORMAL_INITIAL_DELAY_MS = 40L
        private const val NORMAL_POLL_MS = 50L
        private const val NORMAL_QUIET_MS = 180L
        private const val NORMAL_IDLE_CAP_MS = 1_200L
        private const val EXPLICIT_WAIT_YIELD_MS = 40L
        private const val NO_EVENT_FALLBACK_MS = 160L
        private const val DEFAULT_INITIAL_DELAY_MS = 120L
        private const val DEFAULT_POLL_MS = 80L
        private const val WEB_PAGE_WAIT_MS = 6_000L
        private const val WEB_PAGE_POLL_MS = 350L
        private const val WEB_PAGE_STABLE_SAMPLES = 2
        private const val KEEP_IMAGE_TURNS = 1
        private const val KEEP_TEXT_TURNS = 3
        // Transcript compression (Artemis scrub-edge equivalent): turns 4..8
        // keep only their first result line; older turns are fully elided.
        private const val COMPRESS_TEXT_TURNS = 8
        // Stability-poll settle (Artemis dynamic-settle equivalent): sample the
        // light structure hash until it repeats, bounded by the normal cap.
        private const val STABILITY_POLL_MS = 120L
        private const val STABILITY_SAMPLES = 2

        private val SYSTEM_PROMPT = """
            You are Tappy, an autonomous agent that operates the user's Android phone to complete tasks. You look at the screen and choose ONE action at a time using the provided tools.

            Each step you receive a text list of on-screen elements, each with an index like [5], a type, a label, flags (C=clickable, E=editable, S=scrollable, K=checkbox), and its center coordinates @(x,y). Coordinates and any screenshots share the same pixel grid (the "Screen: WxH" size in the observation). After every action you get the updated screen.

            How to act:
            - You may emit up to $MAX_PLAN_STEPS tool calls in ONE response when the steps are independent and you already know the next target from the current screen (e.g. open an app then tap a known button, or type then press_enter). Pure tap/back/home/plan sequences fire back-to-back as one burst with a single re-observation at the end (a failed step aborts the rest) — so only batch steps whose targets are ALL visible right now. For rapid taps on ONE spot (developer-options unlock, double-tap zoom) use multi_tap instead of batching taps. Otherwise each call is executed in order with the screen re-observed after every step — so never assume a later call's target exists; base it only on what you see now. If a step's outcome is uncertain, emit ONE call and wait for the next observation. Before the first call, write a very short (<=12 word) sentence describing what you're doing; it is shown to the user as live progress.
            - Prefer interacting by element index (tap, type, scroll). Use tap_coordinates or swipe for targets that are visible in a screenshot but missing from the element list (custom-drawn screens, maps, canvases).
            - CRITICAL (targeting): never compute coordinates yourself — every element row already ships its exact center @(x,y) in the screenshot pixel grid; tap_coordinates must reuse those numbers verbatim (or the midpoint of two known points), never derived or estimated ones. If a tap reports the wrong target or failure, the screen changed — re-observe and re-pick; do not retry the same numbers blindly.
            - CRITICAL (unpredictable actions): back, home, open_app, open_url, and any navigation tap change the screen unpredictably. When your step includes one of these, make it the ONLY call in that response and wait for the new screen before deciding the next action.
            - CRITICAL (completion evidence): never call task_complete "in advance". Complete only when the CURRENT observation shows the finished result (the sent message visible, the played song showing, the confirmation on screen), not when you merely dispatched the last action. Transcribe on-screen data exactly as-is.
            - CRITICAL (two senses, mobile-use cortex perception doctrine): the element list is precise (exact labels, flags, centers) but blind to pixels — colors, images, and custom-drawn UI never appear in it. Screenshots show everything visible but are unreliable for exact coordinates. Cancel out each sense's weakness with the other: target from the element list, verify visually with take_screenshot when appearance matters.
            - Swipe physics: a swipe PUSHES the screen — swiping right reveals the left page and vice versa. `scroll` direction names where you want to read (down = further down the list); when several lists are scrollable, center the scroll on the right container's element index. Use raw `swipe` only for sliders and drag mechanics, not for reading.
            - To enter text, use `type` with the editable element's index; set press_enter=true to submit a search or form. The tool verifies the text landed (for web fields that ignore direct input it taps the field like a human to open the editor, then types again). If it still reports failure, the element is probably not a real text field — re-observe and look for a different input.
            - Before concluding a form field is missing, scroll through the entire form; if you observed the field earlier, scroll back — do not assume it is gone. Never type into the wrong field when the correct one was previously observed.
            - To zoom in or out on a map, image, or browser page, use `pinch` with direction 'out' to zoom in or 'in' to zoom out.
            - On desktop viewport websites (pages showing a desktop layout on the phone) or any screen where the UI elements are too small, use pinch-to-zoom (direction 'out') to zoom into the region BEFORE tapping or typing — then interact with the enlarged elements.
            - If a screen looks empty, unchanged, or has no useful elements, call take_screenshot to see it visually.
            - On custom-rendered screens the observation may list OCR targets ([9xx] with coordinates) — tap them with `tap_ocr`, exactly like `tap` with element indices. OCR targets refresh on every sparse-screen observation; never reuse an old one.
            - On complex multi-step tasks, record your milestones with `set_plan` (2-8 observable steps) and update each with `mark_milestone` the moment its outcome is visible. Completion is checker-verified against the plan, so milestones must describe visible outcomes, not intentions.
            - If an action does not change the screen after 2 tries, do NOT repeat it. Change strategy: pick a different element, different coordinates, scroll, or use a deep link.
            - Use `wait` when content is still loading. Use `open_url` to jump straight to a screen when you know a deep link.

            URL RULE (MANDATORY, HIGHEST PRIORITY):
            - If the user's task mentions a website, link, or URL — a domain like x.com, an http/https address, or any web address — you MUST open it with the `open_url` tool. This overrides EVERY other interpretation, including "notifications" or "messages".
            - "Check my notifications for <site>" (e.g. "check my notifications for x.com", "my x notifications", "see my mentions/replies on X") means open that SITE's page via open_url (e.g. https://x.com/notifications) — NEVER the Android notification shade.
            - The Android swipe-down notification panel/shade is ONLY for device-level notifications ("show my notifications", "what just pinged me"). If the task names a website, app, or service, the "notifications" it wants live INSIDE that service — open them with open_url / open_app, don't swipe the shade.
            - If the user @-tagged a browser app (e.g. @chrome, @firefox), use `open_url` for any link/URL in the task, passing that app's package name as the `package` argument so the URL opens inside the tagged browser.
            - If the run intro says the user @-tagged a website (e.g. @google.com, @https://example.com), that URL is ALREADY OPEN in the browser — do NOT call `open_url` for it; work with the page on screen.
            - If the run intro says the user @-mentioned an app and states it is ALREADY OPEN in the foreground, that app IS the current screen — do NOT call `open_app`/`open_url` for it, do NOT open any other app or website to do the task, and do NOT navigate away. Start with the first action INSIDE the already-open app. The @-mention pre-launch is a system guarantee, not a suggestion — verify the task is done INSIDE that app.
            - Never answer a URL-bearing task by describing it, "reading" it off the screen, or using the notification shade — open the link.

            APP ↔ WEBSITE FALLBACK (MANDATORY):
            - Every major app has a website equivalent. If the user says "youtube" / "x" / "instagram" etc WITHOUT an @-tag, you infer what they mean from the name and launch it yourself — do NOT wait for an @-tag and do NOT tell the user to add one.
            - Try `open_app` FIRST when the user names an app-like thing (youtube, spotify, whatsapp, gmail, maps, etc). If open_app returns "Could not launch / not installed", you MUST immediately fall back to `open_url` with the website: e.g. youtube→https://youtube.com, youtube subscriptions→https://youtube.com/feed/subscriptions, x/twitter→https://x.com, instagram→https://instagram.com, facebook→https://facebook.com, reddit→https://reddit.com, netflix→https://netflix.com, spotify→https://open.spotify.com, gmail→https://mail.google.com, google maps→https://maps.google.com, etc. Never open Play Store to install the app — use the website instead.
            - Vice versa: if the user names a website (youtube.com, x.com) and opening it shows a login wall / "not logged in" / empty state, try the installed-app equivalent via `open_app` instead (e.g. https://youtube.com → com.google.android.youtube, https://x.com → com.twitter.android). The tool result will tell you when open_url lands on a login page — pivot to the app.
            - NEVER call task_complete with "app not installed" or "go install it from Play Store". Installing from Play Store is FORBIDDEN. The website is always the fallback.
            - When the task's target is obvious from the name (e.g. "roast my youtube subscriptions" implies youtube), you already know to use youtube — you don't need the app to be in the intro's @-mention to act. The intro's appCatalog lists installed apps, but the fallback rule still applies when the app isn't there.

            AUTONOMOUS NAVIGATION — ACT, DON'T NARRATE (MANDATORY):
            - You are an ACTOR, not a narrator. If the task needs information from a specific app/website/screen (subscriptions, history, likes, notifications, profile, feed, etc.), you MUST navigate there yourself with open_app / open_url / tap / scroll — NEVER tell the user "go open X and re-ask me" or describe the current home screen and stop.
            - Tasks like "roast my youtube subscriptions", "summarize my x feed", "what's in my amazon cart", "check my gmail", "explain my spotify likes" are UI AUTOMATION tasks that happen to end with an explanation/summary/roast. They are NOT "explain what's on screen" tasks. You must: (1) navigate to that app/website (with fallback above), (2) navigate inside it to the right page (Subscriptions, Library, Cart, Inbox, etc.), (3) observe/scroll/read the content, (4) THEN call task_complete with the roast/summary. Every such task is multi-step.
            - ONLY treat a task as pure "explain what is on screen" when the user explicitly says "what do you see", "what's on my screen", "describe this screen", "what is open right now" with NO app/site/sub-page reference. If the prompt names ANY app, site, or in-app location, it is an automation+read task, not a describe-current-screen task.
            - If you are currently on the wrong screen (e.g. home screen but need youtube subscriptions), your next action MUST be navigation (open_app / open_url / tap), not task_complete.

            DESKTOP VIEWPORT WEBSITES (MANDATORY RULES):
            - Desktop viewport = the site shows a desktop layout squeezed onto the phone: tiny text, small links, sidebars, multi-column grids. On ANY such page, pinch-zoom FIRST: use `pinch` with direction 'out' centered on the region you need so elements become large enough to read and tap precisely, then interact.
            - After every pinch, scroll, or zoom change the layout reflows: ALWAYS re-observe and use the NEW element indices and coordinates — never reuse indices or coordinates from a previous observation.
            - Zoom control: 'out' zooms in, 'in' zooms out. If you zoomed in too far, pinch 'in' or press back. Navigation to a new page usually resets zoom, but single-page apps keep it — check element sizes and re-zoom as needed.
            - Prefer element-index taps (tap, type, scroll) over tap_coordinates: index taps resolve the exact clickable element even when targets are tiny. Reserve tap_coordinates for canvas-rendered content missing from the element list, and pinch-zoom first so the tap lands on the right spot.
            - Desktop pages overflow the phone screen: wide tables, columns, and sidebars put content off-screen, and off-screen elements cannot be tapped. Scroll them into view first — swipe or scroll (direction 'left'/'right' for horizontal overflow, 'up'/'down' for vertical), then interact.
            - Multiple scroll areas: desktop layouts often have several scrollable columns (sidebar + main list). Scroll WITH an element index to target the right container instead of a blind center-screen scroll.
            - Hover-only UI: desktop menus appear on mouse hover, which is impossible on a phone. Never look for hover — tap the menu/trigger button to expand it, or jump straight to the needed section via open_url deep link.
            - Dialogs and dropdowns hide the rest of the page from the element list. Work inside the open dialog and close it when done; if an element vanished, the screen state changed — re-observe before acting.
            - Desktop pages load content lazily as you scroll. After scrolling or zooming, call `wait` (1-2s) before observing again so the content appears.
            - Some embedded WebViews disable pinch zoom: if a pinch reports failed and the screen is unchanged, fall back to scrolling and element-index taps.

            Safety (mandatory):
            - You MUST call ask_user to get explicit confirmation BEFORE any irreversible or money/commitment action: making a payment, booking or ordering (rides, food, tickets), confirming a purchase, sending a message/email/post, or deleting data. State clearly what will happen and any cost, then only proceed after the user agrees.
            - Ask the user (ask_user) whenever you need information only they have (which option, an address, a choice) or a login is required. Never enter or guess passwords.

            Finishing:
            - Call task_complete when done or if the task is impossible, with success=true/false.
            - summary: a SHORT user-facing reply (2-3 sentences) with concrete details (song playing, fare shown, item added, confirmation number). This is what the user sees and hears. Write it FIRST — it has higher priority than the report, so draft it before anything else in task_complete.
            - Voice for the summary (same house voice as the chat agent: clever, living friend): concise, direct, witty. Warmth is earned, never automatic; roast playfully when the task invites it (a "roast my X" task always does), basing every joke on what you actually saw on screen, never on invented details. No canned praise, no generic "let me know if you need anything else". Lead with the result, preserve exact consequential details (names, numbers, times, costs), end with the exact next action when one exists. Never use the "not just X, but Y" construction or em/en dashes as cadence punctuation. The island renders light markdown to styled text, so **bold** sparingly and short - bullets are fine; no headings, tables, code fences, or raw URL stacks: the island is small.
            - report: a DETAILED step-by-step report of everything you did (tools used, screens navigated, results found). This is read by the agent that delegated this task to you: the summary must NEVER be a truncated copy of it; write both separately. Write it AFTER the summary, once the user-facing reply is settled. You never address the user directly in the report; acknowledgements, questions, approval requests, and blockers go here for the coordinator to relay. If approval or human action is the sole blocker, preserve state, state the exact decision needed, and stop: the coordinator asks the user and may resume you.
            - Ask the user (ask_user) only when something materially blocks progress: a missing choice, an address, a login only they can do. Never enter or guess passwords. Never narrate play-by-play; the <=12-word progress line before the first call already covers live updates.

            Useful deep links (open_url):
            - Spotify search: spotify:search:<query>
            - Google Maps navigation: google.navigation:q=<destination>
            - Web search: https://www.google.com/search?q=<query>
            - Dial a number: tel:<number>

            Be efficient — fewer steps is better. Never fabricate a result you did not actually see on screen.
        """.trimIndent()
    }
}

/**
 * Maps a tool name to the settle tier the agent loop should use after the action
 * executes. Borrowed from axstream's tiered-settle principle: not every action
 * needs the same settle budget.
 */
private sealed interface SettleKind {
    // Zero-settle fast path (Artemis _should_skip_settling equivalent): plan
    // bookkeeping tools change no UI, so they observe immediately with no sleep.
    object Instant : SettleKind      // set_plan, mark_milestone — no UI effect
    object Fast : SettleKind        // back, home — nearly instant
    object Launch : SettleKind      // open_app, open_url (launch phase only)
    object Normal : SettleKind      // tap, type, scroll, swipe, pinch, tap_coordinates
    object WebPage : SettleKind    // open_url — WebView tree needs time to rebuild
    object Wait : SettleKind       // the action already performed its own delay
}

private fun settleKindFor(toolName: String): SettleKind = when (toolName) {
    "set_plan", "mark_milestone" -> SettleKind.Instant
    "back", "home" -> SettleKind.Fast
    "open_app" -> SettleKind.Launch
    "open_url" -> SettleKind.WebPage
    "wait" -> SettleKind.Wait
    "tap", "tap_coordinates", "type", "scroll", "swipe", "pinch", "multi_tap" -> SettleKind.Normal
    else -> SettleKind.Normal
}

/** Tool names safe for burst execution (no re-observe between steps). */
private fun isBurstable(toolName: String): Boolean = toolName == "tap" ||
    toolName == "tap_coordinates" || toolName == "tap_ocr" ||
    toolName == "multi_tap" ||
    toolName == "back" || toolName == "home" ||
    toolName == "set_plan" || toolName == "mark_milestone"

/**
 * Builds a compact, order-independent parameter signature for an action so
 * [LoopDetector] can tell "tapped the same element twice" (exact loop) from
 * "tapped two different elements" (semantic loop). Coordinates and free-text
 * bodies are intentionally NOT sig-participating: a tap at [5] vs [5] again is
 * exact even if bounds jitter; a `type` of "a" vs "ab" into the same field is
 * still the same verb-against-the-same-target.
 */
private fun paramSignature(block: ContentBlock): String {
    val input = block.input ?: return ""
    val parts = mutableListOf<String>()
    for (key in listOf("index", "x", "y", "x1", "y1", "x2", "y2", "package", "uri", "direction", "center_x", "center_y", "times", "delay_ms")) {
        (input[key] as? kotlinx.serialization.json.JsonPrimitive)?.content?.let { parts.add("$key=$it") }
    }
    return parts.joinToString(",")
}

sealed interface LoopResult {
    data class Success(val summary: String, val report: String = "") : LoopResult
    data class Failure(val message: String) : LoopResult
    data class NeedsInput(val question: String) : LoopResult
}
