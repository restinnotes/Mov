import assert from 'node:assert/strict'
import { registerHooks } from 'node:module'
import { test } from 'node:test'
import { effectScope, nextTick, ref } from 'vue'

const hooks = registerHooks({
  resolve(specifier, context, next) {
    if (specifier === '@tauri-apps/api/core') {
      return { shortCircuit: true, url: 'data:text/javascript,export const invoke=(...args)=>globalThis.qqInvoke(...args)' }
    }
    return next(specifier, context)
  },
})
const { useQqBrowser } = await import('../src/composables/useQqBrowser.ts')
hooks.deregister()

async function openMine(t) {
  const scope = effectScope()
  t.after(() => {
    scope.stop()
    delete globalThis.qqInvoke
  })
  const tab = ref('qq')
  const browser = scope.run(() => useQqBrowser(tab, ref('')))
  browser.kind.value = 'mine'
  await nextTick()
  globalThis.qqInvoke = async () => { throw new Error('API error: qq_expired') }
  await browser.load()
  assert.equal(browser.error.value, 'expired')
  return { tab, browser }
}

test('sign-in reloads the first page of my playlists and ignores duplicate clicks', async t => {
  const { browser } = await openMine(t)
  const calls = []
  globalThis.qqInvoke = async (cmd, args) => {
    calls.push([cmd, args?.kind, args?.page])
    if (cmd === 'login_qq') return '123'
    return { items: [{ key: 'playlist', title: 'Bach' }], more: false }
  }
  await Promise.all([browser.signIn(), browser.signIn()])
  assert.deepEqual(calls, [['login_qq', undefined, undefined], ['qq_browse', 'mine', 1]])
  assert.equal(browser.albums.value[0].title, 'Bach')
  assert.equal(browser.error.value, '')
  assert.equal(browser.signingIn.value, false)
})

test('cancelling or failing sign-in leaves a usable login action', async t => {
  const { browser } = await openMine(t)
  globalThis.qqInvoke = async () => { throw new Error('QQ login cancelled') }
  await browser.signIn()
  assert.equal(browser.error.value, 'expired')
  globalThis.qqInvoke = async () => { throw new Error('qq_expired') }
  await browser.signIn()
  assert.equal(browser.error.value, 'invalid')
  assert.equal(browser.signingIn.value, false)
})

test('a late login cannot replace a different provider', async t => {
  const { browser, tab } = await openMine(t)
  const login = Promise.withResolvers()
  const calls = []
  globalThis.qqInvoke = cmd => { calls.push(cmd); return login.promise }
  const pending = browser.signIn()
  tab.value = 'netease'
  await nextTick()
  login.resolve('123')
  await pending
  assert.deepEqual(calls, ['login_qq'])
  assert.equal(browser.albums.value.length, 0)
  assert.equal(browser.error.value, '')
})
