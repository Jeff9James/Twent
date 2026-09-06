# Twent Context-Window Optimization Implementation Plan

> **For Hermes:** Use subagent-driven-development skill to implement this plan task-by-task.

**Goal:** Cut first-message context usage from ~25–35% to <10% on 250–400k models, hermes-agent-style, with zero meaningful capability loss.

**Architecture:** Tier the prompt into byte-stable (cacheable) vs volatile sections, eliminate the prose+schema double-description of tools, replace unbounded injections (installed-apps catalog, full SKILL.md bodies) with progressive disclosure, cap the volatile block jointly, and add a phased compressor wired to the existing `TwAuxiliaryTaskType.COMPRESSION` router slot. GenUI stays always-on per user directive.

**Tech Stack:** Kotlin, Android (verify via `twent-build` CI — no local JDK/SDK on this host; `npm run build` only for landing/docs).

---

## Findings (verified in code)

- F1. Double tool description: `EnhancedAIService.getAvailableToolsForFunction` (EnhancedAIService.kt:1466) sends ~80+ native function-call schemas AND system text carries `ComprehensiveToolOverview` (21k chars) + `SystemToolPrompts` (32k chars) + `BRAIN_TOOLS_EN`.
- F2. Unbounded static prompt: `SystemPromptConfig.getSystemPrompt` (SystemPromptConfig.kt:271) concatenates ~10 sections with no caps; MCP block lists every server's every tool+param (lines 360–392); installed-apps catalog lists every launchable app.
- F3. Uncapped brain stack: `TwPromptBuilder.buildEnhancedPrompt` (TwPromptBuilder.kt:46) adds auto-recall 5×500 chars + watches + follow-ups + gate history + full SKILL.md bodies (`getSkillsInjection`, TwSkillsManager.kt:427) + brain rules + always-on GenUI. Only `buildMemoryInjection` has a cap (2000 chars).
- F4. Two system messages per request (EnhancedAIService.kt:513–519): `[system=brain-only] + preparedHistory[0]=full base`. Layering is correct, not a bug — but both are full-size every turn.
- F5. No compressor: `TwAuxiliaryTaskType.COMPRESSION` exists (TwBrainModels.kt:196) but nothing uses it; only threshold summarization exists.

## Constraints from user

- C1. Do NOT gate GenUI behind need-detection. Always-on stays.
- C2. No meaningful capability compromise without asking first (open questions Q1–Q3 below gate Tasks 2–4).

---

### Task 0: Per-section prompt breakdown logging (NO behavior change)

**Objective:** Make every section's cost visible in logcat before touching anything.

**Files:**
- Modify: `app/src/main/java/com/twent/api/chat/brain/TwPromptBuilder.kt` (final log line ~267)
- Modify: `app/src/main/java/com/twent/core/config/SystemPromptConfig.kt` (`getSystemPrompt`, ~line 544)
- Modify: `app/src/main/java/com/twent/api/chat/EnhancedAIService.kt` (`getAvailableToolsForFunction` log ~line 1551)

**Step 1: TwPromptBuilder — track section lengths**
Record `sb.length` deltas around sections 0–9 and log one line:
`TwPromptBudget: total=X chars (~Y tok) | autorecall=A | watches=B | persona=C | memory=D | mid=E | modes=F | skills=G (n=N) | budget=H | rules=I | genui=J | clock=K`
(~tok = chars/4.)

**Step 2: SystemPromptConfig — log base section lengths**
One line: `TwPromptBudget-BASE: total=X | behavior=A | tools_prose=B | packages=C (mcpServers=N) | apps=D (apps=M) | media=E | voice=F | brain_inject=G`.

**Step 3: Run verification**
Run: project verify per AGENTS.md (CI `twent-build`; no local gradlew on this host).
Expected: PASS + the two log lines appear per message send.

**Step 4: Commit**
```bash
git add <files>
git commit -m "chore: per-section prompt budget logging (no behavior change)"
```

---

### Task 1: Stable/volatile tiers for prompt caching — DONE (2026-09-06)

Merged the down-to-second `=== CURRENT DATE AND TIME ===` section into the
minute-precision `=== TIME ===` block (+ timezone id + one-line `execute_shell
date` self-fetch hint). Net: ~500 fewer chars/turn, no per-second byte churn,
zero capability loss (TIME block already carried the anchor; fetch hint kept).
`clock=` bucket in the breakdown log should now read ~0.

Verify: provider `cachedInputTokens` rises on turn 2+ (stable bytes no longer churn per-second).

---

### Task 2: Single tool description per mode (GATED on Q1)

**Objective:** In `useToolCallApi` mode, replace `AVAILABLE_TOOLS_SECTION` prose + `ComprehensiveToolOverview` with a 10-line pointer (schemas already carry it). In XML mode, keep prose, suppress native list.

**Files:**
- Modify: `SystemPromptConfig.kt:484-497`

**Step 1:** Failing check — log line shows `tools_prose` > 0 while `nativeTools` > 0 in same request.
**Step 2:** Minimal implementation + verify on-device: agent still calls `read_file`, `tw_recall`, `delegate_subagent` correctly (numbered test flow).
**Step 3:** Commit.

---

### Task 3: Installed-apps catalog → progressive disclosure (GATED on Q2)

**Objective:** Replace full `label — packageName` dump with count + lookup instruction (`list_installed_apps` exists) OR capped recent-list. Keeps @-tag delegation working via overlay catalog.

**Files:**
- Modify: `TwAgentChatBrain.buildInstalledAppsCatalog` (TwAgentChatBrain.kt:279)
- Modify: `SystemPromptConfig.kt:314-331` (appsSection builder)

**Step 1:** Verify: "open calendar" delegation still @-tags correctly on-device.
**Step 2:** Commit.

---

### Task 4: Joint volatile-block budget (GATED on Q3)

**Objective:** One shared cap (e.g. 6000 chars) across auto-recall + watches + follow-ups + gate history + skills bodies, with priority order; truncate low-priority first, never the stable base.

**Files:**
- Modify: `TwPromptBuilder.kt:56-185`, `TwBrainState.buildMemoryInjection` (TwBrainModels.kt:353)

**Step 1:** Implement `VolatileBudget(capChars)` accumulator; log `volatile=X/cap` + what got cut.
**Step 2:** On-device test: memory recall + skill load + watch eval still correct.
**Step 3:** Commit.

---

### Task 5: Phased ContextCompressor — DONE (2026-09-06)

New `api/chat/brain/TwContextCompressor.kt` (hermes `ContextCompressor` /
`ContextEngine` adapted): Phase 1 tool-result prune (>2000 chars outside tail,
recoverable placeholder, no LLM) always runs; over-budget history compacts to
head + `summary`-role handoff + tail via the SUMMARY-function model; iterative
per-chat state summarizes only newly-aged-out deltas; shrink-guard resets on
edits/branches; request-only (Room untouched); any failure passes through.
Hooked in `AIMessageManager.sendMessage` (both normal + deep-search paths);
`summarizeMiddleTurns` seam on `EnhancedAIService`. Summaries-off (maxTokens=0)
→ prune-only. Silent + logcat (`TwContextCompaction`), no status spam.

---

## Decisions (2026-09-06, user confirmed)

- Q1 → schemas-only in tool-call mode. DONE: MCP server prose is names-only when
  `useToolCallApi` (SystemPromptConfig.kt); XML mode unchanged (full listing).
  Note: providers default `enableToolCall=false`, so XML-mode models still carry
  the full prose — the Task-0 BASE log will show which mode is actually active.
- Q2 → installed-apps full list STAYS. Task 3 dropped, zero delegation risk.
- Q3 → 6000-char joint cap over auto-recall + watches + follow-ups + gate history.
  DONE (TwPromptBuilder.kt): cut order gate → follow-ups → recall oldest-first;
  watches always survive; skill bodies exempt; cuts logged via TwPromptBudget-CUT.
- GenUI stays always-on (user directive). Not gated, not capped.
