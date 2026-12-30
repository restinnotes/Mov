-- Password-derived E2EE (Argon2id + HKDF one-way derivation + random 32-byte DEK wrapped by EncKey).
-- Existing accounts remain on auth_mode = 'legacy' until upgraded.
ALTER TABLE users ADD COLUMN auth_mode TEXT NOT NULL DEFAULT 'legacy';
ALTER TABLE users ADD COLUMN kdf_alg TEXT;
ALTER TABLE users ADD COLUMN kdf_params TEXT;
ALTER TABLE users ADD COLUMN kdf_salt TEXT;
ALTER TABLE users ADD COLUMN dek_key_id TEXT;
ALTER TABLE users ADD COLUMN wrapped_dek TEXT;
