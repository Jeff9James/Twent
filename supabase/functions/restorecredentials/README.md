# restorecredentials — deploy

Zero-Tap Sign-In backend (Supabase Edge Function, Deno).
Client: `SupabaseRestoreOptionsProvider` + `SignInRestoreManager` in-app.

## 1. Secrets

```bash
supabase secrets set RP_ID=twent.xyz RP_NAME=Twent ORIGIN=https://twent.xyz
```

`RP_ID` is baked into every key at creation — changing it later invalidates
all existing keys. `SUPABASE_URL` / `SUPABASE_SERVICE_ROLE_KEY` are automatic.

## 2. Migrate + deploy

```bash
supabase db push        # applies ../migrations/20260905000000_restore_credentials.sql
supabase functions deploy restorecredentials
```

Verify-JWT stays ON (default): Supabase still checks the anon/publishable
key on every call. The function additionally requires the user's GoTrue
access token on register-*; auth-* is open by design (fresh devices have no
session — the private key is the authentication).

## 3. Smoke test (no phone needed)

```bash
curl https://<ref>.supabase.co/functions/v1/restorecredentials/health \
  -H "apikey: <anon-key>" \
  -H "Authorization: Bearer <anon-key>"
# -> {"ok":true,"rpId":"twent.xyz"}
```

`{"error":"server misconfigured ...","500"}` means a secret is missing.

## 4. assetlinks

Serve `../../assetlinks.template.json` (fingerprint filled in) at
`https://<RP_ID>/.well-known/assetlinks.json`, then check Google's
Statement List Tester. Use the **app-signing** cert fingerprint from
Play Console → Setup → App integrity if Play App Signing is on.
