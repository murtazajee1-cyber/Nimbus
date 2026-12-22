-- SAFE replacement for the old cleanup script.
-- Prefer: run supabase/phase0_stabilize.sql then:
--   select * from public.preview_duplicate_direct_chats();
--   select * from public.cleanup_duplicate_direct_chats();
--
-- This file only documents the safe path. Do NOT delete chats before
-- reassigning messages (ON DELETE CASCADE would wipe history).

select * from public.preview_duplicate_direct_chats();
-- Uncomment after reviewing preview:
-- select * from public.cleanup_duplicate_direct_chats();
