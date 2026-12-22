-- Create private Storage bucket for encrypted media (run in SQL or Dashboard → Storage).
insert into storage.buckets (id, name, public)
values ('chat-media', 'chat-media', false)
on conflict (id) do nothing;

-- Authenticated users can upload/download their firm media objects
drop policy if exists "chat media auth upload" on storage.objects;
create policy "chat media auth upload" on storage.objects
  for insert to authenticated
  with check (bucket_id = 'chat-media');

drop policy if exists "chat media auth read" on storage.objects;
create policy "chat media auth read" on storage.objects
  for select to authenticated
  using (bucket_id = 'chat-media');
