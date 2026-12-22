-- Phase 3: multi-device E2E — restore encryption keys on a new phone using account password.
-- Also stores a sender-only copy of each message so you can read your own sent messages on a new device.

-- Encrypted identity + OTPK pool (only the account owner can read/write).
create table if not exists identity_backups (
    user_id uuid primary key references auth.users (id) on delete cascade,
    salt text not null,
    ciphertext text not null,
    updated_at timestamptz not null default now()
);

alter table identity_backups enable row level security;

drop policy if exists "identity_backups select own" on identity_backups;
create policy "identity_backups select own" on identity_backups
    for select to authenticated using (user_id = auth.uid());

drop policy if exists "identity_backups upsert own" on identity_backups;
create policy "identity_backups upsert own" on identity_backups
    for all to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());

-- Sender-only sealed plaintext (encrypted with sender's identity key — not readable by peer).
alter table messages add column if not exists sender_copy text;

-- Refresh PostgREST schema cache so the API sees the new column immediately.
notify pgrst, 'reload schema';
