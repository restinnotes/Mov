"""Offline renderer smoke: pnpm build, then python scripts/test-macos-shell.py.
Requires Python Playwright + installed WebKit. Set MOV_MAC_ENGINE=chromium for comparison.
Exercises the packaged Vue UI with a simulated Mac platform & native IPC, NOT AppKit.
"""
from pathlib import Path
from urllib.parse import unquote, urlsplit
import os
from playwright.sync_api import sync_playwright, expect

dist = Path(__file__).resolve().parents[1] / "dist"
origin = "https://mov.test"

def serve(route):
    url = urlsplit(route.request.url)
    if url.hostname != "mov.test":
        return route.abort()
    file = (dist / unquote(url.path).lstrip("/")).resolve()
    if route.request.resource_type == "document":
        file = dist / "index.html"
    if not file.is_relative_to(dist) or not file.is_file():
        return route.abort()
    if file.suffix == ".js":
        return route.fulfill(path=file, content_type="text/javascript")
    return route.fulfill(path=file)

bridge = """
Object.defineProperty(navigator, 'platform', {get:()=> 'MacIntel'})
Object.defineProperty(navigator, 'userAgentData', {get:()=> undefined})
localStorage.setItem('mov:onboarding:v1:done','1')
localStorage.setItem('mov:updates','off')
const local=(name)=>({id:'local:/fixture/'+name,title:name,artist:'Fixture',album:'',
  source:'local',durationMs:30000,coverUrl:'',audioUrl:'/fixture/'+name})
localStorage.setItem('neri:player-state',JSON.stringify({queue:[local('restored.wav')],queueIndex:0,
  hasPlaybackSession:true,currentTrackId:local('restored.wav').id}))
const handlers = new Map(), callbacks = new Map()
let callbackId=0
window.macMock={fullscreen:false, takes:0, quits:0, played:[], pending:{tracks:[],skipped:[]},
  manifest:{current:'202612271200',platform:'macos',latest:null},links:[],
  fire(name,payload) { for(const id of handlers.get(name)||[]) callbacks.get(id)({event:name,id,payload}) },
  listening(name) { return !!handlers.get(name)?.size },
  files(names,skipped=[]) { this.pending={tracks:names.map(n=>({...local(n),audioUrl:undefined,url:'/fixture/'+n})),skipped} },
}
const m=window.macMock
window.isTauri=true
window.__TAURI_EVENT_PLUGIN_INTERNALS__={unregisterListener(){}}
window.__TAURI_INTERNALS__={
  metadata:{currentWindow:{label:'main'},currentWebview:{label:'main'}},
  transformCallback(fn){ callbacks.set(++callbackId,fn);return callbackId },
  unregisterCallback(id){callbacks.delete(id)},convertFileSrc(){return ''},
  async invoke(cmd,a={}) {
    switch(cmd) {
      case 'plugin:event|listen':
        if(!handlers.has(a.event)) handlers.set(a.event,new Set())
        handlers.get(a.event).add(a.handler);return a.handler
      case 'plugin:event|unlisten':handlers.get(a.event)?.delete(a.eventId);return
      case 'plugin:window|is_fullscreen':return m.fullscreen
      case 'get_settings':return {settings:{}}
      case 'validate_downloads':return {tracks:[]}
      case 'check_auth_status':return {bilibili:{logged_in:false}}
      case 'get_bili_music_updates':return {items:[]}
      case 'search_bilibili_page':return {items:[],next_page:null}
      case 'get_playlist_tracks':return [local('menu.wav')]
      case 'list_playlists':return [{id:23,name:'Files',track_count:1}]
      case 'macos_take_open_files':{
        m.takes++;const batch=m.pending;m.pending={tracks:[],skipped:[]};return batch }
      case 'macos_complete_quit':m.quits++;return
      case 'play_file':case 'crossfade_file':m.played.push(a.path);return 30000
      case 'mov_check_update':return m.manifest
      case 'plugin:opener|open_url':m.links.push(a.url);return
      default:return []
    }
  }
}
"""

def check_clearance(page):
    for x in (22, 42, 62, 76):
        assert not page.evaluate(
            "(x) => !!document.elementFromPoint(x,26)?.closest('button,a,input,[role=button]')", x
        ), f"interactive traffic-light overlap at x={x}"

with sync_playwright() as pw:
    engine = os.environ.get("MOV_MAC_ENGINE", "webkit")
    launcher = getattr(pw, engine)
    exe = os.environ.get("MOV_MAC_BROWSER_PATH") or (launcher.executable_path if engine == "webkit" else None)
    browser = launcher.launch(headless=True, executable_path=exe)
    page = browser.new_page(viewport={"width":1440,"height":900}, locale="zh-CN")
    page.set_default_timeout(7000)
    errors=[]
    page.on("pageerror", lambda exc: errors.append((str(exc),exc.stack)))
    page.route("**/*",serve)
    page.add_init_script(bridge)
    page.goto(origin)
    page.wait_for_function("macMock.takes===1 && macMock.listening('native:quit-requested')")
    expect(page.locator("#mov-top .win-controls")).to_have_count(0)
    expect(page.locator("#mov-top kbd")).to_have_text("⌘K")
    expect(page.locator("#mov-footer .now-btn")).to_have_attribute("title", "restored.wav · 展开播放页 (⌘P)")
    assert not page.locator("button[data-tauri-drag-region]").count()
    check_clearance(page)
    assert page.locator("#mov-rail .brand").bounding_box()["x"] >= 92
    page.click("#mov-top .flip")
    expect(page.locator("#mov-rail .brand")).to_be_hidden()
    check_clearance(page)
    page.click("#mov-top .flip")
    for width in (820, 680):
        page.set_viewport_size({"width":width,"height":600})
        expect(page.locator("#mov-rail .brand")).to_be_hidden()
        check_clearance(page)
        assert page.locator("#mov-top .flip").bounding_box()["x"] >= 92
    page.keyboard.press("Control+k")
    assert page.url == origin+"/"
    page.keyboard.press("Meta+k")
    search=page.locator("[data-shortcut-search]")
    expect(search).to_be_focused()
    search.fill("莫扎特")
    page.keyboard.press("Meta+ArrowLeft")
    assert not page.evaluate("macMock.played")
    page.keyboard.press("Meta+p")
    expect(page.locator("#mov-listen")).to_be_visible()
    back=page.locator("#mov-listen .back-btn")
    assert back.bounding_box()["x"]>=92
    check_clearance(page)
    expect(page.locator("#mov-listen .win-controls")).to_have_count(0)
    page.evaluate("macMock.fullscreen=true;macMock.fire('tauri://resize',{width:680,height:600})")
    page.wait_for_function("document.documentElement.classList.contains('mac-fullscreen')")
    assert back.bounding_box()["x"]<92
    page.evaluate("macMock.fullscreen=false;macMock.fire('tauri://resize',{width:680,height:600})")
    page.wait_for_function("!document.documentElement.classList.contains('mac-fullscreen')")
    check_clearance(page)
    page.click("#mov-listen .back-btn")
    # The Playback menu must work before any renderer-initiated play() on a restored queue.
    page.evaluate("macMock.fire('media:toggle')")
    page.wait_for_function("macMock.played.includes('/fixture/restored.wav')")
    page.evaluate("macMock.files(['first.wav','second.wav'],[{path:'/fixture/note.txt',reason:'unsupported'}]);macMock.fire('native:open-files')")
    page.wait_for_function("macMock.played.includes('/fixture/first.wav')")
    expect(page.get_by_text("已跳过 1 项：note.txt（unsupported）", exact=True)).to_be_visible()
    page.evaluate("macMock.fire('media:next')")
    page.wait_for_function("macMock.played.includes('/fixture/second.wav')")
    # Normal right click remains an app menu, not window drag or row activation.
    page.locator(".nav.pl").first.click()
    row=page.locator("[data-track-row]").first
    row.click(button="right")
    expect(page.get_by_role("menuitem").first).to_be_visible()
    played=len(page.evaluate("macMock.played"))
    page.keyboard.press("Escape")
    expect(page.get_by_role("menuitem").first).to_be_hidden()
    assert len(page.evaluate("macMock.played"))==played
    page.evaluate("macMock.fire('native:settings')")
    page.wait_for_url(origin+"/settings")
    page.evaluate("macMock.fire('native:help')")
    guide=page.get_by_role("dialog",name="Mov. 帮助")
    expect(guide).to_be_visible()
    guide.get_by_role("button",name="关闭 ✕").click()
    page.evaluate("macMock.fire('native:help')")
    expect(guide).to_be_visible()
    guide.get_by_role("button",name="关闭 ✕").click()
    page.locator(".settings-nav-item").filter(has_text="关于").click()
    check=page.get_by_role("button",name="检查更新",exact=True)
    check.click()
    expect(page.get_by_text("当前平台暂无已发布版本信息",exact=True)).to_be_visible()
    page.evaluate("macMock.manifest.latest={build:202612271300,version:'fixture',notes:'',url:'https://unrelated.example/'}")
    check.click()
    download = page.get_by_role("button",name="前往下载")
    expect(download).to_be_visible()
    download.click()
    assert page.evaluate("macMock.links")==["https://mov-download.pages.dev/"]
    page.evaluate("macMock.manifest.platform='windows'")
    check.click()
    expect(download).to_have_count(0)
    expect(page.get_by_text("暂时无法获取版本信息，请稍后重试",exact=True)).to_be_visible()
    assert not page.evaluate("macMock.listening('tauri://close-requested')")
    page.evaluate("macMock.fire('native:quit-requested');macMock.fire('native:quit-requested')")
    page.wait_for_function("macMock.quits===1")
    assert not errors, errors
    print(f"PASS {engine} {browser.version}: bundled shell, windowed/fullscreen hit boxes, Mac shortcuts, native menu, Finder, quit")
    browser.close()
