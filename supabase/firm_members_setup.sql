-- Run this in Supabase → SQL Editor if firm_members table is missing.
-- Safe to re-run.

create table if not exists firm_members (
  email text primary key,
  display_name text,
  role text not null default 'member' check (role in ('member', 'admin')),
  is_active boolean not null default true,
  invited_at timestamptz default now()
);

alter table firm_members enable row level security;

drop policy if exists "firm_members read invites" on firm_members;
create policy "firm_members read invites" on firm_members
  for select using (true);

-- Add your team (lowercase emails — must match app sign-up email exactly)
insert into firm_members (email, display_name, role)
values
  ('admin@example.com', 'Admin', 'admin'),
  ('member@example.com', 'Member', 'member')
on conflict (email) do update
  set is_active = true,
      display_name = excluded.display_name,
      role = excluded.role;
