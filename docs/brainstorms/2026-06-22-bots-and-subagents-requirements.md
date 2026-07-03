# Bots, Subagents, and Calendar — Requirements

**Date:** 2026-06-22
**Status:** Draft for review
**Scope:** Deep-feature brainstorm (product shape is inherited — Twent stays an AI agent for Android; this reshapes how automation and multi-agent work is exposed).

---

## What we're building

Replace Twent's workflow automation system with three interlocking pieces:

1. **Bots** — persistent, pre-configured AI Agent instances triggered externally (schedule, webhook, MCP event, Composio event, or manual). Same system prompts, same tools, same LLM config as the chat AI Agent. The only difference: the initial user message comes from the bot's config, not from a human typing.
2. **Subagent delegation** — the chat AI Agent can delegate sub-tasks to in-process subagents (Hermes-style). Same system prompts, same tools, isolated conversation context, result returned inline to the chat.
3. **Calendar page** — a separate UI surface (Google-Calendar-style) showing all bots, all runs (past + live + upcoming), pending approval requests, and live subagents. Distinct from the AI Chat page.

**Plus:** Step 1 — the entire workflow subsystem (UI, executor, repository, nav, models, plans) is deleted.

---

## Scope

### In scope

- **Delete** `ui/features/workflow/`, `core/workflow/`, `data/repository/WorkflowRepository.kt`, `data/repository/WorkflowTemplateRepository.kt`, `data/model/Workflow.kt`, the WorkflowAINodeExecutor, NavItem.Workflow, and all workflow-related strings/drawables/deep-links.
- **New** `core/agentrun/` subsystem: an "agent run" primitive — a fresh chat session with a configurable initial user message, reusing the existing `EnhancedAIService` runtime. This is the shared building block for both bots and subagents.
- **New** `core/bots/` subsystem: bot configs (id, name, prompt, trigger type + spec, status, timestamps), trigger sources, bot run lifecycle, and the approval gate.
- **New** chat-agent tool surface: `create_bot(...)`, `trigger_bot(id)`, `delegate_subagent(task, ...)`, `request_approval(question)` (this last one is exposed to bots and subagents, not just the chat agent).
- **New** "Tasks" page (separate from AI Chat) — calendar-style timeline UI.
- **LLM config sharing**: every bot run and every subagent run sources its `EnhancedAIService` config (provider, model, API key, system prompts, tool set) from the same place the chat agent does — the existing Models & Parameters Configuration page.

### Out of scope

- **Composio + custom webhook** (`plans/WEBHOOK_INTEGRATION_IMPLEMENTATION_PLAN.md`, `docs/superpowers/specs/2026-03-19-webhook-integration-design.md`) is re-targeted. Composio API service and OAuth flow are preserved; webhook/Composio become *bot trigger sources*, not workflow nodes.
- **PLAN-002 (Autonomous Background Agent)** is deleted. Its ideas survive only as: (a) the bot's optional "remember past runs" memory toggle (default off), and (b) the user-review-queue mechanism that becomes the approval flow.
- **Agent Swarm / AgentCLIs page** (Claude Code, OpenAI Codex, Hermes Agent plugins) — unaffected. That's a separate subsystem for spawning external agent CLIs.
- **Voice wakeword** — already removed in commit `f2a4951e`; no further voice work.

---

## Key concepts

### Bot

A persistent, named entity with this shape:

```
Bot {
  id: UUID
  name: string                              // user-visible, e.g. "Daily News Digest"
  prompt: string                            // pre-configured initial user message
  triggerType: SCHEDULED | WEBHOOK | MCP_EVENT | COMPOSIO_EVENT | MANUAL
  triggerSpec: TriggerSpec                  // discriminated union (see Triggers section)
  createdBy: USER | AGENT                   // who created it (affects default editability)
  status: DORMANT | LIVE | WAITING_APPROVAL
  memoryEnabled: boolean (default false)    // if true, prior-run summary prepended
  lastRunAt: timestamp?
  nextRunAt: timestamp?                     // populated for SCHEDULED bots
  createdAt: timestamp
  updatedAt: timestamp
}
```

**Bot config has NO tool overrides, NO system-prompt overrides** — exact same `EnhancedAIService` runtime as the chat agent. (Per Step 2: "the ONLY AND ONLY ONE Difference is the initial user message.")

### Subagent

Ephemeral, single-fire "agent run":

```
SubagentRun {
  id: UUID
  taskDescription: string                   // the delegated task (analogous to a bot's prompt)
  parentRunId: UUID                         // which chat conversation spawned it
  depth: int (default 1)                    // nesting level
  status: LIVE | COMPLETED | FAILED
  finalMessage: string                      // last assistant message
}
```

Subagents have NO persistent config, NO triggers. They live only as long as the parent chat agent's delegation call. Conversation transcript is held in memory and flushed back to the parent on completion.

### Run

A single execution of an agent:

```
AgentRun {
  id: UUID
  botId: UUID?                              // null if subagent
  parentRunId: UUID?                        // for subagents spawned by chat, or recursive
  initialMessage: string                    // bot's configured prompt OR delegated task
  startedAt: timestamp
  endedAt: timestamp?
  durationMs: long?
  finalMessage: string?                     // last assistant message
  toolCalls: ToolCallAudit[]                // every tool invoked, for replay
  status: LIVE | WAITING_APPROVAL | COMPLETED | FAILED | CANCELLED
  transcript: ChatMessage[]                 // full conversation
}
```

### Calendar entry (UI projection)

What shows up on the calendar page is a *projection* of `AgentRun` (and `Bot` for dormant bots) — not a separate store.

---

## Behavior model

### Bot trigger lifecycle

1. Trigger fires (cron tick / webhook POST / MCP event / Composio event / manual button or `trigger_bot(id)` tool call) → bot transitions `DORMANT` → `LIVE`.
2. New `AgentRun` is created. `initialMessage` = bot's configured `prompt`.
3. Run executes via `EnhancedAIService` — same runtime, same system prompt(s), same tools as the chat agent.
4. If the AI calls `request_approval(question)`, run transitions to `WAITING_APPROVAL` and is halted (see Approval routing below).
5. When approval response arrives, run resumes (`LIVE`). The response becomes the next "user" message in the run's transcript.
6. When the run naturally ends (no more tool calls, final assistant message emitted), it transitions to `COMPLETED`.
7. Bot transitions back to `DORMANT` (or to `LIVE` again if next trigger fires immediately).
8. `lastRunAt` updated; `nextRunAt` recomputed if SCHEDULED.

**Any bot — regardless of trigger type — can also be fired manually** by the user (calendar page button) or by the chat AI Agent (`trigger_bot(id)` tool call). This is per Step 2: "regardless of whether or not a 'bot' is manual-trigger-based or not, if the user or the AI Agent want to trigger a specific bot at any given time, they BOTH are free to do so."

### Approval routing

`request_approval(question)` is a tool exposed to bots and subagents (NOT to the chat agent itself — the chat agent talks to the user directly).

When called:
1. The current `AgentRun` transitions to `WAITING_APPROVAL`. The `question` is persisted to the run record.
2. A pending-approval card appears prominently on the calendar page (top section, always visible until cleared).
3. A push notification is dispatched.
4. Routing (with default grace period of 5 minutes):
   - **User** (always): tap notification or calendar card → modal with the question → reply → reply injected as next user message in run, run resumes.
   - **Head chat agent** (only if a chat session is currently active and processing): the approval request is mirrored as a "user message" in that chat session. The head agent's next response is treated as the approval response.
5. If neither responds within the grace period, the run stays `WAITING_APPROVAL` indefinitely. No auto-skip, no timeout-driven escalation.

### Subagent delegation (chat → subagent)

The chat AI Agent has a tool exposed: `delegate_subagent(task_description, expected_output_format?)`.

When invoked:
1. A new in-process `AgentRun` is spawned (same `EnhancedAIService` config, **no parent chat history** injected).
2. Run executes synchronously — the chat agent's tool call blocks until the subagent completes.
3. The subagent's `finalMessage` is returned as the tool result to the chat agent.
4. The chat agent's own conversation shows a "delegating to subagent" affordance (tool-call pill in chat UI) while running.
5. Subagent transcript is NOT injected into the parent chat — only its `finalMessage`.
6. A subagent can recursively spawn its own subagents (same primitive, deeper nesting). Bounded by `maxSubagentDepth` config (default 3).
7. A subagent can also call `delegate_subagent` — counted against the same depth limit.
8. While running, the subagent appears on the calendar as a `LIVE` row tied to the parent chat. On completion, the calendar row disappears and a "delegation completed" pill persists inline in the parent chat.

### Bot creation

- **User-created**: user fills a form on the calendar page ("+" FAB). Technical-friendly fields; per-bot simple/advanced modes are a planning decision.
- **Agent-created**: the chat AI Agent has a tool `create_bot(name, prompt, trigger_type, trigger_spec)`. Both paths produce the same `Bot` config; only `createdBy` differs.
- `create_bot` is documented in the chat agent's system prompt(s) so the AI knows it exists and how to use it.

### Memory model (per bot)

- Default: `memoryEnabled = false`. Each run is fully isolated — no prior-run context.
- If `memoryEnabled = true`: at the start of each run, the previous run's `finalMessage` is prepended to the conversation as a single system message ("In your previous run on {timestamp}, you concluded: {finalMessage}. Use this only if directly relevant to the new task."). Older prior runs are NOT injected.

This is per the user's answer to the first clarification: "each bot run is a fresh chat session that DOES NOT need context AT ALL from previous sessions of the same bot's previous runs."

---

## Triggers

A bot has one `triggerType`. If the trigger type is not `MANUAL`, the bot can also be fired manually (see Bot trigger lifecycle).

| `triggerType`   | `triggerSpec` fields                                                                 | Runtime hook                                                                                       |
|-----------------|--------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------|
| `MANUAL`        | (none)                                                                               | Calendar page button + chat agent `trigger_bot(id)` tool                                           |
| `SCHEDULED`     | `cronExpression: string`, `timezone: string`, optional `startDate/endDate: date`     | `WorkManager` periodic + one-time enqueue                                                          |
| `WEBHOOK`       | `path: string` (locally-hosted), `secret: string`, `allowedMethods: [GET/POST/...]`, optional `allowedSourceCidrs: [string]` | Local HTTP server (NanoHTTPD or Ktor Server) registered while app is alive. Queue requests received while app is asleep; replay on next launch |
| `MCP_EVENT`     | `mcpServerId: string`, `eventName: string`, `payloadFilter: JSONSchema?`             | Subscribed via existing MCP integration (inbound event hook) — see Open Questions                  |
| `COMPOSIO_EVENT`| `toolkit: string`, `triggerName: string`, `payloadFilter: JSONSchema?`               | Subscribed via Composio Triggers API                                                               |

---

## Calendar page

Separate top-level nav entry next to AI Chat in the bottom nav. Suggested name: **Tasks**.

### Layout

- **Top section** (always visible when any pending approvals exist): pending-approval cards, tappable. Each card shows bot name, the approval question, and Approve/Reject buttons (Reject cancels the run).
- **Middle section**: timeline view with day / week / month toggles. Runs plotted on the time axis, color-coded by status:
  - Blue: LIVE (running)
  - Amber: WAITING_APPROVAL
  - Green: COMPLETED
  - Red: FAILED / CANCELLED
- **Sidebar (collapsible)**: bot list with status dots (`DORMANT` / `LIVE` / `WAITING_APPROVAL`). Filter chips: by bot, by status, by date range.
- **Tapping a run**: opens a transcript viewer (chat-bubble UI, full conversation replay including tool calls and their results).
- **Tapping a bot**: opens its config + run history.
- **"+" FAB**: opens bot creation flow.

### Subagent visibility

Subagents appear on the calendar only while running (`LIVE`). On completion, the calendar row disappears; a "delegation completed" pill persists inline in the parent chat where the delegation was initiated.

---

## LLM config sharing (Step 5)

Every bot run and every subagent run sources its `EnhancedAIService` config from the existing Models & Parameters Configuration page (`Screen.ModelConfig`):

- Same provider
- Same model
- Same API key
- Same system prompt(s)
- Same tool set (function-calling tools available to the agent)

**Behavior on config change:**
- Chat agent: switches immediately.
- New bot runs / new subagent runs: switch immediately on next invocation.
- Currently-running bot/subagent runs: continue on the old config until natural completion (not preemptively cancelled).

There is no per-bot model selection. There is no per-bot system-prompt override. The chat agent's system prompts are reused as-is.

---

## Deletion scope (Step 1)

Files / concepts to remove entirely:

- `app/src/main/java/com/ai/assistance/operit/ui/features/workflow/` (entire directory — WorkflowListScreen, WorkflowDetailScreen, WorkflowViewModel, all node components, all trigger UIs)
- `app/src/main/java/com/ai/assistance/operit/core/workflow/` (entire directory — WorkflowExecutor, WorkflowAINodeExecutor, AutonomousAgentWorker if present)
- `app/src/main/java/com/ai/assistance/operit/data/repository/WorkflowRepository.kt`
- `app/src/main/java/com/ai/assistance/operit/data/repository/WorkflowTemplateRepository.kt`
- `app/src/main/java/com/ai/assistance/operit/data/model/Workflow.kt`
- `app/src/main/java/com/ai/assistance/operit/data/model/WorkflowNodeConnection.kt` (if exists)
- `app/src/main/java/com/ai/assistance/operit/data/model/WorkflowTemplate.kt` (if exists)
- All `NavItem.Workflow` references in `ui/main/screens/OperitScreens.kt` and `ui/main/OperitApp.kt`
- All `R.string.nav_workflow`, `R.string.workflow_*` strings and equivalents
- Tasker plugin bridge to workflows (if present) — re-scope to bot triggers or drop
- README.md workflow section (lines ~87–96 + lines referencing workflows throughout)
- `plans/WEBHOOK_INTEGRATION_IMPLEMENTATION_PLAN.md` — delete or repurpose
- `plans/PLAN-002-autonomous-background-agent.md` — delete
- `docs/superpowers/specs/2026-03-19-webhook-integration-design.md` — repurpose: Composio/webhook become bot trigger sources, not workflow nodes
- `docs/workflow_intent_trigger.md` — delete or repurpose
- Any onboarding copy mentioning "Pre-built workflows"

The Composio API service and OAuth flow code (under `data/integration/` if it exists) is **preserved** — just re-targeted as bot trigger plumbing.

---

## Decisions table

| # | Decision                                                                | Made by          | Rationale                                                              |
|---|--------------------------------------------------------------------------|------------------|------------------------------------------------------------------------|
| 1 | Bot run = fresh conversation; no cross-run context by default            | User             | Explicit answer to first clarification                                 |
| 2 | Approval halts bot mid-run at AI's `request_approval` tool call          | User             | Explicit answer to second clarification                                |
| 3 | Head-agent only decides if actively running; no auto-spawn of head-agent session | Defaulted  | Empty clarification — avoids hidden LLM calls                          |
| 4 | Run ends on natural conversation completion (no max-steps ceiling)       | Defaulted        | Matches chat behavior; per-bot timeout is configurable but optional   |
| 5 | PLAN-002 absorbed; autonomous loop deleted                              | Defaulted        | Spec deletes workflows; PLAN-002 is conceptually adjacent and obsolete |
| 6 | Subagents visible on calendar only while running                          | Defaulted        | Subagents are ephemeral by definition                                  |
| 7 | Bot's memory of past runs is opt-in (default off)                         | Defaulted        | User said "no context AT ALL from previous sessions"                   |
| 8 | Bots & subagents use exact same `EnhancedAIService` config                | User             | Step 5                                                                  |
| 9 | System prompt(s) are exactly the chat agent's, no per-bot override       | User             | Step 2 ("the ONLY AND ONLY ONE Difference")                            |
| 10 | Subagent can recursively delegate (max depth default 3)                  | Defaulted        | Matches Hermes model + bounds runaway recursion                        |
| 11 | `request_approval` grace period default 5 minutes                        | Defaulted        | Reasonable window for user vs head-agent response                      |
| 12 | Bot creation UI is the calendar page (not chat-embedded)                 | Defaulted        | Calendar is the management surface per Step 4                           |
| 13 | `create_bot` is a tool the chat agent can call                           | User             | Step 2 ("can either be created by ... the AI Agent in the AI Chat page") |
| 14 | `delegate_subagent` is a tool the chat agent can call                    | User             | Step 3                                                                  |
| 15 | Bots and subagents appear together on the calendar page                  | User             | Step 4                                                                  |
| 16 | Bots & subagents share the same underlying "agent run" primitive         | Defaulted        | Simplest mental model; user said "interconnected or somehow related"   |
| 17 | Any bot (regardless of trigger type) can be fired manually               | User             | Step 2 ("regardless of whether or not a 'bot' is manual-trigger-based") |
| 18 | Subagent `finalMessage` (not full transcript) returned to parent chat   | Defaulted        | Matches Hermes model — keeps parent chat context manageable            |
| 19 | `request_approval` is NOT exposed to the chat agent itself               | Defaulted        | Chat agent talks to user directly; only bots/subagents pause for approval |

---

## Open questions for planning (ce-plan)

These Do Not block requirements but should be resolved in the plan:

1. **HTTP server library for webhooks**: NanoHTTPD vs Ktor Server vs OkHttp Server. Need persistent listener even when app is backgrounded — implies a foreground service. (See Android `Manifest.permission.FOREGROUND_SERVICE_DATA_SYNC` or similar.)
2. **Calendar UI library**: hand-rolled Compose vs library (e.g., kizitonwose/Calendar). User wants "Google Calendar-like" — confirm whether timeline / agenda / month grid / all three.
3. **MCP inbound event subscription**: does the existing MCP integration in `core/tools/mcp/` support inbound event subscriptions, or do we need to add that capability?
4. **Composio Triggers API**: per `ENTIRE-COMPOSIO-DOCS.md` Composio supports triggers. Confirm the API surface (subscription vs polling, payload shape) and whether the existing ComposioApiService handles subscriptions or just one-shot execution.
5. **Bot config UI for technical vs non-technical users**: single form, or "simple mode" (just prompt + simple trigger picker) + "advanced mode" (raw cron expressions, raw webhook config)?
6. **Cron parsing on Android**: use a Kotlin cron library (e.g., cron-utils) or rely on WorkManager's built-in constraints?
7. **Calendar page name in nav**: "Tasks", "Bots", "Agents", "Automation"? User to pick during planning if not specified here.
8. **Per-bot LLM model override**: explicitly OUT OF SCOPE per Step 5; confirmed here. Re-verify during planning that no existing bot-related code path already supports this.

---

## Verification (what success looks like)

1. **No workflow artifacts**: `grep -ri "workflow" --include="*.kt" --include="*.md" app/` returns no matches in production code (only this doc).
2. **No workflow nav**: app launches with no Workflow entry anywhere in nav, no orphan deep-links.
3. **Bot creation (user)**: user opens calendar page, taps "+", fills form, taps Save — bot appears in sidebar with `DORMANT` status.
4. **Bot creation (agent)**: from chat, user says "create a bot that reminds me to drink water every hour" → bot appears on calendar with `SCHEDULED` trigger.
5. **Scheduled run**: scheduled bot fires on cron tick → calendar timeline shows a `LIVE` run, transitions to `COMPLETED` when done.
6. **Webhook run**: external HTTP POST to bot's webhook URL → calendar shows run; bot completes.
7. **Approval halt**: bot with prompt "download the largest file in my Downloads folder" → AI calls `request_approval("download 50MB file X?")` → pending card on calendar → user replies "yes" → bot resumes and completes.
8. **Head-agent approval**: bot halts for approval while chat agent is active in another session → chat agent sees the question and replies → bot resumes with that reply.
9. **Subagent delegation**: from chat, user says "research quantum computing and summarize" → visible subagent pill in chat → summary appears inline as chat agent's response.
10. **Recursive subagent**: subagent spawns its own subagent (depth 2) → both visible briefly on calendar → both complete → parent chat gets aggregate summary.
11. **LLM config change**: user changes model in Models & Parameters Configuration page → next bot run uses new model (verified via run config inspection or log).
12. **Memory toggle off (default)**: scheduled bot runs 3 times → each run sees only its own prompt, no prior-run context.
13. **Memory toggle on**: scheduled bot with `memoryEnabled = true` runs 3 times → run 2 sees a system message about run 1's conclusion.

---

## Handoff

This doc is the input for `ce-plan`. The plan should:

- Sequence the deletion of workflow code FIRST (Step 1 is prerequisite to everything else — we can't build bots on top of an artifact that defines workflows as a competing concept).
- Then sequence the `core/agentrun/` primitive (shared between bots and subagents).
- Then `core/bots/` (configs, triggers, lifecycle).
- Then subagent delegation (depends on `agentrun`).
- Then calendar page UI.
- Then verification per the checklist above.

Open Questions 1-8 should be resolved in the plan, not deferred to execution.
