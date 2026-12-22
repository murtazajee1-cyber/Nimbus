-- Phase 4: online / last seen on profiles + Realtime for live updates.
-- Typing uses Supabase Realtime Broadcast (no table) — see RealtimePresenceObserver.

alter table profiles add column if not exists is_online boolean not null default false;
alter table profiles add column if not exists last_seen_at timestamptz;

-- Allow authenticated users to read peer presence (existing SELECT policies usually cover this).
-- Users may only update their own row (profiles upsert policy already scoped to auth.uid()).

do $$
begin
    alter publication supabase_realtime add table profiles;
exception
    when duplicate_object then null;
end $$;

notify pgrst, 'reload schema';
