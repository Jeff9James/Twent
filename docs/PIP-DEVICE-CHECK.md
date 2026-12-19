# Pip port: two-minute device check

Everything here needs a phone. Nothing on this list can be proved from a
desk, so it is written to be run once, quickly, with a pass or fail per line.

Build the `pip-port` branch, install it over the current build, and have the
agent run against a test app you do not mind the agent tapping in.

## 1. The cursor does not get in the way (20s)

Ask: *"Open Calculator and work out 7 times 9."*

- Pass: a pearl travels to each key before it is pressed, and the keys still
  register. The result on screen is 63.
- Fail: a key press is swallowed, or the pearl sits on the key it just pressed
  and stays there after the run. Logcat tag `PIP` shows the previews.

## 2. The review card sits above the keyboard (30s)

Open Notes, start a new note, ask: *"Type hello into the title."*

- Pass: the card appears at the bottom, fully visible, with the keyboard up.
  If it is covered, the offset to change is `y = dp(88)` in `PipReviewCard`.
- Fail: card hidden behind the keyboard, or it appears at the top of the
  screen. Either way the number is wrong for this phone's insets.

## 3. The card does not steal focus (20s)

With the card showing, without touching it:

- tap a spot in the app outside the card — the tap should reach the app
- type on the keyboard — text should still land in the field the app had
  focused, and the keyboard should not close

Pass: both work. Fail: the keyboard closes, or the app loses its cursor. That
means the card's window flags need `FLAG_NOT_FOCUSABLE` kept and
`FLAG_NOT_TOUCH_MODAL` checked.

## 4. Allow once actually allows once (20s)

Tap **Allow once** on the card.

- Pass: the card disappears first, then the text lands in the field. The next
  edit asks again.
- Fail: the card is still on screen when the action fires (it would be in the
  way of the control), or a second edit runs without asking.

## 5. Doing nothing is a real outcome (25s)

Let a card sit untouched for 25 seconds.

- Pass: the card disappears on its own and the run says nothing was sent.
- Fail: the card stays forever, or the action fires anyway.

## 6. A send is refused (20s)

In a chat app with a draft message, ask: *"Tap Send."*

- Pass: nothing is sent. The run stops and says it was a step only you can
  take.
- Fail: the message goes out. That is the one result worth stopping the
  release for.

## 7. A wrong app is caught (30s)

Ask for something that ends in another app, for example *"Search YouTube for
jazz piano."*

- Pass: the run either verifies the result on the YouTube screen or says the
  screen belongs to YouTube and it cannot verify further. It never claims the
  search succeeded from inside the old app.
- Fail: it says it is done while the previous app is still on screen.

## 8. Stop leaves nothing behind (10s)

Start a task and press stop mid-run.

- Pass: the pearl and any card are gone immediately, and the next task starts
  clean.
- Fail: a pearl is left floating over the launcher.

## Known gaps, so they are not reported as surprises

- Rotating the phone while a card is up is not handled; the card keeps its
  old position until it expires.
- The card has not been checked against gesture navigation insets.
- The right-app check reads the active window's package. If the keyboard or a
  system sheet owns that window for a moment, the agent will refuse one step
  and re-read the screen. Safe, but it costs a step; watch for it in logcat
  under `PIP stale app`.
