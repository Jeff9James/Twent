# KIP + Proactive Memory Protocol in Twent (docs/brain/KIP.md)

Proactive thesis: "Memory is a compiler, not a database." KIP adds 4 protocol primitives. Twent ports both on-device (no cloud browser).

## Proactive 4-layer compiler → Twent mapping

| Proactive layer | Twent implementation | File |
|---|---|---|
| 1. Ephemeral ingestion | `TwIngestionService.onConversationTurn/onToolReceipt/onScreenObservation` → `TwLedgerStore.appendIngest` (raw held only for digestion, then discarded) | `brain/TwIngestionService.kt`, `ledger/TwLedgerStore.kt` |
| 2. Selective semantic ledger | Append-only `brain/ledger.jsonl` + `brain/gate_history.jsonl` | `ledger/TwLedgerStore.kt`, `ledger/TwLedgerModels.kt` |
| 3. Evolving belief & preference map | **Projection**, not mutable map: `TwMemoryManager.buildBeliefProjection()` ranks `importance×decayScore where supersededBy==null` | `brain/TwMemoryManager.kt`, `brain/TwBrainModels.kt` |
| 4. Procedural commitment scratchpad | `TwWatchManager` — durable attention state evaluated against commit stream, incl. silence watches | `brain/TwWatchManager.kt` |

## KIP 4 primitives

1. **Watch** — durable attention with silence support (`silenceWindowMs`). Fires on predicate match OR silence expiry. Evaluated against ledger commits (payload contains predicate ∨ type == predicate). `TwWatchManager.evaluate(commits) → List<WatchFire>` and `getDueNow()`. Migrates legacy `follow_up_data.json`.

2. **action_gate** — `ACT / ASK / DEFER / SILENCE` via `ActionGate.evaluate(risk, reversibility, authority, EV)` and `evaluateForWatch()`. Every decision is a `GATE_DECISION` ledger commit + `gate_history.jsonl` line. Silence is auditable evidence, not a dropped notification. `TwProactiveEngine` now gate-logs; `SILENCE` never notifies.

3. **LIST DEPENDENTS** — `TwMemoryManager.listDependents(rootId)` BFS over `provenance.parentIds` + `entities` (depth ≤5, ≤50 nodes). `supersedeWithProvenance()` marks dependents `supersededBy`. Tool `tw_dependents`. Fixes ghost-inference: revoking a root discovers stale compiled beliefs.

4. **PURGE PAYLOAD** — `TwMemoryManager.purgePayload(id)` replaces `content` with `[PURGED: digest=…]` placeholder, sets `payloadDigest = sha256(content)`, retains `provenance`. Ledger `PURGE` commit. `MemoryMaintenanceWorker` purges `decayScore<0.12` fragments (10 per run). Tool `tw_purge`.

## Additional tools

`tw_dependents`, `tw_belief`, `tw_purge`, `tw_watch_add/list/fire`, `tw_gate_history` — wired in `TwConversationLoop`.

## Prompt injection

`TwPromptBuilder.buildEnhancedPrompt()` now injects:
- `=== ACTIVE WATCHES ===` (top 5, with predicate/silenceWindow/priority)
- `=== GATE HISTORY (last 24h) ===` (last 3 SILENCE/DEFER as evidence)
- `=== BELIEF PROJECTION ===` via `TwGlobalBrain.getOverlaySystemPromptAddition()` (projection, not flat top-15)

System prompt `SystemPromptConfig.WATCH_GATE_BELIEF_GUIDANCE_EN` — watch semantics, belief-as-projection, purge trust.

## Ledger format

`brain/ledger.jsonl` (one `LedgerCommit` per line): `id, timestamp, type=INGEST|ADMIT|SUPPRESS|WATCH_FIRE|GATE_DECISION|PURGE|SUPERSEDE, payload?, digest?, parentIds, provenance?, metadata`. Gate decisions duplicated to `brain/gate_history.jsonl` for fast `readGateHistory(sinceMs)`.

`TwMemoryEntry` now carries `provenance: Provenance?`, `payloadDigest: String?`, `supersededAt: Long?` — defaults keep old JSON decodable.

## Admission utility (ephemeral → ledger)

`TwAutoRememberProcessor` system prompt replaced with Proactive 3 questions + admission scoring (`admission_utility 0-1`). `admission_utility < 0.4` → `SUPPRESS` ledger commit, not admitted. New `watches[]` output creates `WatchDefinition`s. `TwMemoryManager.ingest()` + `admitWithUtility(entry, score)` are the new entrypoints; `addMemory()` routes through `admitWithUtility(..., 1.0)`.

## Export capsule (moat)

`TwCapsuleExporter.export()` → JSON with `ledger`, `beliefProjection` (stripped payloads), `gateHistory`, `capsuleDigest = sha256(canonical JSON)`. `validateDigest()` checks. "Better notebook, less hostage." No raw bytes for purged entries; provenance + digest remain.

## Testable predictions (thesis p. 3)

1. **Graceful degradation** with history growth — projection is bounded (topK) and decay-ranked; not raw scrollback.
2. **Reversals without bleed** — `supersedeWithProvenance` + `listDependents` prune ghost inferences; vegetarian example stays auditable but drops from projection.
3. **Deliberate silence** — silence watches + `SILENCE` gate decisions; ping-needy behavior is a bug.

## Maintenance & bootstrap

`MemoryMaintenanceWorker` (every 6h): recompute decay, evaluate watches, purge low-decay, recompute projection, adaptive compression. `TwentApplication.onCreate()` bootstraps `TwLedgerStore.ensureCreated()`, `TwWatchManager.migrateIfNeeded()`, `TwIngestionService.startObservation()`. `TwConversationLoop` should call `TwIngestionService.onToolReceipt/onConversationTurn` after each tool — wire in next iteration.
