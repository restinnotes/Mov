<script setup lang="ts">
import { computed, ref, shallowRef } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { readText, writeText } from '@tauri-apps/plugin-clipboard-manager'
import { save } from '@tauri-apps/plugin-dialog'
import { usePlaybackStatsStore } from '@/stores/playbackStats'
import { useHistoryStore } from '@/stores/history'
import { useClassicalCatalogStore, getObservedBiliEvidence } from '@/stores/classicalCatalog'
import { mergeListeningSources, prepareSmartSources } from '@/modules/classical/smartPlaylists'
import { reviewBatch, previewReview, acceptReview, undoReview, type ReviewBatch, type ReviewRow } from '@/modules/classical/review'

const catalog = useClassicalCatalogStore()
const modal = ref<HTMLDialogElement>()
const pending = ref('')
const message = ref('')
const batch = shallowRef<ReviewBatch>()
const input = ref<HTMLInputElement>()
const large = computed(() => !!batch.value && new TextEncoder().encode(batch.value.prompt).length >= 400_000)
async function copyList() {
  await writeText(batch.value!.prompt)
  message.value = '已复制，粘贴到 AI 对话里即可。'
}
async function pasteReply() {
  const current = batch.value
  const text = await readText()
  if (current && current === batch.value) await applyReply(text)
}
let token = 0
function close() {
  token++
  pending.value = ''
  batch.value = undefined
  message.value = ''
  modal.value?.close()
}
async function run(action: () => void | Promise<void>) {
  message.value = ''
  try { await action() } catch (e) { message.value = e instanceof Error ? e.message : String(e) }
}
async function buildBatch(serial: number) {
  const stats = usePlaybackStatsStore()
  const history = useHistoryStore()
  const [cat] = await Promise.all([catalog.ensureLoaded(), stats.flushAndRefresh()])
  if (serial !== token) return
  if (!cat?.isFull) throw Error('本地资料暂不可用，请重试')
  const items = mergeListeningSources(stats.summaries.all.items, history.entries)
  items.sort((a, b) => a.canonicalKey < b.canonicalKey ? -1 : a.canonicalKey > b.canonicalKey ? 1 : 0)
  const { evidence } = prepareSmartSources(items, cat, getObservedBiliEvidence)
  const next = await reviewBatch([...evidence.values()], catalog.review.revision)
  if (serial === token) batch.value = next
}
async function open() {
  const serial = ++token
  modal.value?.showModal()
  pending.value = '正在读取听歌记录…'
  message.value = ''
  await run(() => buildBatch(serial))
  if (serial === token) pending.value = ''
}
async function exportFile() {
  const b = batch.value!
  const path = await save({ defaultPath: b.batch + '.txt', filters: [{ name: '整理请求', extensions: ['txt'] }] })
  if (path) {
    await invoke('save_file_bytes', { path, data: Array.from(new TextEncoder().encode(b.prompt)) })
    message.value = '已导出清单文件'
  }
}
async function applyReply(text: string) {
  const current = batch.value!
  if (!text?.trim()) throw Error('剪贴板里没有文字')
  if (text.trim() === current.prompt.trim()) throw Error('这是发给 AI 的清单，请复制 AI 的完整回复。')
  let parsed: ReviewRow[]
  try {
    parsed = previewReview(current, text, catalog.compiled!.dictionary)
  } catch (error) {
    if (error instanceof Error && error.message.includes('批次')) throw Error('回复与清单不匹配，请用当前清单重新整理。')
    throw Error('无法读取结果，请复制 AI 的完整回复，或换一个结果文件。')
  }
  const valid = parsed.filter(r => !r.errors.length)
  if (!valid.length) {
    message.value = '本批没有需要更新的分类。'
    return
  }
  const serial = token
  catalog.saveReview(acceptReview(catalog.review, current, valid))
  await buildBatch(serial)
  if (serial === token) message.value = '已更新 ' + valid.length + ' 条分类，智能歌单与统计已同步。'
}
function fileChanged() {
  const file = input.value?.files?.[0]
  if (!file) return
  input.value!.value = ''
  void run(async () => {
    if (file.size > 4000000) throw Error('文件过大，请分批整理')
    const current = batch.value
    const text = await file.text()
    if (current && current === batch.value) await applyReply(text)
  })
}
async function undo() {
  const serial = token
  catalog.saveReview(undoReview(catalog.review))
  await buildBatch(serial)
  if (serial === token) message.value = '已撤销上次整理，智能歌单与统计已恢复。'
}
</script>

<template>
  <button class="review-trigger" type="button" @click.stop="open">AI 整理</button>
  <Teleport to="body">
    <dialog ref="modal" class="review-dialog" @cancel.prevent="close" @keydown.stop @click.stop>
      <header>
        <strong>AI 整理</strong>
        <span v-if="batch">{{ batch.rows.length }} 条</span>
        <button type="button" @click="close">关闭</button>
      </header>
      <p v-if="pending">{{ pending }}</p>
      <template v-if="batch">
        <p>把清单发给你常用的 AI，再把回复带回来。<br>
          <small>导入后直接更新本机智能歌单和统计，原标题和歌单顺序不变。Mov. 不会自动发送。</small>
        </p>
        <div class="review-tools">
          <button class="apply" @click="run(large ? exportFile : copyList)">{{ large ? '导出清单文件' : '复制清单' }}</button>
          <button @click="run(pasteReply)">粘贴 AI 回复</button>
        </div>
        <details>
          <summary>{{ large ? '导入结果或查看清单' : '用文件整理或查看清单' }}</summary>
          <div class="review-tools">
            <button v-if="!large" @click="run(exportFile)">导出清单</button>
            <button @click="input?.click()">导入结果文件</button>
            <input ref="input" type="file" accept=".json,.txt" hidden @change="fileChanged">
          </div>
          <textarea aria-label="清单内容" readonly :value="batch.prompt" />
        </details>
      </template>
      <p v-if="message" role="status">{{ message }}</p>
      <footer v-if="catalog.review.undo && !pending">
        <button @click="run(undo)">撤销上次整理</button>
      </footer>
    </dialog>
  </Teleport>
</template>

<style scoped>
.review-trigger,.review-dialog button {white-space:nowrap;cursor:pointer;font:inherit;font-size:13px;padding:8px 13px;border-radius:20px;border:1px solid var(--mov-line);color:var(--mov-text);background:var(--mov-surface)}
.review-trigger:hover,.review-dialog button:hover {background:var(--mov-tint)}
.review-dialog {margin:auto;width:min(730px,92vw);max-height:86vh;overflow:auto;background:var(--mov-surface,#fff);color:var(--mov-text);border:1px solid var(--mov-line);border-radius:20px;padding:22px;font-size:14px;line-height:1.6;box-shadow:0 24px 80px #0003}
.review-dialog::backdrop{background:#14141466}
.review-dialog header,.review-dialog footer,.review-tools {display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.review-dialog header strong {font:600 22px var(--mov-serif)}
.review-dialog header button,.review-dialog footer .apply{margin-left:auto}
.review-dialog footer{margin-top:18px}
.review-dialog p,.review-dialog details {margin:12px 0}
.review-dialog summary{cursor:pointer}
.review-dialog span,.review-dialog small {color:var(--mov-sub);font-size:13px}
.review-dialog details .review-tools{margin:10px 0}
.review-dialog textarea {min-height:82px;flex:1;width:100%;padding:10px;border:1px solid var(--mov-line);background:var(--mov-tint);color:inherit;border-radius:9px;resize:vertical;user-select:text}
.review-dialog button.apply {background:var(--mov-text);color:var(--mov-surface)}
.review-dialog button:disabled{opacity:.45;cursor:default}
</style>
