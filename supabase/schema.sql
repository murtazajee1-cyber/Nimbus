-- Nimbus firm schema: Auth-backed RLS, chat membership, E2E key directory, ciphertext messages.
-- Run in Supabase SQL Editor (can re-run safely with IF NOT EXISTS / DROP POLICY IF EXISTS).

-- ── Firm enrollment ──────────────────────────────────────────────────────
create table if not exists firm_members (
  email text primary key,
  display_name text,
  role text not null default 'member' check (role in ('member', 'admin')),
  is_active boolean not null default true,
  invited_at timestamptz default now()
);

-- ── Profiles (id = auth.users.id) ────────────────────────────────────────
create table if not exists profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  display_name text not null,
  phone_number text,
  email text,
  avatar_url text,
  about text default 'Available',
  created_at timestamptz default now()
);

-- ── Chats + membership ───────────────────────────────────────────────────
create table if not exists chats (
  id uuid primary key default gen_random_uuid(),
  title text not null,
  is_group boolean default false,
  peer_id uuid references profiles(id),
  created_at timestamptz default now()
);

create table if not exists chat_members (
  chat_id uuid not null references chats(id) on delete cascade,
  user_id uuid not null references profiles(id) on delete cascade,
  joined_at timestamptz default now(),
  primary key (chat_id, user_id)
);

-- ── Messages (ciphertext on server; plaintext never stored in cloud) ─────
create table if not exists messages (
  id uuid primary key default gen_random_uuid(),
  chat_id uuid not null references chats(id) on delete cascade,
  sender_id uuid not null references profiles(id),
  -- legacy plaintext column kept nullable for migration; prefer ciphertext
  text text,
  ciphertext text,
  message_type text default 'WHISPER', -- PREKEY | WHISPER | SENDER_KEY
  ratchet_header text,
  type text default 'TEXT', -- TEXT | IMAGE | SYSTEM
  media_url text,
  media_key_ciphertext text,
  status text default 'SENT',
  created_at timestamptz default now()
);

-- ── Signal-style public key directory ────────────────────────────────────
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

create table if not exists message_audit (
  id bigserial primary key,
  chat_id uuid,
  sender_id uuid,
  message_id uuid,
  event text not null,
  created_at timestamptz default now()
);

-- Realtime
do $$ begin
  alter publication supabase_realtime add table messages;
exception when duplicate_object then null;
end $$;

do $$ begin
  alter publication supabase_realtime add table chat_members;
exception when duplicate_object then null;
end $$;

-- ── RLS ──────────────────────────────────────────────────────────────────
alter table firm_members enable row level security;
alter table profiles enable row level security;
alter table chats enable row level security;
alter table chat_members enable row level security;
alter table messages enable row level security;
alter table user_keys enable row level security;
alter table one_time_prekeys enable row level security;
alter table devices enable row level security;
alter table message_audit enable row level security;

-- Drop learning/public policies if present
drop policy if exists "public read profiles" on profiles;
drop policy if exists "public write profiles" on profiles;
drop policy if exists "public update profiles" on profiles;
drop policy if exists "public read chats" on chats;
drop policy if exists "public write chats" on chats;
drop policy if exists "public update chats" on chats;
drop policy if exists "public read messages" on messages;
drop policy if exists "public write messages" on messages;
drop policy if exists "public update messages" on messages;
drop policy if exists "public delete messages" on messages;

-- firm_members: allow invite lookup (anon + authenticated)
drop policy if exists "members read own invite" on firm_members;
drop policy if exists "firm_members read invites" on firm_members;
create policy "firm_members read invites" on firm_members
  for select using (true);

-- profiles
drop policy if exists "profiles select authenticated" on profiles;
create policy "profiles select authenticated" on profiles
  for select to authenticated using (true);

drop policy if exists "profiles insert self" on profiles;
create policy "profiles insert self" on profiles
  for insert to authenticated with check (id = auth.uid());

drop policy if exists "profiles update self" on profiles;
create policy "profiles update self" on profiles
  for update to authenticated using (id = auth.uid());

-- chats: member only
drop policy if exists "chats select member" on chats;
create policy "chats select member" on chats
  for select to authenticated
  using (exists (
    select 1 from chat_members m where m.chat_id = chats.id and m.user_id = auth.uid()
  ));

drop policy if exists "chats insert authenticated" on chats;
create policy "chats insert authenticated" on chats
  for insert to authenticated with check (true);

drop policy if exists "chats update member" on chats;
create policy "chats update member" on chats
  for update to authenticated
  using (exists (
    select 1 from chat_members m where m.chat_id = chats.id and m.user_id = auth.uid()
  ));

-- chat_members
drop policy if exists "chat_members select" on chat_members;
create policy "chat_members select" on chat_members
  for select to authenticated
  using (
    user_id = auth.uid()
    or exists (
      select 1 from chat_members m2
      where m2.chat_id = chat_members.chat_id and m2.user_id = auth.uid()
    )
  );

drop policy if exists "chat_members insert" on chat_members;
create policy "chat_members insert" on chat_members
  for insert to authenticated with check (true);

-- messages: members only; ciphertext ok to read
drop policy if exists "messages select member" on messages;
create policy "messages select member" on messages
  for select to authenticated
  using (exists (
    select 1 from chat_members m where m.chat_id = messages.chat_id and m.user_id = auth.uid()
  ));

drop policy if exists "messages insert member" on messages;
create policy "messages insert member" on messages
  for insert to authenticated
  with check (
    sender_id = auth.uid()
    and exists (
      select 1 from chat_members m where m.chat_id = messages.chat_id and m.user_id = auth.uid()
    )
  );

drop policy if exists "messages update member" on messages;
create policy "messages update member" on messages
  for update to authenticated
  using (exists (
    select 1 from chat_members m where m.chat_id = messages.chat_id and m.user_id = auth.uid()
  ));

drop policy if exists "messages delete member" on messages;
create policy "messages delete member" on messages
  for delete to authenticated
  using (
    sender_id = auth.uid()
    or exists (
      select 1 from chat_members m where m.chat_id = messages.chat_id and m.user_id = auth.uid()
    )
  );

-- user_keys / prekeys: public read for session setup; write own
drop policy if exists "user_keys select" on user_keys;
create policy "user_keys select" on user_keys for select to authenticated using (true);
drop policy if exists "user_keys upsert own" on user_keys;
create policy "user_keys upsert own" on user_keys
  for all to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());

drop policy if exists "otpk select" on one_time_prekeys;
create policy "otpk select" on one_time_prekeys for select to authenticated using (true);
drop policy if exists "otpk write own" on one_time_prekeys;
create policy "otpk write own" on one_time_prekeys
  for all to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());

drop policy if exists "devices select" on devices;
create policy "devices select" on devices for select to authenticated using (true);
drop policy if exists "devices write own" on devices;
create policy "devices write own" on devices
  for all to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());

-- audit: insert by members; select admin via service role mostly
drop policy if exists "audit insert" on message_audit;
create policy "audit insert" on message_audit
  for insert to authenticated with check (sender_id = auth.uid());

-- Seed example invites (replace emails for your firm)
insert into firm_members (email, display_name, role)
values
  ('admin@firm.local', 'Firm Admin', 'admin'),
  ('alice@firm.local', 'Alice', 'member'),
  ('bob@firm.local', 'Bob', 'member')
on conflict (email) do nothing;
