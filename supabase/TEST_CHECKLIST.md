# Zero-Tap Sign-In — device test checklist

Preconditions: function deployed + migrated, assetlinks live and passing
Google's tester, release build with `SupabaseRestoreOptionsProvider` assigned.

## A. Key creation (old phone)

1. Fresh install, log in (Supabase and/or GitHub).
2. `adb logcat -s SignInRestore` (debug build) should show
   `restore key created for account ...`, not `no restore creation options`.
3. Log out → log shows `restore key cleared on sign-out`.
4. Log back in → key re-created (synced flag resets on clear).

## B. Migration (new phone, same Google account, backup ON)

1. Old phone: Settings → Google → Backup → Back up now.
2. New phone (or wiped old): same Google account, install from Play.
3. First open: expect signed-in state with NO taps.
   - Supabase users: session silently refreshed (backup path).
   - GitHub users: session restored via stored token (server path).
4. No login screen, no crash, no Credential Manager UI of any kind.

## C. Negative paths

1. Backup OFF on old phone + GitHub login → new phone still restores
   GitHub via the restore key alone (proves the server path).
2. Backup OFF + Supabase-only login → new phone shows normal login
   (identity-only until GoTrue phase 2; must not crash).
3. Airplane mode on first launch → normal login, restore deferred silently.
4. Old GMS / no GMS → all Credential Manager calls degrade to logs.

## D. Console

- Play Console → Android vitals: watch dynamic-memory percentiles after
  rollout (service removal should move foreground numbers).
- New DEX insights panel: confirm optimization coverage ≥ 25%.
