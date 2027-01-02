import { community } from './community.ts'
import {
  type CredentialSession,
  getVaultSummary,
  handleCredentials,
  handleDevices,
  normalizePlatform,
} from './credentials.ts'
import { handleOpenStats } from './openStats.ts'

export interface Env {
  DB: D1Database
  PUBLIC_ORIGIN?: string
}

const MAX_PAYLOAD_BYTES = 8 * 1024 * 1024 // 8 MB ceiling (GZIP ProtoBuf snapshots are typically 3-100 KB)
const CHUNK_SIZE_BYTES = 512 * 1024 // 512 KB per D1 row (well under D1's 2 MB row limit)
const PBKDF2_ITERATIONS = 100_000
const USERNAME_RE = /^[a-zA-Z0-9._@-]{3,48}$/
const HEX64_RE = /^[a-f0-9]{64}$/
const HEX32_RE = /^[a-f0-9]{32}$/
const DEFAULT_ORIGIN = 'https://mov-cloud-sync.restinnotes.workers.dev'
const E2EE_AUTH_MODE = 'e2ee-v2'
const E2EE_KDF_ALG = 'argon2id-v1'
const DEFAULT_KDF_PARAMS = { m: 19456, t: 2, p: 1 } as const

interface KdfParams {
  m: number
  t: number
  p: number
}

function parseKdfParams(raw: unknown): KdfParams | null {
  if (!raw || typeof raw !== 'object') return null
  const obj = raw as Record<string, unknown>
  const m = Number(obj.m)
  const t = Number(obj.t)
  const p = Number(obj.p)
  if (!Number.isInteger(m) || !Number.isInteger(t) || !Number.isInteger(p)) return null
  if (m < 16384 || m > 262144) return null
  if (t < 2 || t > 10) return null
  if (p < 1 || p > 4) return null
  return { m, t, p }
}

function parseWrappedDek(raw: unknown): string | null {
  if (typeof raw !== 'string') return null
  const trimmed = raw.trim()
  if (!trimmed || trimmed.length > 160) return null
  try {
    const bin = atob(trimmed)
    // MOVK (4) | nonce (12) | DEK (32) | GCM tag (16) = 64 bytes
    if (bin.length !== 64) return null
    if (bin.charCodeAt(0) !== 77 || bin.charCodeAt(1) !== 79 || bin.charCodeAt(2) !== 86 || bin.charCodeAt(3) !== 75) {
      return null
    }
    return trimmed
  } catch {
    return null
  }
}

function parseStoredKdfParams(raw: string | null): KdfParams | null {
  if (!raw) return null
  try {
    return parseKdfParams(JSON.parse(raw))
  } catch {
    return null
  }
}

interface E2eeRegisterFields {
  authKey: string
  kdfAlg: string
  kdfParams: KdfParams
  kdfSalt: string
  dekKeyId: string
  wrappedDek: string
}

function validateE2eePayload(body: any): { ok: true; data: E2eeRegisterFields } | { ok: false; error: string } {
  if (body?.password !== undefined || body?.newPassword !== undefined) {
    return { ok: false, error: '端到端加密模式下禁止上传明文密码' }
  }
  const authKey = typeof body?.authKey === 'string' ? body.authKey.trim().toLowerCase() : ''
  if (!HEX64_RE.test(authKey)) {
    return { ok: false, error: '认证密钥格式无效' }
  }
  const kdfAlg = typeof body?.kdfAlg === 'string' ? body.kdfAlg.trim() : ''
  if (kdfAlg !== E2EE_KDF_ALG) {
    return { ok: false, error: '不支持的密钥派生算法' }
  }
  const kdfParams = parseKdfParams(body?.kdfParams)
  if (!kdfParams) {
    return { ok: false, error: '密钥派生参数无效' }
  }
  const kdfSalt = typeof body?.kdfSalt === 'string' ? body.kdfSalt.trim().toLowerCase() : ''
  if (!HEX32_RE.test(kdfSalt)) {
    return { ok: false, error: '密钥盐值格式无效' }
  }
  const dekKeyId = typeof body?.dekKeyId === 'string' ? body.dekKeyId.trim().toLowerCase() : ''
  if (!HEX64_RE.test(dekKeyId)) {
    return { ok: false, error: '数据密钥指纹格式无效' }
  }
  const wrappedDek = parseWrappedDek(body?.wrappedDek)
  if (!wrappedDek) {
    return { ok: false, error: '数据密钥密文格式无效' }
  }
  return { ok: true, data: { authKey, kdfAlg, kdfParams, kdfSalt, dekKeyId, wrappedDek } }
}

function corsHeaders(request: Request): Record<string, string> {
  const origin = request.headers.get('Origin') || '*'
  return {
    'Access-Control-Allow-Origin': origin,
    'Access-Control-Allow-Methods': 'GET, HEAD, POST, PUT, PATCH, DELETE, OPTIONS',
    'Access-Control-Allow-Headers': 'Authorization, Content-Type, If-Match, If-None-Match',
    'Access-Control-Expose-Headers': 'ETag, Last-Modified, Content-Length',
  }
}

function jsonResponse(request: Request, status: number, body: Record<string, unknown>): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store',
      ...corsHeaders(request),
    },
  })
}

function bytesToHex(bytes: Uint8Array): string {
  let out = ''
  for (let i = 0; i < bytes.length; i++) {
    out += bytes[i].toString(16).padStart(2, '0')
  }
  return out
}

function hexToBytes(hex: string): Uint8Array {
  const out = new Uint8Array(hex.length / 2)
  for (let i = 0; i < out.length; i++) {
    out[i] = parseInt(hex.slice(i * 2, i * 2 + 2), 16)
  }
  return out
}

function bytesToBase64Url(bytes: Uint8Array): string {
  let bin = ''
  for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i])
  return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '')
}

async function sha256Hex(input: Uint8Array | string): Promise<string> {
  const bytes = typeof input === 'string' ? new TextEncoder().encode(input) : input
  const digest = await crypto.subtle.digest('SHA-256', bytes)
  return bytesToHex(new Uint8Array(digest))
}

async function hashPassword(password: string, saltHex: string): Promise<string> {
  const keyMaterial = await crypto.subtle.importKey(
    'raw',
    new TextEncoder().encode(password),
    'PBKDF2',
    false,
    ['deriveBits'],
  )
  const bits = await crypto.subtle.deriveBits(
    {
      name: 'PBKDF2',
      salt: hexToBytes(saltHex),
      iterations: PBKDF2_ITERATIONS,
      hash: 'SHA-256',
    },
    keyMaterial,
    256,
  )
  return bytesToHex(new Uint8Array(bits))
}

function constantTimeEqualHex(a: string, b: string): boolean {
  if (a.length !== b.length) return false
  let diff = 0
  for (let i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i)
  }
  return diff === 0
}

function generateToken(): string {
  const rand = new Uint8Array(32)
  crypto.getRandomValues(rand)
  return `mov_${bytesToBase64Url(rand)}`
}

interface AuthSession extends CredentialSession {}

async function authenticateRequest(request: Request, env: Env): Promise<AuthSession | null> {
  const authHeader = (request.headers.get('Authorization') || '').trim()
  if (!authHeader) return null

  let rawToken = ''
  let basicUsername: string | null = null

  if (authHeader.toLowerCase().startsWith('bearer ')) {
    rawToken = authHeader.slice(7).trim()
  } else if (authHeader.toLowerCase().startsWith('basic ')) {
    try {
      const decoded = atob(authHeader.slice(6).trim())
      const colon = decoded.indexOf(':')
      if (colon < 0) return null
      basicUsername = decoded.slice(0, colon).trim().toLowerCase()
      rawToken = decoded.slice(colon + 1).trim()
    } catch {
      return null
    }
  } else {
    return null
  }

  if (!rawToken) return null
  const tokenHash = await sha256Hex(rawToken)
  const row = await env.DB.prepare(
    `SELECT s.user_id, s.last_used_at, s.session_id, s.device_name, s.platform, s.cred_trusted, u.username, u.display_name
     FROM sessions s
     JOIN users u ON u.id = s.user_id
     WHERE s.token_hash = ?`,
  )
    .bind(tokenHash)
    .first<{
      user_id: string
      username: string
      display_name: string
      last_used_at: number
      session_id: string | null
      device_name: string
      platform: string
      cred_trusted: number
    }>()

  if (!row) return null
  if (basicUsername !== null && basicUsername !== row.username) {
    return null
  }

  let sessionId = row.session_id
  if (!sessionId) {
    sessionId = crypto.randomUUID()
    await env.DB.prepare('UPDATE sessions SET session_id = ? WHERE token_hash = ? AND session_id IS NULL')
      .bind(sessionId, tokenHash)
      .run()
  }

  // Avoid a second D1 row write on each playback heartbeat.
  const now = Date.now()
  const cutoff = now - 60 * 60 * 1000
  if (row.last_used_at < cutoff) {
    await env.DB.prepare('UPDATE sessions SET last_used_at = ? WHERE token_hash = ? AND last_used_at < ?')
      .bind(now, tokenHash, cutoff)
      .run()
  }

  return {
    userId: row.user_id,
    username: row.username,
    displayName: row.display_name,
    tokenHash,
    sessionId,
    deviceName: row.device_name || 'Mov.',
    platform: row.platform || 'unknown',
    credTrusted: row.cred_trusted === 1,
  }
}

async function handlePrelogin(request: Request, env: Env): Promise<Response> {
  let body: any
  try {
    body = await request.json()
  } catch {
    return jsonResponse(request, 400, { error: '请求格式错误' })
  }
  const rawUsername = String(body?.username ?? '').trim()
  if (!USERNAME_RE.test(rawUsername)) {
    return jsonResponse(request, 400, {
      error: '用户名需为 3–48 位字母、数字、点、下划线或连字符',
    })
  }
  const normalizedUsername = rawUsername.toLowerCase()
  const row = await env.DB.prepare(
    'SELECT auth_mode, kdf_alg, kdf_params, kdf_salt FROM users WHERE username = ?',
  )
    .bind(normalizedUsername)
    .first<{
      auth_mode: string | null
      kdf_alg: string | null
      kdf_params: string | null
      kdf_salt: string | null
    }>()

  if (!row) {
    // Return deterministic fake KDF salt so prelogin does not leak account existence.
    const fakeSalt = (await sha256Hex(`mov:prelogin-fake-salt:v2:${normalizedUsername}`)).slice(0, 32)
    return jsonResponse(request, 200, {
      authMode: E2EE_AUTH_MODE,
      kdfAlg: E2EE_KDF_ALG,
      kdfParams: DEFAULT_KDF_PARAMS,
      kdfSalt: fakeSalt,
    })
  }

  if (row.auth_mode === E2EE_AUTH_MODE && row.kdf_alg && row.kdf_salt) {
    return jsonResponse(request, 200, {
      authMode: E2EE_AUTH_MODE,
      kdfAlg: row.kdf_alg,
      kdfParams: parseStoredKdfParams(row.kdf_params) || DEFAULT_KDF_PARAMS,
      kdfSalt: row.kdf_salt,
    })
  }

  return jsonResponse(request, 200, {
    authMode: 'legacy',
    kdfAlg: null,
    kdfParams: null,
    kdfSalt: null,
  })
}

async function handleRegister(request: Request, env: Env): Promise<Response> {
  let body: any
  try {
    body = await request.json()
  } catch {
    return jsonResponse(request, 400, { error: '请求格式错误' })
  }

  const rawUsername = String(body?.username ?? '').trim()
  const deviceName = String(body?.deviceName ?? 'Mov.').trim().slice(0, 80)
  const requestedMode = String(body?.authMode ?? 'legacy').trim()

  if (!USERNAME_RE.test(rawUsername)) {
    return jsonResponse(request, 400, {
      error: '用户名需为 3–48 位字母、数字、点、下划线或连字符',
    })
  }

  const normalizedUsername = rawUsername.toLowerCase()
  const existing = await env.DB.prepare('SELECT id FROM users WHERE username = ?')
    .bind(normalizedUsername)
    .first()
  if (existing) {
    return jsonResponse(request, 409, { error: '该用户名已被注册，请直接登录或更换用户名' })
  }

  const saltBytes = new Uint8Array(16)
  crypto.getRandomValues(saltBytes)
  const saltHex = bytesToHex(saltBytes)
  const userId = crypto.randomUUID()
  const now = Date.now()

  let authMode = 'legacy'
  let verifierSecret = ''
  let kdfAlg: string | null = null
  let kdfParamsJson: string | null = null
  let kdfSalt: string | null = null
  let dekKeyId: string | null = null
  let wrappedDek: string | null = null

  if (requestedMode === E2EE_AUTH_MODE) {
    const validated = validateE2eePayload(body)
    if (!validated.ok) return jsonResponse(request, 400, { error: validated.error })
    authMode = E2EE_AUTH_MODE
    verifierSecret = validated.data.authKey
    kdfAlg = validated.data.kdfAlg
    kdfParamsJson = JSON.stringify(validated.data.kdfParams)
    kdfSalt = validated.data.kdfSalt
    dekKeyId = validated.data.dekKeyId
    wrappedDek = validated.data.wrappedDek
  } else if (requestedMode === 'legacy') {
    const password = String(body?.password ?? '')
    if (password.length < 6 || password.length > 128) {
      return jsonResponse(request, 400, { error: '密码长度需在 6–128 位之间' })
    }
    verifierSecret = password
  } else {
    return jsonResponse(request, 400, { error: '不支持的认证模式' })
  }

  const passwordHash = await hashPassword(verifierSecret, saltHex)

  try {
    await env.DB.prepare(
      `INSERT INTO users (
         id, username, display_name, password_salt, password_hash, created_at, updated_at,
         auth_mode, kdf_alg, kdf_params, kdf_salt, dek_key_id, wrapped_dek
       ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    )
      .bind(
        userId,
        normalizedUsername,
        rawUsername,
        saltHex,
        passwordHash,
        now,
        now,
        authMode,
        kdfAlg,
        kdfParamsJson,
        kdfSalt,
        dekKeyId,
        wrappedDek,
      )
      .run()
  } catch {
    return jsonResponse(request, 409, { error: '该用户名已被注册，请直接登录' })
  }

  const token = generateToken()
  const tokenHash = await sha256Hex(token)
  const sessionId = crypto.randomUUID()
  const platform = normalizePlatform(body?.platform, deviceName)
  await env.DB.prepare(
    `INSERT INTO sessions (token_hash, user_id, device_name, created_at, last_used_at, session_id, platform, cred_trusted)
     VALUES (?, ?, ?, ?, ?, ?, ?, 0)`,
  )
    .bind(tokenHash, userId, deviceName, now, now, sessionId, platform)
    .run()

  return jsonResponse(request, 201, {
    userId,
    sessionId,
    authMode,
    dekKeyId,
    wrappedDek,
    keyId: null,
    credKeyId: null,
    username: rawUsername,
    account: normalizedUsername,
    token,
    serverUrl: env.PUBLIC_ORIGIN || DEFAULT_ORIGIN,
    basePath: 'dav',
  })
}

async function handleLogin(request: Request, env: Env): Promise<Response> {
  let body: any
  try {
    body = await request.json()
  } catch {
    return jsonResponse(request, 400, { error: '请求格式错误' })
  }

  const rawUsername = String(body?.username ?? '').trim()
  const deviceName = String(body?.deviceName ?? 'Mov.').trim().slice(0, 80)

  if (!rawUsername) {
    return jsonResponse(request, 400, { error: '请输入用户名和密码' })
  }

  const normalizedUsername = rawUsername.toLowerCase()
  const user = await env.DB.prepare(
    `SELECT id, username, display_name, password_salt, password_hash,
            auth_mode, kdf_alg, kdf_params, kdf_salt, dek_key_id, wrapped_dek
     FROM users WHERE username = ?`,
  )
    .bind(normalizedUsername)
    .first<{
      id: string
      username: string
      display_name: string
      password_salt: string
      password_hash: string
      auth_mode: string | null
      kdf_alg: string | null
      kdf_params: string | null
      kdf_salt: string | null
      dek_key_id: string | null
      wrapped_dek: string | null
    }>()

  if (!user) {
    return jsonResponse(request, 401, { error: '用户名或密码错误' })
  }

  const isE2eeV2 = user.auth_mode === E2EE_AUTH_MODE
  let verifierSecret = ''
  if (isE2eeV2) {
    if (body?.password !== undefined) {
      return jsonResponse(request, 400, { error: '请升级客户端后再登录该加密账号' })
    }
    const authKey = typeof body?.authKey === 'string' ? body.authKey.trim().toLowerCase() : ''
    if (!HEX64_RE.test(authKey)) {
      return jsonResponse(request, 401, { error: '用户名或密码错误' })
    }
    verifierSecret = authKey
  } else {
    const password = String(body?.password ?? '')
    if (!password) {
      return jsonResponse(request, 400, { error: '请输入用户名和密码' })
    }
    verifierSecret = password
  }

  const computed = await hashPassword(verifierSecret, user.password_salt)
  if (!constantTimeEqualHex(computed, user.password_hash)) {
    return jsonResponse(request, 401, { error: '用户名或密码错误' })
  }

  const token = generateToken()
  const tokenHash = await sha256Hex(token)
  const sessionId = crypto.randomUUID()
  const platform = normalizePlatform(body?.platform, deviceName)
  const now = Date.now()
  await env.DB.prepare(
    `INSERT INTO sessions (token_hash, user_id, device_name, created_at, last_used_at, session_id, platform, cred_trusted)
     VALUES (?, ?, ?, ?, ?, ?, ?, 0)`,
  )
    .bind(tokenHash, user.id, deviceName, now, now, sessionId, platform)
    .run()

  const vault = await getVaultSummary(env.DB, user.id)
  return jsonResponse(request, 200, {
    userId: user.id,
    sessionId,
    authMode: isE2eeV2 ? E2EE_AUTH_MODE : 'legacy',
    ...(isE2eeV2
      ? {
          kdfAlg: user.kdf_alg,
          kdfParams: parseStoredKdfParams(user.kdf_params),
          kdfSalt: user.kdf_salt,
          dekKeyId: user.dek_key_id,
          wrappedDek: user.wrapped_dek,
        }
      : {
          dekKeyId: null,
          wrappedDek: null,
        }),
    keyId: await keyFor(env, user.id),
    credKeyId: vault.credKeyId,
    username: user.display_name,
    account: user.username,
    token,
    serverUrl: env.PUBLIC_ORIGIN || DEFAULT_ORIGIN,
    basePath: 'dav',
  })
}

async function handleUpgradeE2ee(request: Request, env: Env): Promise<Response> {
  const session = await authenticateRequest(request, env)
  if (!session) {
    return jsonResponse(request, 401, { error: '未登录或会话已失效' })
  }
  let body: any
  try {
    body = await request.json()
  } catch {
    return jsonResponse(request, 400, { error: '请求格式错误' })
  }

  const user = await env.DB.prepare(
    'SELECT id, password_salt, password_hash, auth_mode FROM users WHERE id = ?',
  )
    .bind(session.userId)
    .first<{ id: string; password_salt: string; password_hash: string; auth_mode: string | null }>()
  if (!user) return jsonResponse(request, 404, { error: '账号不存在' })
  if (user.auth_mode === E2EE_AUTH_MODE) {
    return jsonResponse(request, 409, { error: '该账号已启用密码端到端加密' })
  }

  const currentPassword = String(body?.currentPassword ?? '')
  if (!currentPassword) {
    return jsonResponse(request, 400, { error: '请输入当前 Mov. 账号密码' })
  }
  const computed = await hashPassword(currentPassword, user.password_salt)
  if (!constantTimeEqualHex(computed, user.password_hash)) {
    return jsonResponse(request, 401, { error: '当前账号密码不正确' })
  }

  const validated = validateE2eePayload(body)
  if (!validated.ok) return jsonResponse(request, 400, { error: validated.error })

  const syncMeta = await env.DB.prepare('SELECT key_id FROM sync_meta WHERE user_id = ?')
    .bind(session.userId)
    .first<{ key_id: string | null }>()
  if (syncMeta?.key_id && syncMeta.key_id !== validated.data.dekKeyId) {
    return jsonResponse(request, 409, { error: '数据密钥与云端已加密快照不匹配，请先解锁原有密钥' })
  }
  const credVault = await env.DB.prepare('SELECT key_id FROM credential_vault WHERE user_id = ?')
    .bind(session.userId)
    .first<{ key_id: string }>()
  let shouldResetCredVault = false
  if (credVault?.key_id && credVault.key_id !== validated.data.dekKeyId) {
    const boundRow = await env.DB.prepare(
      'SELECT COUNT(*) AS count FROM platform_credentials WHERE user_id = ?',
    )
      .bind(session.userId)
      .first<{ count: number }>()
    const boundCount = Number(boundRow?.count ?? 0)
    const canReset = !syncMeta?.key_id && (boundCount === 0 || body?.resetStaleCredentialVault === true)
    if (!canReset) {
      return jsonResponse(request, 409, {
        error: '数据密钥与云端平台凭据库不匹配',
        code: 'CREDENTIAL_VAULT_KEY_MISMATCH',
        boundProviderCount: boundCount,
      })
    }
    shouldResetCredVault = true
  }

  const newSaltBytes = new Uint8Array(16)
  crypto.getRandomValues(newSaltBytes)
  const newSaltHex = bytesToHex(newSaltBytes)
  const newHash = await hashPassword(validated.data.authKey, newSaltHex)
  const now = Date.now()

  const updated = await env.DB.prepare(
    `UPDATE users
     SET password_salt = ?, password_hash = ?, updated_at = ?,
         auth_mode = ?, kdf_alg = ?, kdf_params = ?, kdf_salt = ?, dek_key_id = ?, wrapped_dek = ?
     WHERE id = ? AND auth_mode = 'legacy'`,
  )
    .bind(
      newSaltHex,
      newHash,
      now,
      E2EE_AUTH_MODE,
      validated.data.kdfAlg,
      JSON.stringify(validated.data.kdfParams),
      validated.data.kdfSalt,
      validated.data.dekKeyId,
      validated.data.wrappedDek,
      session.userId,
    )
    .run()

  if (!updated.meta.changes) {
    return jsonResponse(request, 409, { error: '账号状态已变更，请重试' })
  }

  if (shouldResetCredVault) {
    await env.DB.batch([
      env.DB.prepare('DELETE FROM platform_credentials WHERE user_id = ?').bind(session.userId),
      env.DB.prepare('DELETE FROM credential_vault WHERE user_id = ?').bind(session.userId),
      env.DB.prepare('DELETE FROM device_approvals WHERE user_id = ?').bind(session.userId),
      env.DB.prepare('UPDATE sessions SET cred_trusted = 0 WHERE user_id = ?').bind(session.userId),
    ])
  }

  return jsonResponse(request, 200, {
    ok: true,
    authMode: E2EE_AUTH_MODE,
    dekKeyId: validated.data.dekKeyId,
    ...(shouldResetCredVault ? { credentialVaultReset: true } : {}),
  })
}

async function handleLogout(request: Request, env: Env): Promise<Response> {
  const session = await authenticateRequest(request, env)
  if (!session) {
    return jsonResponse(request, 401, { error: '未登录或会话已失效' })
  }
  await env.DB.batch([
    env.DB.prepare('DELETE FROM sessions WHERE token_hash = ?').bind(session.tokenHash),
    env.DB.prepare('DELETE FROM device_approvals WHERE target_session_id = ?').bind(session.sessionId),
  ])
  return jsonResponse(request, 200, { ok: true })
}

async function handleMe(request: Request, env: Env): Promise<Response> {
  const session = await authenticateRequest(request, env)
  if (!session) {
    return jsonResponse(request, 401, { error: '未登录或会话已失效' })
  }
  const meta = await env.DB.prepare(
    'SELECT revision, etag, byte_length, updated_at, key_id FROM sync_meta WHERE user_id = ?',
  )
    .bind(session.userId)
    .first<{ revision: number; etag: string; byte_length: number; updated_at: number; key_id: string | null }>()

  const userKeyMeta = await env.DB.prepare(
    'SELECT auth_mode, dek_key_id FROM users WHERE id = ?',
  )
    .bind(session.userId)
    .first<{ auth_mode: string | null; dek_key_id: string | null }>()

  const vault = await getVaultSummary(env.DB, session.userId)
  return jsonResponse(request, 200, {
    userId: session.userId,
    sessionId: session.sessionId,
    username: session.displayName,
    account: session.username,
    authMode: userKeyMeta?.auth_mode === E2EE_AUTH_MODE ? E2EE_AUTH_MODE : 'legacy',
    dekKeyId: userKeyMeta?.dek_key_id ?? null,
    keyId: meta?.key_id ?? null,
    hasSnapshot: Boolean(meta),
    byteLength: meta?.byte_length ?? 0,
    updatedAt: meta?.updated_at ?? 0,
    credKeyId: vault.credKeyId,
    credTrusted: session.credTrusted,
    requireDeviceApproval: vault.requireDeviceApproval,
    deviceCount: vault.deviceCount,
    trustedDeviceCount: vault.trustedDeviceCount,
    boundProviders: vault.boundProviders,
  })
}

async function handleSyncGet(request: Request, env: Env, sendBody: boolean): Promise<Response> {
  const session = await authenticateRequest(request, env)
  if (!session) {
    return new Response('Unauthorized', {
      status: 401,
      headers: {
        'WWW-Authenticate': 'Basic realm="Mov. Cloud Sync"',
        ...corsHeaders(request),
      },
    })
  }

  const meta = await env.DB.prepare(
    'SELECT revision, etag, content_type, byte_length, chunk_count, updated_at FROM sync_meta WHERE user_id = ?',
  )
    .bind(session.userId)
    .first<{
      revision: number
      etag: string
      content_type: string
      byte_length: number
      chunk_count: number
      updated_at: number
    }>()

  if (!meta) {
    return new Response('Not Found', {
      status: 404,
      headers: corsHeaders(request),
    })
  }

  const headers: Record<string, string> = {
    'Content-Type': meta.content_type || 'application/octet-stream',
    ETag: meta.etag,
    'Last-Modified': new Date(meta.updated_at).toUTCString(),
    'Content-Length': String(meta.byte_length),
    'Cache-Control': 'no-store',
    ...corsHeaders(request),
  }

  if (!sendBody) {
    return new Response(null, { status: 200, headers })
  }

  const chunksResult = await env.DB.prepare(
    'SELECT chunk_index, data FROM sync_chunks WHERE user_id = ? AND revision = ? ORDER BY chunk_index ASC',
  )
    .bind(session.userId, meta.revision)
    .all<{ chunk_index: number; data: ArrayBuffer | number[] }>()

  const rows = chunksResult.results || []
  const combined = new Uint8Array(meta.byte_length)
  let offset = 0
  for (const row of rows) {
    const part = row.data instanceof ArrayBuffer ? new Uint8Array(row.data) : new Uint8Array(row.data)
    if (offset + part.byteLength > combined.byteLength) {
      return new Response('Corrupt snapshot size', { status: 500, headers: corsHeaders(request) })
    }
    combined.set(part, offset)
    offset += part.byteLength
  }

  if (offset !== meta.byte_length) {
    return new Response('Incomplete snapshot chunks', { status: 500, headers: corsHeaders(request) })
  }

  return new Response(combined, { status: 200, headers })
}

async function keyFor(env: Env, userId: string) {
  const meta = await env.DB.prepare('SELECT key_id FROM sync_meta WHERE user_id=?')
    .bind(userId).first<{ key_id: string | null }>()
  return meta?.key_id ?? null
}

function envelopeKey(bytes: Uint8Array) {
  if (bytes[0] !== 77 || bytes[1] !== 79 || bytes[2] !== 86 || bytes[3] !== 49) return null
  return bytes.length > 64 ? bytesToHex(bytes.subarray(4, 36)) : ''
}

async function handleSyncPut(request: Request, env: Env): Promise<Response> {
  const session = await authenticateRequest(request, env)
  if (!session) {
    return new Response('Unauthorized', {
      status: 401,
      headers: {
        'WWW-Authenticate': 'Basic realm="Mov. Cloud Sync"',
        ...corsHeaders(request),
      },
    })
  }

  const declaredLength = Number(request.headers.get('Content-Length') || '0')
  if (Number.isFinite(declaredLength) && declaredLength > MAX_PAYLOAD_BYTES) {
    return new Response('Payload Too Large', { status: 413, headers: corsHeaders(request) })
  }

  const data = new Uint8Array(await request.arrayBuffer())
  if (data.byteLength > MAX_PAYLOAD_BYTES) {
    return new Response('Payload Too Large', { status: 413, headers: corsHeaders(request) })
  }

  const ifNoneMatch = (request.headers.get('If-None-Match') || '').trim()
  const ifMatch = (request.headers.get('If-Match') || '').trim()

  const current = await env.DB.prepare(
    'SELECT revision, etag, key_id FROM sync_meta WHERE user_id = ?',
  )
    .bind(session.userId)
    .first<{ revision: number; etag: string; key_id: string | null }>()

  if (ifNoneMatch === '*' && current) {
    return new Response('Precondition Failed (exists)', { status: 412, headers: corsHeaders(request) })
  }
  if (ifMatch && ifMatch !== '*') {
    if (!current || current.etag !== ifMatch) {
      return new Response('Precondition Failed (etag mismatch)', {
        status: 412,
        headers: corsHeaders(request),
      })
    }
  }

  const keyId = envelopeKey(data)
  if (keyId === '' || !data.length) return jsonResponse(request, 400, { error: 'Invalid snapshot' })
  const ownerKey = await env.DB.prepare('SELECT auth_mode, dek_key_id FROM users WHERE id = ?')
    .bind(session.userId)
    .first<{ auth_mode: string | null; dek_key_id: string | null }>()
  if (ownerKey?.auth_mode === E2EE_AUTH_MODE && ownerKey.dek_key_id && keyId !== ownerKey.dek_key_id) {
    return jsonResponse(request, 409, { error: 'Encrypted snapshot required' })
  }
  if (current?.key_id && keyId !== current.key_id)
    return jsonResponse(request, 409, { error: 'Encrypted snapshot required' })
  if (keyId && (current ? ifMatch !== current.etag : ifNoneMatch !== '*'))
    return jsonResponse(request, 412, { error: 'Read the latest snapshot before encrypting' })

  const nextRevision = (current?.revision ?? 0) + 1
  const newEtag = `"${await sha256Hex(data)}"`
  const now = Date.now()
  const contentType = keyId || (data[0] === 0x1f && data[1] === 0x8b)
    ? 'application/octet-stream' : 'application/json; charset=utf-8'
  const chunkCount = Math.ceil(data.byteLength / CHUNK_SIZE_BYTES)
  // The metadata compare-and-swap, chunk writes and cleanup share one D1 transaction.
  // Identical retries cannot overwrite chunks committed by the winning writer.
  const statements = [current
    ? env.DB.prepare(`UPDATE sync_meta SET revision=?, etag=?, content_type=?, byte_length=?,
        chunk_count=?, updated_at=?, key_id=? WHERE user_id=? AND revision=? AND etag=?`)
      .bind(nextRevision, newEtag, contentType, data.length, chunkCount, now, keyId,
        session.userId, current.revision, current.etag)
    : env.DB.prepare(`INSERT OR IGNORE INTO sync_meta
        (user_id, revision, etag, content_type, byte_length, chunk_count, updated_at, key_id)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?)`)
      .bind(session.userId, nextRevision, newEtag, contentType, data.length, chunkCount, now, keyId)]
  for (let i = 0; i < chunkCount; i++) {
    const chunk = data.slice(i * CHUNK_SIZE_BYTES, (i + 1) * CHUNK_SIZE_BYTES)
    statements.push(env.DB.prepare(`INSERT OR IGNORE INTO sync_chunks(user_id, revision, chunk_index, data)
      SELECT user_id, revision, ?, ? FROM sync_meta WHERE user_id=? AND revision=? AND etag=?`)
      .bind(i, chunk.buffer, session.userId, nextRevision, newEtag))
  }
  statements.push(env.DB.prepare('DELETE FROM sync_chunks WHERE user_id=? AND revision < ?')
    .bind(session.userId, nextRevision))
  const [result] = await env.DB.batch(statements)
  if (!result.meta.changes) return jsonResponse(request, 412, { error: 'Concurrent write' })

  return new Response(null, {
    status: current ? 200 : 201,
    headers: {
      ETag: newEtag,
      'Last-Modified': new Date(now).toUTCString(),
      'Content-Length': '0',
      'Cache-Control': 'no-store',
      ...corsHeaders(request),
    },
  })
}

// Playback lives outside the potentially multi-MB library snapshot. The conditional
// write is atomic across Worker instances, including late retries from an old device.
async function handlePlayback(request: Request, env: Env): Promise<Response> {
  const user = await authenticateRequest(request, env)
  if (!user) return jsonResponse(request, 401, { error: 'Unauthorized' })
  if (request.method === 'GET') {
    const row = await env.DB.prepare('SELECT payload, updated_at FROM playback WHERE user_id = ?')
      .bind(user.userId).first<{ payload: string; updated_at: number }>()
    return jsonResponse(request, 200, {
      serverTime: Date.now(),
      playback: row ? { ...JSON.parse(row.payload), updatedAt: row.updated_at } : null,
    })
  }
  if (request.method !== 'PUT') return jsonResponse(request, 405, { error: 'Method not allowed' })
  const invalid = () => jsonResponse(request, 400, { error: 'Invalid playback state' })
  const limit = 24576
  if (Number(request.headers.get('Content-Length')) > limit) return invalid()
  const reader = request.body?.getReader()
  if (!reader) return invalid()
  const bytes = new Uint8Array(limit)
  let size = 0
  for (;;) {
    const { done, value } = await reader.read()
    if (done) break
    if (size + value.byteLength > limit) {
      await reader.cancel()
      return invalid()
    }
    bytes.set(value, size)
    size += value.byteLength
  }
  let data
  try { data = JSON.parse(new TextDecoder().decode(bytes.subarray(0, size))) } catch { return invalid() }
  const now = Date.now()
  const id = (v: unknown) => typeof v === 'string' && /^[a-zA-Z0-9_-]{12,80}$/.test(v)
  const ms = (v: unknown) => typeof v === 'number' && Number.isSafeInteger(v) && v >= 0
  if (!id(data?.sessionId) || !ms(data.startedAt) || !ms(data.sequence) ||
      data.sequence < 1 || typeof data.claim !== 'boolean') return invalid()
  const { sessionId, sequence } = data
  const startedAt = Math.min(now, data.startedAt)
  let payload: string
  let keyId: string | null = null
  if (typeof data.sealed === 'string') {
    try { keyId = envelopeKey(Uint8Array.from(atob(data.sealed), c => c.charCodeAt(0))) }
    catch { return invalid() }
    if (!keyId) return invalid()
    payload = JSON.stringify({ sessionId, sequence, sealed: data.sealed })
  } else {
    const song = data?.song
    if (!song || !id(data.deviceId) ||
        !['android', 'desktop', 'web'].includes(data.device) ||
        !['playing', 'paused', 'ended'].includes(data.status) ||
        !ms(data.positionMs) || !ms(data.startedAt) || !ms(data.sequence) ||
        data.sequence < 1 || typeof data.claim !== 'boolean' ||
        !Number.isFinite(data.speed) || data.speed < 0.1 || data.speed > 8 ||
        typeof song.id !== 'string' || !/^-?\d{1,19}$/.test(song.id) ||
        BigInt(song.id) < -(1n << 63n) || BigInt(song.id) >= (1n << 63n) ||
        typeof song.name !== 'string' || !song.name.trim() || !ms(song.durationMs) ||
        (song.coverUrl && (typeof song.coverUrl !== 'string' || song.coverUrl.length > 1024 || !/^https?:\/\//i.test(song.coverUrl))) ||
        (song.mediaUri && !/^ytmusic:\/\/video\/[\w%-]+$/.test(song.mediaUri))) return invalid()

    const { deviceId, device, status, speed, positionMs } = data
    const fields = ['id', 'albumId', 'name', 'artist', 'album', 'durationMs', 'coverUrl', 'mediaUri',
      'channelId', 'audioId', 'subAudioId']
    const track = Object.fromEntries(fields.filter(k =>
      k === 'durationMs' || (typeof song[k] === 'string' && (k !== 'coverUrl' || song[k].length > 0))
    ).map(k => [k, song[k]]))
    payload = JSON.stringify({ sessionId, deviceId, device, status, speed, positionMs, sequence, song: track })
  }
  const result = await env.DB.prepare(
    `INSERT INTO playback (user_id, session_id, started_at, sequence, payload, updated_at)
     SELECT ?, ?, ?, ?, ?, ? WHERE (SELECT key_id FROM sync_meta WHERE user_id=?) IS ?
     ON CONFLICT(user_id) DO UPDATE SET session_id = excluded.session_id,
       started_at = CASE WHEN playback.session_id = excluded.session_id THEN playback.started_at ELSE excluded.started_at END,
       sequence = excluded.sequence, payload = excluded.payload, updated_at = excluded.updated_at
     WHERE (playback.session_id = excluded.session_id AND excluded.sequence > playback.sequence)
        OR (? = 1 AND playback.session_id <> excluded.session_id AND excluded.started_at > playback.started_at)`,
  ).bind(user.userId, sessionId, startedAt, sequence, payload, now, user.userId, keyId, data.claim ? 1 : 0).run()
  const accepted = result.meta.changes > 0
  return jsonResponse(request, accepted ? 200 : 409, { accepted, serverTime: now })
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    if (request.method === 'OPTIONS') {
      return new Response(null, {
        status: 200,
        headers: {
          DAV: '1, 2',
          Allow: 'OPTIONS, GET, HEAD, POST, PUT, DELETE',
          ...corsHeaders(request),
        },
      })
    }

    const url = new URL(request.url)
    const path = url.pathname.replace(/\/+$/, '') || '/'

    if (path === '/' || path === '/health') {
      return jsonResponse(request, 200, { ok: true, service: 'mov-cloud-sync' })
    }
    if (path === '/v1/auth/prelogin' && request.method === 'POST') {
      return handlePrelogin(request, env)
    }
    if (path === '/v1/auth/register' && request.method === 'POST') {
      return handleRegister(request, env)
    }
    if (path === '/v1/auth/login' && request.method === 'POST') {
      return handleLogin(request, env)
    }
    if (path === '/v1/auth/upgrade-e2ee' && request.method === 'POST') {
      return handleUpgradeE2ee(request, env)
    }
    if (path === '/v1/auth/logout' && request.method === 'POST') {
      return handleLogout(request, env)
    }
    if (path === '/v1/auth/me' && request.method === 'GET') {
      return handleMe(request, env)
    }

    const report = /^\/v1\/community\/(\d{4})$/.exec(path)
    if (report) return community(request, env.DB, Number(report[1]),
      (status, body) => jsonResponse(request, status, body))

    if (path === '/v1/open-stats' || path.startsWith('/v1/open-stats/')) {
      const subpath = path.slice('/v1/open-stats'.length)
      return handleOpenStats(request, env.DB, subpath,
        (status, body) => jsonResponse(request, status, body))
    }

    if (path === '/v1/playback') return handlePlayback(request, env)

    if (path === '/v1/devices' || path.startsWith('/v1/devices/')) {
      const session = await authenticateRequest(request, env)
      if (!session) return jsonResponse(request, 401, { error: '未登录或会话已失效' })
      return handleDevices(request, env.DB, session, path.slice('/v1/devices'.length),
        (status, body) => jsonResponse(request, status, body))
    }

    if (path === '/v1/credentials' || path.startsWith('/v1/credentials/')) {
      const session = await authenticateRequest(request, env)
      if (!session) return jsonResponse(request, 401, { error: '未登录或会话已失效' })
      return handleCredentials(request, env.DB, session, path.slice('/v1/credentials'.length),
        (status, body) => jsonResponse(request, status, body))
    }

    // Both /v1/sync and /dav/neriplayer-sync.json point to the user's isolated snapshot
    if (path === '/v1/sync' || path === '/dav/neriplayer-sync.json') {
      if (request.method === 'GET') return handleSyncGet(request, env, true)
      if (request.method === 'HEAD') return handleSyncGet(request, env, false)
      if (request.method === 'PUT') return handleSyncPut(request, env)
    }

    return jsonResponse(request, 404, { error: 'Not Found' })
  },
}
