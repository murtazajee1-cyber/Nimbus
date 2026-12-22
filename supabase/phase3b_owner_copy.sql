-- Multi-device readable history (WhatsApp-style).
-- After a message is read on one phone, store an identity-sealed copy so a new phone
-- (same account password / restored identity keys) can show plaintext without the old ratchet.
--
-- Run in Supabase SQL Editor (safe to re-run).

alter table messages add column if not exists owner_copy text;

notify pgrst, 'reload schema';
