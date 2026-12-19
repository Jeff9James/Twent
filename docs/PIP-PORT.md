# Pip's interaction model in Twent

Port of the assistant behaviour from [Freedive](https://github.com/LarryWg/freedive)
(the app whose assistant is called Pip) into Twent's agent loop.

Freedive is MIT licensed, Copyright (c) 2026 Larry Wang. No source file was
copied: what is ported is the behaviour, reimplemented against Twent's own
driver, observer and loop. The MIT notice is repeated at the top of every file
in this package so the attribution travels with the code.

## What was actually ported

Freedive's loop asks three questions about every action, and Twent's did not:

1. **What is about to happen?** A pearl cursor flies to the control and a line
   says what the step will do ("Tap “Search”", "Type “orchids” into “Title”").
2. **May I?** Ordinary navigation runs after a short preview. Anything that
   changes something waits for **Allow once**, expires after 25 seconds, and is
   void if the screen or the target moved while it was waiting. Purchases,
   sends, deletes, sign-ins and permission grants are never the agent's
   decision: the run stops and says what it was about to do.
3. **Did it work?** The screen after the action is compared with the screen
   before it. A different app on screen, or nothing changed, is reported to the
   model as unverified instead of being counted as success.

There is one check ahead of all three, added here rather than ported: before an
index-addressed action is even previewed, the app in front must still be the app
the snapshot was taken from. An index from another app's screen is refused, so
the most common single-shot failure — the plan is right, the app underneath it
changed — costs a step instead of a mis-tap.

## Files

| File | What it is |
| --- | --- |
| `PipPlan.kt` | Pure: risk classification, preview text, target signature. |
| `PipGate.kt` | Pure: approval, expiry, invalidation, and the words the model reads when a step is not sent. |
| `PipVerifier.kt` | Pure: before/after comparison, and the note when the result cannot be verified. |
| `PipCursorOverlay.kt` | The pearl cursor and target ring, in a non-touchable accessibility overlay. |
| `PipReviewCard.kt` | The review card with **Allow once** / **Skip**, in a touchable accessibility overlay. |
| `PipSession.kt` | Glue: preview → gate → dispatch, then verify. |

## Where it plugs in

`AgentLoop` takes an optional `pip: PipSession?`. When it is present:

- each tool call goes through `PipSession.beforeAction` before it is dispatched,
  in both the per-step path and the burst path;
- a step that is not approved becomes the action's result, so the model reads
  why nothing happened;
- after the loop's own settle-and-observe, `PipSession.afterAction` appends the
  verification note to the tool result.

`ActionExecutor.observation` is now public so the preview can resolve a
target's label and bounds. That is the only change to existing behaviour when
`pip` is null.

## Risk table

| Tool | Risk | Why |
| --- | --- | --- |
| `tap`, `scroll`, `swipe`, `back`, `home`, `open_app`, `wait` | Quick | Navigation. Previewed, not confirmed. |
| `type`, `drag` | Review | Changes data. Allow once. |
| any tool with no rule | Review | Fail closed: an unknown tool is not trusted. |
| a tap whose label or typed text reads like buy/pay/send/delete/sign in/allow | User only | Refused, and the run stops. |

## Not ported, on purpose

- **Model selection.** Freedive offers an API key, your own server, or Gemini
  Nano. Twent already has BYOK, local GGUF models, provider switching and a
  server path, so porting that would have been a downgrade.
- **Voice, ink, live sessions, system panels.** Separate Freedive features,
  not the interaction model.
- **Freedive's single-shot plan.** Twent's loop is multi-step with its own
  SafetyNet, loop detector and checkpoints. The port sits above that, it does
  not replace it.

## Build status, honestly

- `PipPlan.kt`, `PipGate.kt`, `PipVerifier.kt` and `PipRulesTest.kt` were
  compiled and run here: 13 tests, all passing.
- The three Android-facing files and the `AgentLoop` / `AgentOrchestrator`
  patches were type-checked against API stubs, not built against the Android
  SDK, because this machine has no SDK. CI is the first real build.
- Not verified on a device: overlay placement over the keyboard, and whether
  the review card steals focus from an app mid-run. Both are the first things
  to look at when it runs.

## Checking it on a phone

`docs/PIP-DEVICE-CHECK.md` is the list: eight checks, about two minutes, with
what to change when one fails, and the known gaps written down so they are not
reported as surprises.

## Turning it off

`AgentOrchestrator` passes `pip = PipSession(service)`. Passing `null` restores
the previous behaviour exactly.
