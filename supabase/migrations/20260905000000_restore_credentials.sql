-- Zero-Tap Sign-In: restore-key storage.
-- Service_role (Edge Function) bypasses RLS; RLS is enabled with no
-- policies so anon/authenticated keys can read nothing here.

create table if not exists restore_credentials (
  credential_id text primary key,
  user_id text not null,
  email text not null default '',
  public_key text not null,
  counter bigint not null default 0,
  transports text[] not null default '{}',
  device_type text not null default 'unknown',
  backed_up boolean not null default false,
  github_login text,
  github_token text,
  github_token_type text not null default 'bearer',
  created_at timestamptz not null default now(),
  last_used_at timestamptz
);

create index if not exists restore_credentials_user_id_idx
  on restore_credentials (user_id);

create table if not exists restore_challenges (
  challenge text primary key,
  user_id text,
  created_at timestamptz not null default now()
);

alter table restore_credentials enable row level security;
alter table restore_challenges enable row level security;
