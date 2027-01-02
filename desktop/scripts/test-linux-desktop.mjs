// Pure renderer/lifecycle & Linux packaging config tests.
// Runs on any host OS without GTK, WebKitGTK, D-Bus, or audio devices.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import ts from 'typescript'

function moduleURL(path, replace = s => s) {
  const source = replace(readFileSync(new URL('../src/' + path, import.meta.url), 'utf8'))
  const js = ts.transpileModule(source, {
    compilerOptions: {
      module: ts.ModuleKind.ESNext,
      target: ts.ScriptTarget.ES2021,
    },
  }).outputText
  return 'data:text/javascript;base64,' + Buffer.from(js).toString('base64')
}

const { connectLinuxDesktop } = await import(moduleURL('modules/linux/desktopBridge.ts'))
const { queueWithOpenFiles } = await import(moduleURL('modules/macos/desktopBridge.ts'))
const tick = () => new Promise(resolve => setImmediate(resolve))

function fixture(extra = {}) {
  const handlers = new Map()
  const reports = []
  const opened = []
  const bridge = connectLinuxDesktop({
    async listen(name, callback) {
      handlers.set(name, callback)
      return () => handlers.delete(name)
    },
    take: async () => ({ tracks: [], skipped: [] }),
    opened: batch => opened.push(batch),
    failed: error => reports.push(error),
    ...extra,
  })
  return { bridge, handlers, reports, opened }
}

test('cold launch + file-manager/drop notifications during drain: ordered, coalesced, no lost files', async () => {
  let takes = 0
  let release
  const f = fixture({
    async take() {
      if (++takes === 1) {
        await new Promise(resolve => { release = resolve })
        return { tracks: [{ id: 'a' }], skipped: [] }
      }
      return { tracks: [{ id: 'b' }], skipped: [{ path: '/tmp/note.txt', reason: 'unsupported' }] }
    },
  })

  f.handlers.get('native:open-files')()
  assert.equal(takes, 0, 'wait for restored playback state before draining')
  const ready = f.bridge.playerReady()
  await tick()
  f.handlers.get('native:open-files')()
  f.handlers.get('native:open-files')()
  assert.equal(takes, 1, 'no concurrent native drains')
  release()
  await ready
  assert.equal(takes, 2)
  assert.deepEqual(f.opened, [{
    tracks: [{ id: 'a' }, { id: 'b' }],
    skipped: [{ path: '/tmp/note.txt', reason: 'unsupported' }],
  }])
  assert.deepEqual(
    queueWithOpenFiles([{ id: 'b' }, { id: 'old' }], [{ id: 'a' }, { id: 'b' }, { id: 'a' }]),
    { queue: [{ id: 'old' }, { id: 'a' }, { id: 'b' }], firstId: 'a' },
  )
  f.bridge.dispose()
  assert.equal(f.handlers.size, 0)
})

test('cold launch without notification still drains; errors and skipped-only batches behave safely', async () => {
  let n = 0
  const f = fixture({
    async take() {
      if (++n === 1) return { tracks: [], skipped: [] }
      if (n === 2) throw Error('ipc unavailable')
      return { tracks: [], skipped: [{ path: '/tmp/folder', reason: 'not a file' }] }
    },
  })
  await f.bridge.playerReady()
  assert.equal(n, 1)
  assert.equal(f.opened.length, 0)
  await f.handlers.get('native:open-files')()
  await f.handlers.get('native:open-files')()
  assert.deepEqual(f.reports, ['open'])
  assert.deepEqual(f.opened, [{ tracks: [], skipped: [{ path: '/tmp/folder', reason: 'not a file' }] }])
})

test('unmount during late listener setup or file read releases listeners and ignores stale results', async () => {
  let finishListen
  let cleared = 0
  const f = fixture({
    listen: () => new Promise(resolve => {
      finishListen = () => resolve(() => { cleared++ })
    }),
    take: async () => { throw Error('must not drain after dispose') },
  })
  f.bridge.dispose()
  finishListen()
  await f.bridge.playerReady()
  assert.equal(cleared, 1)
  assert.deepEqual(f.reports, [])

  let received
  const g = fixture({ take: () => new Promise(resolve => { received = resolve }) })
  const started = g.bridge.playerReady()
  await tick()
  g.bridge.dispose()
  received({ tracks: [{ id: 'late' }], skipped: [] })
  await started
  assert.deepEqual(g.opened, [])
})

for (const platform of ['Linux x86_64', 'Linux aarch64']) {
  test(platform + ': Linux platform detection, Ctrl shortcuts, IME and pointer guards', async t => {
    const recorded = []
    let handler
    let overlay = false
    class FakeElement {
      constructor(tag = 'DIV', type = '') {
        this.tagName = tag
        this.type = type
      }
      closest() {
        return this.tagName === 'BUTTON' ? this : null
      }
      blur() {
        recorded.push('blur')
      }
    }
    const originals = new Map()
    for (const [name, value] of Object.entries({
      navigator: { platform },
      Element: FakeElement,
      HTMLElement: FakeElement,
      window: {
        addEventListener(_, cb) { handler = cb },
        removeEventListener() { handler = null },
      },
    })) {
      originals.set(name, Object.getOwnPropertyDescriptor(globalThis, name))
      Object.defineProperty(globalThis, name, { configurable: true, value })
    }
    t.after(() => {
      for (const [name, descriptor] of originals) {
        if (descriptor) Object.defineProperty(globalThis, name, descriptor)
        else delete globalThis[name]
      }
    })

    const platformSrc = moduleURL('modules/shortcuts/platform.ts') + '#' + encodeURIComponent(platform)
    const { detectPlatform, isLinuxPlatform, isMacPlatform, primaryShortcut, isPrimaryPointer } = await import(platformSrc)
    const code = moduleURL('modules/shortcuts/globalShortcuts.ts', s => s.replace("'./platform'", JSON.stringify(platformSrc)))
    const { installGlobalShortcuts, shortcutDescriptors } = await import(code)

    assert.equal(detectPlatform(), 'linux')
    assert.equal(isLinuxPlatform, true)
    assert.equal(isMacPlatform, false)
    assert.equal(primaryShortcut('P'), 'Ctrl+P')
    assert.deepEqual(shortcutDescriptors().find(s => s.id === 'search').keys, ['Ctrl', 'K'])
    assert.deepEqual(shortcutDescriptors().find(s => s.id === 'search_local').keys, ['Ctrl', 'F'])
    assert.equal(isPrimaryPointer({ button: 0, ctrlKey: true }), true)
    assert.equal(isPrimaryPointer({ button: 2, ctrlKey: false }), false)

    const uninstall = installGlobalShortcuts(new Proxy({}, {
      get(_, cmd) {
        if (cmd === 'isOverlayOpen') return () => overlay
        return () => {
          recorded.push(cmd)
          return true
        }
      },
    }))
    function key(keyName, options = {}) {
      const before = recorded.length
      const event = {
        key: keyName,
        target: new FakeElement(),
        preventDefault() { this.defaultPrevented = true },
        ...options,
      }
      handler(event)
      return recorded.slice(before)
    }

    const input = new FakeElement('INPUT', 'text')
    assert.deepEqual(key('k', { ctrlKey: true, target: input }), ['focusSearch'])
    assert.deepEqual(key('f', { ctrlKey: true }), ['focusLocal'])
    assert.deepEqual(key('ArrowRight', { ctrlKey: true }), ['next'])
    assert.deepEqual(key('ArrowRight', { ctrlKey: true, target: input }), [])
    assert.deepEqual(key('k', { metaKey: true }), [])
    assert.deepEqual(key(' ', { isComposing: true }), [])
    assert.deepEqual(key(' ', { target: new FakeElement('BUTTON') }), [])
    assert.deepEqual(key(' '), ['togglePlay'])
    overlay = true
    assert.deepEqual(key(' '), [])
    uninstall()
    assert.equal(handler, null)
  })
}

test('tauri.linux.conf.json and Mov.desktop.hbs stay aligned on targets, MIME types and WMClass', () => {
  const linuxConf = JSON.parse(readFileSync(new URL('../src-tauri/tauri.linux.conf.json', import.meta.url), 'utf8'))
  const baseConf = JSON.parse(readFileSync(new URL('../src-tauri/tauri.conf.json', import.meta.url), 'utf8'))
  const desktopTpl = readFileSync(new URL('../src-tauri/Mov.desktop.hbs', import.meta.url), 'utf8')
  const caps = JSON.parse(readFileSync(new URL('../src-tauri/capabilities/default.json', import.meta.url), 'utf8'))

  assert.equal(linuxConf.productName, 'Mov')
  assert.deepEqual(linuxConf.bundle.targets, ['deb', 'rpm', 'appimage'])
  const exts = linuxConf.bundle.fileAssociations.flatMap(a => a.ext)
  assert.deepEqual(exts, ['mp3', 'flac', 'wav', 'ogg', 'm4a'])
  const mimes = linuxConf.bundle.fileAssociations.map(a => a.mimeType)
  assert.deepEqual(mimes, ['audio/mpeg', 'audio/flac', 'audio/wav', 'audio/ogg', 'audio/mp4'])

  assert.ok(desktopTpl.includes('Exec=mov-desktop %U'))
  assert.ok(desktopTpl.includes('StartupWMClass=mov-desktop'))
  assert.ok(desktopTpl.includes('Name=Mov.'))
  for (const mime of mimes) {
    assert.ok(desktopTpl.includes(mime), `Mov.desktop.hbs missing MIME type ${mime}`)
  }

  assert.ok(baseConf.app.security.assetProtocol.scope.includes('/run/media/**'))
  assert.ok(caps.permissions.includes('core:window:allow-start-resize-dragging'))
  assert.ok(caps.permissions.includes('core:window:allow-is-fullscreen'))
})
