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
import { recognitionComposers, type RecordingRecognition } from '@/modules/classical/types'

const catalog = useClassicalCatalogStore()
const modal = ref<HTMLDialogElement>()
const pending = ref('')
const message = ref('')
const reply = ref('')
const batch = shallowRef<ReviewBatch>()
const rows = shallowRef<ReviewRow[]>([])
const checked = ref(new Set<number>())
const valid = computed(() => rows.value.filter(x => !x.errors.length))
const known = computed(() => valid.value.filter(x => !x.localNames.length).map(x => x.index))
const local = computed(() => valid.value.filter(x => x.localNames.length))
const input = ref<HTMLInputElement>()
let token = 0
function close() {
  token++
  pending.value = ''
  batch.value = undefined
  reset()
  modal.value?.close()
}
function reset() {
  reply.value = ''
  message.value = ''
  rows.value = []
  checked.value.clear()
}
async function run(action: () => void | Promise<void>) {
  message.value = ''
  try { await action() } catch (e) { message.value = e instanceof Error ? e.message : String(e) }
}
async function open() {
  const serial = ++token
  modal.value?.showModal()
  pending.value = '正在读取听歌记录…'
  reset()
  await run(async () => {
    const stats = usePlaybackStatsStore()
    const history = useHistoryStore()
    const [cat] = await Promise.all([catalog.ensureLoaded(), stats.flushAndRefresh()])
    if (serial !== token) return
    if (!cat?.isFull) throw Error('本地资料暂不可用，请重试')
    const items = mergeListeningSources(stats.summaries.all.items, history.entries)
    items.sort((a,b) => a.canonicalKey < b.canonicalKey ? -1 : a.canonicalKey > b.canonicalKey ? 1 : 0)
    const { evidence } = prepareSmartSources(items, cat, getObservedBiliEvidence)
    const next = await reviewBatch([...evidence.values()], catalog.review.revision)
    if (serial === token) batch.value = next
  })
  if (serial === token) pending.value = ''
}
async function exportFile() {
  const b = batch.value!
  const path = await save({defaultPath:b.batch+'.txt',filters:[{name:'整理请求',extensions:['txt']}]})
  if (path) {
    await invoke('save_file_bytes',{path,data:Array.from(new TextEncoder().encode(b.prompt))})
    message.value = '已导出请求'
  }
}
function preview() {
  rows.value = []
  const parsed = previewReview(batch.value!,reply.value,catalog.compiled!.dictionary)
  rows.value = parsed
  checked.value = new Set(known.value)
  if (!parsed.length) message.value = '本批没有修改'
}
function fileChanged() {
  const file = input.value?.files?.[0]
  if (!file) return
  input.value!.value = ''
  void run(async () => {
    if (file.size > 4000000) throw Error('文件过大，请分批整理')
    reply.value = await file.text()
    preview()
  })
}
function commit() {
  const selected = valid.value.filter(r => checked.value.has(r.index))
  catalog.saveReview(acceptReview(catalog.review,batch.value!,selected))
  batch.value = undefined
  reset()
  message.value = '已保存 ' + selected.length + ' 条分类，原题和歌单顺序保持不变'
}
function undo() {
  catalog.saveReview(undoReview(catalog.review))
  batch.value = undefined
  reset()
  message.value = '已撤销上一次整理'
}
function credits(r: RecordingRecognition) {
  if (r.kind !== 'PERFORMANCE') return {UNKNOWN:'未知',LECTURE:'讲解或访谈',NON_CLASSICAL:'非古典'}[r.kind]
  return ['演奏 '+(r.performers.map(x=>x.name).join('、')||'—'),'作曲 '+(recognitionComposers(r).map(x=>x.name).join('、')||'—'),
    ...r.works.map(x=>x.name)].join(' · ')
}
</script>

<template>
  <button class="review-trigger" type="button" @click.stop="open">听歌分类数据</button>
  <Teleport to="body">
    <dialog ref="modal" class="review-dialog" @cancel.prevent="close" @keydown.stop @click.stop>
      <header><strong>听歌分类数据</strong><span v-if="batch">{{ batch.rows.length }} 条</span>
        <button type="button" @click="close">关闭</button></header>
      <p v-if="pending">{{ pending }}</p>
      <template v-if="batch">
        <template v-if="!rows.length">
        <p>可将听歌记录中的标题、简介和署名交给外部 AI 校对。仅影响本机智能歌单和统计。</p>
        <div class="review-tools">
          <button @click="run(async()=>{ await writeText(batch!.prompt); message='已复制整理请求' })">复制请求</button>
          <button @click="run(exportFile)">导出文件</button>
          <button @click="run(async()=>{reply=await readText();preview()})">粘贴结果</button>
          <button @click="input?.click()">导入结果</button>
          <input ref="input" type="file" accept=".json,.txt" hidden @change="fileChanged">
        </div>
        <details><summary>查看导出内容</summary><textarea readonly :value="batch.prompt" /></details>
        </template>
        <template v-else>
          <p>可应用 {{ checked.size }} 条，原始曲目保持不变。</p>
          <p v-if="local.length">{{ local.length }} 条包含库外署名，默认跳过。</p>
          <p v-if="rows.length>valid.length">冲突 {{ rows.length-valid.length }} 条，暂不写入。</p>
          <details><summary>查看明细</summary>
          <div class="review-tools">
            <button v-if="checked.size || known.length" @click="checked = checked.size ? new Set() : new Set(known)">{{ checked.size?'取消全选':'全选词库内修改' }}</button>
            <button v-if="local.length" @click="checked = new Set([...checked,...local.map(r=>r.index)])">选中 {{ local.length }} 条含词库外署名的修改</button>
          </div>
          <div class="reviews">
            <label v-for="r in rows" :key="r.index">
              <input v-model="checked" type="checkbox" :value="r.index" :disabled="!!r.errors.length">
              <div><b>{{ r.index }}　{{ r.original.source.partTitle }}</b>
                <div>{{ credits(r.original) }}</div>
                <em v-if="r.errors.length">{{ r.errors.join(' · ') }}</em>
                <div v-else class="new">→ {{ credits(r.result) }}</div>
                <em v-if="r.localNames.length">仅按名字在本机归类，请核实 {{ r.localNames.join('、') }}</em>
                <small>{{ [...new Set(r.reasons)].join(' · ') }}</small>
              </div>
            </label>
          </div>
          </details>
          <button @click="reset">返回</button>
        </template>
      </template>
      <p v-if="message" role="status">{{ message }}</p>
      <footer>
        <button v-if="catalog.review.undo && !pending" @click="run(undo)">撤销上次整理</button>
        <span>仅本机 · 可撤销最近一批</span>
        <button v-if="rows.length" class="apply" :disabled="!checked.size" @click="run(commit)">保存 {{ checked.size }} 条</button>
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
.review-dialog header button,.apply{margin-left:auto}
.review-dialog footer{margin-top:18px}
.review-dialog p,.review-dialog details {margin:12px 0}
.review-dialog summary{cursor:pointer}
.review-dialog span,.review-dialog small,.reviews {color:var(--mov-sub);font-size:13px}
.review-dialog textarea {min-height:82px;flex:1;width:100%;padding:10px;border:1px solid var(--mov-line);background:var(--mov-tint);color:inherit;border-radius:9px;resize:vertical;user-select:text}
.reviews{overflow:auto;max-height:38vh;margin-top:12px;user-select:text}
.reviews label{display:flex;align-items:baseline;gap:12px;padding:12px 0;border-top:1px solid var(--mov-line);overflow-wrap:anywhere}
.reviews b {color:var(--mov-text)}
.reviews em,.new{color:var(--mov-gold)}
.review-dialog button.apply {background:var(--mov-text);color:var(--mov-surface)}
.review-dialog button:disabled{opacity:.45;cursor:default}
</style>
