# Zero-Friction Contextual Help — Requirements

**Date:** 2026-06-30
**Status:** Ready for planning
**Scope:** Standard feature — new UX layer on top of existing Twent capabilities (overlay agent, Accessibility Service, voice, floating UI).

---

## What we're building

A Clicky-style "contextual buddy" layer for Twent: when the user invokes help (voice, long-press, or floating button), the agent immediately captures the current screen, understands what the user is looking at, and provides spatial guidance — pointing at exact UI elements, explaining what's on screen, or executing actions directly. The distance between "I need help" and "I'm getting help" is under 2 seconds.

**This is NOT proactive monitoring.** The agent does not watch your screen continuously. It captures context only when invoked. The "proactiveness" is friction reduction — making contextual help so fast and easy that it feels like the AI is already paying attention.

---

## Core concept

Three modes, same entry point:

| Mode | Trigger | What happens |
|------|---------|-------------|
| **Quick question** | Long-press floating ball → speak | Agent captures screen, answers with text + optional visual pointer |
| **Action** | Long-press floating ball → "tap the buy button" | Agent captures screen, executes the action (tap, swipe, type) |
| **Deep task** | Long-press floating ball → "research this product and find better prices" | Agent captures screen, spawns background bot, returns results later |

The user doesn't decide upfront which mode they're in. The agent figures it out from the voice command.

---

## Key capabilities

### 1. Instant screen capture on invoke
- When the user triggers help (long-press ball, voice wake, or floating button tap), capture the current screen immediately
- Use Accessibility Service to read all interactive elements + screen text
- Optionally take a screenshot for vision-capable models
- **Latency target:** < 500ms from trigger to screen data available

### 2. Spatial understanding
- Agent knows where every UI element is on screen (from Accessibility Service)
- Can reference elements by position, text, or resource ID
- Can highlight/underline elements in the overlay to show what it's talking about

### 3. Visual pointer feedback (the Clicky move)
- When the agent explains something, it can draw a visual indicator on screen pointing to the relevant element
- Animated arrow/highlight that appears briefly, then fades
- Uses Twent's existing overlay system (SYSTEM_ALERT_WINDOW)
- **This is the single most important UX element** — it makes the AI feel like it's "looking at your screen and pointing at things"

### 4. Action execution
- Agent can tap, swipe, type, scroll — same capabilities as the existing overlay agent
- But triggered from the contextual help flow, not from a separate automation task
- User says "fill this form" → agent fills it
- User says "tap that button" → agent taps it

### 5. Conversation continuation
- After the initial answer, user can ask follow-up questions in the same overlay
- "what does that field do?" → agent explains
- "and the one next to it?" → agent explains
- Conversation persists until user dismisses the overlay

### 6. Escalation to background task
- If the request is complex ("research this and find better prices"), agent spawns a background bot
- Bot runs via existing bots/subagent system
- Results delivered via notification or next time user invokes help

---

## UX flow

```
1. User is in any app (Chrome, Amazon, Settings, anything)
2. User long-presses Twent's floating ball (or says "Hey Twent")
3. Floating ball expands into a small overlay panel (bottom of screen)
4. Agent captures screen in background (< 500ms)
5. User speaks their question/command
6. Agent processes: screen context + voice transcript → response
7. Response appears in overlay panel as chat message
8. If agent references a UI element: animated pointer appears on screen pointing to it
9. If agent executes an action: action happens, result shown in overlay
10. User can ask follow-up questions or dismiss overlay
```

---

## Technical approach (high-level)

### Screen capture pipeline
- Accessibility Service reads interactive elements (already exists)
- Optional: take screenshot for vision models (existing `screen_capture` tool)
- Extract: current app, current activity, all visible elements with bounds, screen text

### Visual pointer system
- New overlay view: transparent full-screen overlay with animated indicator
- Agent response includes `[POINT:x,y:label]` tags (same format as Clicky)
- Overlay parses tags and animates a pointer/highlight to the coordinates
- Pointer fades after 3 seconds or on next user action

### Voice pipeline
- Reuse existing voice service (long-press to talk)
- Transcribe → send to LLM with screen context → get response
- Response parsed for text + pointer tags + action commands

### Action execution
- If agent determines an action is needed, use existing Accessibility Service actions (tap, swipe, type)
- Same pipeline as the existing overlay agent, but triggered from contextual help

---

## What this is NOT

- **Not continuous monitoring** — agent only sees screen when invoked
- **Not proactive suggestions** — agent doesn't initiate contact
- **Not a new app** — this is an enhancement to Twent's existing overlay/voice system
- **Not replacing the chat** — the main AI Chat page works the same. This is a faster entry point for contextual help.

---

## Success criteria

1. **Invoke to answer < 2 seconds** — user long-presses, speaks, gets answer in under 2 seconds for simple questions
2. **Pointer accuracy** — visual pointer lands on the correct UI element > 90% of the time
3. **Action success** — agent executes tap/type/swipe actions correctly > 85% of the time
4. **Cross-app** — works in any app (browser, settings, social media, shopping, productivity)
5. **Battery impact < 5%** — no background processing, screen capture only on invoke

---

## Handoff

This doc is the input for `ce-plan`. The plan should:

1. Design the visual pointer overlay system (new Compose component)
2. Design the screen capture → LLM pipeline (reuse existing Accessibility Service + vision)
3. Design the voice → action pipeline (reuse existing voice service + overlay agent)
4. Design the escalation to background tasks (reuse existing bots system)
5. Sequence: pointer system first (biggest UX win), then action execution, then escalation
