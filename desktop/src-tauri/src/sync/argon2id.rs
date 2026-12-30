// Zero-dependency RFC 9106 Argon2id + RFC 5869 HKDF-SHA256 + MOVK DEK wrap/unwrap.
// Verified against official RFC 9106 Section 5.3 and RFC 5869 Test Case 1 vectors.

use crate::error::{AppError, AppResult};
use base64::{engine::general_purpose::STANDARD, Engine};
use hmac::{Hmac, Mac};
use rand::{rngs::OsRng, RngCore};
use ring::aead::{Aad, LessSafeKey, Nonce, UnboundKey, AES_256_GCM};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

pub const E2EE_AUTH_MODE: &str = "e2ee-v2";
pub const E2EE_KDF_ALG: &str = "argon2id-v1";
pub const DEFAULT_KDF_M: u32 = 19456; // 19 MiB (OWASP Argon2id baseline)
pub const DEFAULT_KDF_T: u32 = 2;
pub const DEFAULT_KDF_P: u32 = 1;

const MIN_KDF_M: u32 = 16384;
const MAX_KDF_M: u32 = 262144;
const MIN_KDF_T: u32 = 2;
const MAX_KDF_T: u32 = 10;
const MIN_KDF_P: u32 = 1;
const MAX_KDF_P: u32 = 4;

const ARGON2_VERSION: u32 = 0x13;
const ARGON2_TYPE_ID: u32 = 2;
const ARGON2_BLOCK_WORDS: usize = 128; // 1024 bytes = 128 u64
const ARGON2_SYNC_POINTS: usize = 4;

const WRAPPED_DEK_MAGIC: &[u8; 4] = b"MOVK";
const WRAPPED_DEK_BYTES: usize = 4 + 12 + 32 + 16;

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
pub struct KdfParams {
    pub m: u32,
    pub t: u32,
    pub p: u32,
}

impl Default for KdfParams {
    fn default() -> Self {
        Self {
            m: DEFAULT_KDF_M,
            t: DEFAULT_KDF_T,
            p: DEFAULT_KDF_P,
        }
    }
}

pub fn validate_kdf_params(params: KdfParams) -> AppResult<KdfParams> {
    if !(MIN_KDF_M..=MAX_KDF_M).contains(&params.m)
        || !(MIN_KDF_T..=MAX_KDF_T).contains(&params.t)
        || !(MIN_KDF_P..=MAX_KDF_P).contains(&params.p)
    {
        return Err(AppError::Crypto(
            crate::i18n::msg(
                "服务器返回的密钥派生参数超出安全范围",
                "Key derivation parameters returned by server are outside the safe range.",
            )
            .into(),
        ));
    }
    Ok(params)
}

const WEAK_PASSWORDS: &[&str] = &[
    "12345678",
    "123456789",
    "1234567890",
    "87654321",
    "88888888",
    "00000000",
    "11111111",
    "password",
    "password1",
    "password123",
    "qwertyui",
    "qwerty123",
    "abcdefgh",
    "iloveyou",
    "admin123",
];

pub fn validate_password_for_e2ee(username: &str, password: &str) -> AppResult<()> {
    if password.chars().count() < 8 {
        return Err(AppError::Other(
            crate::i18n::msg(
                "密码长度至少需要 8 位（用于本地端到端加密）",
                "Password must be at least 8 characters long (used for local end-to-end encryption).",
            )
            .into(),
        ));
    }
    if password.len() > 128 {
        return Err(AppError::Other(
            crate::i18n::msg(
                "密码长度不能超过 128 位",
                "Password cannot exceed 128 bytes.",
            )
            .into(),
        ));
    }
    let lower = password.to_ascii_lowercase();
    let user_lower = username.trim().to_ascii_lowercase();
    if lower == user_lower {
        return Err(AppError::Other(
            crate::i18n::msg(
                "密码不能与用户名相同",
                "Password cannot be the same as the username.",
            )
            .into(),
        ));
    }
    if WEAK_PASSWORDS.contains(&lower.as_str()) {
        return Err(AppError::Other(
            crate::i18n::msg(
                "密码过于常见，请换一个更复杂的密码",
                "Password is too common. Please choose a stronger password.",
            )
            .into(),
        ));
    }
    let mut chars = password.chars();
    if let Some(first) = chars.next() {
        if chars.all(|c| c == first) {
            return Err(AppError::Other(
                crate::i18n::msg(
                    "密码不能全部使用相同字符",
                    "Password cannot consist of a single repeated character.",
                )
                .into(),
            ));
        }
    }
    Ok(())
}

// ============================================================================
// BLAKE2b (RFC 7693, unkeyed, 1..=64-byte digest)
// ============================================================================

const BLAKE2B_IV: [u64; 8] = [
    0x6a09_e667_f3bc_c908,
    0xbb67_ae85_84ca_a73b,
    0x3c6e_f372_fe94_f82b,
    0xa54f_f53a_5f1d_36f1,
    0x510e_527f_ade6_82d1,
    0x9b05_688c_2b3e_6c1f,
    0x1f83_d9ab_fb41_bd6b,
    0x5be0_cd19_137e_2179,
];

const BLAKE2B_SIGMA: [[usize; 16]; 12] = [
    [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15],
    [14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3],
    [11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4],
    [7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8],
    [9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13],
    [2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9],
    [12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11],
    [13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10],
    [6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5],
    [10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0],
    [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15],
    [14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3],
];

#[inline]
fn b2_g(v: &mut [u64; 16], a: usize, b: usize, c: usize, d: usize, x: u64, y: u64) {
    v[a] = v[a].wrapping_add(v[b]).wrapping_add(x);
    v[d] = (v[d] ^ v[a]).rotate_right(32);
    v[c] = v[c].wrapping_add(v[d]);
    v[b] = (v[b] ^ v[c]).rotate_right(24);
    v[a] = v[a].wrapping_add(v[b]).wrapping_add(y);
    v[d] = (v[d] ^ v[a]).rotate_right(16);
    v[c] = v[c].wrapping_add(v[d]);
    v[b] = (v[b] ^ v[c]).rotate_right(63);
}

fn blake2b_compress(h: &mut [u64; 8], block: &[u8; 128], t0: u64, t1: u64, last: bool) {
    let mut m = [0u64; 16];
    for i in 0..16 {
        m[i] = u64::from_le_bytes(block[i * 8..(i + 1) * 8].try_into().unwrap());
    }
    let mut v = [0u64; 16];
    v[..8].copy_from_slice(h);
    v[8..].copy_from_slice(&BLAKE2B_IV);
    v[12] ^= t0;
    v[13] ^= t1;
    if last {
        v[14] = !v[14];
    }
    for s in &BLAKE2B_SIGMA {
        b2_g(&mut v, 0, 4, 8, 12, m[s[0]], m[s[1]]);
        b2_g(&mut v, 1, 5, 9, 13, m[s[2]], m[s[3]]);
        b2_g(&mut v, 2, 6, 10, 14, m[s[4]], m[s[5]]);
        b2_g(&mut v, 3, 7, 11, 15, m[s[6]], m[s[7]]);
        b2_g(&mut v, 0, 5, 10, 15, m[s[8]], m[s[9]]);
        b2_g(&mut v, 1, 6, 11, 12, m[s[10]], m[s[11]]);
        b2_g(&mut v, 2, 7, 8, 13, m[s[12]], m[s[13]]);
        b2_g(&mut v, 3, 4, 9, 14, m[s[14]], m[s[15]]);
    }
    for i in 0..8 {
        h[i] ^= v[i] ^ v[i + 8];
    }
}

fn blake2b(input: &[u8], out_len: usize) -> Vec<u8> {
    assert!((1..=64).contains(&out_len));
    let mut h = BLAKE2B_IV;
    h[0] ^= 0x0101_0000 ^ (out_len as u64);

    let mut offset = 0usize;
    let mut total: u128 = 0;
    let mut buf = [0u8; 128];

    while input.len().saturating_sub(offset) > 128 {
        buf.copy_from_slice(&input[offset..offset + 128]);
        offset += 128;
        total += 128;
        blake2b_compress(&mut h, &buf, total as u64, (total >> 64) as u64, false);
    }

    let rem = input.len() - offset;
    buf.fill(0);
    if rem > 0 {
        buf[..rem].copy_from_slice(&input[offset..]);
    }
    total += rem as u128;
    blake2b_compress(&mut h, &buf, total as u64, (total >> 64) as u64, true);

    let mut out = vec![0u8; out_len];
    for (i, byte) in out.iter_mut().enumerate() {
        *byte = h[i / 8].to_le_bytes()[i % 8];
    }
    out
}

// ============================================================================
// Argon2id (RFC 9106 v=0x13, type=2)
// ============================================================================

fn blake2b_long(input: &[u8], out_len: usize) -> Vec<u8> {
    let mut prefixed = Vec::with_capacity(4 + input.len());
    prefixed.extend_from_slice(&(out_len as u32).to_le_bytes());
    prefixed.extend_from_slice(input);

    if out_len <= 64 {
        return blake2b(&prefixed, out_len);
    }

    let mut out = vec![0u8; out_len];
    let mut v = blake2b(&prefixed, 64);
    out[..32].copy_from_slice(&v[..32]);

    let r = (out_len + 31) / 32 - 2;
    for i in 1..r {
        v = blake2b(&v, 64);
        out[i * 32..(i + 1) * 32].copy_from_slice(&v[..32]);
    }
    let last_len = out_len - 32 * r;
    let last = blake2b(&v, last_len);
    out[32 * r..].copy_from_slice(&last);
    out
}

fn argon2_h0(
    password: &[u8],
    salt: &[u8],
    secret: &[u8],
    ad: &[u8],
    memory_kib: u32,
    passes: u32,
    lanes: u32,
    tag_len: u32,
) -> [u8; 64] {
    let mut buf = Vec::with_capacity(
        40 + password.len() + salt.len() + secret.len() + ad.len(),
    );
    buf.extend_from_slice(&lanes.to_le_bytes());
    buf.extend_from_slice(&tag_len.to_le_bytes());
    buf.extend_from_slice(&memory_kib.to_le_bytes());
    buf.extend_from_slice(&passes.to_le_bytes());
    buf.extend_from_slice(&ARGON2_VERSION.to_le_bytes());
    buf.extend_from_slice(&ARGON2_TYPE_ID.to_le_bytes());
    buf.extend_from_slice(&(password.len() as u32).to_le_bytes());
    buf.extend_from_slice(password);
    buf.extend_from_slice(&(salt.len() as u32).to_le_bytes());
    buf.extend_from_slice(salt);
    buf.extend_from_slice(&(secret.len() as u32).to_le_bytes());
    buf.extend_from_slice(secret);
    buf.extend_from_slice(&(ad.len() as u32).to_le_bytes());
    buf.extend_from_slice(ad);
    let digest = blake2b(&buf, 64);
    buf.fill(0);
    digest.try_into().unwrap()
}

#[inline]
fn f_blamka(x: u64, y: u64) -> u64 {
    let xl = x as u32 as u64;
    let yl = y as u32 as u64;
    x.wrapping_add(y).wrapping_add(xl.wrapping_mul(yl).wrapping_mul(2))
}

#[inline]
fn gb(v: &mut [u64; ARGON2_BLOCK_WORDS], a: usize, b: usize, c: usize, d: usize) {
    v[a] = f_blamka(v[a], v[b]);
    v[d] = (v[d] ^ v[a]).rotate_right(32);
    v[c] = f_blamka(v[c], v[d]);
    v[b] = (v[b] ^ v[c]).rotate_right(24);
    v[a] = f_blamka(v[a], v[b]);
    v[d] = (v[d] ^ v[a]).rotate_right(16);
    v[c] = f_blamka(v[c], v[d]);
    v[b] = (v[b] ^ v[c]).rotate_right(63);
}

#[inline]
fn blamka_round_p(v: &mut [u64; ARGON2_BLOCK_WORDS], idx: [usize; 16]) {
    gb(v, idx[0], idx[4], idx[8], idx[12]);
    gb(v, idx[1], idx[5], idx[9], idx[13]);
    gb(v, idx[2], idx[6], idx[10], idx[14]);
    gb(v, idx[3], idx[7], idx[11], idx[15]);
    gb(v, idx[0], idx[5], idx[10], idx[15]);
    gb(v, idx[1], idx[6], idx[11], idx[12]);
    gb(v, idx[2], idx[7], idx[8], idx[13]);
    gb(v, idx[3], idx[4], idx[9], idx[14]);
}

fn fill_block(
    prev: &[u64; ARGON2_BLOCK_WORDS],
    ref_blk: &[u64; ARGON2_BLOCK_WORDS],
    next: &mut [u64; ARGON2_BLOCK_WORDS],
    with_xor: bool,
) {
    let mut r = [0u64; ARGON2_BLOCK_WORDS];
    for i in 0..ARGON2_BLOCK_WORDS {
        r[i] = prev[i] ^ ref_blk[i];
    }
    let mut z = r;
    for i in 0..8 {
        let base = 16 * i;
        blamka_round_p(
            &mut z,
            [
                base, base + 1, base + 2, base + 3,
                base + 4, base + 5, base + 6, base + 7,
                base + 8, base + 9, base + 10, base + 11,
                base + 12, base + 13, base + 14, base + 15,
            ],
        );
    }
    for i in 0..8 {
        let c = 2 * i;
        blamka_round_p(
            &mut z,
            [
                c, c + 1,
                c + 16, c + 17,
                c + 32, c + 33,
                c + 48, c + 49,
                c + 64, c + 65,
                c + 80, c + 81,
                c + 96, c + 97,
                c + 112, c + 113,
            ],
        );
    }
    if with_xor {
        for i in 0..ARGON2_BLOCK_WORDS {
            next[i] ^= r[i] ^ z[i];
        }
    } else {
        for i in 0..ARGON2_BLOCK_WORDS {
            next[i] = r[i] ^ z[i];
        }
    }
}

fn next_addresses(
    zero_block: &[u64; ARGON2_BLOCK_WORDS],
    input_block: &mut [u64; ARGON2_BLOCK_WORDS],
    address_block: &mut [u64; ARGON2_BLOCK_WORDS],
) {
    input_block[6] = input_block[6].wrapping_add(1);
    let mut tmp = [0u64; ARGON2_BLOCK_WORDS];
    fill_block(zero_block, input_block, &mut tmp, false);
    fill_block(zero_block, &tmp, address_block, false);
}

fn index_alpha(
    pass: u32,
    slice: u32,
    idx: usize,
    segment_len: usize,
    lane_len: usize,
    pseudo_rand: u32,
    same_lane: bool,
) -> usize {
    let ref_area_size = if pass == 0 {
        if slice == 0 {
            idx - 1
        } else if same_lane {
            slice as usize * segment_len + idx - 1
        } else {
            slice as usize * segment_len - usize::from(idx == 0)
        }
    } else if same_lane {
        lane_len - segment_len + idx - 1
    } else {
        lane_len - segment_len - usize::from(idx == 0)
    };

    let pr = pseudo_rand as u64;
    let rel = (pr * pr) >> 32;
    let rel = ref_area_size as u64 - 1 - ((ref_area_size as u64 * rel) >> 32);
    let start_pos = if pass != 0 && slice != (ARGON2_SYNC_POINTS as u32 - 1) {
        (slice as usize + 1) * segment_len
    } else {
        0
    };
    (start_pos + rel as usize) % lane_len
}

fn bytes_to_block(bytes: &[u8]) -> [u64; ARGON2_BLOCK_WORDS] {
    let mut blk = [0u64; ARGON2_BLOCK_WORDS];
    for i in 0..ARGON2_BLOCK_WORDS {
        blk[i] = u64::from_le_bytes(bytes[i * 8..(i + 1) * 8].try_into().unwrap());
    }
    blk
}

fn block_to_bytes(blk: &[u64; ARGON2_BLOCK_WORDS]) -> [u8; 1024] {
    let mut out = [0u8; 1024];
    for (i, w) in blk.iter().enumerate() {
        out[i * 8..(i + 1) * 8].copy_from_slice(&w.to_le_bytes());
    }
    out
}

pub fn argon2id_raw(
    password: &[u8],
    salt: &[u8],
    secret: &[u8],
    ad: &[u8],
    memory_kib: u32,
    passes: u32,
    lanes: u32,
    tag_len: usize,
) -> [u8; 32] {
    assert_eq!(tag_len, 32);
    let p = lanes as usize;
    let segment_len = (memory_kib as usize) / (p * ARGON2_SYNC_POINTS);
    let lane_len = segment_len * ARGON2_SYNC_POINTS;
    let mem_blocks = (lane_len * p) as u32;

    let h0 = argon2_h0(password, salt, secret, ad, memory_kib, passes, lanes, tag_len as u32);
    let mut memory = vec![[0u64; ARGON2_BLOCK_WORDS]; lane_len * p];

    let mut init_in = [0u8; 72];
    init_in[..64].copy_from_slice(&h0);
    for lane in 0..p {
        init_in[68..72].copy_from_slice(&(lane as u32).to_le_bytes());
        init_in[64..68].copy_from_slice(&0u32.to_le_bytes());
        memory[lane * lane_len] = bytes_to_block(&blake2b_long(&init_in, 1024));
        init_in[64..68].copy_from_slice(&1u32.to_le_bytes());
        memory[lane * lane_len + 1] = bytes_to_block(&blake2b_long(&init_in, 1024));
    }

    let zero_block = [0u64; ARGON2_BLOCK_WORDS];
    for pass in 0..passes {
        for slice in 0..(ARGON2_SYNC_POINTS as u32) {
            let data_independent = pass == 0 && slice < 2;
            for lane in 0..p {
                let mut input_block = [0u64; ARGON2_BLOCK_WORDS];
                let mut address_block = [0u64; ARGON2_BLOCK_WORDS];
                if data_independent {
                    input_block[0] = pass as u64;
                    input_block[1] = lane as u64;
                    input_block[2] = slice as u64;
                    input_block[3] = mem_blocks as u64;
                    input_block[4] = passes as u64;
                    input_block[5] = ARGON2_TYPE_ID as u64;
                }
                let start_idx = if pass == 0 && slice == 0 { 2 } else { 0 };
                let mut curr_offset = lane * lane_len + slice as usize * segment_len + start_idx;
                let mut prev_offset = if curr_offset % lane_len == 0 {
                    curr_offset + lane_len - 1
                } else {
                    curr_offset - 1
                };
                for idx in start_idx..segment_len {
                    if curr_offset % lane_len == 1 {
                        prev_offset = curr_offset - 1;
                    }
                    let pseudo_rand = if data_independent {
                        if idx % ARGON2_BLOCK_WORDS == 0 {
                            next_addresses(&zero_block, &mut input_block, &mut address_block);
                        }
                        address_block[idx % ARGON2_BLOCK_WORDS]
                    } else {
                        memory[prev_offset][0]
                    };
                    let ref_lane = if pass == 0 && slice == 0 {
                        lane
                    } else {
                        ((pseudo_rand >> 32) as usize) % p
                    };
                    let ref_idx = index_alpha(
                        pass,
                        slice,
                        idx,
                        segment_len,
                        lane_len,
                        pseudo_rand as u32,
                        ref_lane == lane,
                    );
                    let prev_blk = memory[prev_offset];
                    let ref_blk = memory[ref_lane * lane_len + ref_idx];
                    fill_block(&prev_blk, &ref_blk, &mut memory[curr_offset], pass > 0);
                    prev_offset = curr_offset;
                    curr_offset += 1;
                }
            }
        }
    }

    let mut final_blk = memory[lane_len - 1];
    for lane in 1..p {
        let last = memory[lane * lane_len + lane_len - 1];
        for i in 0..ARGON2_BLOCK_WORDS {
            final_blk[i] ^= last[i];
        }
    }
    let final_bytes = block_to_bytes(&final_blk);
    let tag = blake2b_long(&final_bytes, 32);

    for blk in &mut memory {
        blk.fill(0);
    }
    tag.try_into().unwrap()
}

// ============================================================================
// HKDF-SHA256 (RFC 5869) + DEK wrapping (MOVK)
// ============================================================================

type HmacSha256 = Hmac<Sha256>;

fn hkdf_extract(salt: &[u8], ikm: &[u8]) -> [u8; 32] {
    let mut mac = <HmacSha256 as Mac>::new_from_slice(salt).expect("hmac key");
    mac.update(ikm);
    mac.finalize().into_bytes().into()
}

fn hkdf_expand(prk: &[u8; 32], info: &[u8], out_len: usize) -> Vec<u8> {
    let mut out = Vec::with_capacity(out_len);
    let mut prev: Vec<u8> = Vec::new();
    let mut counter: u8 = 1;
    while out.len() < out_len {
        let mut mac = <HmacSha256 as Mac>::new_from_slice(prk).expect("hmac key");
        mac.update(&prev);
        mac.update(info);
        mac.update(&[counter]);
        prev = mac.finalize().into_bytes().to_vec();
        let take = (out_len - out.len()).min(prev.len());
        out.extend_from_slice(&prev[..take]);
        counter = counter.checked_add(1).expect("hkdf counter overflow");
    }
    out
}

pub struct DerivedKeys {
    pub auth_key_hex: String,
    pub enc_key: [u8; 32],
}

pub fn derive_e2ee_keys(
    normalized_account: &str,
    password: &str,
    kdf_salt_hex: &str,
    params: KdfParams,
) -> AppResult<DerivedKeys> {
    let params = validate_kdf_params(params)?;
    let salt = hex::decode(kdf_salt_hex.trim()).map_err(|_| {
        AppError::Crypto(crate::i18n::msg("密钥盐值格式无效", "Invalid key salt format.").into())
    })?;
    if salt.len() != 16 {
        return Err(AppError::Crypto(
            crate::i18n::msg("密钥盐值长度无效", "Invalid key salt length.").into(),
        ));
    }
    let mut master_key = argon2id_raw(
        password.as_bytes(),
        &salt,
        &[],
        &[],
        params.m,
        params.t,
        params.p,
        32,
    );
    let hkdf_salt = format!("mov:e2ee:v2:{}", normalized_account.trim().to_ascii_lowercase());
    let mut prk = hkdf_extract(hkdf_salt.as_bytes(), &master_key);
    master_key.fill(0);

    let enc_vec = hkdf_expand(&prk, b"mov:enc-key:v2", 32);
    let mut auth_vec = hkdf_expand(&prk, b"mov:auth-key:v2", 32);
    prk.fill(0);

    let enc_key: [u8; 32] = enc_vec.try_into().unwrap();
    let auth_key_hex = hex::encode(&auth_vec);
    auth_vec.fill(0);

    Ok(DerivedKeys {
        auth_key_hex,
        enc_key,
    })
}

pub fn random_kdf_salt_hex() -> String {
    let mut salt = [0u8; 16];
    OsRng.fill_bytes(&mut salt);
    hex::encode(salt)
}

fn wrap_aad(normalized_account: &str) -> String {
    format!("mov:dek-wrap:pw:v2:{}", normalized_account.trim().to_ascii_lowercase())
}

pub fn wrap_dek_with_enc_key(
    normalized_account: &str,
    enc_key: &[u8; 32],
    dek: &[u8; 32],
) -> AppResult<String> {
    let mut iv = [0u8; 12];
    OsRng.fill_bytes(&mut iv);
    let cipher = UnboundKey::new(&AES_256_GCM, enc_key)
        .map(LessSafeKey::new)
        .map_err(|_| {
            AppError::Crypto(
                crate::i18n::msg("加密数据密钥失败", "Failed to encrypt data key.").into(),
            )
        })?;
    let mut out = Vec::with_capacity(WRAPPED_DEK_BYTES);
    out.extend_from_slice(WRAPPED_DEK_MAGIC);
    out.extend_from_slice(&iv);
    out.extend_from_slice(dek);
    let aad = wrap_aad(normalized_account);
    let tag = cipher
        .seal_in_place_separate_tag(
            Nonce::assume_unique_for_key(iv),
            Aad::from(aad.as_bytes()),
            &mut out[16..],
        )
        .map_err(|_| {
            AppError::Crypto(
                crate::i18n::msg("加密数据密钥失败", "Failed to encrypt data key.").into(),
            )
        })?;
    out.extend_from_slice(tag.as_ref());
    Ok(STANDARD.encode(&out))
}

pub fn unwrap_dek_with_enc_key(
    normalized_account: &str,
    enc_key: &[u8; 32],
    wrapped_dek_b64: &str,
    expected_key_id: &str,
) -> AppResult<[u8; 32]> {
    let invalid_format = || {
        AppError::Crypto(
            crate::i18n::msg("云端数据密钥格式无效", "Invalid cloud data key format.").into(),
        )
    };
    let mut raw = STANDARD
        .decode(wrapped_dek_b64.trim())
        .map_err(|_| invalid_format())?;
    if raw.len() != WRAPPED_DEK_BYTES || &raw[..4] != WRAPPED_DEK_MAGIC {
        return Err(invalid_format());
    }
    let iv = Nonce::try_assume_unique_for_key(&raw[4..16]).map_err(|_| invalid_format())?;
    let cipher = UnboundKey::new(&AES_256_GCM, enc_key)
        .map(LessSafeKey::new)
        .map_err(|_| {
            AppError::Crypto(
                crate::i18n::msg("解密数据密钥失败", "Failed to decrypt data key.").into(),
            )
        })?;
    let aad = wrap_aad(normalized_account);
    let plain = cipher
        .open_in_place(iv, Aad::from(aad.as_bytes()), &mut raw[16..])
        .map_err(|_| {
            AppError::Crypto(
                crate::i18n::msg(
                    "账号密码不正确或数据密钥已损坏",
                    "Incorrect account password or corrupted data key.",
                )
                .into(),
            )
        })?;
    if plain.len() != 32 {
        return Err(AppError::Crypto(
            crate::i18n::msg("云端数据密钥长度无效", "Invalid cloud data key length.").into(),
        ));
    }
    let mut dek = [0u8; 32];
    dek.copy_from_slice(plain);
    let actual_id = hex::encode(Sha256::digest(dek));
    if !actual_id.eq_ignore_ascii_case(expected_key_id.trim()) {
        dek.fill(0);
        return Err(AppError::Crypto(
            crate::i18n::msg(
                "云端数据密钥指纹不匹配，已停止登录",
                "Cloud data key fingerprint mismatch. Sign-in aborted.",
            )
            .into(),
        ));
    }
    Ok(dek)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rfc9106_section_5_3_argon2id_vector() {
        let password = [0x01u8; 32];
        let salt = [0x02u8; 16];
        let secret = [0x03u8; 8];
        let ad = [0x04u8; 12];

        let h0 = argon2_h0(&password, &salt, &secret, &ad, 32, 3, 4, 32);
        assert_eq!(
            hex::encode(h0),
            "2889de487eb42ae500c0007ed9252f1069eadec40d5765b485de6dc2437a67b8546a2f0acc1a0882db8fcf74714b472e94df421a5da1112ffa11434370a1e997"
        );

        let tag = argon2id_raw(&password, &salt, &secret, &ad, 32, 3, 4, 32);
        assert_eq!(
            hex::encode(tag),
            "0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659"
        );
    }

    #[test]
    fn rfc5869_case_1_hkdf_sha256_vector() {
        let ikm = [0x0bu8; 22];
        let salt = hex::decode("000102030405060708090a0b0c").unwrap();
        let info = hex::decode("f0f1f2f3f4f5f6f7f8f9").unwrap();
        let prk = hkdf_extract(&salt, &ikm);
        let okm = hkdf_expand(&prk, &info, 42);
        assert_eq!(
            hex::encode(okm),
            "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"
        );
    }

    #[test]
    fn derived_keys_separate_auth_from_enc_and_wrap_dek_safely() {
        let keys = derive_e2ee_keys(
            "Alice",
            "MovClassical!2026",
            "00112233445566778899aabbccddeeff",
            KdfParams::default(),
        )
        .unwrap();
        assert_ne!(keys.auth_key_hex, hex::encode(keys.enc_key));
        assert_eq!(keys.auth_key_hex.len(), 64);

        // Emit vector for Kotlin cross-platform parity verification
        println!(
            "CROSS_VECTOR authKey={} encKey={}",
            keys.auth_key_hex,
            hex::encode(keys.enc_key)
        );

        let dek = [0x42u8; 32];
        let key_id = hex::encode(Sha256::digest(dek));
        let wrapped = wrap_dek_with_enc_key("Alice", &keys.enc_key, &dek).unwrap();
        assert_eq!(
            unwrap_dek_with_enc_key("alice", &keys.enc_key, &wrapped, &key_id).unwrap(),
            dek
        );
        // Wrong account rejected
        assert!(unwrap_dek_with_enc_key("bob", &keys.enc_key, &wrapped, &key_id).is_err());
        // Wrong keyId rejected
        assert!(unwrap_dek_with_enc_key("alice", &keys.enc_key, &wrapped, &"00".repeat(32)).is_err());
        // Wrong password rejected
        let wrong = derive_e2ee_keys(
            "alice",
            "WrongPassword!1",
            "00112233445566778899aabbccddeeff",
            KdfParams::default(),
        )
        .unwrap();
        assert!(unwrap_dek_with_enc_key("alice", &wrong.enc_key, &wrapped, &key_id).is_err());
        // Tampered ciphertext rejected
        let mut raw = STANDARD.decode(&wrapped).unwrap();
        raw[30] ^= 1;
        assert!(unwrap_dek_with_enc_key("alice", &keys.enc_key, &STANDARD.encode(&raw), &key_id).is_err());
    }

    #[test]
    fn password_and_kdf_validation_rules() {
        assert!(validate_password_for_e2ee("alice", "1234567").is_err());
        assert!(validate_password_for_e2ee("alice", "12345678").is_err());
        assert!(validate_password_for_e2ee("alice", "aaaaaaaa").is_err());
        assert!(validate_password_for_e2ee("alice", "alice").is_err());
        assert!(validate_password_for_e2ee("alice", "goodpass99").is_ok());
        assert!(validate_kdf_params(KdfParams { m: 1024, t: 2, p: 1 }).is_err());
        assert!(validate_kdf_params(KdfParams { m: 19456, t: 1, p: 1 }).is_err());
        assert!(validate_kdf_params(KdfParams { m: 1_000_000, t: 2, p: 1 }).is_err());
        assert!(validate_kdf_params(KdfParams::default()).is_ok());

        crate::i18n::with_locale_for_test("zh-CN", || {
            let err = validate_password_for_e2ee("alice", "1234567").unwrap_err().to_string();
            assert!(err.contains("至少需要 8 位"), "zh error: {err}");
            let weak = validate_password_for_e2ee("alice", "password123").unwrap_err().to_string();
            assert!(weak.contains("过于常见"), "zh error: {weak}");
            let kdf = validate_kdf_params(KdfParams { m: 1024, t: 2, p: 1 }).unwrap_err().to_string();
            assert!(kdf.contains("安全范围"), "zh error: {kdf}");
        });

        crate::i18n::with_locale_for_test("en", || {
            let err = validate_password_for_e2ee("alice", "1234567").unwrap_err().to_string();
            assert!(err.contains("at least 8 characters"), "en error: {err}");
            let weak = validate_password_for_e2ee("alice", "password123").unwrap_err().to_string();
            assert!(weak.contains("too common"), "en error: {weak}");
            let kdf = validate_kdf_params(KdfParams { m: 1024, t: 2, p: 1 }).unwrap_err().to_string();
            assert!(kdf.contains("safe range"), "en error: {kdf}");
        });
    }
}
