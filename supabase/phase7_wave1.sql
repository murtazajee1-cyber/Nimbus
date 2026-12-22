-- Wave 1: quoted reply metadata + delete-for-everyone tombstone.
-- Run in Supabase SQL Editor. Safe to re-run.

alter table messages add column if not exists reply_to_id uuid;
alter table messages add column if not exists deleted_for_everyone boolean not null default false;

-- Public avatars (profile photo is not E2E; chats remain encrypted).
insert into storage.buckets (id, name, public)
values ('avatars', 'avatars', true)
on conflict (id) do nothing;

drop policy if exists "avatars auth upload" on storage.objects;
create policy "avatars auth upload" on storage.objects
  for insert to authenticated
  with check (bucket_id = 'avatars');

drop policy if exists "avatars auth update" on storage.objects;
create policy "avatars auth update" on storage.objects
  for update to authenticated
  using (bucket_id = 'avatars');

drop policy if exists "avatars public read" on storage.objects;
create policy "avatars public read" on storage.objects
  for select
  using (bucket_id = 'avatars');
