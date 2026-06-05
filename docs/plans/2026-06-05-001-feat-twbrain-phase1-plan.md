# feat: TwBrain Phase 1 — Core Models, Memory Manager, and Prompt Builder

- **Date:** 2026-06-05
- **Author:** Jeffrin James
- **Status:** Draft
- **Origin:** `reimplementation/01-twbrain-phase1.md`

---

## Problem Frame

The Operit AI assistant lacks a structured long-term memory system, persona management, session branching, and intelligent prompt construction. The brain module will provide these capabilities in a maintainable, thread-safe Kotlin implementation.

## Scope Boundaries

| In Scope | Out of Scope |
|---|---|
| Data classes for brain models (TwBrainModels.kt) | UI components for viewing/editing memory |
| File-based memory persistence (TwMemoryManager.kt) | Database-backed storage |
| Prompt construction (TwPromptBuilder.kt) | Workflow automation integration |
| Persona CRUD (TwMemoryManager.kt) | Cloud sync or backup |

## Repo-Relative File Paths

New directory: `app/src/main/java/com/ai/assistance/operit/api/chat/brain/`

| File | Purpose |
|---|---|
| `app/src/main/java/com/ai/assistance/operit/api/chat/brain/TwBrainModels.kt` | All data classes and state models |
| `app/src/main/java/com/ai/assistance/operit/api/chat/brain/TwMemoryManager.kt` | Memory persistence singleton |
| `app/src/main/java/com/ai/assistance/operit/api/chat/brain/TwPromptBuilder.kt` | Prompt construction singleton |

No test files in this phase (Phase 1 is foundational models — unit tests added in Phase 2 when the modules are consumed).

## Dependencies

- `com.ai.assistance.operit.util.AppLogger` — exists in `util/AppLogger.kt`
- `kotlinx.serialization.*` — plugin enabled in `app/build.gradle.kts`
- `kotlinx.coroutines.sync.Mutex` — used in `EnhancedAIService.kt` and `RawSnapshotBackupManager.kt`
- `android.content.Context` — for `getFilesDir()`
- `java.time.LocalDateTime` — for timestamps

## Key Decisions

1. **File-based storage, not DB** — Keeps dependency minimal. Data serialized as JSON using kotlinx.serialization, stored under `{filesDir}/brain/`.
2. **Mutex-based thread safety** — Follows existing pattern from `RawSnapshotBackupManager.kt` and `EnhancedAIService.kt`.
3. **`object` singleton pattern** — Consistent with `RawSnapshotBackupManager`, `ConversationService`, etc. `getInstance(context)` for Context-dependent initialization.
4. **Importance-sorted memory injection** — `TwBrainState.buildMemoryInjection()` caps at ~2000 chars, top 15 memories by importance.
5. **Separate Markdown + JSON files** — Human-readable `MEMORY.md` / `USER.md` / `INSIGHTS.md` alongside machine-parseable `memory_data.json` / `user_data.json` for portability.

---

## Implementation Units

### U1. TwBrainModels.kt — Data Classes

- **Goal:** Define all data classes for the brain system in a single file.
- **Dependencies:** None.
- **Files:** `app/src/main/java/com/ai/assistance/operit/api/chat/brain/TwBrainModels.kt`
- **Package:** `com.ai.assistance.operit.api.chat.brain`

**Classes to create:**

| Class | `@Serializable` | Notes |
|---|---|---|
| `TwPersona` | Yes | `id`, `name`, `description`, `systemPromptAddition`, `createdAt: LocalDateTime` |
| `TwSlashResult` | No (pass-through) | `wasSlashCommand: Boolean`, `skillLoaded: String?`, `displayMessage: String?`, `cleanedInput: String` |
| `TwMemoryEntry` | Yes | `id`, `title`, `content`, `category`, `importance: Int (1-10)`, `source`, `tags: List<String>`, `createdAt`, `lastAccessedAt`, `accessCount: Int` |
| `TwBrainMemory` | Yes | `version: Int`, `personaId: String?`, `memories: List<TwMemoryEntry>`, `insights: List<String>` |
| `TwBrainInsights` | Yes | `totalSessions`, `totalTokens`, `totalToolCalls`, `toolCallCounts: Map<String, Int>`, `providerUsage: Map<String, Int>`, `lastSessionAt: LocalDateTime?`, `sessionDates: List<String>`, `stalledCount`, `successfulTasks`. Method: `trackToolCall(toolName)` |
| `TwMidSessionNote` | Yes | `content`, `type: NoteType`, `createdAt` |
| `NoteType` (enum) | Yes | `EPHEMERAL_BTW`, `STEER_DIRECTIVE`, `MODE_TOGGLE`, `QUEUED_TURN` |
| `TwSessionBranch` | Yes | `id`, `name`, `conversationSnapshot: String`, `memorySnapshot: String`, `createdAt`, `parentBranchId: String?` |
| `TwAgentMode` | Yes (compact) | `yoloMode: Boolean`, `fastMode: Boolean`, `highEffortReasoning: Boolean` |
| `TwUserProfile` | Yes | `name`, `bio`, `preferences: Map<String, String>`, `ongoingProjects: List<String>`, `toolsUserLikes: List<String>`, `communicationStyle: String`, `notes: String` |
| `TwFileSnapshot` | Yes | `id`, `filePath`, `content`, `createdAt` |
| `TwBrainState` | Yes | `chatId`, `memory: TwBrainMemory`, `userProfile: TwUserProfile`, `midSessionNotes: List<TwMidSessionNote>`, `mode: TwAgentMode`, `activeBranches: List<TwSessionBranch>`, `fileSnapshots: List<TwFileSnapshot>`, `iterationBudget: Int`, `currentIteration: Int`, `maxContextTokens: Int`, `sessionStartedAt: LocalDateTime`, `loadedSkills: List<String>`. **Methods:** `buildMemoryInjection(userQuery)`, `createBranch(name, conversation)`, `touchMemory(memoryId)`, `trackToolCall(toolName)`, `consumeIteration()`, `resetIteration()` |

**`buildMemoryInjection()` approach:**
- Sort memories by `importance` descending, then `lastAccessedAt` descending
- Take top 15, concatenate as `"- {title}: {content} (importance: {importance}"` lines
- Hard cap at ~2000 chars, truncating from the bottom

**`createBranch()` approach:**
- Serialize current `memory` to JSON for `memorySnapshot`
- Create new `TwSessionBranch(id=UUID, name, conversationSnapshot, memorySnapshot, parentBranchId=null)`
- Add to `activeBranches`

**`consumeIteration()` approach:**
- Increment `currentIteration`, return `currentIteration <= iterationBudget`

**Test scenarios (verification by structure):**
- All `@Serializable` classes serialize/deserialize round-trip correctly
- `buildMemoryInjection` returns ≤2000 chars and ≤15 entries
- `consumeIteration` returns false when budget exceeded
- `trackToolCall` increments correctly in `TwBrainInsights`
- `createBranch` snapshot captures current state

---

### U2. TwMemoryManager.kt — Persistence Singleton

- **Goal:** Thread-safe file-based persistence for all brain data.
- **Dependencies:** U1 (TwBrainModels).
- **Files:** `app/src/main/java/com/ai/assistance/operit/api/chat/brain/TwMemoryManager.kt`
- **Package:** `com.ai.assistance.operit.api.chat.brain`
- **Patterns to follow:** `RawSnapshotBackupManager.kt` (object singleton, `Mutex`, `kotlinx.serialization`)

**Storage layout under `{filesDir}/brain/`:**

```
brain/
├── MEMORY.md          # Human-readable memory summary
├── memory_data.json   # TwBrainMemory serialized
├── USER.md            # Human-readable user profile
├── user_data.json     # TwUserProfile serialized
├── INSIGHTS.md        # Human-readable insights
├── SOUL.md            # (reserved for future)
├── PERSONAS/
│   ├── <id>.json      # TwPersona serialized
│   └── ...
└── BRANCHES/
    ├── <id>.json      # TwSessionBranch serialized
    └── ...
```

**Storage strategy:**
- Primary: `Context.getFilesDir()/brain/`
- Fallback to external storage (`context.getExternalFilesDir(null)/brain/`) only if internal < 10MB free
- Directoried created lazily

**API surface:**

| Method | Signature | Notes |
|---|---|---|
| `getInstance` | `fun getInstance(context: Context): TwMemoryManager` | Lazy singleton, init on first call |
| `loadMemory` | `fun loadMemory(): TwBrainMemory` | Read `memory_data.json`, deserialize. Return default if missing |
| `saveMemory` | `fun saveMemory(memory: TwBrainMemory)` | Serialize + write `memory_data.json` + regenerate `MEMORY.md` |
| `addMemory` | `fun addMemory(title, content, category, importance, source, tags): TwMemoryEntry` | Create entry, append to memory, save |
| `searchMemories` | `fun searchMemories(query: String): List<TwMemoryEntry>` | Simple substring/tag match on loaded memories |
| `deleteMemory` | `fun deleteMemory(memoryId: String): Boolean` | Remove by ID, save |
| `compressMemories` | `fun compressMemories(maxEntries: Int = 50): Int` | Keep top `maxEntries` by importance + lastAccessedAt, remove rest. Return count removed |
| `loadUserProfile` | `fun loadUserProfile(): TwUserProfile` | Read `user_data.json`, deserialize |
| `saveUserProfile` | `fun saveUserProfile(profile: TwUserProfile)` | Serialize + write |
| `updateUserPreference` | `fun updateUserPreference(key: String, value: String)` | Load → update map → save |
| `learnUserFact` | `fun learnUserFact(fact: String, category: String = "fact")` | Add fact to user profile notes/bio |
| `loadPersona` | `fun loadPersona(personaId: String): TwPersona?` | Read `PERSONAS/<id>.json` |
| `savePersona` | `fun savePersona(persona: TwPersona)` | Write `PERSONAS/<id>.json` |
| `listPersonas` | `fun listPersonas(): List<TwPersona>` | Scan `PERSONAS/` directory |
| `getDefaultPersona` | `fun getDefaultPersona(): TwPersona` | First persona, or create a default |
| `loadInsights` | `fun loadInsights(): TwBrainInsights` | Read `INSIGHTS.md` (or json) |
| `recordSession` | `fun recordSession(tokens: Int, toolCalls: Map<String, Int>)` | Update insights, save |

**Thread safety:** All public methods guarded by `private val mutex = Mutex()`. Use `mutex.withLock { ... }` in every public method.

**Human-readable MD regeneration:** After saving `memory_data.json`, generate `MEMORY.md` — a markdown summary listing all memories with their title, importance, category, and last-accessed time.

**Error handling:** Wrap all I/O in try/catch, log with `AppLogger.e(TAG, ...)`, return defaults / false on failure.

**Test scenarios (verification by code review):**
- Round-trip: create entry → save → load → verify fields match
- `compressMemories` reduces count to specified limit
- `deleteMemory` removes correct entry
- `searchMemories` returns matching entries
- Multiple threads don't corrupt data (Mutex)
- Missing storage → returns defaults, no crash

---

### U3. TwPromptBuilder.kt — Prompt Construction Singleton

- **Goal:** Build enriched system prompts by injecting brain state, persona, memory, skills, and iteration tracking.
- **Dependencies:** U1 (TwBrainModels).
- **Files:** `app/src/main/java/com/ai/assistance/operit/api/chat/brain/TwPromptBuilder.kt`
- **Package:** `com.ai.assistance.operit.api.chat.brain`

**API surface:**

| Method | Signature | Notes |
|---|---|---|
| `buildEnhancedPrompt` | `fun buildEnhancedPrompt(basePrompt: String, brainState: TwBrainState, userQuery: String, persona: TwPersona? = null, loadedSkills: List<String> = emptyList()): String` | Full prompt with all sections |
| `buildCondensedPrompt` | `fun buildCondensedPrompt(basePrompt: String, brainState: TwBrainState, persona: TwPersona? = null, loadedSkills: List<String> = emptyList()): String` | Short prompt for fast mode |
| `estimateBrainTokenCount` | `fun estimateBrainTokenCount(brainState: TwBrainState, persona: TwPersona? = null): Int` | Rough char/4 estimate of brain overhead |

**`buildEnhancedPrompt` output structure (in order):**
1. **BASE** — `basePrompt` passed through unchanged
2. **PERSONA** — If persona provided: `"<persona>\n{name}: {description}\n{systemPromptAddition}\n</persona>"`
3. **MEMORY** — `buildMemoryInjection(userQuery)` result, wrapped in `<memory>\n...\n</memory>`
4. **MID-SESSION** — Mid-session notes (filter STEER_DIRECTIVE type), wrapped in `<steer_directives>\n...\n</steer_directives>`
5. **INSTINCTS** — Learned user facts from profile, wrapped in `<instincts>\n...\n</instincts>`
6. **MODE** — Active mode flags: `<mode yolo="{yoloMode}" fast="{fastMode}" high_effort="{highEffortReasoning}" />`
7. **SKILLS** — Loaded skills list: `<skills>\n- {skill}\n</skills>`
8. **ITERATION** — Iteration budget: `<iteration current="{currentIteration}" budget="{iterationBudget}" />`
9. **COMPOSIO** — Mandatory Composio toolkit docs reminder section
10. **RULES** — Brain enhancement rules (fixed instructions about using the brain system)

**`buildCondensedPrompt` output structure:**
1. BASE
2. PERSONA (if set)
3. Top 5 memories
4. Mode flags (single line)
5. STEER_DIRECTIVE notes only
6. Skills list
7. Composio reminder (compact)

**Helper methods:**
- `stripFrontmatter(content: String): String` — Strip YAML frontmatter (---...---) from markdown content
- `parseSkillCategoryQuick(skillFilePath: String): String` — Quick category extraction from skill file path

**Test scenarios (verification by code review):**
- `buildEnhancedPrompt` includes all 10 sections in correct order
- `buildCondensedPrompt` has ≤5 memories
- Mode flags rendered correctly for various `TwAgentMode` states
- `estimateBrainTokenCount` returns positive int
- `stripFrontmatter` correctly removes YAML frontmatter
- Empty persona/skills produces valid prompt without those sections

---

## Implementation Sequencing

```
U1 (Models) → U2 (MemoryManager) → U3 (PromptBuilder)
```

U1 has no dependencies. U2 depends on U1's types. U3 depends on U1's types.

## Verification

1. All three files compile with the project (`./gradlew :app:compileDebugKotlin`)
2. No lint errors
3. Code follows existing project conventions (object singletons, AppLogger, Mutex, kotlinx.serialization)
