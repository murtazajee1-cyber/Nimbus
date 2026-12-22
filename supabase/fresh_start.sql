-- Run this after wiping Supabase. Sets up everything needed for New chat to work.

-- 1) Firm invite list (required)
create table if not exists firm_members (
  email text primary key,
  display_name text,
  role text not null default 'member' check (role in ('member', 'admin')),
  is_active boolean not null default true,
  invited_at timestamptz default now()
);

alter table firm_members enable row level security;
drop policy if exists "firm_members read invites" on firm_members;
create policy "firm_members read invites" on firm_members for select using (true);

insert into firm_members (email, display_name, role)
values
  ('admin@example.com', 'Admin', 'admin'),
  ('member@example.com', 'Member', 'member')
on conflict (email) do update
  set is_active = true,
      display_name = excluded.display_name;

-- 2) Profiles must store email (to match firm_members)
alter table profiles add column if not exists email text;

-- 3) Let signed-in users read each other's profiles
alter table profiles enable row level security;
drop policy if exists "profiles select authenticated" on profiles;
create policy "profiles select authenticated" on profiles
  for select to authenticated using (true);

drop policy if exists "profiles insert self" on profiles;
create policy "profiles insert self" on profiles
  for insert to authenticated with check (id = auth.uid());

drop policy if exists "profiles update self" on profiles;
create policy "profiles update self" on profiles
  for update to authenticated using (id = auth.uid());

-- 4) Backfill email for users who already signed in before this script
update profiles p
set email = lower(u.email)
from auth.users u
where p.id = u.id and (p.email is null or p.email = '');

-- 5) Peer discovery for + New chat (required for two devices to see each other)
--    Run supabase/get_firm_peer_profiles.sql

-- 6) Let admins invite employees from the app (Settings → Manage firm invites)
--    Run supabase/firm_members_admin_policies.sql if not already applied.
