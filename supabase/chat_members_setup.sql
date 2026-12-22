-- Run in Supabase SQL Editor if chat_members / user_keys are missing.
-- Required so both users see the same chats and E2E keys can be published.

create table if not exists chat_members (
  chat_id uuid not null references chats(id) on delete cascade,
  user_id uuid not null references profiles(id) on delete cascade,
  joined_at timestamptz default now(),
  primary key (chat_id, user_id)
);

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

alter table chat_members enable row level security;
alter table user_keys enable row level security;
alter table one_time_prekeys enable row level security;
alter table devices enable row level security;

drop policy if exists "chat_members select" on chat_members;
create policy "chat_members select" on chat_members
  for select to authenticated using (true);

drop policy if exists "chat_members insert" on chat_members;
create policy "chat_members insert" on chat_members
  for insert to authenticated with check (true);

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

-- Realtime (optional)
do $$ begin
  alter publication supabase_realtime add table messages;
exception when duplicate_object then null;
end $$;

do $$ begin
  alter publication supabase_realtime add table chat_members;
exception when duplicate_object then null;
end $$;
