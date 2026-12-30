const player = document.querySelector('video')
const play = document.querySelector('.play')
const chapters = [...document.querySelectorAll('[data-start]')]

if (location.hostname === 'mov.restinnotes.me') {
  const isEnPage = (document.documentElement.lang || '').toLowerCase().startsWith('en')
  const banner = document.createElement('div')
  banner.className = 'domain-notice'
  banner.setAttribute('role', 'note')
  const target = 'https://mov-download.pages.dev' + location.pathname + location.search + location.hash
  if (isEnPage) {
    banner.textContent = 'mov.restinnotes.me will retire in March 2027. Please bookmark the new official site: '
    const link = document.createElement('a')
    link.href = target
    link.textContent = 'mov-download.pages.dev →'
    banner.appendChild(link)
  } else {
    banner.textContent = '当前域名 mov.restinnotes.me 将于 2027 年 3 月停用，请收藏新官网：'
    const link = document.createElement('a')
    link.href = target
    link.textContent = '前往 mov-download.pages.dev →'
    banner.appendChild(link)
  }
  document.body.prepend(banner)
}

if (player && play) {
  const lang = (
    player.dataset.lang ||
    document.documentElement.dataset.lang ||
    document.documentElement.lang ||
    'zh-CN'
  ).toLowerCase()
  const isEn = lang.startsWith('en')
  const labels = isEn
    ? {
        play: 'Play overview film from the beginning',
        replay: 'Replay overview film',
      }
    : {
        play: '从头播放介绍影片',
        replay: '重播介绍影片',
      }

  if (!play.getAttribute('aria-label')) {
    play.setAttribute('aria-label', labels.play)
  }

  play.hidden = false
  player.controls = false

  let pendingStart = 0
  player.addEventListener('loadedmetadata', () => {
    if (pendingStart) player.currentTime = pendingStart
    pendingStart = 0
  })

  function start(seconds) {
    player.controls = true
    play.hidden = true
    if (player.readyState) player.currentTime = seconds
    else pendingStart = seconds
    player.play().catch(() => { player.controls = true })
    if (player.getBoundingClientRect().top < 0 || player.getBoundingClientRect().bottom > innerHeight) {
      player.scrollIntoView({ block: 'center' })
    }
  }

  play.addEventListener('click', () => start(0))
  chapters.forEach(button => button.addEventListener('click', () => start(Number(button.dataset.start))))
  player.addEventListener('timeupdate', () => {
    const current = chapters.filter(button => +button.dataset.start <= player.currentTime).pop()
    for (const button of chapters) {
      if (button === current && !player.ended) button.setAttribute('aria-current', 'true')
      else button.removeAttribute('aria-current')
    }
  })
  player.addEventListener('ended', () => {
    play.setAttribute('aria-label', labels.replay)
    play.hidden = false
  })
}
