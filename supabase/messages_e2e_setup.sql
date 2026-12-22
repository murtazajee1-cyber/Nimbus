-- Upgrade the legacy messages table for E2E encrypted messaging.
-- Error without this: "Could not find the 'ciphertext' column of 'messages'"
-- Run once in Supabase SQL Editor.

alter table messages add column if not exists ciphertext text;
alter table messages add column if not exists message_type text default 'WHISPER';
alter table messages add column if not exists ratchet_header text;
alter table messages add column if not exists media_key_ciphertext text;
alter table messages add column if not exists status text default 'SENT';

-- Plaintext must be nullable — server stores ciphertext only
alter table messages alter column text drop not null;

-- RLS: chat members can read/write (safe to re-run)
alter table messages enable row level security;

drop policy if exists "public read messages" on messages;
drop policy if exists "public write messages" on messages;
drop policy if exists "public update messages" on messages;
drop policy if exists "public delete messages" on messages;

drop policy if exists "messages select member" on messages;
create policy "messages select member" on messages
  for select to authenticated
  using (exists (
    select 1 from chat_members m
    where m.chat_id = messages.chat_id and m.user_id = auth.uid()
  ));

drop policy if exists "messages insert member" on messages;
create policy "messages insert member" on messages
  for insert to authenticated
  with check (
    sender_id = auth.uid()
    and exists (
      select 1 from chat_members m
      where m.chat_id = messages.chat_id and m.user_id = auth.uid()
    )
  );

drop policy if exists "messages update member" on messages;
create policy "messages update member" on messages
  for update to authenticated
  using (exists (
    select 1 from chat_members m
    where m.chat_id = messages.chat_id and m.user_id = auth.uid()
  ));

drop policy if exists "messages delete member" on messages;
create policy "messages delete member" on messages
  for delete to authenticated
  using (
    sender_id = auth.uid()
    or exists (
      select 1 from chat_members m
      where m.chat_id = messages.chat_id and m.user_id = auth.uid()
    )
  );

-- Realtime (optional)
do $$ begin
  alter publication supabase_realtime add table messages;
exception when duplicate_object then null;
end $$;

-- Refresh PostgREST schema cache (Supabase API)
notify pgrst, 'reload schema';
