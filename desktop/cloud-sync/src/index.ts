export interface Env {
  DB: D1Database
  PUBLIC_ORIGIN?: string
}

const MAX_PAYLOAD_BYTES = 8 * 1024 * 1024 // 8 MB ceiling (GZIP ProtoBuf snapshots are typically 3-100 KB)
const CHUNK_SIZE_BYTES = 512 * 1024 // 512 KB per D1 row (well under D1's 2 MB row limit)
const PBKDF2_ITERATIONS = 100_000
const USERNAME_RE = /^[a-zA-Z0-9._@-]{3,48}$/
const DEFAULT_ORIGIN = 'https://sync.restinnotes.me'

function corsHeaders(request: Request): Record<string, string> {
  const origin = request.headers.get('Origin') || '*'
  return {
    'Access-Control-Allow-Origin': origin,
    'Access-Control-Allow-Methods': 'GET, HEAD, POST, PUT, DELETE, OPTIONS',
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

interface AuthSession {
  userId: string
  username: string
  displayName: string
  tokenHash: string
}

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
    `SELECT s.user_id, u.username, u.display_name
     FROM sessions s
     JOIN users u ON u.id = s.user_id
     WHERE s.token_hash = ?`,
  )
    .bind(tokenHash)
    .first<{ user_id: string; username: string; display_name: string }>()

  if (!row) return null
  if (basicUsername !== null && basicUsername !== row.username) {
    return null
  }

  // Update last_used_at asynchronously (non-blocking)
  await env.DB.prepare('UPDATE sessions SET last_used_at = ? WHERE token_hash = ?')
    .bind(Date.now(), tokenHash)
    .run()

  return {
    userId: row.user_id,
    username: row.username,
    displayName: row.display_name,
    tokenHash,
  }
}

async function handleRegister(request: Request, env: Env): Promise<Response> {
  let body: any
  try {
    body = await request.json()
  } catch {
    return jsonResponse(request, 400, { error: '请求格式错误' })
  }

  const rawUsername = String(body?.username ?? '').trim()
  const password = String(body?.password ?? '')
  const deviceName = String(body?.deviceName ?? 'Mov.').trim().slice(0, 80)

  if (!USERNAME_RE.test(rawUsername)) {
    return jsonResponse(request, 400, {
      error: '用户名需为 3–48 位字母、数字、点、下划线、连字符或邮箱格式',
    })
  }
  if (password.length < 6 || password.length > 128) {
    return jsonResponse(request, 400, { error: '密码长度需在 6–128 位之间' })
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
  const passwordHash = await hashPassword(password, saltHex)
  const userId = crypto.randomUUID()
  const now = Date.now()

  try {
    await env.DB.prepare(
      `INSERT INTO users (id, username, display_name, password_salt, password_hash, created_at, updated_at)
       VALUES (?, ?, ?, ?, ?, ?, ?)`,
    )
      .bind(userId, normalizedUsername, rawUsername, saltHex, passwordHash, now, now)
      .run()
  } catch {
    return jsonResponse(request, 409, { error: '该用户名已被注册，请直接登录' })
  }

  const token = generateToken()
  const tokenHash = await sha256Hex(token)
  await env.DB.prepare(
    `INSERT INTO sessions (token_hash, user_id, device_name, created_at, last_used_at)
     VALUES (?, ?, ?, ?, ?)`,
  )
    .bind(tokenHash, userId, deviceName, now, now)
    .run()

  return jsonResponse(request, 201, {
    userId,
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
  const password = String(body?.password ?? '')
  const deviceName = String(body?.deviceName ?? 'Mov.').trim().slice(0, 80)

  if (!rawUsername || !password) {
    return jsonResponse(request, 400, { error: '请输入用户名和密码' })
  }

  const normalizedUsername = rawUsername.toLowerCase()
  const user = await env.DB.prepare(
    'SELECT id, username, display_name, password_salt, password_hash FROM users WHERE username = ?',
  )
    .bind(normalizedUsername)
    .first<{
      id: string
      username: string
      display_name: string
      password_salt: string
      password_hash: string
    }>()

  if (!user) {
    return jsonResponse(request, 401, { error: '用户名或密码错误' })
  }

  const computed = await hashPassword(password, user.password_salt)
  if (!constantTimeEqualHex(computed, user.password_hash)) {
    return jsonResponse(request, 401, { error: '用户名或密码错误' })
  }

  const token = generateToken()
  const tokenHash = await sha256Hex(token)
  const now = Date.now()
  await env.DB.prepare(
    `INSERT INTO sessions (token_hash, user_id, device_name, created_at, last_used_at)
     VALUES (?, ?, ?, ?, ?)`,
  )
    .bind(tokenHash, user.id, deviceName, now, now)
    .run()

  return jsonResponse(request, 200, {
    userId: user.id,
    username: user.display_name,
    account: user.username,
    token,
    serverUrl: env.PUBLIC_ORIGIN || DEFAULT_ORIGIN,
    basePath: 'dav',
  })
}

async function handleLogout(request: Request, env: Env): Promise<Response> {
  const session = await authenticateRequest(request, env)
  if (!session) {
    return jsonResponse(request, 401, { error: '未登录或会话已失效' })
  }
  await env.DB.prepare('DELETE FROM sessions WHERE token_hash = ?').bind(session.tokenHash).run()
  return jsonResponse(request, 200, { ok: true })
}

async function handleMe(request: Request, env: Env): Promise<Response> {
  const session = await authenticateRequest(request, env)
  if (!session) {
    return jsonResponse(request, 401, { error: '未登录或会话已失效' })
  }
  const meta = await env.DB.prepare(
    'SELECT revision, etag, byte_length, updated_at FROM sync_meta WHERE user_id = ?',
  )
    .bind(session.userId)
    .first<{ revision: number; etag: string; byte_length: number; updated_at: number }>()

  return jsonResponse(request, 200, {
    userId: session.userId,
    username: session.displayName,
    account: session.username,
    hasSnapshot: Boolean(meta),
    byteLength: meta?.byte_length ?? 0,
    updatedAt: meta?.updated_at ?? 0,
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
    'SELECT revision, etag FROM sync_meta WHERE user_id = ?',
  )
    .bind(session.userId)
    .first<{ revision: number; etag: string }>()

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

  const nextRevision = (current?.revision ?? 0) + 1
  const newEtag = `"${await sha256Hex(data)}"`
  const now = Date.now()
  const contentType =
    data.byteLength >= 2 && data[0] === 0x1f && data[1] === 0x8b
      ? 'application/octet-stream'
      : 'application/json; charset=utf-8'

  const chunkCount = Math.max(1, Math.ceil(data.byteLength / CHUNK_SIZE_BYTES))
  const chunkStmts: D1PreparedStatement[] = []
  for (let i = 0; i < chunkCount; i++) {
    const start = i * CHUNK_SIZE_BYTES
    const end = Math.min(data.byteLength, start + CHUNK_SIZE_BYTES)
    const slice = data.subarray(start, end)
    chunkStmts.push(
      env.DB.prepare(
        'INSERT OR REPLACE INTO sync_chunks (user_id, revision, chunk_index, data) VALUES (?, ?, ?, ?)',
      ).bind(session.userId, nextRevision, i, slice),
    )
  }

  await env.DB.batch(chunkStmts)

  let committed = false
  if (!current) {
    const ins = await env.DB.prepare(
      `INSERT OR IGNORE INTO sync_meta (user_id, revision, etag, content_type, byte_length, chunk_count, updated_at)
       VALUES (?, ?, ?, ?, ?, ?, ?)`,
    )
      .bind(session.userId, nextRevision, newEtag, contentType, data.byteLength, chunkCount, now)
      .run()
    committed = (ins.meta?.changes ?? 0) > 0
  } else {
    const upd = await env.DB.prepare(
      `UPDATE sync_meta
       SET revision = ?, etag = ?, content_type = ?, byte_length = ?, chunk_count = ?, updated_at = ?
       WHERE user_id = ? AND revision = ?`,
    )
      .bind(
        nextRevision,
        newEtag,
        contentType,
        data.byteLength,
        chunkCount,
        now,
        session.userId,
        current.revision,
      )
      .run()
    committed = (upd.meta?.changes ?? 0) > 0
  }

  if (!committed) {
    // Another concurrent writer committed first; drop our uncommitted chunks and signal 412
    await env.DB.prepare('DELETE FROM sync_chunks WHERE user_id = ? AND revision = ?')
      .bind(session.userId, nextRevision)
      .run()
    return new Response('Precondition Failed (concurrent write)', {
      status: 412,
      headers: corsHeaders(request),
    })
  }

  // Clean up previous revisions' chunks
  await env.DB.prepare('DELETE FROM sync_chunks WHERE user_id = ? AND revision < ?')
    .bind(session.userId, nextRevision)
    .run()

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

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    if (request.method === 'OPTIONS') {
      return new Response(null, {
        status: 200,
        headers: {
          DAV: '1, 2',
          Allow: 'OPTIONS, GET, HEAD, POST, PUT',
          ...corsHeaders(request),
        },
      })
    }

    const url = new URL(request.url)
    const path = url.pathname.replace(/\/+$/, '') || '/'

    if (path === '/' || path === '/health') {
      return jsonResponse(request, 200, { ok: true, service: 'mov-cloud-sync' })
    }
    if (path === '/v1/auth/register' && request.method === 'POST') {
      return handleRegister(request, env)
    }
    if (path === '/v1/auth/login' && request.method === 'POST') {
      return handleLogin(request, env)
    }
    if (path === '/v1/auth/logout' && request.method === 'POST') {
      return handleLogout(request, env)
    }
    if (path === '/v1/auth/me' && request.method === 'GET') {
      return handleMe(request, env)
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
