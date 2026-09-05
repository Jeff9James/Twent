/**
 * Zero-Tap Sign-In backend for Twent (Supabase Edge Function, Deno).
 *
 * Pairs with SignInRestoreManager + SupabaseRestoreOptionsProvider on Android.
 * Implements the relying-party half of the WebAuthn restore-key ceremony
 * using @simplewebauthn/server v14 (API verified against the published
 * type definitions, not from memory).
 *
 * Routes (all JSON, POST unless noted):
 *   GET  /health
 *   POST /register-options  { user_id, email } + Authorization: Bearer <GoTrue access token>
 *   POST /register-verify   { user_id, credential, github? } + Authorization (same user)
 *   POST /auth-options      {}
 *   POST /auth-verify       { assertion }
 *
 * Secrets (supabase secrets set RP_ID RP_NAME ORIGIN):
 *   RP_ID    e.g. twent.xyz — pick once, changing it invalidates every key.
 *   RP_NAME  e.g. Twent
 *   ORIGIN   e.g. https://twent.xyz (defaults to https://<RP_ID>)
 * SUPABASE_URL / SUPABASE_SERVICE_ROLE_KEY are provided by the platform.
 *
 * Security notes:
 * - register-* requires a live GoTrue session for the same user_id, so only
 *   the account owner can bind keys (and optionally their GitHub token).
 * - auth-* is intentionally unauthenticated: a fresh device has no session.
 *   Possession of the private key IS the authentication.
 * - Challenges are single-use with a 10-minute TTL; counters advance on
 *   every successful auth to block replayed assertions.
 * - GitHub OAuth tokens are stored per-user so a migrated device can
 *   genuinely restore that session. They are readable only via service_role.
 *   If that tradeoff is unacceptable, stop sending github at register time —
 *   GitHub restore then degrades to identity-only like Supabase-native users.
 */

import { createClient } from "npm:@supabase/supabase-js@^2";
import {
  generateAuthenticationOptions,
  generateRegistrationOptions,
  verifyAuthenticationResponse,
  verifyRegistrationResponse,
} from "npm:@simplewebauthn/server@^14";

// ── base64url helpers (hand-rolled: zero extra imports, zero version risk) ──

function b64urlEncode(bytes: Uint8Array): string {
  let s = "";
  for (let i = 0; i < bytes.length; i++) s += String.fromCharCode(bytes[i]);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function b64urlDecode(s: string): Uint8Array {
  const b64 = s.replace(/-/g, "+").replace(/_/g, "/");
  const bin = atob(b64 + "=".repeat((4 - (b64.length % 4)) % 4));
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

// ── env ─────────────────────────────────────────────────────────────────────

const RP_ID = Deno.env.get("RP_ID") ?? "";
const RP_NAME = Deno.env.get("RP_NAME") ?? "Twent";
const ORIGIN = Deno.env.get("ORIGIN") ?? (RP_ID ? `https://${RP_ID}` : "");
const SUPABASE_URL = Deno.env.get("SUPABASE_URL") ?? "";
const SERVICE_KEY = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";

const CHALLENGE_TTL_MS = 10 * 60 * 1000;

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: {
      "content-type": "application/json",
      "access-control-allow-origin": "*",
      "access-control-allow-headers": "authorization, apikey, content-type",
      "access-control-allow-methods": "GET, POST, OPTIONS",
    },
  });

function db() {
  return createClient(SUPABASE_URL, SERVICE_KEY, {
    auth: { persistSession: false, autoRefreshToken: false },
  });
}

async function takeChallenge(supabase: ReturnType<typeof db>, challenge: string) {
  const { data } = await supabase
    .from("restore_challenges")
    .select("challenge,user_id,created_at")
    .eq("challenge", challenge)
    .maybeSingle();
  if (!data) return null;
  await supabase.from("restore_challenges").delete().eq("challenge", challenge);
  if (Date.now() - new Date(data.created_at).getTime() > CHALLENGE_TTL_MS) return null;
  return data as { challenge: string; user_id: string | null };
}

async function authedUserId(req: Request): Promise<string | null> {
  const auth = req.headers.get("authorization") ?? "";
  const token = auth.startsWith("Bearer ") ? auth.slice(7) : "";
  if (!token) return null;
  const supabase = db();
  const { data, error } = await supabase.auth.getUser(token);
  if (error || !data?.user) return null;
  return data.user.id;
}

// ── routes ──────────────────────────────────────────────────────────────────

async function handleRegisterOptions(req: Request) {
  const uid = await authedUserId(req);
  if (!uid) return json({ error: "unauthorized" }, 401);
  let body: { user_id?: string; email?: string };
  try {
    body = await req.json();
  } catch {
    return json({ error: "bad json" }, 400);
  }
  if (!body.user_id || body.user_id !== uid) {
    return json({ error: "user mismatch" }, 403);
  }
  const supabase = db();
  const options = await generateRegistrationOptions({
    rpName: RP_NAME,
    rpID: RP_ID,
    userName: body.email || body.user_id,
    userID: new TextEncoder().encode(body.user_id),
    attestationType: "none",
    authenticatorSelection: { residentKey: "required", userVerification: "preferred" },
  });
  await supabase.from("restore_challenges").upsert(
    { challenge: options.challenge, user_id: body.user_id },
    { onConflict: "challenge" },
  );
  return json(options);
}

async function handleRegisterVerify(req: Request) {
  const uid = await authedUserId(req);
  if (!uid) return json({ error: "unauthorized" }, 401);
  let body: {
    user_id?: string;
    email?: string;
    credential?: unknown;
    github?: { login?: string; token?: string; token_type?: string };
  };
  try {
    body = await req.json();
  } catch {
    return json({ error: "bad json" }, 400);
  }
  if (!body.user_id || body.user_id !== uid || !body.credential) {
    return json({ error: "user mismatch or missing credential" }, 403);
  }
  const supabase = db();
  // The challenge we issued is the only one we accept: try the user's most
  // recent unexpired challenges until one verifies.
  const { data: rows } = await supabase
    .from("restore_challenges")
    .select("challenge,created_at")
    .eq("user_id", body.user_id)
    .order("created_at", { ascending: false })
    .limit(5);
  let verified: Awaited<ReturnType<typeof verifyRegistrationResponse>> | null = null;
  let usedChallenge: string | null = null;
  for (const row of rows ?? []) {
    if (Date.now() - new Date(row.created_at).getTime() > CHALLENGE_TTL_MS) continue;
    try {
      const attempt = await verifyRegistrationResponse({
        response: body.credential as never,
        expectedChallenge: row.challenge,
        expectedOrigin: ORIGIN,
        expectedRPID: RP_ID,
        requireUserVerification: false,
      });
      if (attempt.verified) {
        verified = attempt;
        usedChallenge = row.challenge;
        break;
      }
    } catch {
      // Wrong challenge for this row — try the next recent one.
    }
  }
  if (!verified || !usedChallenge) return json({ verified: false }, 400);
  await supabase.from("restore_challenges").delete().eq("challenge", usedChallenge);

  const info = (verified as unknown as { registrationInfo?: Record<string, unknown> })
    .registrationInfo ?? {};
  const stored = (info.credential ?? {}) as {
    id?: unknown;
    publicKey?: unknown;
    counter?: unknown;
    transports?: unknown;
  };
  if (typeof stored.id !== "string" || !(stored.publicKey instanceof Uint8Array)) {
    return json({ error: "unexpected credential shape" }, 500);
  }
  await supabase.from("restore_credentials").upsert(
    {
      credential_id: stored.id,
      user_id: body.user_id,
      email: body.email ?? "",
      public_key: b64urlEncode(stored.publicKey),
      counter: typeof stored.counter === "number" ? stored.counter : 0,
      transports: Array.isArray(stored.transports) ? stored.transports : [],
      device_type: typeof info.credentialDeviceType === "string" ? info.credentialDeviceType : "unknown",
      backed_up: info.credentialBackedUp === true,
      github_login: body.github?.login ?? null,
      github_token: body.github?.token ?? null,
      github_token_type: body.github?.token_type ?? "bearer",
      last_used_at: new Date().toISOString(),
    },
    { onConflict: "credential_id" },
  );
  return json({ verified: true });
}

async function handleAuthOptions() {
  const supabase = db();
  const options = await generateAuthenticationOptions({
    rpID: RP_ID,
    // Empty allowCredentials: any discoverable restore key for this RP may answer.
    allowCredentials: [],
    userVerification: "preferred",
  });
  await supabase.from("restore_challenges").upsert(
    { challenge: options.challenge, user_id: null },
    { onConflict: "challenge" },
  );
  return json(options);
}

async function handleAuthVerify(req: Request) {
  let body: { assertion?: unknown };
  try {
    body = await req.json();
  } catch {
    return json({ error: "bad json" }, 400);
  }
  const assertion = body.assertion as { id?: unknown } | undefined;
  if (!assertion || typeof assertion.id !== "string") {
    return json({ error: "missing assertion id" }, 400);
  }
  const supabase = db();
  const { data: row } = await supabase
    .from("restore_credentials")
    .select("*")
    .eq("credential_id", assertion.id)
    .maybeSingle();
  if (!row) return json({ verified: false }, 404);

  const { data: challenges } = await supabase
    .from("restore_challenges")
    .select("challenge,created_at")
    .is("user_id", null)
    .order("created_at", { ascending: false })
    .limit(5);
  for (const ch of challenges ?? []) {
    if (Date.now() - new Date(ch.created_at).getTime() > CHALLENGE_TTL_MS) continue;
    try {
      const result = await verifyAuthenticationResponse({
        response: body.assertion as never,
        expectedChallenge: ch.challenge,
        expectedOrigin: ORIGIN,
        expectedRPID: RP_ID,
        credential: {
          id: row.credential_id,
          publicKey: b64urlDecode(row.public_key),
          counter: Number(row.counter ?? 0),
          transports: row.transports ?? undefined,
        },
        requireUserVerification: false,
      });
      if (result.verified) {
        await supabase.from("restore_challenges").delete().eq("challenge", ch.challenge);
        const info = (result as unknown as { authenticationInfo?: Record<string, unknown> })
          .authenticationInfo ?? {};
        const next = typeof info.newCounter === "number" ? info.newCounter : Number(row.counter ?? 0);
        await supabase
          .from("restore_credentials")
          .update({ counter: next, last_used_at: new Date().toISOString() })
          .eq("credential_id", row.credential_id);
        return json({
          verified: true,
          user_id: row.user_id,
          email: row.email,
          github: row.github_token
            ? {
                login: row.github_login,
                token: row.github_token,
                token_type: row.github_token_type ?? "bearer",
              }
            : null,
        });
      }
    } catch {
      // Challenge mismatch — try the next recent one.
    }
  }
  return json({ verified: false }, 400);
}

// ── entry ───────────────────────────────────────────────────────────────────

Deno.serve(async (req: Request) => {
  if (!RP_ID || !SUPABASE_URL || !SERVICE_KEY) {
    return json({ error: "server misconfigured (RP_ID / service key missing)" }, 500);
  }
  if (req.method === "OPTIONS") return json({ ok: true });
  try {
    const url = new URL(req.url);
    const path = url.pathname.replace(/\/+$/, "");
    if (req.method === "GET" && (path === "" || path.endsWith("/restorecredentials") || path.endsWith("/health"))) {
      return json({ ok: true, rpId: RP_ID });
    }
    if (req.method !== "POST") return json({ error: "method not allowed" }, 405);
    if (path.endsWith("/register-options")) return await handleRegisterOptions(req);
    if (path.endsWith("/register-verify")) return await handleRegisterVerify(req);
    if (path.endsWith("/auth-options")) return await handleAuthOptions();
    if (path.endsWith("/auth-verify")) return await handleAuthVerify(req);
    return json({ error: "not found" }, 404);
  } catch (e) {
    console.error("restore-credentials error", e);
    return json({ error: "internal error" }, 500);
  }
});
