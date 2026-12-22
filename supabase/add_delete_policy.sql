-- 1) See current policies on messages
select policyname, cmd, qual
from pg_policies
where tablename = 'messages';

-- 2) Allow the Android app (anon key) to DELETE rows
drop policy if exists "public delete messages" on messages;
create policy "public delete messages"
on messages
for delete
using (true);

-- 3) Confirm DELETE policy exists
select policyname, cmd
from pg_policies
where tablename = 'messages' and cmd = 'DELETE';
