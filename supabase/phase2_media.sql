-- Phase 2: media messages (no schema change — uses existing media_url + ciphertext columns).
-- Ensure private storage bucket exists (run storage_setup.sql if not already applied).

-- Optional index for fetching image messages in a chat.
CREATE INDEX IF NOT EXISTS idx_messages_chat_type
    ON public.messages (chat_id, type)
    WHERE type = 'IMAGE';
