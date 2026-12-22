-- Phase 6 (no Firebase / no Edge Functions)
-- Locked-screen alerts use an Android foreground Realtime listener in the app.
-- You do NOT need this SQL for the default path.
--
-- Optional later (still no Firebase): Database Webhook → ntfy.sh
-- 1) Create a private topic on https://ntfy.sh (or self-host)
-- 2) Supabase Dashboard → Database → Webhooks → messages INSERT
--    URL: https://ntfy.sh/<your-topic>
--    Headers: Title: Nimbus, Priority: high
--    Body template: New message (open Nimbus) — never include ciphertext plaintext
-- 3) Install the ntfy Android app and subscribe to the same topic
--
-- That path is optional; RealtimeListenerService is the primary WhatsApp-like design.

-- Optional table if you later store per-user ntfy topics (not required now):
create table if not exists device_notify_topics (
  user_id uuid primary key references profiles(id) on delete cascade,
  topic text not null,
  updated_at timestamptz not null default now()
);

alter table device_notify_topics enable row level security;

drop policy if exists "device_notify_topics own" on device_notify_topics;
create policy "device_notify_topics own" on device_notify_topics
  for all
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);
