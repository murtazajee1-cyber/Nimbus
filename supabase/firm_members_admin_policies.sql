-- Allow firm admins to invite / deactivate employees from the Android app.
-- Run once in Supabase SQL Editor.

create or replace function public.is_firm_admin()
returns boolean
language sql
stable
security definer
set search_path = public
as $$
  select exists (
    select 1
    from firm_members fm
    inner join auth.users u on lower(u.email) = lower(fm.email)
    where u.id = auth.uid()
      and fm.role = 'admin'
      and fm.is_active = true
  );
$$;

grant execute on function public.is_firm_admin() to authenticated;

drop policy if exists "firm_members admin insert" on firm_members;
create policy "firm_members admin insert" on firm_members
  for insert to authenticated
  with check (public.is_firm_admin());

drop policy if exists "firm_members admin update" on firm_members;
create policy "firm_members admin update" on firm_members
  for update to authenticated
  using (public.is_firm_admin())
  with check (public.is_firm_admin());
