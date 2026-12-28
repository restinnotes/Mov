// Minimal MOV1 AES-GCM test helper for cloud-sync envelope tests.
const encoder = new TextEncoder()
const magic = encoder.encode('MOV1')
const hex = bytes => Array.from(bytes, n => n.toString(16).padStart(2, '0')).join('')

export const sealed = bytes => magic.every((v, i) => bytes[i] === v)
export const newCode = () => hex(crypto.getRandomValues(new Uint8Array(32))).match(/.{8}/g).join('-')

export async function unlock(account, input, keyId) {
  const clean = input.toLowerCase().replace(/[\s-]/g, '')
  if (!/^[a-f0-9]{64}$/.test(clean)) throw Error('Invalid recovery code')
  const raw = Uint8Array.from(clean.match(/../g), n => parseInt(n, 16))
  const fingerprint = new Uint8Array(await crypto.subtle.digest('SHA-256', raw))
  if (keyId && hex(fingerprint) !== keyId) throw Error('Recovery code keyId mismatch')
  const key = await crypto.subtle.importKey('raw', raw, 'AES-GCM', false, ['encrypt', 'decrypt'])
  raw.fill(0)
  const params = (iv, purpose) => ({
    name: 'AES-GCM',
    iv,
    additionalData: encoder.encode('mov:' + purpose + ':1:' + account.toLowerCase()),
  })
  return {
    keyId: hex(fingerprint),
    async seal(bytes, purpose = 'sync') {
      const iv = crypto.getRandomValues(new Uint8Array(12))
      const data = await crypto.subtle.encrypt(params(iv, purpose), key, bytes)
      const output = new Uint8Array(48 + data.byteLength)
      output.set(magic)
      output.set(fingerprint, 4)
      output.set(iv, 36)
      output.set(new Uint8Array(data), 48)
      return output
    },
    async open(bytes, purpose = 'sync') {
      if (!sealed(bytes) || hex(bytes.slice(4, 36)) !== hex(fingerprint)) throw Error('Matching recovery code required')
      const plain = await crypto.subtle.decrypt(params(bytes.slice(36, 48), purpose), key, bytes.slice(48))
      return new Uint8Array(plain)
    },
  }
}
