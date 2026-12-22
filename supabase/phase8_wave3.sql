-- Wave 3: group chats — member roles, leave/remove, optional group avatar.
-- Run in Supabase SQL Editor.

alter table chats add column if not exists created_by uuid references profiles(id);
alter table chats add column if not exists avatar_url text;

alter table chat_members add column if not exists role text not null default 'member';

do $$ begin
  alter table chat_members drop constraint if exists chat_members_role_check;
  alter table chat_members add constraint chat_members_role_check
    check (role in ('member', 'admin'));
exception when others then null;
end $$;

drop policy if exists "chat_members delete member or admin" on chat_members;
create policy "chat_members delete member or admin" on chat_members
  for delete to authenticated
  using (
    user_id = auth.uid()
    or exists (
      select 1 from chat_members me
      where me.chat_id = chat_members.chat_id
        and me.user_id = auth.uid()
        and me.role = 'admin'
    )
  );

drop policy if exists "chat_members update admin" on chat_members;
create policy "chat_members update admin" on chat_members
  for update to authenticated
  using (
    exists (
      select 1 from chat_members me
      where me.chat_id = chat_members.chat_id
        and me.user_id = auth.uid()
        and me.role = 'admin'
    )
  );
