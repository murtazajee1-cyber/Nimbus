-- Phase 0: stabilize 1:1 chats + OTPK claim.
-- Run once in Supabase SQL Editor (safe to re-run).

-- ── 1) Atomically claim one unused OTPK for a peer (security definer) ─────
create or replace function public.claim_one_time_prekey(p_owner_id uuid)
returns table (key_id int, public_key text)
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then
    raise exception 'not authenticated';
  end if;

  return query
  with picked as (
    select ot.ctid
    from one_time_prekeys ot
    where ot.user_id = p_owner_id
      and ot.consumed_at is null
    order by ot.key_id desc
    for update skip locked
    limit 1
  ),
  claimed as (
    update one_time_prekeys ot
    set consumed_at = now()
    from picked
    where ot.ctid = picked.ctid
    returning ot.key_id, ot.public_key
  )
  select claimed.key_id, claimed.public_key from claimed;
end;
$$;

grant execute on function public.claim_one_time_prekey(uuid) to authenticated;

-- ── 2) One shared 1:1 chat per user pair (advisory lock against races) ────
drop function if exists public.get_or_create_direct_chat(uuid);

create or replace function public.get_or_create_direct_chat(p_peer_id uuid)
returns table (chat_id uuid)
language plpgsql
security definer
set search_path = public
as $$
declare
  me uuid := auth.uid();
  existing uuid;
  new_id uuid;
  peer_name text;
begin
  if me is null then
    raise exception 'not authenticated';
  end if;
  if p_peer_id is null or p_peer_id = me then
    raise exception 'invalid peer';
  end if;

  -- Serialize create for this unordered pair
  perform pg_advisory_xact_lock(
    hashtext(least(me::text, p_peer_id::text)),
    hashtext(greatest(me::text, p_peer_id::text))
  );

  select c.id into existing
  from chats c
  join chat_members a on a.chat_id = c.id and a.user_id = me
  join chat_members b on b.chat_id = c.id and b.user_id = p_peer_id
  where coalesce(c.is_group, false) = false
    and (
      select count(*) from chat_members cm where cm.chat_id = c.id
    ) = 2
  order by (
    select count(*) from messages msg where msg.chat_id = c.id
  ) desc,
  c.created_at asc nulls last,
  c.id
  limit 1;

  if existing is not null then
    return query select existing;
    return;
  end if;

  select coalesce(display_name, 'Direct') into peer_name
  from profiles
  where id = p_peer_id;

  new_id := gen_random_uuid();
  insert into chats (id, title, is_group, peer_id)
  values (new_id, coalesce(peer_name, 'Direct'), false, p_peer_id);

  insert into chat_members (chat_id, user_id)
  values (new_id, me), (new_id, p_peer_id)
  on conflict do nothing;

  return query select new_id;
end;
$$;

grant execute on function public.get_or_create_direct_chat(uuid) to authenticated;

-- ── 3) Safe duplicate cleanup: reassign messages, then delete empties ─────
-- Preview first:
--   select * from public.preview_duplicate_direct_chats();

create or replace function public.preview_duplicate_direct_chats()
returns table (
  user_a uuid,
  user_b uuid,
  keep_chat_id uuid,
  dupe_chat_id uuid,
  keep_message_count bigint,
  dupe_message_count bigint
)
language sql
stable
security definer
set search_path = public
as $$
  with pairs as (
    select
      least(m1.user_id, m2.user_id) as user_a,
      greatest(m1.user_id, m2.user_id) as user_b,
      m1.chat_id,
      (select count(*) from messages msg where msg.chat_id = m1.chat_id) as message_count,
      c.created_at
    from chat_members m1
    join chat_members m2
      on m1.chat_id = m2.chat_id and m1.user_id < m2.user_id
    join chats c on c.id = m1.chat_id
    where coalesce(c.is_group, false) = false
      and (
        select count(*) from chat_members cm where cm.chat_id = m1.chat_id
      ) = 2
  ),
  ranked as (
    select
      *,
      row_number() over (
        partition by user_a, user_b
        order by message_count desc, created_at asc nulls last, chat_id
      ) as rn
    from pairs
  ),
  keepers as (
    select user_a, user_b, chat_id as keep_chat_id, message_count as keep_message_count
    from ranked
    where rn = 1
  ),
  dupes as (
    select user_a, user_b, chat_id as dupe_chat_id, message_count as dupe_message_count
    from ranked
    where rn > 1
  )
  select
    k.user_a,
    k.user_b,
    k.keep_chat_id,
    d.dupe_chat_id,
    k.keep_message_count,
    d.dupe_message_count
  from keepers k
  join dupes d using (user_a, user_b);
$$;

grant execute on function public.preview_duplicate_direct_chats() to authenticated;

create or replace function public.cleanup_duplicate_direct_chats()
returns table (reassigned_messages bigint, deleted_chats bigint)
language plpgsql
security definer
set search_path = public
as $$
declare
  moved bigint := 0;
  deleted bigint := 0;
  r record;
  n bigint;
begin
  for r in select * from public.preview_duplicate_direct_chats()
  loop
    update messages
    set chat_id = r.keep_chat_id
    where chat_id = r.dupe_chat_id
      and id not in (select id from messages where chat_id = r.keep_chat_id);

    get diagnostics n = row_count;
    moved := moved + n;

    -- Drop any leftover rows that collided on primary key after remapping attempt
    delete from messages where chat_id = r.dupe_chat_id;
    delete from chat_members where chat_id = r.dupe_chat_id;
    delete from chats where id = r.dupe_chat_id;
    deleted := deleted + 1;
  end loop;

  return query select moved, deleted;
end;
$$;

grant execute on function public.cleanup_duplicate_direct_chats() to authenticated;

-- Optional one-shot (run after reviewing preview):
-- select * from public.preview_duplicate_direct_chats();
-- select * from public.cleanup_duplicate_direct_chats();
