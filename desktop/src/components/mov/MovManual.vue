<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useResolvedDarkTheme } from '@/composables/useResolvedDarkTheme'
import style from '../../assets/manual/manual.css?inline'

const { t, locale } = useI18n()
const { isDark } = useResolvedDarkTheme()
const props = defineProps<{ start: 'guide' | 'privacy' }>()
const emit = defineEmits<{ close: [], external: [url: string] }>()
const pages = import.meta.glob<string>('../../assets/manual/**/*.html', {
  query: '?raw', import: 'default', eager: true,
})
const pictures = import.meta.glob<string>('../../assets/manual/*.webp', {
  query: '?url', import: 'default', eager: true,
})
const dialog = ref<HTMLDialogElement>()
const holder = ref<HTMLElement>()
const enlarged = ref<HTMLImageElement>()
const history: { file: string, top: number }[] = []
const canGoBack = ref(false)
let current = ''
let root: ShadowRoot
let manualSheet: CSSStyleSheet | null = null

function applyManualStyles() {
  if ('adoptedStyleSheets' in root && typeof CSSStyleSheet !== 'undefined') {
    if (!manualSheet) {
      manualSheet = new CSSStyleSheet()
      manualSheet.replaceSync(style)
    }
    root.adoptedStyleSheets = [manualSheet]
    return true
  }
  return false
}

function normalizeFileName(name: string): string {
  return name.replace(/^(\.\.\/|\.\/)+/, '').replace(/^en\//, '')
}

function resolvePageHtml(file: string): string | undefined {
  const clean = normalizeFileName(file)
  const isZh = locale.value.toLowerCase().startsWith('zh')
  if (!isZh) {
    const enHtml = pages[`../../assets/manual/en/${clean}`]
    if (enHtml) return enHtml
  }
  return pages[`../../assets/manual/${clean}`]
}

function resolvePictureUrl(src: string): string | undefined {
  const base = src.split('/').pop() || src
  return pictures[`../../assets/manual/${base}`]
}

function scrollToAnchor(hash: string) {
  if (!hash) return
  const target = root.getElementById(hash)
  if (!target) return
  if (target instanceof HTMLDetailsElement) target.open = true
  const parentDetails = target.closest('details')
  if (parentDetails) parentDetails.open = true
  target.scrollIntoView()
}

function syncManualTheme() {
  if (!root) return
  const article = root.querySelector('main')
  if (!article) return
  article.classList.toggle('manual-theme-dark', isDark.value)
  article.classList.toggle('manual-theme-light', !isDark.value)
}

// Only assemble the bundled manual. Its CSS and page anchors stay inside the reader.
function show(file: string, top = 0, hash = '') {
  const clean = normalizeFileName(file)
  const html = resolvePageHtml(clean)
  if (!html) return
  const template = document.createElement('template')
  template.innerHTML = html
  const article = template.content.querySelector('main')!
  article.classList.toggle('manual-theme-dark', isDark.value)
  article.classList.toggle('manual-theme-light', !isDark.value)
  for (const img of article.querySelectorAll('img')) {
    const resolved = resolvePictureUrl(img.getAttribute('src') || '')
    if (resolved) img.src = resolved
  }
  if (applyManualStyles()) {
    root.replaceChildren(article)
  } else {
    const css = document.createElement('style')
    css.textContent = style
    root.replaceChildren(css, article)
  }
  current = clean
  canGoBack.value = history.length > 0
  if (hash) {
    scrollToAnchor(hash)
  } else {
    holder.value!.scrollTop = top
  }
}

function follow(event: Event) {
  const link = (event.target as Element).closest('a')
  if (!link) return
  event.preventDefault()
  const dest = link.getAttribute('href') ?? ''
  if (dest.startsWith('#')) {
    scrollToAnchor(dest.slice(1))
  } else if (dest.startsWith('https://')) {
    emit('external', dest)
  } else {
    const [file, hash = ''] = dest.split('#')
    if (resolvePageHtml(file)) {
      const clean = normalizeFileName(file)
      if (clean !== current) history.push({ file: current, top: holder.value!.scrollTop })
      show(clean, 0, hash)
    } else if (resolvePictureUrl(file)) {
      enlarged.value = link.querySelector('img')!
    }
  }
}

function back() {
  const previous = history.pop()
  if (previous) show(previous.file, previous.top)
}

watch(isDark, () => syncManualTheme())

onMounted(() => {
  root = holder.value!.attachShadow({ mode: 'open' })
  root.addEventListener('click', follow)
  root.addEventListener('auxclick', e => e.preventDefault())
  show(props.start + '.html')
  dialog.value!.showModal()
})
</script>

<template>
  <Teleport to="body">
    <dialog ref="dialog" class="manual-dialog" :class="{ 'is-light': !isDark }" :aria-label="t('manual.title')" @keydown.stop
      @cancel.prevent="enlarged ? enlarged = undefined : emit('close')" @click.self="emit('close')">
      <div class="manual-bar">
        <button v-if="canGoBack" type="button" @click="back">{{ t('manual.back') }}</button>
        <button type="button" @click="emit('close')">{{ t('manual.close') }}</button>
      </div>
      <div ref="holder" class="manual-scroll" tabindex="0" />
      <button v-if="enlarged" type="button" class="manual-photo" :aria-label="t('manual.close_preview')" @click="enlarged = undefined">
        <img :src="enlarged.src" :alt="enlarged.alt">
      </button>
    </dialog>
  </Teleport>
</template>

<style scoped>
.manual-dialog { margin: auto; border: 0; padding: 0; overflow: hidden; border-radius: 16px; width: min(94vw,1160px); height: 91vh; background: #141210; box-shadow: 0 24px 64px rgba(0, 0, 0, 0.55); }
.manual-dialog.is-light { background: #f5f0e8; box-shadow: 0 20px 52px rgba(34, 24, 14, 0.22); }
.manual-dialog::backdrop { background: rgba(0, 0, 0, 0.54); }
.manual-dialog.is-light::backdrop { background: rgba(28, 22, 17, 0.38); }
.manual-bar { display: flex; align-items: center; height: 42px; background: #1e1b18; color: #f2ede6; border-bottom: 1px solid rgba(234, 215, 188, 0.12); }
.manual-dialog.is-light .manual-bar { background: #ece5da; color: #221c17; border-bottom-color: rgba(34, 28, 23, 0.12); }
.manual-bar button { color: inherit; cursor: pointer; padding: 8px 20px; background: none; border: 0; outline: none; border-radius: 8px; }
.manual-bar button:hover { background: rgba(244, 239, 232, 0.08); }
.manual-dialog.is-light .manual-bar button:hover { background: rgba(34, 28, 23, 0.07); }
.manual-bar button:focus-visible { outline: 2px solid var(--mov-gold, #f0ba78); outline-offset: -3px; }
.manual-bar button:last-child { margin-left: auto; }
.manual-scroll { height: calc(100% - 42px); overflow: auto; overscroll-behavior: contain; background: #141210; }
.manual-dialog.is-light .manual-scroll { background: #f5f0e8; }
.manual-photo { position: absolute; inset: 0; background: #141210ee; width: 100%; height: 100%; cursor: zoom-out; border: none; }
.manual-photo img { width: 100%; height: 100%; object-fit: contain; }
</style>
