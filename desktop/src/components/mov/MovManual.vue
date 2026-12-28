<script setup lang="ts">
import { onMounted, ref } from 'vue'
import style from '../../../../website/help/manual.css?inline'

const props = defineProps<{ start: 'guide' | 'privacy' }>()
const emit = defineEmits<{ close: [], external: [url: string] }>()
const pages = import.meta.glob<string>('../../../../website/help/*.html', {
  query: '?raw', import: 'default', eager: true,
})
const pictures = import.meta.glob<string>('../../../../website/help/*.webp', {
  query: '?url', import: 'default', eager: true,
})
const dialog = ref<HTMLDialogElement>()
const holder = ref<HTMLElement>()
const enlarged = ref<HTMLImageElement>()
const history: { file: string, top: number }[] = []
const canGoBack = ref(false)
let current = ''
let root: ShadowRoot
const path = (name: string) => '../../../../website/help/' + name

// Only assemble the bundled manual. Its CSS and page anchors stay inside the reader.
function show(file: string, top = 0) {
  const template = document.createElement('template')
  template.innerHTML = pages[path(file)]
  const article = template.content.querySelector('main')!
  for (const img of article.querySelectorAll('img')) {
    img.src = pictures[path(img.getAttribute('src')!)]
  }
  const css = document.createElement('style')
  css.textContent = style
  root.replaceChildren(css, article)
  current = file
  holder.value!.scrollTop = top
  canGoBack.value = history.length > 0
}

function follow(event: Event) {
  const link = (event.target as Element).closest('a')
  if (!link) return
  event.preventDefault()
  const dest = link.getAttribute('href') ?? ''
  if (dest.startsWith('#')) {
    root.getElementById(dest.slice(1))?.scrollIntoView()
  } else if (pages[path(dest)]) {
    if (dest !== current) history.push({ file: current, top: holder.value!.scrollTop })
    show(dest)
  } else if (pictures[path(dest)]) {
    enlarged.value = link.querySelector('img')!
  } else if (dest.startsWith('https://')) {
    emit('external', dest)
  }
}

function back() {
  const previous = history.pop()
  if (previous) show(previous.file, previous.top)
}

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
    <dialog ref="dialog" class="manual-dialog" aria-label="Mov. 帮助" @keydown.stop
      @cancel.prevent="enlarged ? enlarged = undefined : emit('close')" @click.self="emit('close')">
      <div class="manual-bar">
        <button v-if="canGoBack" type="button" @click="back">← 返回</button>
        <button type="button" @click="emit('close')">关闭 ✕</button>
      </div>
      <div ref="holder" class="manual-scroll" tabindex="0" />
      <button v-if="enlarged" type="button" class="manual-photo" aria-label="关闭大图" @click="enlarged = undefined">
        <img :src="enlarged.src" :alt="enlarged.alt">
      </button>
    </dialog>
  </Teleport>
</template>

<style scoped>
.manual-dialog { margin: auto; border: 0; padding: 0; overflow: hidden; border-radius: 16px; width: min(94vw,1160px); height: 91vh; }
.manual-dialog::backdrop { background: #0008; }
.manual-bar { display: flex; align-items: center; height: 42px; background: #173839; color: #fff6df; }
.manual-bar button { color: inherit; cursor: pointer; padding: 8px 20px; background: none; border: 0; }
.manual-bar button:last-child { margin-left: auto; }
.manual-scroll { height: calc(100% - 42px); overflow: auto; overscroll-behavior: contain; }
.manual-photo { position: absolute; inset: 0; background: #101616ee; width: 100%; height: 100%; cursor: zoom-out; border: none; }
.manual-photo img { width: 100%; height: 100%; object-fit: contain; }
</style>
