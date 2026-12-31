ALTER TABLE messages ADD COLUMN thread_root_id INTEGER;
CREATE INDEX messages_by_thread ON messages(conversation_id, thread_root_id, message_id);
CREATE INDEX message_references ON messages(conversation_id, reply_to_message_id);

-- A quote cannot outlive the content visible to this account.
UPDATE messages SET reply_content_preview = NULL, reply_sender_id = NULL, reply_sender_nickname = NULL
WHERE reply_to_message_id IS NOT NULL;
CREATE TRIGGER clear_deleted_quote AFTER DELETE ON messages BEGIN
  UPDATE messages SET reply_content_preview = NULL, reply_sender_id = NULL, reply_sender_nickname = NULL
  WHERE conversation_id = OLD.conversation_id AND reply_to_message_id = OLD.message_id;
END;
CREATE TRIGGER clear_recalled_quote AFTER UPDATE OF recalled ON messages WHEN NEW.recalled = 1 BEGIN
  UPDATE messages SET reply_content_preview = NULL, reply_sender_id = NULL, reply_sender_nickname = NULL
  WHERE conversation_id = NEW.conversation_id AND reply_to_message_id = NEW.message_id;
END;
PRAGMA user_version = 3;
