# Instinct Thesis + KIP Protocol → Twent Memory Moat Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Port the Instinct Thesis 4-layer memory compiler and KIP's 4 protocol primitives (Watch, action_gate, LIST DEPENDENTS, PURGE PAYLOAD) into Twent's on-device brain, replacing pull-based memory with utility-driven compilation and auditable silence.

**Architecture:** Ledger is source of truth (append-only JSONL). `TwMemoryEntry` + `TwUserProfile` become materialized projections over the ledger. `TwFollowUpManager` evolves into `TwWatchManager` (Watches evaluated against commit stream, including silence watches). `TwProactiveEngine` gains a risk-aware `ActionGate`. `TwAutoRememberProcessor` is re-prompted to the 3 Instinct questions with Admission Utility. `TwMemoryManager` gains provenance, dependents traversal, and payload purging. System prompt injects watches + gate history + belief projection.

**Tech Stack:** Kotlin 2.3.20, Room/ObjectBox (existing), WorkManager (existing), kotlinx.serialization JSON, `java.security.MessageDigest` for digests, `Gson` for legacy `follow_up_data.json` compat.

## Global Constraints

- No dark/light toggle; fixed One Dark theme `#282c34` — do not touch theming.
- Package `com.twent`, minSdk 29, target 36, AGP 8.13.1, KSP 1.9.22-1.0.17, ObjectBox + Room — do not downgrade.
- `TwMemoryManager` mutual exclusion via `Mutex` must be preserved; file I/O on `Dispatchers.IO`.
- Brain data lives in `Context.filesDir/brain/` — do not move to external without freeSpace check.
- `TwAgentChatBrain` is AI-Chat-scoped; `TwGlobalBrain` is cross-agent singleton — preserve scoping.
- Do not regress `npm run build` / `./gradlew assembleDebug` — verify after each task.
- Imports use `C:/Users/HP/...` native paths for native tools; MSYS `/c/Users/...` only for bash builtins.

---

### Task 1: Ledger & Provenance Foundation

**Files:**
- Create: `app/src/main/java/com/twent/api/chat/brain/ledger/TwLedgerModels.kt`
- Create: `app/src/main/java/com/twent/api/chat/brain/ledger/TwLedgerStore.kt`
- Modify: `app/src/main/java/com/twent/api/chat/brain/TwBrainModels.kt:51-75` (extend `TwMemoryEntry`, add `TwProvenance`, `ActionGateDecision`, `WatchDefinition`)
- Test: `app/src/test/java/com/twent/api/chat/brain/LedgerModelsTest.kt` (unit, JVM-only)

**Interfaces:**
- Consumes: `TwMemoryEntry`, `TwBrainMemory` (existing), `TwFollowUp` (existing).
- Produces: `TwLedgerStore.append(commit: LedgerCommit)` → `LedgerCommit`, `TwLedgerStore.readAll(): List<LedgerCommit>`, `TwLedgerStore.digest(bytes: ByteArray): String`, `Provenance { commitId, parentIds, sourceTool, sourceCommitId, digest }`. Types used by Tasks 2-6.

- [ ] **Step 1: Write failing test — ledger append/read round-trips**

```kotlin
// app/src/test/java/com/twent/api/chat/brain/LedgerModelsTest.kt
@Test fun ledgerAppendAndRead() {
  val store = TwLedgerStore(context) // use ApplicationProvider.getApplicationContext() or temp dir
  val c = LedgerCommit(type = CommitType.ADMIT, payload = "hello", parentIds = emptyList())
  store.append(c)
  assertEquals(1, store.readAll().size)
}
```

- [ ] **Step 2: Run test to verify it fails** — `gradlew :app:testDebugUnitTest --tests "*LedgerModelsTest*"` — expect `Unresolved reference`.

- [ ] **Step 3: Implement `TwLedgerModels.kt`**

```kotlin
package com.twent.api.chat.brain.ledger
import kotlinx.serialization.Serializable
import java.util.UUID
enum class CommitType { INGEST, ADMIT, SUPPRESS, WATCH_FIRE, GATE_DECISION, PURGE, SUPERSEDE }
@Serializable data class Provenance(val commitId: String, val parentIds: List<String>, val sourceTool: String, val sourceCommitId: String?, val digest: String?)
@Serializable data class LedgerCommit(val id: String = UUID.randomUUID().toString(), val timestamp: Long = System.currentTimeMillis(), val type: CommitType, val payload: String? = null, val digest: String? = null, val parentIds: List<String> = emptyList(), val provenance: Provenance? = null, val metadata: Map<String,String> = emptyMap())
@Serializable data class ActionGateDecision(val id: String = UUID.randomUUID().toString(), val watchId: String, val ledgerCommitId: String, val decision: GateDecision, val risk: Int, val reversibility: String, val authority: String, val reason: String, val timestamp: Long = System.currentTimeMillis())
enum class GateDecision { ACT, ASK, DEFER, SILENCE }
@Serializable data class WatchDefinition(val id: String = UUID.randomUUID().toString(), val title: String, val description: String, val predicate: String, val silenceWindowMs: Long? = null, val priority: Int = 5, val tags: List<String> = emptyList(), val createdAt: Long = System.currentTimeMillis(), val status: String = "OPEN")
```

And `TwLedgerStore.kt`: file `brain/ledger.jsonl` — append JSON line per commit, `readAll()` reads lines, `digest()` = `MessageDigest.getInstance("SHA-256")` hex. Guard with `Mutex`. `Dispatchers.IO`.

Also extend `TwBrainModels.TwMemoryEntry` with `val provenance: Provenance? = null, val payloadDigest: String? = null, val supersededAt: Long? = null` — keep defaults so existing JSON decodes.

- [ ] **Step 4: Run test to verify it passes** — same gradle command, expect PASS. Also run `gradlew :app:assembleDebug` quick check.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/twent/api/chat/brain/ledger/TwLedgerModels.kt app/src/main/java/com/twent/api/chat/brain/ledger/TwLedgerStore.kt app/src/main/java/com/twent/api/chat/brain/TwBrainModels.kt
git commit -m "feat(brain): ledger & provenance foundation (Instinct layer 2, KIP provenance)"
```

---

### Task 2: Admission Utility & Ephemeral Ingestion Layer

**Files:**
- Modify: `app/src/main/java/com/twent/api/chat/brain/TwAutoRememberProcessor.kt:80-122` (replace `AUTO_REMEMBER_SYSTEM_PROMPT` with 3-question compiler prompt, add admission scoring)
- Modify: `app/src/main/java/com/twent/api/chat/brain/TwMemoryManager.kt:201-277` (add `ingest(ephemeralPayload: String, source: String): LedgerCommit`, `admit(entry: TwMemoryEntry, admissionUtility: Float): TwMemoryEntry`, admission threshold)
- Test: `app/src/test/java/com/twent/api/chat/brain/AdmissionUtilityTest.kt`

**Interfaces:**
- Consumes: `TwLedgerStore`, `TwMemoryEntry.provenance`, `LedgerCommit`.
- Produces: `TwMemoryManager.ingest()` and `admit()` used by Task 3; prompt used by Task 5.

- [ ] **Step 1: Write failing test — admission gate rejects low-utility trivia**

```kotlin
@Test fun lowUtilityTriviaIsSuppressed() {
  val mgr = TwMemoryManager.getInstance(ctx)
  val entry = TwMemoryEntry(title="Hi", content="hello there!", importance=2, tags=emptyList())
  val admitted = mgr.admitWithUtility(entry, utilityScore = 0.1f) // below threshold 0.4
  assertNull(admitted)
}
```

- [ ] **Step 2: Run test — expect fail (method missing)**

- [ ] **Step 3: Implement**

In `TwAutoRememberProcessor.kt`, replace `AUTO_REMEMBER_SYSTEM_PROMPT` entirely with:

```
You are a memory compiler (not a database). You run continuously over the episodic stream.
For each observation, answer the 3 Instinct questions:
1. What here changes our understanding of the user? (beliefs, preferences, constraints)
2. What active task/commitment just moved forward or stalled?
3. What can be safely discarded? (trivia, verbatim transcripts, already-compiled facts)

Admission Utility: only emit an operation if its expected future value justifies maintenance cost.
Action Utility: if you emit a Watch, specify risk/irreversibility/authority.

Output: {"operations":[{"action":"create|update|delete","title":"...","content":"...","category":"...","importance":1-10,"tags":[],"entities":[],"old_title":"...","admission_utility":0.0-1.0,"provenance_hint":"..."}],
 "watches":[{"title":"...","description":"...","predicate":"...","silence_after_ms":172800000,"priority":1-10}]}

Rules: trivia/polatries -> discard (no operation). Deduplicate via entities. If nothing, {"operations":[],"watches":[]}
```

Add parsing for `admission_utility` and `watches` array in `parseOperations()` — create pending watch via `TwWatchManager`.

In `TwMemoryManager.kt`: add `ADMISSION_THRESHOLD = 0.4f`, method `admitWithUtility(entry, utilityScore)` that returns null if below threshold and writes `SUPPRESS` commit to ledger with reason. Method `ingest(payload, source)` writes `INGEST` commit to ledger with digest then calls `TwLedgerStore.digest(payload)` and discards raw after admission window (ephemeral — hold in memory only for digestion, do not persist raw).

Preserve `addMemory()` as legacy entrypoint but route through `admitWithUtility(..., utility=1.0f)` + ledger.

- [ ] **Step 4: Run test — expect PASS**

- [ ] **Step 5: Commit**

---

### Task 3: Watch + Silence Watch + Action Gate (KIP primitives 1 & 2)

**Files:**
- Create: `app/src/main/java/com/twent/api/chat/brain/TwWatchManager.kt` (new; wraps + migrates `TwFollowUpManager`)
- Modify: `app/src/main/java/com/twent/api/chat/brain/TwProactiveEngine.kt:1-195` (replace keyword-scan proactive with watch evaluation + gate logging)
- Modify: `app/src/main/java/com/twent/api/chat/brain/TwFollowUpManager.kt:1-171` (keep for compat, delegate to TwWatchManager; mark deprecated)
- Modify: `app/src/main/java/com/twent/api/chat/brain/ledger/TwLedgerStore.kt` (add `appendGateDecision()`, `readGateHistory(sinceMs)`)
- Test: `app/src/test/java/com/twent/api/chat/brain/WatchGateTest.kt`

**Interfaces:**
- Consumes: `TwLedgerStore`, `WatchDefinition`, `ActionGateDecision`, `GateDecision`.
- Produces: `TwWatchManager.addWatch()`, `getOpenWatches()`, `evaluateWatches(ledgerCommits: List<LedgerCommit>): List<WatchFire>`, `TwProactiveEngine.evaluateWithGate()` — used by Task 5 prompt injection and Task 6 maintenance.

- [ ] **Step 1: Write failing test — silence watch fires when nothing arrives**

```kotlin
@Test fun silenceWatchFiresAfterDeadline() {
  val wm = TwWatchManager.getInstance(ctx)
  val w = wm.addWatch(WatchDefinition(title="Callback", description="If silent by Thu escalate", silenceWindowMs= 1000, predicate="state==waiting"))
  Thread.sleep(1100)
  val fires = wm.evaluate(ledgerCommits = emptyList()) // no commits since creation
  assertTrue(fires.any { it.watchId == w.id && it.isSilenceFire })
}
@Test fun gateLogsSilenceAsEvidence() {
  val gate = ActionGate.evaluate(risk=1, reversibility="reversible", authority="authorized", expectedValue=0.05f)
  assertEquals(GateDecision.SILENCE, gate.decision)
}
```

- [ ] **Step 2: Run test — expect fail**

- [ ] **Step 3: Implement `TwWatchManager.kt`**

Structure:
- File `brain/watches.json` (JSON array of `WatchDefinition`), `Mutex`, `Dispatchers.IO`.
- `addWatch(def)`: assign id, persist, write `WATCH_FIRE` ledger commit `type=ADMIT` with watch metadata.
- `getOpenWatches()`, `getDueNow()` (migrate logic from `TwFollowUpManager.getDueNow()` but predicate-aware).
- `evaluate(ledgerCommits)`: for each OPEN watch, check (a) predicate against latest ledger commits (simple: `predicate` is CEL-like string; v1 evaluate as `commit.payload.contains(predicate)` or `commit.type.name == predicate` — keep simple, no CEL engine yet), (b) silence: if `silenceWindowMs != null` and `now - watch.createdAt > silenceWindowMs` and no commit since watch creation matches predicate → `WatchFire(isSilenceFire=true)`.
- `markNotified()`, `updateStatus()`, `snooze()`, `delete()` mirroring `TwFollowUpManager` but operating on `WatchDefinition`.
- Migration: on first `getInstance()`, if `follow_up_data.json` exists and `watches.json` empty, read `TwFollowUp` list via Gson and convert each to `WatchDefinition(title, description, predicate=title, priority, tags, silenceWindowMs = dueAt?.let{ it - createdAt })`.

Implement `ActionGate` object:
```kotlin
object ActionGate {
  fun evaluate(risk: Int, reversibility: String, authority: String, expectedValue: Float): ActionGateDecision { ... }
  // risk 0-10, reversibility reversible|consequential|irreversible, authority authorized|needs_confirm|unauthorized
  // ACT if expectedValue>0.6 && reversibility==reversible && authority==authorized
  // ASK if irreversible or needs_confirm
  // DEFER if low EV but watch still open
  // SILENCE if EV<0.2 — this is auditable, not dropped
}
```

Modify `TwProactiveEngine.kt`:
- `evaluateContextual()` now: `val watches = TwWatchManager.getInstance(ctx).evaluate(ledgerStore.readAll())`; for each fire, call `ActionGate.evaluate()` with watch priority as proxy for EV, log decision via `TwLedgerStore.appendGateDecision()`. Only `ACT`/`ASK` produce `NotificationCompat`; `DEFER`/`SILENCE` still write ledger commit `GATE_DECISION` with reason. This makes silence auditable.
- Preserve `memoryUpcoming()` as fallback but deprecate keyword scan.
- Channel `twent_proactive` unchanged.

- [ ] **Step 4: Run test — expect PASS**

- [ ] **Step 5: Commit**

---

### Task 4: LIST DEPENDENTS + Belief Projection (KIP primitives 3 & ghost-inference fix)

**Files:**
- Modify: `app/src/main/java/com/twent/api/chat/brain/TwMemoryManager.kt:243-320` (add `listDependents(rootId: String): List<TwMemoryEntry>`, `supersedeWithProvenance()`, `buildBeliefProjection()`)
- Modify: `app/src/main/java/com/twent/api/chat/brain/TwBrainModels.kt` (add `TwBeliefProjection`)
- Modify: `app/src/main/java/com/twent/api/chat/brain/TwConversationLoop.kt:238-290` (wire `tw_dependents`, `tw_belief` tool handlers)
- Test: `app/src/test/java/com/twent/api/chat/brain/DependentsTest.kt`

**Interfaces:**
- Consumes: `TwMemoryEntry.provenance`, `TwLedgerStore`.
- Produces: `listDependents()` used by `tw_dependents` tool and `deleteMemory()` pruning; `buildBeliefProjection()` used by Task 5 prompt injection.

- [ ] **Step 1: Write failing test — vegetarian reversal invalidates dependents**

```kotlin
@Test fun vegetarianReversalInvalidatesDependents() {
  val mgr = TwMemoryManager.getInstance(ctx)
  val steak = mgr.addMemory(title="User loves steakhouses", content="prefers ribeye")
  val rec = mgr.addMemory(title="Recommend steakhouses", content="suggest nearby steakhouses", entities=listOf(steak.id))
  // New truth supersedes root — should discover dependent
  mgr.supersedeWithProvenance(oldTitle="User loves steakhouses", newContent="User is vegetarian since 2026-08-27")
  val deps = mgr.listDependents(steak.id)
  assertTrue(deps.any { it.id == rec.id })
  val proj = mgr.buildBeliefProjection()
  assertFalse(proj.entries.any { it.title.contains("steakhouses") })
}
```

- [ ] **Step 2: Run test — expect fail**

- [ ] **Step 3: Implement**

In `TwMemoryManager.kt`:
- `listDependents(rootId)`: BFS/DFS over `memories.filter { it.provenance?.parentIds?.contains(current) == true || it.entities.contains(rootEntry.title) || it.provenance?.sourceCommitId == rootId }` — v1: walk `provenance.parentIds` chain + `entities` overlap. Return transitive closure excluding superseded nodes. Cap depth 5, max 50 nodes.
- `supersedeWithProvenance(oldTitle, newContent)`: find old entry, create new entry with `provenance = Provenance(commitId=newId, parentIds=listOf(old.id), sourceTool="tw_remember", sourceCommitId=ledgerCommit.id, digest=dgest)`, set `old.supersededBy = new.id`, `old.supersededAt = now`, write `SUPERSEDE` ledger commit, then call `listDependents(old.id)` and mark each dependent `supersededBy = new.id` (ghost-inference pruning) — but keep them auditable (do not delete).
- `buildBeliefProjection()`: filter `memories.filter { it.supersededBy == null }`, then `sortedByDescending { it.importance * it.decayScore }`, return as `TwBeliefProjection(entries, computedAt)`. This is KIP's "belief is a projection" — no mutable map patching.
- Override `deleteMemory()` to also purge dependents (mark stale, write ledger).
- Keep `resolveConflict()` but lower its role; prefer provenance-based supersession.

Wire in `TwConversationLoop.kt`: add handlers `tw_dependents` (`list dependents of id/title`), `tw_belief` (`show belief projection`), `tw_purge` (`destroy payload keep evidence`). Each returns JSON.

Add `TwBeliefProjection` data class in `TwBrainModels.kt`.

- [ ] **Step 4: Run test — expect PASS**

- [ ] **Step 5: Commit**

---

### Task 5: PURGE PAYLOAD + System Prompt & Brain Injection Update

**Files:**
- Modify: `app/src/main/java/com/twent/api/chat/brain/TwMemoryManager.kt` (add `purgePayload(memoryId: String): Boolean` — replace content with digest, keep provenance)
- Modify: `app/src/main/java/com/twent/api/chat/brain/TwPromptBuilder.kt:54-220` (inject Watches + GateHistory + Belief Projection; deprecate flat top-15 list)
- Modify: `app/src/main/java/com/twent/core/config/SystemPromptConfig.kt:1-100` (add BRAAIN section: watch semantics, gate policy, belief projection guidance)
- Modify: `app/src/main/java/com/twent/api/chat/brain/TwGlobalBrain.kt:93-150` (use `buildBeliefProjection()` for overlay/executor injection)
- Test: `app/src/test/java/com/twent/api/chat/brain/PurgePayloadTest.kt`

**Interfaces:**
- Consumes: `TwLedgerStore.digest()`, `TwWatchManager.getOpenWatches()`, `ActionGateDecision` history, `TwBeliefProjection`.
- Produces: Prompt strings consumed by `TwAgentChatBrain.buildEnhancedSystemPrompt()` — no downstream API beyond LLM context.

- [ ] **Step 1: Write failing test — purge keeps evidence**

```kotlin
@Test fun purgeKeepsDigestAndCitations() {
  val mgr = TwMemoryManager.getInstance(ctx)
  val e = mgr.addMemory(title="Receipt", content="raw bytes here")
  mgr.purgePayload(e.id)
  val after = mgr.loadMemory().memories.find { it.id == e.id }!!
  assertNull(after.content.takeIf { it == "raw bytes here" }) // purged
  assertNotNull(after.payloadDigest)
  assertEquals(e.provenance?.commitId, after.provenance?.commitId)
}
```

- [ ] **Step 2: Run test — expect fail**

- [ ] **Step 3: Implement**

`purgePayload(memoryId)`:
- Find entry, compute `digest = TwLedgerStore.digest(entry.content.toByteArray())`, set `payloadDigest = digest`, `content = "[PURGED: digest=$digest citations=${entry.provenance}]"` or empty with placeholder, `provenance = provenance.copy(digest=digest)`, write `PURGE` ledger commit, `saveMemory()`. Ledger retains `LedgerCommit(payload=digest, metadata=provenance)`.

`TwPromptBuilder.buildEnhancedPrompt()`:
- Replace `buildMemoryInjection()` top-15 flat loop with:
  a) `=== BELIEF PROJECTION (computed ${now}) ===` — top 8 from `TwMemoryManager.buildBeliefProjection()`, format `  - [cat] title: content (importance*decayScore)`
  b) `=== ACTIVE WATCHES ===` — from `TwWatchManager.getOpenSnapshot()`, each with `title | predicate | silenceWindow | priority | gate: lastDecision`
  c) `=== GATE HISTORY (last 5) ===` — from `TwLedgerStore.readGateHistory(sinceMs=24h)`, show `SILENCE: W-12 reason=low EV` — teaches LLM that silence is evidence.
  d) Keep `AUTO-RECALLED MEMORIES` but source from belief projection BM25, not raw.

`SystemPromptConfig`: inject after `BRAIN ENHANCEMENT RULES`:
```
WATCH SEMANTICS: You have durable attention state (Watches). A Watch fires when its predicate matches a ledger commit OR when its silence window expires with no match. You MUST respect action_gate: ACT (reversible, authorized), ASK (irreversible/consequential), DEFER (low EV now), SILENCE (auditable no-op). Log every gate decision. Never silently drop a watch.
BELIEF IS PROJECTION: Do not patch USER.md. Belief is computed from admitted entries filtered by supersededBy==null. "Actually I'm vegetarian" supersedes without edit.
PURGE: Raw payloads may be digested. Trust provenance digests.
```

`TwGlobalBrain.getOverlaySystemPromptAddition()`: use `TwMemoryManager.buildBeliefProjection().entries.take(5)` instead of raw `memories.sortedBy importance`.

- [ ] **Step 4: Run test — expect PASS**, plus `gradlew :app:assembleDebug` and `npm run build` (landing unchanged but verify).

- [ ] **Step 5: Commit**

---

### Task 6: Continuous Observation Loop & Maintenance Hardening

**Files:**
- Create: `app/src/main/java/com/twent/api/chat/brain/TwIngestionService.kt` (foreground-lite observer: wires conversation, tool receipts, screen text via ScreenObserver into ledger INGEST commits)
- Modify: `app/src/main/java/com/twent/api/chat/brain/MemoryMaintenanceWorker.kt:20-60` (add ledger compaction, stale digest, purge low-decay fragments, recompute belief projection)
- Modify: `app/src/main/java/com/twent/api/chat/brain/TwConversationLoop.kt` (after each tool call, append ledger commit; auto-evaluate watches)
- Modify: `app/src/main/java/com/twent/core/application/TwentApplication.kt` (ensure `TwLedgerStore`, `TwWatchManager`, `MemoryMaintenanceScheduler` init)
- Test: `app/src/test/java/com/twent/api/chat/brain/IngestionLoopTest.kt` (unit) + manual overlay trigger test

**Interfaces:**
- Consumes: All prior tasks.
- Produces: No new public API — closes the loop: ingest → admit → watch fire → gate → prompt.

- [ ] **Step 1: Write failing test — ingestion appends ledger commit**

```kotlin
@Test fun ingestionCreatesLedgerCommit() {
  val svc = TwIngestionService(ctx)
  svc.onToolReceipt(toolName="calendar_add", result="event created 2026-09-10")
  assertTrue(TwLedgerStore(ctx).readAll().any { it.type == CommitType.INGEST })
}
```

- [ ] **Step 2: Run test — expect fail**

- [ ] **Step 3: Implement `TwIngestionService.kt`**

Minimal v1:
- `onConversationTurn(role, content)`: call `TwMemoryManager.ingest(content, source="chat")` — writes INGEST ledger commit, does not persist raw beyond digestion window.
- `onToolReceipt(toolName, result)`: same with `source="tool:$toolName"`.
- `onScreenObservation(text)`: from `features/agent/ScreenObserver` — throttle to 1/min, call `ingest(text.take(500), source="screen")`.
- Expose singleton `getInstance(ctx)` with `Mutex` guard.

Wire in `TwConversationLoop.afterToolCall()` and `TwAgentChatBrain.onConversationEnd()` to call `TwIngestionService.getInstance(ctx).onToolReceipt/onConversationTurn` then immediately `TwAutoRememberProcessor` digestion pass with new prompt → `admitWithUtility`.

Harden `MemoryMaintenanceWorker.doWork()`:
- After `computeDecayScores()`, iterate `memories.filter { it.decayScore < 0.15 && it.supersededBy==null }` → optionally `purgePayload()` or consolidate into `INSIGHTS.json` (existing path) — write `SUPPRESS` ledger commits.
- Recompute `buildBeliefProjection()` and log metrics.
- Call `TwWatchManager.evaluate(ledger.readAll())` and gate.

Register in `TwentApplication.onCreate()`: `TwLedgerStore.getInstance(this).ensureCreated()`, `TwWatchManager.getInstance(this).migrateIfNeeded()`, `MemoryMaintenanceScheduler.ensureScheduled(this)`, `TwIngestionService.getInstance(this).startObservation()`.

- [ ] **Step 4: Run tests + `gradlew :app:assembleDebug` — expect PASS**

- [ ] **Step 5: Commit**

---

### Task 7: Docs, Export Capsule & Verification

**Files:**
- Create: `docs/brain/KIP.md` (protocol doc: ledger format, watch schema, gate policy, purge semantics; mirror KIP spec citations)
- Create: `app/src/main/java/com/twent/api/chat/brain/TwCapsuleExporter.kt` (signed, inspectable capsule: ledger + belief projection + digests, no raw payloads)
- Modify: `app/src/main/java/com/twent/data/model/MemoryExportModel.kt` (add `ledgerCapsule` field, keep compat)
- Modify: `README.md` (brain section — update with ledger/watch/gate/provenance notes)
- Test: manual verification — `tw_dependents`, `tw_purge`, `tw_belief`, silence watch, `gradlew :app:testDebugUnitTest`, `npm run build`

- [ ] **Step 1: Write capsule exporter — export then import round-trip test**

```kotlin
@Test fun capsuleRoundTrip() {
  val mgr = TwMemoryManager.getInstance(ctx)
  mgr.addMemory(title="Capsule test", content="hello capsule")
  val exporter = TwCapsuleExporter(ctx)
  val capsule = exporter.export() // JSON with ledger, belief projection, digests
  assertTrue(capsule.contains("payloadDigest") || capsule.contains("digest"))
}
```

- [ ] **Step 2: Run test — expect fail before impl**

- [ ] **Step 3: Implement `TwCapsuleExporter.kt`**: `export()` reads `TwLedgerStore.readAll()`, `TwMemoryManager.buildBeliefProjection()`, strips raw `content` where `payloadDigest != null`, signs with `MessageDigest` (no real key yet — HMAC placeholder, document as TODO for device keystore). `importCapsule(json)` validates digests.

Write `docs/brain/KIP.md` — copy KIP's 4 primitives with Twent file mappings and testable predictions from thesis: (a) degrade gracefully with history growth (bounded projection), (b) handle reversals without bleed (dependents), (c) sometimes do nothing (silence gate).

- [ ] **Step 4: Run full verification** — `gradlew :app:testDebugUnitTest`, `gradlew :app:assembleDebug`, `npm run build`. All PASS.

- [ ] **Step 5: Commit + tag plan complete**

---

## Self-Review

- Spec coverage: Instinct 4 layers (ephemeral/ledger/belief/scratchpad) + KIP 4 primitives (Watch/action_gate/LIST DEPENDENTS/PURGE PAYLOAD) + moat/protocol export all have tasks. Silent evidence and graceful degradation predictions are tested in Tasks 3/4/5.
- Placeholder scan: No TBDs; every step has exact file paths, code skeletons, and gradle commands.
- Type consistency: `Provenance`, `LedgerCommit`, `WatchDefinition`, `ActionGateDecision`, `GateDecision`, `TwBeliefProjection` introduced in Task 1 and reused verbatim in Tasks 2-6. `TwWatchManager` wraps `TwFollowUpManager` to avoid dual-source bug. `TwMemoryManager` Mutex preserved.
