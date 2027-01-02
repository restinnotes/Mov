// Pure renderer/lifecycle tests. No Apple hardware, accounts, media or native calls.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import ts from 'typescript'

function moduleURL(path, replace = s => s) {
  const source = replace(readFileSync(new URL('../src/' + path, import.meta.url), 'utf8'))
  const js = ts.transpileModule(source, { compilerOptions: {
    module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2021,
  } }).outputText
  return 'data:text/javascript;base64,' + Buffer.from(js).toString('base64')
}
const { connectMacDesktop, queueWithOpenFiles } = await import(moduleURL('modules/macos/desktopBridge.ts'))
const tick = () => new Promise(resolve => setImmediate(resolve))

function fixture(extra = {}) {
  const handlers = new Map(), reports = [], subscriptions = [], opened = []
  const bridge = connectMacDesktop({
    async listen(name, callback) {
      handlers.set(name, callback)
      subscriptions.push(name)
      return () => handlers.delete(name)
    },
    take: async () => ({ tracks: [], skipped: [] }),
    opened: batch => opened.push(batch),
    settings: () => reports.push('settings'), help: () => reports.push('help'),
    flush: async () => { reports.push('flush') },
    completeQuit: async () => { reports.push('quit') },
    failed: error => reports.push(error),
    ...extra,
  })
  return { bridge, handlers, reports, subscriptions, opened }
}

test('cold launch + Finder notifications during a drain: ordered, coalesced, no lost files', async () => {
  let takes = 0, release
  const f = fixture({ async take() {
    if (++takes === 1) {
      await new Promise(resolve => { release = resolve })
      return { tracks: [{ id: 'a' }], skipped: [] }
    }
    return { tracks: [{ id: 'b' }], skipped: [{ path: '/ignored', reason: 'unsupported' }] }
  } })
  f.handlers.get('native:open-files')()
  assert.equal(takes, 0, 'wait for restored playback state')
  const ready = f.bridge.playerReady()
  await tick()
  f.handlers.get('native:open-files')()
  f.handlers.get('native:open-files')()
  assert.equal(takes, 1, 'no concurrent native drains')
  release()
  await ready
  assert.equal(takes, 2)
  assert.deepEqual(f.opened, [{ tracks: [{ id: 'a' }, { id: 'b' }], skipped: [{ path: '/ignored', reason: 'unsupported' }] }])
  assert.deepEqual(queueWithOpenFiles([{ id: 'b' }, { id: 'old' }], [{ id: 'a' }, { id: 'b' }, { id: 'a' }]), {
    queue: [{ id: 'old' }, { id: 'a' }, { id: 'b' }], firstId: 'a',
  })
  assert.equal(queueWithOpenFiles([{ id: 'old' }], []), null)
  f.bridge.dispose()
  assert.equal(f.handlers.size, 0)
})

test('cold launch without notification still drains; errors, empty and skipped-only batches do not start playback', async () => {
  let n = 0
  const f = fixture({ async take() {
    if (++n === 1) return { tracks: [], skipped: [] }
    if (n === 2) throw Error('temporarily unavailable')
    return { tracks: [], skipped: [{ path: '/folder', reason: 'not a file' }] }
  } })
  await f.bridge.playerReady()
  assert.equal(n, 1)
  assert.equal(f.opened.length, 0)
  await f.handlers.get('native:open-files')()
  await f.handlers.get('native:open-files')()
  assert.deepEqual(f.reports, ['open'])
  assert.deepEqual(f.opened, [{ tracks: [], skipped: [{ path: '/folder', reason: 'not a file' }] }])
})

test('settings/help and Cmd+Q handshake: wait for flush, acknowledge once even on write failure', async () => {
  let rejectFlush
  const calls = []
  const f = fixture({
    flush() { calls.push('flush'); return new Promise((_, reject) => { rejectFlush = reject }) },
    async completeQuit() { calls.push('quit') },
  })
  f.handlers.get('native:settings')()
  f.handlers.get('native:help')()
  assert.deepEqual(f.reports, ['settings', 'help'])
  const firstQuit = f.handlers.get('native:quit-requested')()
  await f.handlers.get('native:quit-requested')()
  assert.deepEqual(calls, ['flush'])
  rejectFlush(Error('disk unavailable'))
  await firstQuit
  assert.deepEqual(calls, ['flush', 'quit'])
})

test('unmount during late listener setup or file read releases listeners and ignores stale results', async () => {
  let resolveFirst, cleared = 0
  const f = fixture({ listen: () => new Promise(resolve => {
    resolveFirst ??= []
    resolveFirst.push(() => resolve(() => { cleared++ }))
  }), take: async () => { throw Error('must not drain') } })
  f.bridge.dispose()
  resolveFirst.forEach(finish => finish())
  await f.bridge.playerReady()
  assert.equal(cleared, 4)
  assert.deepEqual(f.reports, [])
  let received
  const g = fixture({ take: () => new Promise(resolve => { received = resolve }) })
  const started = g.bridge.playerReady()
  await tick()
  g.bridge.dispose()
  received({ tracks: [{id:'a'}], skipped: [] })
  await started
  assert.deepEqual(g.opened, [])
})

for (const [platform, mod, other, label] of [
  ['MacIntel','metaKey','ctrlKey','⌘'], ['Win32','ctrlKey','metaKey','Ctrl'],
]) {
  test(platform + ': shortcut labels, editable controls, IME and secondary clicks', async t => {
    const recorded = []
    let handler, overlay = false
    class FakeElement {
      constructor(tag = 'DIV', type = '') { this.tagName = tag; this.type = type }
      closest() { return this.tagName === 'BUTTON' ? this : null }
      blur() { recorded.push('blur') }
    }
    const originals = new Map()
    for (const [name, value] of Object.entries({
      navigator: { platform }, Element: FakeElement, HTMLElement: FakeElement,
      window: { addEventListener(_, cb) { handler = cb }, removeEventListener() { handler = null } },
    })) {
      originals.set(name, Object.getOwnPropertyDescriptor(globalThis, name))
      Object.defineProperty(globalThis, name, { configurable:true, value })
    }
    t.after(() => {
      for (const [name, descriptor] of originals) {
        if (descriptor) Object.defineProperty(globalThis, name, descriptor)
        else delete globalThis[name]
      }
    })
    const platformSrc = moduleURL('modules/shortcuts/platform.ts') + '#' + platform
    const { primaryShortcut, isPrimaryPointer } = await import(platformSrc)
    const code = moduleURL('modules/shortcuts/globalShortcuts.ts', s => s.replace("'./platform'", JSON.stringify(platformSrc)))
    const { installGlobalShortcuts, shortcutDescriptors } = await import(code)
    assert.equal(primaryShortcut('P'), platform==='MacIntel' ? '⌘P' : 'Ctrl+P')
    assert.deepEqual(shortcutDescriptors().find(s => s.id==='search').keys, [label,'K'])
    assert.deepEqual(shortcutDescriptors().find(s => s.id==='search_local').keys, [label,'F'])
    assert.equal(isPrimaryPointer({button:0,ctrlKey:true}), platform !== 'MacIntel')
    assert.equal(isPrimaryPointer({button:2,ctrlKey:false}), false)
    const uninstall = installGlobalShortcuts(new Proxy({}, { get(_, cmd) {
      if (cmd === 'isOverlayOpen') return () => overlay
      return () => { recorded.push(cmd); return true }
    }}))
    function key(key, options = {}) {
      const before = recorded.length
      const event = { key, target: new FakeElement(), preventDefault(){ this.defaultPrevented = true }, ...options }
      handler(event)
      return recorded.slice(before)
    }
    const input = new FakeElement('INPUT','text')
    assert.deepEqual(key('k', { [mod]:true, target:input }), ['focusSearch'])
    assert.deepEqual(key('f', { [mod]:true }), ['focusLocal'])
    assert.deepEqual(key('ArrowUp'), ['openNowPlaying'])
    assert.deepEqual(key('ArrowDown'), ['closeNowPlaying'])
    assert.deepEqual(key('ArrowRight', { [mod]:true }), ['next'])
    assert.deepEqual(key('ArrowRight', { [mod]:true, target:input }), [])
    assert.deepEqual(key('k', { [other]:true }), [])
    assert.deepEqual(key('f', { [mod]:true, shiftKey:true }), [])
    assert.deepEqual(key('v', { [mod]:true, target:input }), [])
    assert.deepEqual(key('Escape', { isComposing:true, target:input }), [])
    assert.deepEqual(key(' ', { keyCode:229 }), [])
    assert.deepEqual(key(' ', { target:new FakeElement('BUTTON') }), [])
    assert.deepEqual(key(' '), ['togglePlay'])
    overlay = true
    assert.deepEqual(key(' '), [])
    assert.deepEqual(key('ArrowLeft', { [mod]:true }), [])
    uninstall()
    assert.equal(handler, null)
  })
}
