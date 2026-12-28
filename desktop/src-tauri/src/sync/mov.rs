use crate::error::{AppError, AppResult};
use base64::{engine::general_purpose::STANDARD, Engine};
use rand::{rngs::OsRng, RngCore};
use ring::aead::{Aad, LessSafeKey, Nonce, UnboundKey, AES_256_GCM};
use serde_json::{json, Value};
use sha2::{Digest, Sha256};

pub const ORIGIN: &str = "https://mov-cloud-sync.restinnotes.workers.dev";
pub const LOCKED: &str = "云端已加密，请在设置中输入对应账号的恢复码";

pub fn official(url: &str) -> bool {
    let url = url.trim().trim_end_matches('/');
    url.eq_ignore_ascii_case("https://sync.restinnotes.me") || url.eq_ignore_ascii_case(ORIGIN)
}
pub fn canonical(url: &str) -> &str {
    if official(url) { ORIGIN } else { url }
}
pub fn random_code() -> String {
    let mut bytes = [0; 32];
    OsRng.fill_bytes(&mut bytes);
    hex::encode(bytes)
}
fn storage_error(_: keyring::Error) -> AppError {
    AppError::Crypto("系统凭据存储不可用，已暂停操作".into())
}
fn entry(id: &str) -> AppResult<keyring::Entry> {
    keyring::Entry::new("Mov.Cloud.v1", id).map_err(storage_error)
}
pub fn read_secret(id: &str) -> AppResult<Option<String>> {
    match entry(id)?.get_password() {
        Ok(value) => Ok(Some(value)),
        Err(keyring::Error::NoEntry) => Ok(None),
        Err(error) => Err(storage_error(error)),
    }
}
pub fn write_secret(id: &str, value: &str) -> AppResult<()> {
    entry(id)?.set_password(value).map_err(storage_error)
}
fn key_name(account: &str) -> String {
    format!("library-{}", hex::encode(Sha256::digest(account.to_ascii_lowercase())))
}
pub fn forget(account: &str) -> AppResult<()> {
    forget_secret(&key_name(account))
}
pub fn forget_secret(id: &str) -> AppResult<()> {
    match entry(id)?.delete_credential() {
        Ok(()) | Err(keyring::Error::NoEntry) => Ok(()),
        Err(error) => Err(storage_error(error)),
    }
}
fn invalid() -> AppError {
    AppError::Crypto("恢复码不匹配或同步数据已损坏，未覆盖云端数据".into())
}
pub struct Vault {
    account: String,
    key: [u8; 32],
}
impl Vault {
    pub fn parse(account: &str, code: &str) -> AppResult<Self> {
        let code: String = code.chars().filter(|c| !c.is_whitespace() && *c != '-').collect();
        let mut key = [0; 32];
        hex::decode_to_slice(code, &mut key).map_err(|_| invalid())?;
        Ok(Self { key, account: account.to_ascii_lowercase() })
    }
    pub fn load(account: &str) -> AppResult<Option<Self>> {
        read_secret(&key_name(account))?.map(|code| Self::parse(account, &code)).transpose()
    }
    pub fn save(&self) -> AppResult<()> {
        write_secret(&key_name(&self.account), &hex::encode(self.key))
    }
    pub fn fingerprint(&self) -> String { hex::encode(Sha256::digest(self.key)) }

    fn cipher(&self) -> AppResult<LessSafeKey> {
        UnboundKey::new(&AES_256_GCM, &self.key).map(LessSafeKey::new).map_err(|_| invalid())
    }
    fn aad(&self, purpose: &str) -> Aad<String> {
        Aad::from(format!("mov:{purpose}:1:{}", self.account))
    }
    pub fn seal(&self, purpose: &str, bytes: &[u8]) -> AppResult<Vec<u8>> {
        let mut iv = [0u8; 12];
        OsRng.fill_bytes(&mut iv);
        let mut output = Vec::with_capacity(bytes.len() + 64);
        output.extend_from_slice(b"MOV1");
        output.extend_from_slice(&Sha256::digest(self.key));
        output.extend_from_slice(&iv);
        output.extend_from_slice(bytes);
        let tag = self.cipher()?.seal_in_place_separate_tag(
            Nonce::assume_unique_for_key(iv), self.aad(purpose), &mut output[48..]
        ).map_err(|_| invalid())?;
        output.extend_from_slice(tag.as_ref());
        Ok(output)
    }
    pub fn open(&self, purpose: &str, mut bytes: Vec<u8>) -> AppResult<Vec<u8>> {
        if bytes.len() < 64 || !bytes.starts_with(b"MOV1") || bytes[4..36] != Sha256::digest(self.key)[..] {
            return Err(invalid());
        }
        let iv = Nonce::try_assume_unique_for_key(&bytes[36..48]).map_err(|_| invalid())?;
        let plain = self.cipher()?.open_in_place(iv, self.aad(purpose), &mut bytes[48..]).map_err(|_| invalid())?;
        Ok(plain.to_vec())
    }
    pub fn seal_playback(&self, data: &Value) -> AppResult<Value> {
        let sealed = self.seal("playback", &serde_json::to_vec(data)?)?;
        Ok(json!({
            "sessionId": data["sessionId"], "startedAt": data["startedAt"],
            "claim": data["claim"], "sequence": data["sequence"],
            "sealed": STANDARD.encode(sealed)
        }))
    }
    pub fn open_playback(&self, data: &Value) -> AppResult<Value> {
        let sealed = data["sealed"].as_str().ok_or_else(invalid)?;
        let bytes = STANDARD.decode(sealed).map_err(|_| invalid())?;
        let mut plain: Value = serde_json::from_slice(&self.open("playback", bytes)?)?;
        if !plain.is_object() || plain["sessionId"] != data["sessionId"] || plain["sequence"] != data["sequence"] {
            return Err(invalid());
        }
        plain["updatedAt"] = data["updatedAt"].clone();
        Ok(plain)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn only_official_origins_migrate() {
        assert_eq!(canonical("HTTPS://SYNC.RESTINNOTES.ME/"), ORIGIN);
        for custom in ["https://sync.restinnotes.me.example", "http://sync.restinnotes.me",
            "https://dav.test/sync.restinnotes.me", "https://sync.restinnotes.me/custom/"] {
            assert_eq!(canonical(custom), custom);
        }
    }
    #[test]
    fn envelope_authenticates_account_purpose_and_content() {
        let code = random_code();
        let vault = Vault::parse("One", &code).unwrap();
        let mut encrypted = vault.seal("sync", b"library").unwrap();
        assert_eq!(encrypted.len(), 71);
        assert_eq!(vault.open("sync", encrypted.clone()).unwrap(), b"library");
        assert!(Vault::parse("two", &code).unwrap().open("sync", encrypted.clone()).is_err());
        assert!(vault.open("playback", encrypted.clone()).is_err());
        encrypted[50] ^= 1;
        assert!(vault.open("sync", encrypted).is_err());
        assert!(vault.open("sync", vec![0; 10]).is_err());
    }
    #[test]
    fn encrypted_handoff_keeps_only_arbitration_fields() {
        let vault = Vault::parse("one", &random_code()).unwrap();
        let mut data = json!({"sessionId":"hello","song":{"name":"private"},"sequence":1,"startedAt":3,"claim":true});
        let mut wire = vault.seal_playback(&data).unwrap();
        assert!(wire.get("song").is_none());
        wire["updatedAt"] = json!(42);
        data["updatedAt"] = json!(42);
        assert_eq!(vault.open_playback(&wire).unwrap(), data);
        wire["sequence"] = json!(2);
        assert!(vault.open_playback(&wire).is_err());
    }
}
