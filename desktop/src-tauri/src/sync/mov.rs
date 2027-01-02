use crate::error::{AppError, AppResult};
use base64::{engine::general_purpose::STANDARD, Engine};
use rand::{rngs::OsRng, RngCore};
use ring::aead::{Aad, LessSafeKey, Nonce, UnboundKey, AES_256_GCM};
use ring::agreement::{agree_ephemeral, EphemeralPrivateKey, UnparsedPublicKey, ECDH_P256};
use ring::rand::SystemRandom;
use serde_json::{json, Value};
use sha2::{Digest, Sha256};

pub const ORIGIN: &str = "https://mov-cloud-sync.restinnotes.workers.dev";
pub const CUSTOM_HOST: &str = "sync.restinnotes.me";
pub const WORKERS_HOST: &str = "mov-cloud-sync.restinnotes.workers.dev";
pub const UPDATE_CUSTOM_HOST: &str = "mov.restinnotes.me";

pub fn prefers_ipv4(host: &str) -> bool {
    host.eq_ignore_ascii_case(CUSTOM_HOST)
        || host.eq_ignore_ascii_case(WORKERS_HOST)
        || host.eq_ignore_ascii_case(UPDATE_CUSTOM_HOST)
}

pub fn rewrite_to_custom_origin(url: &str) -> Option<String> {
    let mut parsed = url::Url::parse(url).ok()?;
    if parsed.scheme() != "https"
        || !parsed.username().is_empty()
        || parsed.password().is_some()
        || parsed.port().is_some()
        || !parsed.host_str()?.eq_ignore_ascii_case(WORKERS_HOST)
    {
        return None;
    }
    parsed.set_host(Some(CUSTOM_HOST)).ok()?;
    Some(parsed.into())
}

pub fn should_fallback(err: &reqwest::Error) -> bool {
    err.is_connect() || err.is_timeout() || err.is_request()
}

/// For official Mov. cloud endpoints, try the custom domain first and fall back
/// to the canonical workers.dev origin only on transport/network failures.
/// Requests to any other origin (e.g. user-configured WebDAV) are sent once as-is.
pub async fn send_with_fallback<F>(url: &str, build: F) -> reqwest::Result<reqwest::Response>
where
    F: Fn(&str) -> reqwest::RequestBuilder,
{
    if let Some(custom_url) = rewrite_to_custom_origin(url) {
        match build(&custom_url).send().await {
            Ok(resp) => return Ok(resp),
            Err(err) if should_fallback(&err) => {
                log::warn!(
                    "[mov-cloud] custom origin failed ({err}), falling back to {WORKERS_HOST}"
                );
            }
            Err(err) => return Err(err),
        }
    }
    build(url).send().await
}

pub fn locked_message() -> &'static str {
    crate::i18n::msg(
        "云端已加密，请在设置中输入对应账号的恢复码",
        "Cloud sync is encrypted. Please enter the recovery code for this account in Settings.",
    )
}

pub fn locked_error() -> AppError {
    AppError::Crypto(locked_message().into())
}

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
    AppError::Crypto(
        crate::i18n::msg(
            "系统凭据存储不可用，已暂停操作",
            "System credential storage is unavailable. Operation paused.",
        )
        .into(),
    )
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
fn cred_key_name(account: &str) -> String {
    format!("cred-{}", hex::encode(Sha256::digest(account.to_ascii_lowercase())))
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
    AppError::Crypto(
        crate::i18n::msg(
            "恢复码不匹配或同步数据已损坏，未覆盖云端数据",
            "Recovery code mismatch or corrupted sync data. Cloud data was not overwritten.",
        )
        .into(),
    )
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
    pub fn from_dek(account: &str, dek: &[u8; 32]) -> Self {
        Self { key: *dek, account: account.to_ascii_lowercase() }
    }
    pub fn formatted_recovery_code(&self) -> String {
        hex::encode(self.key)
            .as_bytes()
            .chunks(8)
            .map(|c| std::str::from_utf8(c).unwrap())
            .collect::<Vec<_>>()
            .join("-")
    }
    pub fn load(account: &str) -> AppResult<Option<Self>> {
        read_secret(&key_name(account))?.map(|code| Self::parse(account, &code)).transpose()
    }
    pub fn save(&self) -> AppResult<()> {
        write_secret(&key_name(&self.account), &hex::encode(self.key))
    }
    pub fn load_cred(account: &str) -> AppResult<Option<Self>> {
        read_secret(&cred_key_name(account))?
            .map(|code| Self::parse(account, &code))
            .transpose()
    }
    pub fn save_cred(&self) -> AppResult<()> {
        write_secret(&cred_key_name(&self.account), &hex::encode(self.key))
    }
    pub fn forget_cred(account: &str) -> AppResult<()> {
        forget_secret(&cred_key_name(account))
    }
    pub fn recovery_code_hex(&self) -> String {
        hex::encode(self.key)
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

pub struct PendingEcdhKey {
    private_key: EphemeralPrivateKey,
}

impl PendingEcdhKey {
    pub fn generate() -> AppResult<Self> {
        let rng = SystemRandom::new();
        let private_key = EphemeralPrivateKey::generate(&ECDH_P256, &rng).map_err(|_| {
            AppError::Crypto(
                crate::i18n::msg("生成设备临时密钥失败", "Failed to generate ephemeral device key.")
                    .into(),
            )
        })?;
        Ok(Self { private_key })
    }

    pub fn export_public_key_b64(&self) -> AppResult<String> {
        let public_key = self.private_key.compute_public_key().map_err(|_| {
            AppError::Crypto(
                crate::i18n::msg("导出设备公钥失败", "Failed to export device public key.").into(),
            )
        })?;
        let raw = public_key.as_ref();
        if raw.len() != 65 || raw[0] != 0x04 {
            return Err(AppError::Crypto(
                crate::i18n::msg("设备公钥格式无效", "Invalid device public key format.").into(),
            ));
        }
        Ok(STANDARD.encode(raw))
    }

    pub fn into_inner(self) -> EphemeralPrivateKey {
        self.private_key
    }
}

fn decode_uncompressed_p256_pub(b64: &str) -> AppResult<Vec<u8>> {
    let raw = STANDARD.decode(b64.trim()).map_err(|_| invalid())?;
    if raw.len() != 65 || raw[0] != 0x04 {
        return Err(invalid());
    }
    Ok(raw)
}

fn device_approve_info(account: &str) -> String {
    format!("mov:device-approve:1:{}", account.to_ascii_lowercase())
}

fn derive_device_wrap_key(
    private_key: EphemeralPrivateKey,
    peer_raw: &[u8],
    info: &[u8],
) -> AppResult<[u8; 32]> {
    agree_ephemeral(
        private_key,
        &UnparsedPublicKey::new(&ECDH_P256, peer_raw),
        |shared_secret| {
            let mut hasher = Sha256::new();
            hasher.update(shared_secret);
            hasher.update(info);
            let digest = hasher.finalize();
            let mut key = [0u8; 32];
            key.copy_from_slice(&digest);
            key
        },
    )
    .map_err(|_| invalid())
}

/// End-to-end wraps the 32-byte credential recovery key for a pending device
/// using ephemeral ECDH P-256 + SHA-256(shared || info) + AES-256-GCM.
pub fn wrap_key_for_device(
    account: &str,
    recovery_code_hex: &str,
    target_public_key_b64: &str,
) -> AppResult<(String, String)> {
    let vault = Vault::parse(account, recovery_code_hex)?;
    let peer_raw = decode_uncompressed_p256_pub(target_public_key_b64)?;
    let ephemeral = PendingEcdhKey::generate()?;
    let ephemeral_pub_b64 = ephemeral.export_public_key_b64()?;
    let info = device_approve_info(account);
    let wrap_key = derive_device_wrap_key(ephemeral.into_inner(), &peer_raw, info.as_bytes())?;

    let mut iv = [0u8; 12];
    OsRng.fill_bytes(&mut iv);
    let cipher = UnboundKey::new(&AES_256_GCM, &wrap_key)
        .map(LessSafeKey::new)
        .map_err(|_| invalid())?;
    let mut output = Vec::with_capacity(12 + 32 + 16);
    output.extend_from_slice(&iv);
    output.extend_from_slice(&vault.key);
    let tag = cipher
        .seal_in_place_separate_tag(
            Nonce::assume_unique_for_key(iv),
            Aad::from(info.as_bytes()),
            &mut output[12..],
        )
        .map_err(|_| invalid())?;
    output.extend_from_slice(tag.as_ref());

    Ok((ephemeral_pub_b64, STANDARD.encode(&output)))
}

/// Unwraps the 32-byte credential recovery key sent by an existing trusted device.
pub fn unwrap_key_from_approver(
    account: &str,
    private_key: EphemeralPrivateKey,
    approver_public_key_b64: &str,
    wrapped_key_b64: &str,
) -> AppResult<String> {
    let peer_raw = decode_uncompressed_p256_pub(approver_public_key_b64)?;
    let mut wrapped = STANDARD.decode(wrapped_key_b64.trim()).map_err(|_| invalid())?;
    if wrapped.len() < 28 {
        return Err(invalid());
    }
    let info = device_approve_info(account);
    let wrap_key = derive_device_wrap_key(private_key, &peer_raw, info.as_bytes())?;
    let iv = Nonce::try_assume_unique_for_key(&wrapped[..12]).map_err(|_| invalid())?;
    let cipher = UnboundKey::new(&AES_256_GCM, &wrap_key)
        .map(LessSafeKey::new)
        .map_err(|_| invalid())?;
    let plain = cipher
        .open_in_place(iv, Aad::from(info.as_bytes()), &mut wrapped[12..])
        .map_err(|_| invalid())?;
    if plain.len() != 32 {
        return Err(invalid());
    }
    Ok(hex::encode(plain))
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
    fn custom_origin_rewrite_and_ipv4_hosts() {
        assert_eq!(
            rewrite_to_custom_origin("https://mov-cloud-sync.restinnotes.workers.dev/v1/auth/me?a=1"),
            Some("https://sync.restinnotes.me/v1/auth/me?a=1".to_string())
        );
        for non_official in [
            "http://mov-cloud-sync.restinnotes.workers.dev/v1/auth/me",
            "https://mov-cloud-sync.restinnotes.workers.dev.example/v1/auth/me",
            "https://mov-cloud-sync.restinnotes.workers.dev:8443/v1/auth/me",
            "https://user@mov-cloud-sync.restinnotes.workers.dev/v1/auth/me",
            "https://dav.example/neriplayer-sync.json",
        ] {
            assert_eq!(rewrite_to_custom_origin(non_official), None);
        }
        assert!(prefers_ipv4("SYNC.RESTINNOTES.ME"));
        assert!(prefers_ipv4("mov-cloud-sync.restinnotes.workers.dev"));
        assert!(prefers_ipv4("mov.restinnotes.me"));
        assert!(!prefers_ipv4("mov-download.pages.dev"));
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
    #[test]
    fn credentials_purpose_is_isolated_from_library_sync() {
        let code = random_code();
        let vault = Vault::parse("Alice", &code).unwrap();
        let payload = br#"{"v":1,"provider":"bilibili","payload":{"cookies":{"SESSDATA":"abc"}}}"#;
        let sealed = vault.seal("credentials", payload).unwrap();
        assert_eq!(vault.open("credentials", sealed.clone()).unwrap(), payload);
        assert!(vault.open("sync", sealed.clone()).is_err());
        assert!(vault.open("playback", sealed.clone()).is_err());
        assert!(Vault::parse("bob", &code).unwrap().open("credentials", sealed).is_err());
    }
    #[test]
    fn ecdh_device_key_wrap_roundtrip_and_tamper_checks() {
        let code = random_code();
        let formatted_code = code
            .as_bytes()
            .chunks(8)
            .map(|c| std::str::from_utf8(c).unwrap())
            .collect::<Vec<_>>()
            .join("-")
            .to_uppercase();

        // Happy path roundtrip (case-insensitive account + formatted recovery code)
        let pending = PendingEcdhKey::generate().unwrap();
        let pub_b64 = pending.export_public_key_b64().unwrap();
        assert_eq!(STANDARD.decode(&pub_b64).unwrap().len(), 65);
        assert_eq!(STANDARD.decode(&pub_b64).unwrap()[0], 0x04);

        let (approver_pub, wrapped) = wrap_key_for_device("Alice", &formatted_code, &pub_b64).unwrap();
        let recovered = unwrap_key_from_approver("alice", pending.into_inner(), &approver_pub, &wrapped).unwrap();
        assert_eq!(recovered, code);

        // Wrong account rejected
        let pending_wrong_acct = PendingEcdhKey::generate().unwrap();
        let pub_b64_2 = pending_wrong_acct.export_public_key_b64().unwrap();
        let (approver_pub_2, wrapped_2) = wrap_key_for_device("alice", &code, &pub_b64_2).unwrap();
        assert!(unwrap_key_from_approver("bob", pending_wrong_acct.into_inner(), &approver_pub_2, &wrapped_2).is_err());

        // Tampered ciphertext rejected
        let pending_tamper = PendingEcdhKey::generate().unwrap();
        let pub_b64_3 = pending_tamper.export_public_key_b64().unwrap();
        let (approver_pub_3, wrapped_3) = wrap_key_for_device("alice", &code, &pub_b64_3).unwrap();
        let mut tampered_bytes = STANDARD.decode(&wrapped_3).unwrap();
        let mid = tampered_bytes.len() / 2;
        tampered_bytes[mid] ^= 0x01;
        let tampered_b64 = STANDARD.encode(&tampered_bytes);
        assert!(unwrap_key_from_approver("alice", pending_tamper.into_inner(), &approver_pub_3, &tampered_b64).is_err());
    }
    #[test]
    fn cred_key_name_is_separate_from_library_key_name() {
        assert_ne!(key_name("alice"), cred_key_name("alice"));
        assert!(cred_key_name("Alice").starts_with("cred-"));
        assert_eq!(cred_key_name("Alice"), cred_key_name("alice"));
    }

    #[test]
    fn locked_and_invalid_messages_follow_locale() {
        crate::i18n::with_locale_for_test("zh-CN", || {
            assert!(locked_message().contains("恢复码"));
            let err = Vault::parse("alice", "not-hex").err().unwrap().to_string();
            assert!(err.contains("恢复码"), "zh error: {err}");
        });
        crate::i18n::with_locale_for_test("en", || {
            assert!(locked_message().contains("recovery code"));
            let err = Vault::parse("alice", "not-hex").err().unwrap().to_string();
            assert!(err.contains("Recovery code"), "en error: {err}");
        });
    }
}
