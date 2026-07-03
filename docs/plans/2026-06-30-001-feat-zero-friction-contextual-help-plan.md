# Zero-Friction Contextual Help — Implementation Plan

> **Status:** Draft v1 · 2026-06-30
> **Target:** MVP → working contextual help with pointer overlay, voice trigger, and action execution
> **Repo:** twent (C:\Users\HP\Downloads\twent)
> **Depth:** Standard
> **Origin:** `docs/brainstorms/2026-06-30-zero-friction-contextual-help-requirements.md`

---

## How to use this plan

- Each **U-N** is one logical commit's worth of work. Ship U1, then U2, etc.
- **U-IDs are stable.** If you split a unit, the original ID stays on the original concept.
- **Test scenarios** are written into the unit. Do Not ship a unit until its scenarios pass.
- **Deferred items** at the bottom are real but explicitly out of scope. Do them after MVP ships.

---

## 1. Product / problem frame

### 1.1 Elevator pitch
A "contextual buddy" for Twent: long-press the floating ball, speak, and the agent immediately understands what's on your screen — pointing at exact UI elements, explaining what you're looking at, or executing actions directly. The distance between "I need help" and "I'm getting help" is under 2 seconds.

### 1.2 Target user
Existing Twent users who use the overlay agent for automation. They're already comfortable with the floating ball and voice interaction. This feature makes the agent feel like a smart friend looking at your screen, not a command-line tool.

### 1.3 Core jobs
1. **Instant contextual understanding** — user asks "what is this?" and agent explains what's on screen, pointing at the relevant element
2. **Spatial action execution** — user says "tap that button" and agent identifies and taps the correct element
3. **Quick question answering** — user asks about anything visible on screen and gets an immediate answer

---

## 2. Scope

### 2.1 In scope
- Visual pointer overlay system (animated indicator that points at UI elements)
- Contextual help pipeline (screen capture → perception → LLM → response parsing)
- Voice-triggered contextual help (long-press floating ball → speak → get answer)
- Action execution from contextual help (agent can tap, type, swipe)
- Chat-style response display in floating window
- Follow-up question support in same session

### 2.2 Out of scope (deferred to v2+)
- Continuous screen monitoring / proactive suggestions
- Background opportunity detection
- Pattern learning / automation generation
- Multi-screen pointer support (tablets, external displays)
- Screenshot-based vision analysis (uses Accessibility Service XML only for MVP)

---

## 3. Requirements

### 3.1 Functional requirements

- **FR1:** User can trigger contextual help by long-pressing the floating ball
- **FR2:** Agent captures screen context (Accessibility Service XML + element map) on trigger
- **FR3:** Agent processes screen context + voice transcript together in a single LLM call
- **FR4:** Agent response can include visual pointer tags `[POINT:x,y:label]` that render as animated indicators on screen
- **FR5:** Agent can execute tap, type, swipe actions from contextual help responses
- **FR6:** User can ask follow-up questions in the same contextual help session
- **FR7:** Contextual help overlay dismisses automatically after inactivity or on user tap

### 3.2 Non-functional requirements

- **NFR1:** Trigger to first response < 2 seconds for simple questions
- **NFR2:** Pointer indicator lands on correct UI element > 85% of the time
- **NFR3:** No measurable battery impact when not in use (screen capture only on trigger)
- **NFR4:** Works in any app (browser, settings, social media, shopping, productivity)

---

## 4. Architecture

### 4.1 Tech stack

| Layer | Choice | Why |
|-------|--------|-----|
| Screen capture | `Eyes.getRawScreenData()` + `Perception.analyze()` | Already exists, fast, structured output |
| LLM processing | `AgentLlmAdapter` (user's configured provider) | Reuses existing LLM pipeline |
| Visual pointer | New Compose overlay via `WindowManager` | Same pattern as `VisualFeedbackManager` |
| Voice input | Existing `SpeechCoordinator` + push-to-talk | Already integrated in `FloatingChatService` |
| Action execution | Existing `ActionExecutor` + `Finger` | Already handles tap/type/swipe |
| Response parsing | New `ContextualHelpParser` | Extracts POINT tags + action commands from LLM response |

### 4.2 High-level flow

```mermaid
sequenceDiagram
    participant U as User
    participant FB as Floating Ball
    participant CH as ContextualHelpPipeline
    participant E as Eyes/Perception
    participant LLM as LLM Provider
    participant PO as PointerOverlay
    participant AE as ActionExecutor

    U->>FB: Long-press floating ball
    FB->>CH: Trigger contextual help
    par Screen Capture
        CH->>E: getRawScreenData()
        E-->>CH: ScreenAnalysis
    and Voice Recording
        CH->>CH: Start voice capture
    end
    U->>CH: Speak question/command
    CH->>CH: Stop voice capture, get transcript
    CH->>LLM: ScreenAnalysis + transcript
    LLM-->>CH: Response (text + POINT tags + actions)
    alt Has POINT tags
        CH->>PO: Show pointer at coordinates
        PO-->>U: Animated indicator on screen
    end
    CH-->>U: Text response in overlay
    alt Has action commands
        CH->>AE: Execute action (tap/type/swipe)
        AE-->>U: Action performed
    end
```

### 4.3 State machine — Contextual Help Session

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> CapturingScreen: Long-press trigger
    CapturingScreen --> Listening: Screen captured
    Listening --> Processing: Voice captured
    Processing --> Responding: LLM response received
    Responding --> PointerShown: Has POINT tags
    Responding --> ActionExecuting: Has action commands
    Responding --> Listening: Follow-up question
    PointerShown --> Listening: Follow-up question
    PointerShown --> Idle: Auto-dismiss (3s) or user tap
    ActionExecuting --> Listening: Follow-up question
    ActionExecuting --> Idle: Task complete
    Listening --> Idle: User dismisses / timeout (30s)
```

### 4.4 Data flow

```
User triggers → ScreenAnalysis (uiRepresentation, elementMap, activityName)
              + VoiceTranscript (text)
              → LLM Prompt (system prompt + screen context + transcript)
              → LLM Response (text + [POINT:x,y:label] tags + [ACTION:type,target] tags)
              → ContextualHelpParser extracts:
                  ├─ TextResponse (displayed in overlay)
                  ├─ PointerTargets (list of {x, y, label} for visual overlay)
                  └─ ActionCommands (list of {type, target} for ActionExecutor)
```

---

## 5. Implementation units

### U1. Visual Pointer Overlay System

**Goal:** Create a transparent overlay that can draw animated indicators at arbitrary screen coordinates, pointing at UI elements.

**Requirements:** FR4

**Dependencies:** none

**Files:**
- `app/src/main/java/com/ai/assistance/operit/overlay/pointer/PointerOverlay.kt` — new: Compose-based transparent overlay with animated pointer
- `app/src/main/java/com/ai/assistance/operit/overlay/pointer/PointerTarget.kt` — new: data class for pointer target (x, y, label)
- `app/src/main/java/com/ai/assistance/operit/overlay/pointer/PointerOverlayManager.kt` — new: manages overlay window lifecycle via WindowManager
- `app/src/test/java/com/ai/assistance/operit/overlay/pointer/PointerTargetTest.kt` — new: unit tests

**Approach:**

Create a new `PointerOverlay` Compose component that renders inside a transparent `SYSTEM_ALERT_WINDOW` overlay. The overlay:
1. Takes a list of `PointerTarget` coordinates (screen pixel positions)
2. Renders an animated indicator at each target — a pulsing circle with a label
3. The indicator animates in (scale + fade), holds for 3 seconds, then fades out
4. Uses `WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY` (same as existing overlays)
5. Does NOT intercept touch events — passes through to underlying app

The `PointerOverlayManager` singleton manages the WindowManager lifecycle:
- `show(targets: List<PointerTarget>)` — creates and shows the overlay
- `dismiss()` — removes the overlay
- Handles the overlay window params (match parent, transparent, not focusable)

The pointer visual design: a semi-transparent colored circle (16dp radius) with a thin border, plus a small label chip below it. The circle pulses once on appear, then holds steady. Color: Twent's accent color with 70% opacity.

**Technical design:**

```
PointerTarget(x: Int, y: Int, label: String)

PointerOverlayManager {
    windowManager: WindowManager
    overlayView: ComposeView?
    
    fun show(targets: List<PointerTarget>)
    fun dismiss()
    // Creates WindowManager.LayoutParams with:
    //   TYPE_APPLICATION_OVERLAY
    //   FLAG_NOT_FOCUSABLE (pass-through touches)
    //   FLAG_LAYOUT_IN_SCREEN (coordinate accuracy)
    //   PixelFormat.TRANSLUCENT
}
```

Coordinate mapping: The LLM returns coordinates in the screenshot's pixel space. The `PointerOverlayManager` must scale these to the actual screen coordinates. The `ScreenAnalysis` includes `screenWidth` and `screenHeight` from the Accessibility Service — use these as the reference frame. The overlay window covers the full screen, so coordinates map 1:1 after accounting for status bar offset.

**Test scenarios:**
- Happy path: `show()` with valid coordinates renders indicator at correct position
- Edge case: coordinates near screen edges — indicator clamps to visible area
- Edge case: multiple targets — all render simultaneously
- Error: overlay permission not granted — graceful fallback, no crash
- Integration: `dismiss()` removes all indicators cleanly

**Verification:** Pointer appears at correct screen position when `show()` is called with known coordinates. Touch events pass through to underlying app. Overlay cleans up on `dismiss()`.

---

### U2. Contextual Help Pipeline

**Goal:** Create a pipeline that orchestrates screen capture, voice recording, LLM processing, and response parsing for contextual help sessions.

**Requirements:** FR1, FR2, FR3, FR6

**Dependencies:** U1 (for pointer rendering, but pipeline can be tested independently)

**Files:**
- `app/src/main/java/com/ai/assistance/operit/voice/v2/contextual/ContextualHelpPipeline.kt` — new: orchestrates the full flow
- `app/src/main/java/com/ai/assistance/operit/voice/v2/contextual/ContextualHelpState.kt` — new: state machine for the session
- `app/src/main/java/com/ai/assistance/operit/voice/v2/contextual/ContextualHelpResponse.kt` — new: parsed response model (text + pointers + actions)
- `app/src/main/java/com/ai/assistance/operit/voice/v2/contextual/ContextualHelpParser.kt` — new: extracts POINT tags and ACTION tags from LLM response
- `app/src/test/java/com/ai/assistance/operit/voice/v2/contextual/ContextualHelpParserTest.kt` — new: unit tests for response parsing

**Approach:**

The `ContextualHelpPipeline` is a standalone class (not a Service) that coordinates the flow:

1. **Trigger:** Called when user long-presses the floating ball
2. **Parallel capture:** Starts screen capture (`Eyes.getRawScreenData()` → `Perception.analyze()`) and voice recording simultaneously
3. **Voice recording:** Uses existing `SpeechCoordinator` for push-to-talk. User holds to speak, releases to submit.
4. **LLM call:** Sends screen analysis (`uiRepresentation`, `activityName`) + voice transcript to LLM with a contextual help system prompt
5. **Parse response:** `ContextualHelpParser` extracts text, `[POINT:x,y:label]` tags, and `[ACTION:type,target]` tags
6. **Return:** `ContextualHelpResponse` with all three components

The `ContextualHelpParser` handles the response format:
```
Text before any tags → text response
[POINT:150,420:Buy Now] → pointer target at (150, 420) labeled "Buy Now"
[ACTION:TAP:element_5] → tap action on element 5 from the element map
```

The pipeline maintains a `ContextualHelpState` that tracks:
- `Idle` → `Capturing` → `Listening` → `Processing` → `Responding`
- The `elementMap` from `ScreenAnalysis` is preserved so ACTION tags can reference elements by ID

**Technical design:**

```
ContextualHelpPipeline(
    eyes: Eyes,
    perception: Perception,
    llmAdapter: AgentLlmAdapter,
    speechCoordinator: SpeechCoordinator
) {
    val state: StateFlow<ContextualHelpState>
    
    suspend fun trigger(): ContextualHelpResponse
    // 1. Parallel: capture screen + start voice
    // 2. Wait for voice completion
    // 3. Build LLM prompt with screen context + transcript
    // 4. Call LLM
    // 5. Parse response
    // 6. Return ContextualHelpResponse
}

ContextualHelpResponse(
    val text: String,
    val pointers: List<PointerTarget>,
    val actions: List<ActionCommand>,
    val screenAnalysis: ScreenAnalysis  // preserved for follow-ups
)

ContextualHelpParser {
    fun parse(llmResponse: String, elementMap: Map<Int, AccessibilityNodeInfo>): ContextualHelpResponse
}
```

The system prompt for contextual help should instruct the LLM:
- "You are looking at the user's screen. Here is the screen content: [uiRepresentation]"
- "The current app is: [activityName]"
- "To point at an element, use [POINT:x,y:label] where x,y are the center coordinates"
- "To perform an action, use [ACTION:TAP:elementId] or [ACTION:TYPE:elementId:text]"
- "Answer the user's question concisely. Use POINT tags to highlight what you're referencing."

**Test scenarios:**
- Happy path: parser extracts text, pointers, and actions from a well-formed response
- Edge case: response has no tags — returns text only
- Edge case: response has multiple POINT tags — all extracted
- Edge case: POINT coordinates out of screen bounds — clamped to valid range
- Error: LLM returns malformed tags — parser skips invalid tags, returns what it can
- Integration: full pipeline trigger → capture → LLM → response in < 2 seconds

**Verification:** Pipeline produces a `ContextualHelpResponse` with correct text, pointers, and actions from a test LLM response. Parser handles edge cases without crashing.

---

### U3. Voice-Triggered Contextual Help Integration

**Goal:** Wire the contextual help pipeline into the existing floating ball UI, triggering on long-press.

**Requirements:** FR1, FR5, FR7

**Dependencies:** U1, U2

**Files:**
- `app/src/main/java/com/ai/assistance/operit/services/floating/FloatingWindowManager.kt` — modify: add long-press gesture handler on the floating ball
- `app/src/main/java/com/ai/assistance/operit/services/FloatingChatService.kt` — modify: add contextual help trigger handler
- `app/src/main/java/com/ai/assistance/operit/ui/floating/FloatingChatWindow.kt` — modify: show contextual help response in chat panel
- `app/src/main/java/com/ai/assistance/operit/voice/v2/contextual/ContextualHelpSession.kt` — new: manages the active session lifecycle and UI state
- `app/src/test/java/com/ai/assistance/operit/voice/v2/contextual/ContextualHelpSessionTest.kt` — new: session lifecycle tests

**Approach:**

Modify the floating ball's touch handler in `FloatingWindowManager` to detect long-press (500ms hold). On long-press:
1. Show a brief visual feedback (the ball pulses or changes color to indicate "listening")
2. Create a `ContextualHelpPipeline` instance
3. Call `pipeline.trigger()` — this handles screen capture + voice + LLM
4. Display the response in the floating chat panel (reuse existing `FloatingChatWindow` Compose UI)
5. If response has pointer targets, call `PointerOverlayManager.show(targets)`
6. If response has actions, show action buttons in the chat panel ("Tap Buy Now", "Fill this field")

The `ContextualHelpSession` manages:
- The active pipeline instance
- The conversation history (for follow-ups)
- The pointer overlay lifecycle
- Auto-dismiss timer (30 seconds of inactivity → close session)

Follow-up questions: After the initial response, the user can tap the floating ball again (short tap) to ask a follow-up. The session preserves the `ScreenAnalysis` and `elementMap` so the LLM maintains context.

**Technical design:**

```
ContextualHelpSession(
    pipeline: ContextualHelpPipeline,
    pointerManager: PointerOverlayManager,
    chatService: FloatingChatService
) {
    val isActive: StateFlow<Boolean>
    val responses: StateFlow<List<ContextualHelpResponse>>
    
    suspend fun start()
    // Long-press triggered: capture + LLM + display
    
    suspend fun followUp(question: String)
    // Short-tap triggered: re-use screen context + new transcript
    
    fun dismiss()
    // Clean up pointer overlay, reset state
}
```

**Test scenarios:**
- Happy path: long-press triggers pipeline, response appears in chat panel, pointer shows on screen
- Edge case: user releases before 500ms — no trigger (regular tap behavior)
- Edge case: accessibility service not running — graceful error message in chat
- Edge case: LLM timeout — shows "still thinking..." then error after 10s
- Integration: follow-up question maintains conversation context

**Verification:** Long-press floating ball → voice prompt appears → speak → response shows in chat panel with pointer on screen. Follow-up works. Dismiss cleans up.

---

### U4. Action Execution from Contextual Help

**Goal:** Allow the agent to execute tap, type, and swipe actions directly from contextual help responses.

**Requirements:** FR5

**Dependencies:** U3

**Files:**
- `app/src/main/java/com/ai/assistance/operit/voice/v2/contextual/ContextualHelpActionHandler.kt` — new: bridges parsed actions to ActionExecutor
- `app/src/main/java/com/ai/assistance/operit/ui/floating/ContextualHelpActionButtons.kt` — new: Compose UI for action confirmation buttons
- `app/src/test/java/com/ai/assistance/operit/voice/v2/contextual/ContextualHelpActionHandlerTest.kt` — new: action routing tests

**Approach:**

When the `ContextualHelpParser` extracts ACTION tags, the `ContextualHelpActionHandler` maps them to `ActionExecutor` calls:

- `[ACTION:TAP:elementId]` → looks up `elementMap[elementId]`, gets center coordinates, calls `finger.tap(x, y)`
- `[ACTION:TYPE:elementId:text]` → looks up element, focuses it, types text via `finger.type(text)`
- `[ACTION:SWIPE:direction]` → calls `finger.swipe(direction)`

The action is NOT executed automatically. Instead, the response shows action buttons in the chat panel:
- "👆 Tap [Buy Now]" — user taps to confirm
- "✍️ Fill [Search field] with [query]" — user taps to confirm
- "👆👆 Swipe [Left]" — user taps to confirm

This prevents accidental actions. The user must explicitly tap the action button to execute.

**Test scenarios:**
- Happy path: TAP action executes correctly at element coordinates
- Happy path: TYPE action focuses element and types text
- Edge case: elementId not in map — shows error "can't find that element"
- Edge case: element not visible/scrolled off — scrolls to it first, then acts
- Error: ActionExecutor fails — shows error in chat, does not crash

**Verification:** Action button appears in chat → user taps → action executes on screen → result visible.

---

## 6. Risks

| Risk | Severity | Mitigation |
|------|----------|------------|
| **R1:** LLM latency > 2s breaks the "instant" feel | High | Use streaming response — show text as it arrives. Show pointer only after full response. Set 5s timeout with fallback "still thinking..." |
| **R2:** Pointer coordinates inaccurate (LLM misidentifies element position) | Medium | Include element bounds in the LLM prompt (from `elementMap`). The LLM sees "[5] Button 'Buy Now' at (100,400)-(300,450)" so it can reference coordinates directly. |
| **R3:** Long-press conflicts with existing floating ball gestures | Medium | Use distinct gesture: long-press (500ms) for contextual help, short tap for regular chat, double-tap for voice input. Document in the floating ball's touch handler. |
| **R4:** Overlay permission not granted | Low | Check `Settings.canDrawOverlays()` before showing pointer. If not granted, skip pointer and show text-only response with a note. |
| **R5:** Memory leak from uncleaned overlay windows | Low | `PointerOverlayManager.dismiss()` called on session end. Auto-dismiss timer as safety net. |

---

## 7. Deferred work

- **D1:** Screenshot-based vision analysis — add `Eyes.openEyes()` bitmap to the LLM prompt alongside XML for richer screen understanding. Deferred because XML-only is faster and sufficient for MVP.
- **D2:** Proactive suggestions (Layer 1) — continuous screen monitoring + confidence-gated suggestions. Deferred because it's a separate feature with different privacy/architecture concerns.
- **D3:** Background opportunity detection (Layer 2) — price drops, calendar conflicts, deadline alerts. Deferred because it requires the bot/schedule system integration.
- **D4:** Pattern learning — automating repetitive workflows based on observed behavior. Deferred because it requires persistent cross-session memory.
- **D5:** Multi-pointer support — pointer overlay on tablets/external displays. Deferred because coordinate mapping gets complex.
- **D6:** Custom pointer visuals — user-configurable pointer style, color, animation. Deferred because default style is sufficient for MVP.

---

## 8. Open questions

- **Q1:** Should the floating ball long-press override the existing long-press behavior? Currently, does the floating ball have a long-press handler? Need to verify in `FloatingWindowManager` before U3.
- **Q2:** What model should be used for contextual help? The user's configured model (via `AgentLlmAdapter`) or a specific fast model? The user's BYOK model is the default, but latency matters here.
- **Q3:** Should contextual help responses appear in the main chat history or in a separate overlay? Currently planned as the floating chat panel, but could be a dedicated overlay.

---

## Appendix A: Pointer tag format

The LLM should use this exact format in responses:

```
[POINT:x,y:label]
```

Where:
- `x` — horizontal pixel coordinate (0 = left edge)
- `y` — vertical pixel coordinate (0 = top edge, below status bar)
- `label` — short text label shown below the pointer (optional, max 20 chars)

Examples:
```
This is the "Buy Now" button [POINT:540,1820:Buy Now]. It's priced at $29.99.
The search field is here [POINT:360,240:Search]. Type your query there.
```

Multiple pointers in one response are supported. The parser extracts all `[POINT:...]` tags and renders them simultaneously.

## Appendix B: Action tag format

```
[ACTION:TAP:elementId]
[ACTION:TYPE:elementId:text]
[ACTION:SWIPE:direction]
```

Where:
- `elementId` — integer ID from the `elementMap` (e.g., `[5]` in the screen representation)
- `text` — text to type (for TYPE actions)
- `direction` — `up`, `down`, `left`, `right` (for SWIPE actions)
