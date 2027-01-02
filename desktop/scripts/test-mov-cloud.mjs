import { test } from 'node:test'
import assert from 'node:assert/strict'
import { registerHooks } from 'node:module'
import { nextTick } from 'vue'
import { createPinia, setActivePinia } from 'pinia'

const origin = 'https://mov-cloud-sync.restinnotes.workers.dev'
const stubs = {
  './toast': 'export const useToastStore = () => ({success(){},error: () => fixture.errors++, show(){}})',
  './history': 'export const useHistoryStore = () => ({ getSyncSnapshot: () => ({}) })',
  './accountBinding': 'export const useAccountBindingStore = () => ({async autoSyncWithMasterKey(){}})',
  './handoff': 'export const useHandoffStore = () => ({ async refresh(force){ fixture.handoffRefreshes?.push(Boolean(force)) } })',
  './settings': 'export const useSettingsStore = () => ({})',
  './auth': 'export const useAuthStore = () => ({})',
  '@/i18n': 'export const t = v => v; export default {global:{ t }}',
  '@/modules/shortcuts/platform': 'export const detectPlatform = () => "windows"',
  '@/utils/logger': 'export const createLogger = () => ({ error(){} })',
  '@tauri-apps/api/core': 'export const invoke = (...args) => fixture.invoke(...args)',
  '@tauri-apps/plugin-opener': 'export const openUrl = url => fixture.links.push(url)',
}
const hooks = registerHooks({
  resolve(specifier, context, next) {
    if (specifier in stubs) return { shortCircuit: true, url: 'data:text/javascript,' + encodeURIComponent(stubs[specifier]) }
    return next(specifier, context)
  },
})
const { useSyncStore } = await import('../src/stores/sync.ts')
const { useReleasesStore } = await import('../src/stores/releases.ts')
hooks.deregister()
const settle = async () => { await new Promise(resolve => setImmediate(resolve)); await nextTick() }

test('Mov cloud only retries a connected, unlocked account and keeps failures silent', async t => {
  t.mock.timers.enable({ apis: ['setTimeout', 'Date'], now: 100000 })
  const config = { serverUrl: origin + '.example', configured: true, autoSync: true, username: 'test', vault: 'off' }
  let tries = 0
  let connected = false
  globalThis.fixture = { errors: 0, handoffRefreshes: [], async invoke(name) {
    if (name === 'get_webdav_sync_config') return config
    if (name === 'sync_webdav') {
      tries++
      if (!connected) throw Error('offline')
      return { success: true }
    }
    return {}
  }}
  setActivePinia(createPinia())
  const store = useSyncStore()
  await store.loadConfigs()
  assert.equal(store.isMovCloudConnected, false)
  config.serverUrl = origin
  await store.loadConfigs()
  assert.equal(store.isMovCloudConnected, true)
  assert.equal(store.webdav.handoff, false)
  await store.setHandoff(true)
  assert.equal(store.webdav.handoff, true)
  await store.syncAuto()
  assert.equal(store.pending, true)
  await store.syncAuto()
  assert.equal(tries, 1)
  t.mock.timers.tick(15000)
  await settle()
  assert.equal(tries, 2)
  connected = true
  store.reconnect()
  await settle()
  assert.equal(tries, 3)
  assert.equal(store.pending, false)
  assert.deepEqual(fixture.handoffRefreshes, [])
  await store.syncWebDav(false)
  assert.deepEqual(fixture.handoffRefreshes, [true])
  config.vault = 'locked'
  await store.loadConfigs()
  await store.syncAuto()
  t.mock.timers.tick(3600000)
  await settle()
  assert.equal(tries, 4)
  assert.equal(fixture.errors, 0)
})

test('release check can be disabled and download links always stay on the official origin', async () => {
  const data = new Map([['mov:updates', 'off']])
  globalThis.localStorage = { getItem: k => data.get(k), setItem: (k, v) => data.set(k, v) }
  let checks = 0
  globalThis.fixture = { links: [], async invoke() {
    checks++
    return { current: '202612271400', latest: { build: 202612271500, version:'new', url:'https://unrelated.example/' } }
  }}
  setActivePinia(createPinia())
  const store = useReleasesStore()
  await store.check()
  assert.equal(checks, 0)
  await store.check(true)
  assert.equal(store.available, true)
  await store.download()
  assert.deepEqual(fixture.links, ['https://mov.restinnotes.me/'])
  store.automatic = true
  await store.check()
  assert.equal(checks, 1)
})
