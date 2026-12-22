-- E2E encryption tables (required before sending messages).
-- Error without this: "Could not find the table public.user_keys"
-- Run once in Supabase SQL Editor, then Sign out + Sign in on BOTH phones.

create table if not exists user_keys (
  user_id uuid primary key references profiles(id) on delete cascade,
  identity_key_pub text not null,
  signed_prekey_pub text not null,
  signed_prekey_sig text not null,
  signed_prekey_id int not null default 1,
  registration_id int not null,
  device_id int not null default 1,
  updated_at timestamptz default now()
);

create table if not exists one_time_prekeys (
  user_id uuid not null references profiles(id) on delete cascade,
  key_id int not null,
  public_key text not null,
  consumed_at timestamptz,
  primary key (user_id, key_id)
);

create table if not exists devices (
  user_id uuid not null references profiles(id) on delete cascade,
  device_id int not null,
  device_name text,
  identity_key_pub text not null,
  revoked boolean not null default false,
  created_at timestamptz default now(),
  primary key (user_id, device_id)
);

alter table user_keys enable row level security;
alter table one_time_prekeys enable row level security;
alter table devices enable row level security;

drop policy if exists "user_keys select" on user_keys;
create policy "user_keys select" on user_keys
  for select to authenticated using (true);

drop policy if exists "user_keys write own" on user_keys;
create policy "user_keys write own" on user_keys
  for all to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());

drop policy if exists "otpk select" on one_time_prekeys;
create policy "otpk select" on one_time_prekeys
  for select to authenticated using (true);

drop policy if exists "otpk write own" on one_time_prekeys;
create policy "otpk write own" on one_time_prekeys
  for all to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());

drop policy if exists "devices select" on devices;
create policy "devices select" on devices
  for select to authenticated using (true);

drop policy if exists "devices write own" on devices;
create policy "devices write own" on devices
  for all to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());

-- Verify both users have keys (should return 2 rows after both phones sign in):
-- select p.email, uk.user_id, uk.updated_at from user_keys uk
-- join profiles p on p.id = uk.user_id;
