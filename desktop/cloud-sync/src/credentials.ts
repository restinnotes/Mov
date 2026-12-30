export const CREDENTIAL_PROVIDERS = ['bilibili', 'netease', 'qq', 'youtube'] as const
export type CredentialProvider = (typeof CREDENTIAL_PROVIDERS)[number]

const MAX_CREDENTIAL_BYTES = 64 * 1024
const APPROVAL_TTL_MS = 10 * 60 * 1000
const KEY_ID_RE = /^[a-f0-9]{64}$/
const SESSION_ID_RE = /^[a-zA-Z0-9_-]{8,80}$/

export interface CredentialSession {
  userId: string
  username: string
  displayName: string
  tokenHash: string
  sessionId: string
  deviceName: string
  platform: string
  credTrusted: boolean
}

type ReplyFn = (status: number, body: Record<string, unknown>) => Response

function bytesToHex(bytes: Uint8Array): string {
  let out = ''
  for (let i = 0; i < bytes.length; i++) {
    out += bytes[i].toString(16).padStart(2, '0')
  }
  return out
}

async function sha256Bytes(input: Uint8Array | string): Promise<Uint8Array> {
  const bytes = typeof input === 'string' ? new TextEncoder().encode(input) : input
  const digest = await crypto.subtle.digest('SHA-256', bytes)
  return new Uint8Array(digest)
}

function decodeBase64(value: unknown, minBytes: number, maxBytes: number): Uint8Array | null {
  if (typeof value !== 'string' || !value.trim() || value.length > Math.ceil(maxBytes * 1.5) + 16) {
    return null
  }
  try {
    const bin = atob(value.trim())
    if (bin.length < minBytes || bin.length > maxBytes) return null
    const out = new Uint8Array(bin.length)
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i)
    return out
  } catch {
    return null
  }
}

export function extractEnvelopeKeyId(bytes: Uint8Array): string | null {
  if (bytes.length < 64) return null
  if (bytes[0] !== 77 || bytes[1] !== 79 || bytes[2] !== 86 || bytes[3] !== 49) return null
  return bytesToHex(bytes.subarray(4, 36))
}

async function readJsonBody(request: Request, maxBytes: number): Promise<any | null> {
  const declared = Number(request.headers.get('Content-Length') || '0')
  if (Number.isFinite(declared) && declared > maxBytes) return null
  const reader = request.body?.getReader()
  if (!reader) return null
  const buffer = new Uint8Array(maxBytes)
  let size = 0
  for (;;) {
    const { done, value } = await reader.read()
    if (done) break
    if (size + value.byteLength > maxBytes) {
      await reader.cancel()
      return null
    }
    buffer.set(value, size)
    size += value.byteLength
  }
  if (size === 0) return {}
  try {
    return JSON.parse(new TextDecoder().decode(buffer.subarray(0, size)))
  } catch {
    return null
  }
}

export function normalizePlatform(raw: unknown, deviceName: string): string {
  const value = String(raw ?? '').trim().toLowerCase()
  if (value === 'android' || value === 'desktop' || value === 'web') return value
  const lower = deviceName.toLowerCase()
  if (lower.includes('android')) return 'android'
  if (lower.includes('web') || lower.includes('safari') || lower.includes('chrome')) return 'web'
  if (lower.includes('desktop') || lower.includes('windows') || lower.includes('mac') || lower.includes('linux')) {
    return 'desktop'
  }
  return 'unknown'
}

export async function getVaultSummary(db: D1Database, userId: string) {
  const vault = await db.prepare(
    'SELECT key_id, require_device_approval, updated_at FROM credential_vault WHERE user_id = ?',
  )
    .bind(userId)
    .first<{ key_id: string; require_device_approval: number; updated_at: number }>()

  const counts = await db.prepare(
    'SELECT COUNT(*) AS total, SUM(CASE WHEN cred_trusted = 1 THEN 1 ELSE 0 END) AS trusted FROM sessions WHERE user_id = ?',
  )
    .bind(userId)
    .first<{ total: number; trusted: number | null }>()

  const providers = await db.prepare(
    'SELECT provider, revision, etag, updated_at FROM platform_credentials WHERE user_id = ? ORDER BY provider ASC',
  )
    .bind(userId)
    .all<{ provider: string; revision: number; etag: string; updated_at: number }>()

  return {
    credKeyId: vault?.key_id ?? null,
    requireDeviceApproval: vault ? vault.require_device_approval !== 0 : true,
    deviceCount: counts?.total ?? 0,
    trustedDeviceCount: counts?.trusted ?? 0,
    boundProviders: (providers.results || []).map(row => ({
      provider: row.provider,
      revision: row.revision,
      etag: row.etag,
      updatedAt: row.updated_at,
    })),
  }
}

async function computeVerifyCode(publicKeyBytes: Uint8Array): Promise<string> {
  const digest = await sha256Bytes(publicKeyBytes)
  const num =
    ((digest[0] << 24) | (digest[1] << 16) | (digest[2] << 8) | digest[3]) >>> 0
  return String(num % 1_000_000).padStart(6, '0')
}

export async function handleDevices(
  request: Request,
  db: D1Database,
  session: CredentialSession,
  subpath: string,
  reply: ReplyFn,
): Promise<Response> {
  const now = Date.now()
  await db.prepare('DELETE FROM device_approvals WHERE expires_at < ?').bind(now).run()

  if (subpath === '' && request.method === 'GET') {
    const rows = await db.prepare(
      `SELECT s.session_id, s.device_name, s.platform, s.created_at, s.last_used_at, s.cred_trusted,
              a.verify_code, a.request_public_key, a.status AS approval_status, a.created_at AS approval_created_at, a.expires_at AS approval_expires_at
       FROM sessions s
       LEFT JOIN device_approvals a ON a.target_session_id = s.session_id AND a.user_id = s.user_id AND a.status = 'pending' AND a.expires_at >= ?
       WHERE s.user_id = ?
       ORDER BY s.last_used_at DESC`,
    )
      .bind(now, session.userId)
      .all<{
        session_id: string | null
        device_name: string
        platform: string
        created_at: number
        last_used_at: number
        cred_trusted: number
        verify_code: string | null
        request_public_key: string | null
        approval_status: string | null
        approval_created_at: number | null
        approval_expires_at: number | null
      }>()

    const devices = (rows.results || [])
      .filter(row => Boolean(row.session_id))
      .map(row => ({
        id: row.session_id!,
        deviceName: row.device_name || 'Mov.',
        platform: row.platform || 'unknown',
        createdAt: row.created_at,
        lastUsedAt: row.last_used_at,
        isCurrent: row.session_id === session.sessionId,
        credTrusted: row.cred_trusted === 1,
        pendingApproval: row.approval_status === 'pending' && row.verify_code && row.request_public_key
          ? {
              verifyCode: row.verify_code,
              publicKey: row.request_public_key,
              createdAt: row.approval_created_at ?? now,
              expiresAt: row.approval_expires_at ?? now,
            }
          : null,
      }))

    return reply(200, {
      currentSessionId: session.sessionId,
      currentDeviceTrusted: session.credTrusted,
      devices,
    })
  }

  if (subpath === '/approval-request' && request.method === 'POST') {
    const body = await readJsonBody(request, 4096)
    if (!body) return reply(400, { error: '请求格式错误' })
    const pubBytes = decodeBase64(body.publicKey, 65, 160)
    if (!pubBytes) return reply(400, { error: '设备公钥格式无效' })
    const vault = await db.prepare('SELECT key_id FROM credential_vault WHERE user_id = ?')
      .bind(session.userId)
      .first<{ key_id: string }>()
    if (!vault) return reply(404, { error: '当前账号尚未启用云端凭据库' })

    const verifyCode = await computeVerifyCode(pubBytes)
    const expiresAt = now + APPROVAL_TTL_MS
    await db.prepare(
      `INSERT INTO device_approvals (
         target_session_id, user_id, request_public_key, verify_code,
         approver_session_id, approver_public_key, wrapped_key, status, created_at, expires_at
       ) VALUES (?, ?, ?, ?, NULL, NULL, NULL, 'pending', ?, ?)
       ON CONFLICT(target_session_id) DO UPDATE SET
         request_public_key = excluded.request_public_key,
         verify_code = excluded.verify_code,
         approver_session_id = NULL,
         approver_public_key = NULL,
         wrapped_key = NULL,
         status = 'pending',
         created_at = excluded.created_at,
         expires_at = excluded.expires_at`,
    )
      .bind(session.sessionId, session.userId, String(body.publicKey).trim(), verifyCode, now, expiresAt)
      .run()

    return reply(200, {
      sessionId: session.sessionId,
      verifyCode,
      expiresAt,
      keyId: vault.key_id,
    })
  }

  if (subpath === '/approval-status' && request.method === 'GET') {
    const row = await db.prepare(
      `SELECT status, verify_code, approver_public_key, wrapped_key, expires_at
       FROM device_approvals WHERE target_session_id = ? AND user_id = ?`,
    )
      .bind(session.sessionId, session.userId)
      .first<{
        status: string
        verify_code: string
        approver_public_key: string | null
        wrapped_key: string | null
        expires_at: number
      }>()

    const vault = await db.prepare('SELECT key_id FROM credential_vault WHERE user_id = ?')
      .bind(session.userId)
      .first<{ key_id: string }>()

    if (!row || row.expires_at < now) {
      return reply(200, {
        status: 'none',
        currentDeviceTrusted: session.credTrusted,
        keyId: vault?.key_id ?? null,
      })
    }

    return reply(200, {
      status: row.status,
      verifyCode: row.verify_code,
      expiresAt: row.expires_at,
      currentDeviceTrusted: session.credTrusted,
      keyId: vault?.key_id ?? null,
      ...(row.status === 'approved'
        ? { approverPublicKey: row.approver_public_key, wrappedKey: row.wrapped_key }
        : {}),
    })
  }

  if (subpath === '/approval-ack' && request.method === 'POST') {
    await db.prepare('DELETE FROM device_approvals WHERE target_session_id = ? AND user_id = ?')
      .bind(session.sessionId, session.userId)
      .run()
    return reply(200, { ok: true })
  }

  const approveMatch = /^\/([a-zA-Z0-9_-]{8,80})\/approve$/.exec(subpath)
  if (approveMatch && request.method === 'POST') {
    if (!session.credTrusted) {
      return reply(403, { error: '当前设备尚未解锁凭据库，无法授权其他设备' })
    }
    const targetId = approveMatch[1]
    const body = await readJsonBody(request, 8192)
    if (!body) return reply(400, { error: '请求格式错误' })

    const pending = await db.prepare(
      `SELECT target_session_id, expires_at FROM device_approvals
       WHERE target_session_id = ? AND user_id = ? AND status = 'pending'`,
    )
      .bind(targetId, session.userId)
      .first<{ target_session_id: string; expires_at: number }>()

    if (!pending || pending.expires_at < now) {
      return reply(404, { error: '设备授权请求不存在或已过期' })
    }

    if (body.reject === true) {
      await db.prepare(
        `UPDATE device_approvals SET status = 'rejected', approver_session_id = ?, approver_public_key = NULL, wrapped_key = NULL
         WHERE target_session_id = ? AND user_id = ?`,
      )
        .bind(session.sessionId, targetId, session.userId)
        .run()
      return reply(200, { ok: true, status: 'rejected' })
    }

    const approverPub = decodeBase64(body.approverPublicKey, 65, 160)
    const wrapped = decodeBase64(body.wrappedKey, 28, 256)
    if (!approverPub || !wrapped) {
      return reply(400, { error: '加密授权载荷无效' })
    }

    await db.batch([
      db.prepare('UPDATE sessions SET cred_trusted = 1 WHERE session_id = ? AND user_id = ?')
        .bind(targetId, session.userId),
      db.prepare(
        `UPDATE device_approvals
         SET status = 'approved', approver_session_id = ?, approver_public_key = ?, wrapped_key = ?
         WHERE target_session_id = ? AND user_id = ?`,
      ).bind(session.sessionId, String(body.approverPublicKey).trim(), String(body.wrappedKey).trim(), targetId, session.userId),
    ])

    return reply(200, { ok: true, status: 'approved' })
  }

  const deleteMatch = /^\/([a-zA-Z0-9_-]{8,80})$/.exec(subpath)
  if (deleteMatch && request.method === 'DELETE') {
    const targetId = deleteMatch[1]
    if (!SESSION_ID_RE.test(targetId)) return reply(400, { error: '设备编号无效' })
    const [delSession] = await db.batch([
      db.prepare('DELETE FROM sessions WHERE session_id = ? AND user_id = ?').bind(targetId, session.userId),
      db.prepare('DELETE FROM device_approvals WHERE target_session_id = ? AND user_id = ?').bind(targetId, session.userId),
    ])
    return reply(200, { ok: true, revoked: delSession.meta.changes > 0 })
  }

  return reply(404, { error: 'Not Found' })
}

export async function handleCredentials(
  request: Request,
  db: D1Database,
  session: CredentialSession,
  subpath: string,
  reply: ReplyFn,
): Promise<Response> {
  const now = Date.now()

  if (subpath === '' && request.method === 'GET') {
    const vault = await db.prepare(
      'SELECT key_id, require_device_approval, updated_at FROM credential_vault WHERE user_id = ?',
    )
      .bind(session.userId)
      .first<{ key_id: string; require_device_approval: number; updated_at: number }>()

    const counts = await db.prepare(
      'SELECT COUNT(*) AS total, SUM(CASE WHEN cred_trusted = 1 THEN 1 ELSE 0 END) AS trusted FROM sessions WHERE user_id = ?',
    )
      .bind(session.userId)
      .first<{ total: number; trusted: number | null }>()

    const requireDeviceApproval = vault ? vault.require_device_approval !== 0 : true
    const canReadSecrets = !vault || session.credTrusted || !requireDeviceApproval

    const rows = await db.prepare(
      'SELECT provider, revision, etag, sealed_payload, updated_at, updated_by FROM platform_credentials WHERE user_id = ? ORDER BY provider ASC',
    )
      .bind(session.userId)
      .all<{
        provider: string
        revision: number
        etag: string
        sealed_payload: string
        updated_at: number
        updated_by: string
      }>()

    return reply(200, {
      keyId: vault?.key_id ?? null,
      requireDeviceApproval,
      currentDeviceTrusted: session.credTrusted,
      canReadSecrets,
      deviceCount: counts?.total ?? 0,
      trustedDeviceCount: counts?.trusted ?? 0,
      providers: (rows.results || []).map(row => ({
        provider: row.provider,
        revision: row.revision,
        etag: row.etag,
        updatedAt: row.updated_at,
        updatedBy: row.updated_by,
        ...(canReadSecrets ? { sealed: row.sealed_payload } : {}),
      })),
    })
  }

  if (subpath === '' && request.method === 'DELETE') {
    await db.batch([
      db.prepare('DELETE FROM platform_credentials WHERE user_id = ?').bind(session.userId),
      db.prepare('DELETE FROM credential_vault WHERE user_id = ?').bind(session.userId),
      db.prepare('DELETE FROM device_approvals WHERE user_id = ?').bind(session.userId),
      db.prepare('UPDATE sessions SET cred_trusted = 0 WHERE user_id = ?').bind(session.userId),
    ])
    return reply(200, { ok: true, cleared: true })
  }

  if (subpath === '/unlock' && request.method === 'POST') {
    const body = await readJsonBody(request, 8192)
    if (!body) return reply(400, { error: '请求格式错误' })

    let keyId = typeof body.keyId === 'string' ? body.keyId.trim().toLowerCase() : ''
    if (!keyId && typeof body.sealedProof === 'string') {
      const proofBytes = decodeBase64(body.sealedProof, 64, 4096)
      if (!proofBytes) return reply(400, { error: '恢复码校验载荷无效' })
      keyId = extractEnvelopeKeyId(proofBytes) ?? ''
    }
    if (!KEY_ID_RE.test(keyId)) return reply(400, { error: '凭据恢复码格式无效' })

    const vault = await db.prepare('SELECT key_id FROM credential_vault WHERE user_id = ?')
      .bind(session.userId)
      .first<{ key_id: string }>()

    const ownerKey = await db.prepare('SELECT auth_mode, dek_key_id FROM users WHERE id = ?')
      .bind(session.userId)
      .first<{ auth_mode: string | null; dek_key_id: string | null }>()

    if (ownerKey?.auth_mode === 'e2ee-v2' && ownerKey.dek_key_id && keyId !== ownerKey.dek_key_id) {
      return reply(409, { error: '凭据恢复码与账号数据密钥不匹配' })
    }
    if (vault && vault.key_id !== keyId) {
      return reply(409, { error: '凭据恢复码与云端不匹配' })
    }

    const statements: D1PreparedStatement[] = []
    if (!vault) {
      const requireApproval = body.requireDeviceApproval === false ? 0 : 1
      statements.push(
        db.prepare(
          `INSERT INTO credential_vault (user_id, key_id, require_device_approval, updated_at)
           VALUES (?, ?, ?, ?)`,
        ).bind(session.userId, keyId, requireApproval, now),
      )
    }
    statements.push(
      db.prepare('UPDATE sessions SET cred_trusted = 1 WHERE token_hash = ?').bind(session.tokenHash),
      db.prepare('DELETE FROM device_approvals WHERE target_session_id = ? AND user_id = ?')
        .bind(session.sessionId, session.userId),
    )
    await db.batch(statements)
    return reply(200, { ok: true, keyId, currentDeviceTrusted: true })
  }

  if (subpath === '/settings' && request.method === 'PATCH') {
    const body = await readJsonBody(request, 2048)
    if (!body || typeof body.requireDeviceApproval !== 'boolean') {
      return reply(400, { error: '参数无效' })
    }
    const vault = await db.prepare('SELECT key_id FROM credential_vault WHERE user_id = ?')
      .bind(session.userId)
      .first<{ key_id: string }>()
    if (!vault) return reply(404, { error: '请先启用凭据加密同步' })
    if (!session.credTrusted) {
      return reply(403, { error: '请先在此设备上解锁凭据库' })
    }
    await db.prepare('UPDATE credential_vault SET require_device_approval = ?, updated_at = ? WHERE user_id = ?')
      .bind(body.requireDeviceApproval ? 1 : 0, now, session.userId)
      .run()
    return reply(200, { ok: true, requireDeviceApproval: body.requireDeviceApproval })
  }

  const providerMatch = /^\/(bilibili|netease|qq|youtube)$/.exec(subpath)
  if (!providerMatch) return reply(404, { error: 'Not Found' })
  const provider = providerMatch[1] as CredentialProvider

  if (request.method === 'PUT') {
    const body = await readJsonBody(request, Math.ceil(MAX_CREDENTIAL_BYTES * 1.5) + 1024)
    if (!body) return reply(400, { error: '凭据载荷格式无效或超出大小限制' })
    const sealedBytes = decodeBase64(body.sealed, 64, MAX_CREDENTIAL_BYTES)
    if (!sealedBytes) return reply(400, { error: '仅接受端到端加密的平台凭据' })
    const keyId = extractEnvelopeKeyId(sealedBytes)
    if (!keyId) return reply(400, { error: '凭据信封格式无效（需要 MOV1 加密格式）' })

    const vault = await db.prepare('SELECT key_id FROM credential_vault WHERE user_id = ?')
      .bind(session.userId)
      .first<{ key_id: string }>()

    const ownerKey = await db.prepare('SELECT auth_mode, dek_key_id FROM users WHERE id = ?')
      .bind(session.userId)
      .first<{ auth_mode: string | null; dek_key_id: string | null }>()
    if (ownerKey?.auth_mode === 'e2ee-v2' && ownerKey.dek_key_id && keyId !== ownerKey.dek_key_id) {
      return reply(409, { error: '凭据加密密钥与账号数据密钥不一致' })
    }

    if (vault) {
      if (!session.credTrusted) {
        return reply(403, { error: '请先确认此设备或使用凭据恢复码解锁' })
      }
      if (vault.key_id !== keyId) {
        return reply(409, { error: '凭据加密密钥与云端不一致，请先使用正确的凭据恢复码' })
      }
    }

    const current = await db.prepare(
      'SELECT revision, etag FROM platform_credentials WHERE user_id = ? AND provider = ?',
    )
      .bind(session.userId, provider)
      .first<{ revision: number; etag: string }>()

    const ifMatch = (request.headers.get('If-Match') || '').trim()
    if (ifMatch && ifMatch !== '*') {
      if (!current || current.etag !== ifMatch) {
        return reply(412, { error: '云端凭据已被其他设备更新，请刷新后重试' })
      }
    }

    const nextRevision = (current?.revision ?? 0) + 1
    const etag = `"${bytesToHex(await sha256Bytes(sealedBytes))}"`
    const sealedStr = String(body.sealed).trim()

    const statements: D1PreparedStatement[] = []
    if (!vault) {
      statements.push(
        db.prepare(
          `INSERT OR IGNORE INTO credential_vault (user_id, key_id, require_device_approval, updated_at)
           VALUES (?, ?, 1, ?)`,
        ).bind(session.userId, keyId, now),
        db.prepare('UPDATE sessions SET cred_trusted = 1 WHERE token_hash = ?').bind(session.tokenHash),
      )
    }
    statements.push(
      db.prepare(
        `INSERT INTO platform_credentials (user_id, provider, key_id, revision, etag, sealed_payload, updated_at, updated_by)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?)
         ON CONFLICT(user_id, provider) DO UPDATE SET
           key_id = excluded.key_id,
           revision = excluded.revision,
           etag = excluded.etag,
           sealed_payload = excluded.sealed_payload,
           updated_at = excluded.updated_at,
           updated_by = excluded.updated_by`,
      ).bind(session.userId, provider, keyId, nextRevision, etag, sealedStr, now, session.sessionId),
    )

    await db.batch(statements)
    return reply(200, {
      ok: true,
      provider,
      keyId,
      revision: nextRevision,
      etag,
      updatedAt: now,
    })
  }

  if (request.method === 'DELETE') {
    const vault = await db.prepare('SELECT key_id FROM credential_vault WHERE user_id = ?')
      .bind(session.userId)
      .first<{ key_id: string }>()
    if (vault && !session.credTrusted) {
      return reply(403, { error: '请先在此设备上解锁凭据库' })
    }
    const res = await db.prepare('DELETE FROM platform_credentials WHERE user_id = ? AND provider = ?')
      .bind(session.userId, provider)
      .run()
    return reply(200, { ok: true, provider, deleted: res.meta.changes > 0 })
  }

  return reply(405, { error: 'Method not allowed' })
}
