ALTER TABLE messages ADD COLUMN client_message_id INTEGER NOT NULL DEFAULT 0;
ALTER TABLE messages ADD COLUMN metadata TEXT;
ALTER TABLE messages ADD COLUMN updated_at INTEGER;

-- The server ID is unique within a conversation. A client ID is scoped to the author too.
CREATE TRIGGER reconcile_message_insert AFTER INSERT ON messages
BEGIN
  UPDATE messages SET client_message_id = (
    SELECT client_message_id FROM local_messages
    WHERE conversation_id = NEW.conversation_id AND server_message_id = NEW.message_id
      AND sender_id = NEW.sender_id
  )
  WHERE NEW.client_message_id = 0 AND conversation_id = NEW.conversation_id AND message_id = NEW.message_id
    AND EXISTS (SELECT 1 FROM local_messages WHERE conversation_id = NEW.conversation_id
                AND server_message_id = NEW.message_id AND sender_id = NEW.sender_id);

  DELETE FROM local_messages WHERE conversation_id = NEW.conversation_id AND server_message_id = NEW.message_id;
  DELETE FROM local_messages WHERE NEW.client_message_id > 0 AND client_message_id = NEW.client_message_id
    AND conversation_id = NEW.conversation_id AND sender_id = NEW.sender_id AND server_message_id IS NULL;
END;

-- A history result without a client ID may already be on disk when HTTP completes.
CREATE TRIGGER reconcile_http_ack AFTER UPDATE OF server_message_id ON local_messages
WHEN NEW.server_message_id IS NOT NULL AND EXISTS (
  SELECT 1 FROM messages WHERE conversation_id = NEW.conversation_id AND message_id = NEW.server_message_id
)
BEGIN
  UPDATE messages SET client_message_id = NEW.client_message_id
    WHERE conversation_id = NEW.conversation_id AND message_id = NEW.server_message_id
      AND sender_id = NEW.sender_id AND client_message_id = 0;
  DELETE FROM local_messages WHERE client_message_id = NEW.client_message_id;
END;

UPDATE local_messages SET server_message_id = server_message_id WHERE server_message_id IS NOT NULL;
PRAGMA user_version = 2;
