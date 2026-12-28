ALTER TABLE sync_meta ADD COLUMN key_id TEXT;

-- Invalidate the last unsealed checkpoint in the same transaction as opt-in.
CREATE TRIGGER seal_existing_library AFTER UPDATE OF key_id ON sync_meta
WHEN OLD.key_id IS NULL AND NEW.key_id IS NOT NULL
BEGIN
  DELETE FROM playback WHERE user_id = NEW.user_id;
END;
CREATE TRIGGER seal_new_library AFTER INSERT ON sync_meta
WHEN NEW.key_id IS NOT NULL
BEGIN
  DELETE FROM playback WHERE user_id = NEW.user_id;
END;

CREATE TABLE community (
  year INTEGER NOT NULL,
  contributor TEXT NOT NULL,
  summary TEXT NOT NULL,
  PRIMARY KEY(year, contributor)
) WITHOUT ROWID;
