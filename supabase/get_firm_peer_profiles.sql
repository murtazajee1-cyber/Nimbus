-- Fixes: signed-in firm users not seeing each other in + New chat.
-- Run once in Supabase SQL Editor.

alter table profiles add column if not exists email text;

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

update profiles p
set email = lower(u.email)
from auth.users u
where p.id = u.id and (p.email is null or p.email = '');

-- Finds firm colleagues by auth email (works even if profiles row was missing fields)
create or replace function public.get_firm_peer_profiles()
returns table (
  id uuid,
  display_name text,
  phone_number text,
  email text,
  avatar_url text,
  about text,
  created_at timestamptz
)
language sql
stable
security definer
set search_path = public
as $$
  select
    u.id,
    coalesce(p.display_name, fm.display_name, split_part(u.email, '@', 1)) as display_name,
    p.phone_number,
    lower(u.email) as email,
    p.avatar_url,
    coalesce(p.about, 'Available') as about,
    p.created_at
  from auth.users u
  inner join firm_members fm on lower(fm.email) = lower(u.email)
  left join profiles p on p.id = u.id
  where fm.is_active = true
    and exists (
      select 1
      from firm_members my_fm
      inner join auth.users me on lower(me.email) = lower(my_fm.email)
      where me.id = auth.uid()
        and my_fm.is_active = true
    )
    and lower(u.email) != (
      select lower(me.email)
      from auth.users me
      where me.id = auth.uid()
    );
$$;

grant execute on function public.get_firm_peer_profiles() to authenticated;
