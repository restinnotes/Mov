"""After pnpm build, run with Python Playwright and Edge (default),
MOV_BROWSER=chromium, or MOV_BROWSER=webkit. Native OS APIs are mocked.
"""
from pathlib import Path
from urllib.parse import urlsplit
from playwright.sync_api import sync_playwright
import os

dist = Path(__file__).resolve().parents[1] / "dist"
origin = "https://mov.test"
# All files come from the local release bundle. No server or real account.
def serve(route):
    url = urlsplit(route.request.url)
    f = (dist / (url.path.lstrip("/") or "index.html")).resolve()
    if url.hostname=="mov.test" and route.request.resource_type=="document":
        f=dist/"index.html"
    if url.hostname != "mov.test" or not f.is_relative_to(dist) or not f.is_file():
        return route.abort()
    route.fulfill(path=f, **{"content_type": "text/javascript"} if f.suffix == ".js" else {})

bridge = """
const track = {id:'netease:1',source:'netease',title:'Schubert D 956',artist:'Quartet',album:'Concert',
  durationMs:90000,coverUrl:'',audioUrl:''}
localStorage.setItem('neri:player-state',JSON.stringify({queue:[track],queueIndex:0,
  hasPlaybackSession:true,currentTrackId:track.id}))
const videos=['BV1Q4y1x7x9z','BV1Q4y1x7x9a'].map((bvid,i)=>({
  bvid,aid:i+1,title:'Concert '+i,author:'Artist',durationMs:30000,cover:'',pubdate:0
}))
localStorage.setItem('neri:play-history',JSON.stringify([{playedAt:Date.now(),resumePositionMs:9000,
  track:{...track,id:'bilibili:'+videos[1].bvid,title:'Movement 2',source:'bilibili',
    album:'Bilibili|102|'+videos[1].bvid+'|Concert 1',syncPayload:{bvid:videos[1].bvid,subAudioId:'102'}}}]))
window.pageRequests=[]
window.audioRequests=[]
window.playCommands=0
window.downloadRequests=[]
window.savedFiles=JSON.parse(sessionStorage.getItem('mock-downloads')||'[]')
const callbacks=[]
function progress(trackId,status) {
    window.downloadListener({payload:{trackId,status,downloadedBytes:25,totalBytes:100}})
}
window.finishDownload=()=>{
    const a=window.downloadRequests.at(-1)
    window.savedFiles.push({id:a.trackId, title:a.title, artist:a.artist, album:a.album,
        source:a.source, duration_ms:a.durationMs, file_path:'mock.m4a', file_size:100})
    progress(a.trackId,'complete')
}
localStorage.setItem('mov:bili-music-updates-v1',JSON.stringify(videos))
window.__TAURI_INTERNALS__ = {
  metadata:{currentWindow:{label:'main'},currentWebview:{label:'main'}},
  transformCallback:fn=>callbacks.push(fn),unregisterCallback:()=>{},convertFileSrc:()=>'',invoke:async (cmd, args)=>{
    if (cmd==='begin_playback_request') window.playCommands++
    switch (cmd) {
      case 'plugin:event|listen':
        if (args.event==='download-progress') window.downloadListener=callbacks[args.handler-1]
        return args.handler
      case 'get_netease_song_url':return {url:'https://mov.test/test.mp3',bitrate:320000,format:'mp3'}
      case 'download_track':
        window.downloadRequests.push(args)
        progress(args.trackId,'downloading')
        return
      case 'cancel_download':
        window.cancelledId=args.trackId
        progress(args.trackId,'cancelled')
        return true
      case 'reveal_file':window.revealed=args.path;return
      case 'play_file':window.localFile=args.path;return 30000
      case 'check_auth_status':return {bilibili:{logged_in:true}}
      case 'get_bili_music_updates':return {items:videos}
      case 'get_bili_audio_url':
        window.audioRequests.push([args.bvid,args.cid])
        return {url:'https://mov.test/mock.m4a',cid:args.cid||101,bandwidth:128000,codecs:'mp4a.40.2'}
      case 'play_url_streaming':
      case 'play_url_fast':return 30000
      case 'get_bili_video_pages':
        window.pageRequests.push(args.bvid)
        if (window.pauseParts) await new Promise(resolve => window.releaseParts=resolve)
        if (window.failParts) throw Error('offline')
        return Array.from({length:args.bvid===videos[0].bvid ? 1 : 2},
          (_,i)=>({page:i+1,part:'Movement '+i,duration:30,cid:101+i}))
      case 'get_settings':return {settings:{}}
      case 'list_playlists':return [{id:23,name:'Quartets',track_count:2}]
      case 'get_playlist_tracks':return [track, {
        ...track, source:'bilibili', id:'bilibili:'+videos[1].bvid, title:'Concert',
        sync_payload:{bvid:videos[1].bvid}
      }]
      case 'get_bili_favorite_items':return {data:{info:{title:'Concerts',media_count:2},
        medias:videos.map(video=>({...video,id:video.aid,type:2,duration:30}))}}
      case 'validate_downloads':return {tracks:window.savedFiles.slice()}
      case 'plugin:window|is_maximized':return false
      case 'search_bilibili_page': {
        const hit = n => ({id:'bilibili:'+(n===21?videos[1].bvid:n),source:'bilibili',title:'Schubert D 956 - '+n,
          artist:'Quartet',duration_ms:90000})
        return args.page===1 ? {items:Array.from({length:20},(_,i)=>hit(i+1)),next_page:2}
          : {items:[hit(20),hit(21)],next_page:null}
      }
      default:return []
    }
  }
}
window.__TAURI_EVENT_PLUGIN_INTERNALS__={unregisterListener:()=>{}}
"""

def layout(page):
    boxes = page.evaluate("""() => Object.fromEntries(['shell','rail','top','content','footer'].map(n=>{
        const e=document.querySelector('#mov-'+n),r=e.getBoundingClientRect()
        return [n,[r.x,r.y,r.right,r.bottom].map(Math.round)]
    }))""")
    w,h = page.viewport_size['width'],page.viewport_size['height']
    rail,top,main,footer = (boxes[k] for k in ("rail","top","content","footer"))
    assert boxes['shell']==[0,0,w,h], boxes
    assert 70 <= rail[2] <= 257 and rail[:2]==[0,0] and rail[3]==footer[1], boxes
    assert top==[rail[2],0,w,60] and main[:2]==[rail[2],60], boxes
    assert main[2]>main[0] and main[3]==footer[1] and footer[0]==0, boxes
    assert footer[2:]==[w,h] and 81<=h-footer[1]<=97, boxes
    assert page.locator('#mov-content').evaluate("e=>e.children.length>0")
    print(w,h,page.url,boxes['content'])

with sync_playwright() as pw:
    choice = os.environ.get('MOV_BROWSER', 'msedge')
    if choice == 'webkit':
        # Headless Linux uses the packaged WPE port, not GTK or macOS WKWebView.
        browser = pw.webkit.launch(headless=True, executable_path=pw.webkit.executable_path)
    elif choice == 'chromium':
        browser = pw.chromium.launch(headless=True)
    else:
        browser = pw.chromium.launch(headless=True, channel=choice)
    # The fixture below uses localized accessible names (e.g. “多选”); don't
    # depend on the developer machine's or CI runner's locale.
    page=browser.new_page(locale="zh-CN", viewport={"width":1440,"height":900})
    page.set_default_timeout(4000)
    errors=[]
    page.on('pageerror',lambda e:errors.append(str(e)))
    page.route("**/*",serve)
    page.add_init_script(bridge)
    page.goto(origin)
    page.wait_for_selector('#mov-content > *')
    page.wait_for_timeout(500)
    layout(page)
    one, multi = page.locator('.feed-item').all()
    for row in (one, multi, page.locator('.recent-row').first):
        row.hover()
        assert row.locator('button.mov-row-menu').count()==row.locator('button').count()==1
        assert row.evaluate("el=>getComputedStyle(el).gridTemplateColumns.split(' ').length===3")
    page.evaluate('window.pauseParts=true')
    multi.click()
    assert multi.evaluate('el => document.activeElement === el')
    assert page.evaluate("window.pageRequests")==['BV1Q4y1x7x9a']
    assert not multi.locator('.parts-spinner').count()
    assert page.locator('.bpd-modal').count()==0
    multi.dblclick()
    multi.locator('.parts-spinner').wait_for()
    multi.click()
    multi.dblclick()
    assert multi.locator('.parts-spinner').is_visible()
    assert not page.locator('.bpd-modal').count()
    page.evaluate('window.pauseParts=false;window.releaseParts()')
    page.wait_for_selector('.bpd-modal')
    assert not multi.locator('.parts-spinner').count()
    assert len(page.evaluate("window.pageRequests"))==1
    page.locator('.bpd-overlay').click(position={'x':3,'y':3})
    page.wait_for_selector('.bpd-modal',state='hidden')
    recent = page.locator('.recent-row').first
    recent.click()
    assert page.locator('.bpd-modal').count()==0
    recent.dblclick()
    page.wait_for_selector('.bpd-modal')
    page.locator('.bpd-overlay').click(position={'x':3,'y':3})
    page.wait_for_selector('.bpd-modal',state='hidden')
    for via_button in (True, False):
        if via_button:
            multi.locator('.mov-row-menu').click()
        else:
            multi.click(button='right')
        for action in ['立即播放','下一首播放','收藏到歌单','打开 B 站原视频']:
            page.get_by_role('menuitem',name=action).wait_for()
        assert not page.get_by_role('menuitem',name='查看原标题').count()
        page.keyboard.press('Escape')
        page.locator('.context-menu-overlay').wait_for(state='hidden')
    page.click('#mov-top .flip')
    page.wait_for_timeout(250)
    layout(page)
    assert page.locator('#mov-rail').bounding_box()['width']==72
    page.click('#mov-top .flip')
    page.click('#mov-top [title="睡眠定时器"]')
    page.wait_for_selector('.mov-modal-backdrop')
    page.keyboard.press('Escape')
    page.wait_for_selector('.mov-modal-backdrop',state='hidden')
    page.click('#mov-top [title^="播放队列"]')
    page.wait_for_selector('#mov-side')
    layout(page)
    page.click('.side-close')
    shuffle = page.locator('#mov-footer .mov-shuffle')
    assert shuffle.get_attribute('aria-pressed') == 'false'
    shuffle.click()
    assert shuffle.get_attribute('aria-pressed') == 'true'
    assert '已开启' in shuffle.get_attribute('title')
    # Hovering used to make the enabled and disabled controls look identical.
    pressed_fill = """selector => {
        const button = document.querySelector(selector)
        const play = button.parentElement.querySelector('.major-btn')
        return getComputedStyle(button).backgroundColor === getComputedStyle(play).backgroundColor
            && getComputedStyle(button).color === getComputedStyle(play).color
    }"""
    page.wait_for_function(pressed_fill, arg='#mov-footer .mov-shuffle')
    page.mouse.move(0, 0)
    page.wait_for_function(pressed_fill, arg='#mov-footer .mov-shuffle')
    repeat = page.locator('#mov-footer .mov-repeat')
    assert repeat.get_attribute('aria-label') == '循环已关闭'
    assert repeat.get_attribute('aria-pressed') == 'false'
    repeat.click()
    assert repeat.get_attribute('aria-label') == '列表循环'
    assert repeat.get_attribute('aria-pressed') == 'true'
    page.wait_for_function(pressed_fill, arg='#mov-footer .mov-repeat')
    list_icon = repeat.locator('path').get_attribute('d')
    page.click('#mov-footer .now-btn')
    page.wait_for_selector('#mov-listen')
    expanded_repeat = page.locator('#mov-listen .mov-repeat')
    assert expanded_repeat.get_attribute('aria-label') == '列表循环'
    expanded_repeat.click()
    page.wait_for_function(pressed_fill, arg='#mov-listen .mov-repeat')
    for button in (repeat, expanded_repeat):
        assert button.get_attribute('aria-label') == '单曲循环'
        assert button.get_attribute('aria-pressed') == 'true'
        assert button.locator('path').get_attribute('d') != list_icon
    page.keyboard.press('r')
    assert not page.evaluate(pressed_fill, '#mov-listen .mov-repeat')
    for button in (repeat, expanded_repeat):
        assert button.get_attribute('aria-pressed') == 'false'
        assert button.get_attribute('aria-label') == '循环已关闭'
        assert button.locator('path').get_attribute('d') == list_icon
    expanded = page.locator('#mov-listen .mov-shuffle')
    expanded.hover()
    page.wait_for_function(pressed_fill, arg='#mov-listen .mov-shuffle')
    expanded.click()
    assert expanded.get_attribute('aria-pressed') == 'false'
    assert '已关闭' in expanded.get_attribute('title')
    assert not page.evaluate(pressed_fill, '#mov-listen .mov-shuffle')
    assert shuffle.get_attribute('aria-pressed') == 'false'
    page.keyboard.press('s')
    assert expanded.get_attribute('aria-pressed') == shuffle.get_attribute('aria-pressed') == 'true'
    page.keyboard.press('s')
    assert expanded.get_attribute('aria-pressed') == shuffle.get_attribute('aria-pressed') == 'false'
    page.click('#mov-listen .back-btn')
    page.wait_for_selector('#mov-listen',state='hidden')
    for selector,path in [('.global-search-btn','/explore'),('.nav.pl','/playlist/local/23'),
                          ('[title="媒体库"]','/library'),('[title="首页"]','/')]:
        page.click(selector)
        page.wait_for_url(origin+path)
        page.wait_for_timeout(550)
        layout(page)
        if path=='/explore':
            page.fill('[data-shortcut-search]', '舒伯特 956')
            page.wait_for_selector('.group-more .retry-btn')
            assert page.locator('.result-row').count()==20
            page.click('.group-more .retry-btn')
            page.wait_for_selector('.group-more',state='hidden')
            assert page.locator('.result-row').count()==21
            result = page.locator('.result-row').last
            result.hover()
            assert result.locator('.result-ops, .play-dot').count()==0
            assert result.locator('.mov-row-menu').count()==1
            result.click()
            assert page.locator('.bpd-modal').count()==0
            result.dblclick()
            page.wait_for_selector('.bpd-modal')
            page.locator('.bpd-overlay').click(position={'x':3,'y':3})
            page.wait_for_selector('.bpd-modal',state='hidden')
            result.locator('.mov-row-menu').click()
            page.get_by_role('menuitem',name='打开 B 站原视频').wait_for()
            assert not page.get_by_role('menuitem',name='查看原标题').count()
            page.keyboard.press('Escape')
            page.locator('.context-menu-overlay').wait_for(state='hidden')
        if path=='/library':
            tab=page.locator('.tab-bar .tab-chip').filter(has_text='Mov.')
            tab.wait_for()
            assert tab.locator('.mov-brand-glyph').count()==1
            assert 'Mov.' in page.locator('.lib-list .pl-count').first.inner_text()
            tab.click()
            page.locator('.lib-list .pl-count').first.wait_for()
        if 'playlist' in path:
            assert 'Schubert D 956' in page.inner_text('#mov-content')
            page.wait_for_selector('#mov-content .play-all-btn')
            row = page.locator('#mov-content [data-track-row][data-track-key*="BV1Q4y1x7x9a"]')
            # Preloading a whole video can resolve P1 but must not select it.
            page.wait_for_function("window.audioRequests.some(([id]) => id === 'BV1Q4y1x7x9a')")
            row.click()
            assert row.evaluate('el => document.activeElement===el')
            assert page.locator('.bpd-modal').count()==0
            for gesture in ('enter','double'):
                if gesture=='enter':
                    row.press('Enter')
                else:
                    row.dblclick()
                page.wait_for_selector('.bpd-modal')
                page.locator('.bpd-overlay').click(position={'x':3,'y':3})
                page.wait_for_selector('.bpd-modal',state='hidden')
            # A double click originating inside a row action must never activate the row.
            row.locator('.track-more').last.dispatch_event('dblclick', {'button':0,'bubbles':True})
            page.locator('.hero-icon-btn').filter(has_text='checklist').click()
            assert page.locator('.bpd-modal').count()==0
            row.click()
            assert row.evaluate("el => el.classList.contains('selected')")
            row.locator('.track-select').click()
            assert not row.evaluate("el => el.classList.contains('selected')")
            assert page.evaluate('window.playCommands')==0
    for w,h in [(1280,720),(820,600),(680,540),(1440,900)]:
        page.set_viewport_size({"width":w,"height":h})
        page.wait_for_timeout(240)
        layout(page)
    page.click('#mov-content .panel .more-link >> nth=0')
    page.wait_for_url(origin+'/feed')
    feed_multi=page.locator('.feed-row').last
    feed_multi.hover()
    assert feed_multi.locator('button.mov-row-menu').count()==feed_multi.locator('button').count()==1
    feed_multi.click()
    assert page.locator('.bpd-modal').count()==0
    feed_multi.dblclick()
    page.wait_for_selector('.bpd-modal')
    page.locator('.bpd-overlay').click(position={'x':3,'y':3})
    page.wait_for_selector('.bpd-modal',state='hidden')
    page.click('#mov-rail .brand')
    page.wait_for_url(origin+'/')
    assert page.evaluate("window.playCommands")==0
    page.evaluate("window.audioRequests = []")
    one.click()
    assert page.evaluate("window.audioRequests")==[]
    one.dblclick()
    page.wait_for_function("window.audioRequests.length === 1")
    assert page.evaluate("window.audioRequests[0]")==['BV1Q4y1x7x9z',101]
    assert page.locator('.bpd-modal').count()==0
    multi.click(button='right')
    page.get_by_role('menuitem', name='立即播放').click()
    # A prefetch can resolve the second part immediately, without starting playback.
    page.wait_for_function("window.audioRequests.length >= 2 && window.playCommands >= 2")
    assert page.evaluate("window.playCommands")==2
    assert page.evaluate("window.audioRequests[1][0]")=='BV1Q4y1x7x9a'
    assert page.locator('.bpd-modal').count()==0
    # Browse Bilibili favorites using a fresh window with the same isolated bridge.
    page.goto(origin+'/playlist/bilibili/99')
    fav=page.locator('#mov-content [data-track-row]').last
    fav.click()
    assert page.evaluate('window.playCommands')==0
    assert page.locator('.bpd-modal').count()==0
    fav.dblclick()
    page.wait_for_selector('.bpd-modal')
    assert page.evaluate('window.playCommands')==0
    page.locator('.bpd-overlay').click(position={'x':3,'y':3})
    page.wait_for_selector('.bpd-modal',state='hidden')
    fav_one = page.locator('#mov-content [data-track-row]').first
    fav_one.click()
    assert page.evaluate('window.playCommands')==0
    fav_one.press('Enter')
    page.wait_for_function("window.playCommands===1 && window.audioRequests.length>0")
    assert page.evaluate("window.audioRequests[0]")==['BV1Q4y1x7x9z',101]
    assert page.locator('.bpd-modal').count()==0
    page.goto(origin+'/recent')
    page.locator('.recent-actions').wait_for()
    page.locator('.mov-row-menu').first.click()
    page.get_by_role('menuitem',name='移除播放记录').wait_for()
    page.keyboard.press('Escape')
    page.locator('.context-menu-overlay').wait_for(state='hidden')
    page.get_by_role('button',name='多选',exact=True).click()
    toolbar=page.locator('.selection-toolbar')
    for label in ['全选','取消全选','反选','反选']:
        toolbar.get_by_role('button',name=label,exact=True).click()
        assert toolbar.is_visible()
    assert toolbar.locator('.selection-btn:disabled').count()==4
    checkbox=page.locator('.track-select').first
    checkbox.click()
    checkbox.click()
    assert toolbar.is_visible()
    page.set_viewport_size({"width":680,"height":540})
    assert toolbar.evaluate("el=>el.scrollWidth<=el.clientWidth")
    toolbar.get_by_role('button',name='退出多选').click()
    assert not toolbar.count()
    assert page.evaluate('window.playCommands')==0
    page.set_viewport_size({"width":1280,"height":720})
    page.goto(origin)
    page.evaluate("window.failParts=true")
    multi.dblclick()
    page.get_by_text('分 P 加载失败，请双击重试',exact=True).first.wait_for()
    assert not multi.locator('.parts-spinner').count()
    assert not page.locator('.bpd-modal').count()
    assert page.evaluate('window.playCommands')==0
    page.evaluate("window.failParts=false;window.pauseParts=true")
    multi.dblclick()
    multi.locator('.parts-spinner').wait_for()
    page.evaluate("window.pauseParts=false")
    one.click()
    page.evaluate("window.releaseParts()")
    multi.locator('.parts-spinner').wait_for(state='hidden')
    assert page.evaluate('window.playCommands')==0
    assert not page.locator('.bpd-modal').count()
    multi.dblclick()
    page.wait_for_selector('.bpd-modal')
    page.locator('.bpd-overlay').click(position={'x':3,'y':3})
    page.wait_for_selector('.bpd-modal',state='hidden')
    page.goto(origin)
    page.evaluate("window.pauseParts=true")
    multi.dblclick()
    multi.locator('.parts-spinner').wait_for()
    page.click('.global-search-btn')
    page.wait_for_url(origin+'/explore')
    page.locator('[data-shortcut-search]').wait_for()
    page.evaluate("window.releaseParts()")
    page.wait_for_timeout(150)
    assert not page.locator('.bpd-modal').count()
    assert page.evaluate('window.playCommands')==0
    assert not errors,errors[:4]
    print("Single click, multi-part dialog, direct play, context menu and paging passed")
    page.goto(origin)
    footer = page.locator('#mov-footer .mov-download')
    footer.click()
    page.wait_for_function("window.downloadRequests.length===1")
    assert page.evaluate('window.downloadRequests[0].trackId')=='netease:1'
    assert footer.inner_text()=='25%'
    page.click('#mov-footer .now-btn')
    listen = page.locator('#mov-listen .mov-download')
    listen.wait_for()
    assert listen.inner_text()=='25%'
    listen.click()
    assert page.evaluate('window.cancelledId')=='netease:1'
    page.click('#mov-listen .back-btn')
    multi.locator('.mov-row-menu').click()
    page.get_by_role('menuitem',name='下载').click()
    page.locator('.bpd-item').nth(1).click()
    page.get_by_role('button',name='下载 · 1').click()
    page.wait_for_function("window.downloadRequests.length===2")
    req=page.evaluate('window.downloadRequests[1]')
    assert req['trackId']=='bilibili:BV1Q4y1x7x9a:cid:102' and req['title']=='Movement 1',req
    assert page.evaluate('window.playCommands')==0
    page.click('#mov-rail [title="下载管理"]')
    page.locator('.task-row').filter(has_text='25%').wait_for()
    page.evaluate('window.finishDownload()')
    page.locator('.download-row').dblclick()
    page.wait_for_function("window.localFile==='mock.m4a'")
    footer.click()
    assert page.evaluate("window.revealed")=='mock.m4a'
    assert len(page.evaluate("window.downloadRequests"))==2
    page.evaluate("sessionStorage.setItem('mock-downloads',JSON.stringify(window.savedFiles))")
    page.goto(origin)
    recent.locator('.mov-row-menu').click()
    page.get_by_role('menuitem',name='已下载 · 打开所在目录').click()
    assert page.evaluate("window.revealed")=='mock.m4a'
    # Closing a pending part picker must not auto-download when the single page arrives.
    page.evaluate("window.pauseParts=true")
    one.locator('.mov-row-menu').click()
    page.get_by_role('menuitem',name='下载').click()
    page.wait_for_function("typeof window.releaseParts==='function'")
    page.locator('.bpd-close-btn').click()
    page.evaluate("window.pauseParts=false;window.releaseParts()")
    page.wait_for_timeout(100)
    assert page.evaluate("window.downloadRequests.length")==0
    one.locator('.mov-row-menu').click()
    page.get_by_role('menuitem',name='下载').click()
    page.wait_for_function("window.downloadRequests.length===1")
    assert page.evaluate("window.downloadRequests[0].trackId")=='bilibili:BV1Q4y1x7x9z:cid:101'
    assert page.evaluate("window.playCommands")==0
    assert not errors,errors[:4]
    print("Download buttons, cancellation, part selection, manager, offline playback and reveal passed")
    browser.close()
