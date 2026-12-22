-- Phase 1: delivery + read receipts (WhatsApp-style ticks).
-- Run once in Supabase SQL Editor (safe to re-run).

-- Speed up read-receipt bulk updates (open chat → mark peer's messages READ).
create index if not exists messages_chat_sender_status_idx
  on messages (chat_id, sender_id, status);

-- Ensure status column exists (from messages_e2e_setup.sql).
alter table messages add column if not exists status text default 'SENT';

notify pgrst, 'reload schema';
