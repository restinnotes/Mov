const player = document.querySelector('video')
const play = document.querySelector('.play')
const chapters = [...document.querySelectorAll('[data-start]')]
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
player.addEventListener('ended', () => { play.hidden = false })
