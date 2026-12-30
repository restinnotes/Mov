<script setup lang="ts">
import { computed, ref, shallowRef } from 'vue'
import { useI18n } from 'vue-i18n'
import { invoke } from '@tauri-apps/api/core'
import { readText, writeText } from '@tauri-apps/plugin-clipboard-manager'
import { save } from '@tauri-apps/plugin-dialog'
import { usePlaybackStatsStore } from '@/stores/playbackStats'
import { useHistoryStore } from '@/stores/history'
import { useClassicalCatalogStore, getObservedBiliEvidence } from '@/stores/classicalCatalog'
import { mergeListeningSources, prepareSmartSources } from '@/modules/classical/smartPlaylists'
import { reviewBatch, previewReview, acceptReview, undoReview, type ReviewBatch, type ReviewRow } from '@/modules/classical/review'

const { t } = useI18n()
const catalog = useClassicalCatalogStore()
const modal = ref<HTMLDialogElement>()
const pending = ref('')
const message = ref('')
const batch = shallowRef<ReviewBatch>()
const input = ref<HTMLInputElement>()
const large = computed(() => !!batch.value && new TextEncoder().encode(batch.value.prompt).length >= 400_000)
async function copyList() {
  await writeText(batch.value!.prompt)
  message.value = t('review.copied_hint')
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
  if (!cat?.isFull) throw Error(t('review.catalog_unavailable'))
  const items = mergeListeningSources(stats.summaries.all.items, history.entries)
  items.sort((a, b) => a.canonicalKey < b.canonicalKey ? -1 : a.canonicalKey > b.canonicalKey ? 1 : 0)
  const { evidence } = prepareSmartSources(items, cat, getObservedBiliEvidence)
  const next = await reviewBatch([...evidence.values()], catalog.review.revision)
  if (serial === token) batch.value = next
}
async function open() {
  const serial = ++token
  modal.value?.showModal()
  pending.value = t('review.reading_history')
  message.value = ''
  await run(() => buildBatch(serial))
  if (serial === token) pending.value = ''
}
async function exportFile() {
  const b = batch.value!
  const path = await save({ defaultPath: b.batch + '.txt', filters: [{ name: t('review.export_filter_name'), extensions: ['txt'] }] })
  if (path) {
    await invoke('save_file_bytes', { path, data: Array.from(new TextEncoder().encode(b.prompt)) })
    message.value = t('review.exported_hint')
  }
}
async function applyReply(text: string) {
  const current = batch.value!
  if (!text?.trim()) throw Error(t('review.clipboard_empty'))
  if (text.trim() === current.prompt.trim()) throw Error(t('review.pasted_prompt_err'))
  let parsed: ReviewRow[]
  try {
    parsed = previewReview(current, text, catalog.compiled!.dictionary)
  } catch (error) {
    if (error instanceof Error && (error.message.includes('批次') || error.message.toLowerCase().includes('batch'))) throw Error(t('review.batch_mismatch'))
    throw Error(t('review.parse_failed'))
  }
  const valid = parsed.filter(r => !r.errors.length)
  if (!valid.length) {
    message.value = t('review.no_changes')
    return
  }
  const serial = token
  catalog.saveReview(acceptReview(catalog.review, current, valid))
  await buildBatch(serial)
  if (serial === token) message.value = t('review.updated_count', { count: valid.length })
}
function fileChanged() {
  const file = input.value?.files?.[0]
  if (!file) return
  input.value!.value = ''
  void run(async () => {
    if (file.size > 4000000) throw Error(t('review.file_too_large'))
    const current = batch.value
    const text = await file.text()
    if (current && current === batch.value) await applyReply(text)
  })
}
async function undo() {
  const serial = token
  catalog.saveReview(undoReview(catalog.review))
  await buildBatch(serial)
  if (serial === token) message.value = t('review.undone_hint')
}
</script>

<template>
  <button class="review-trigger" type="button" @click.stop="open">{{ t('review.trigger') }}</button>
  <Teleport to="body">
    <dialog ref="modal" class="review-dialog" @cancel.prevent="close" @keydown.stop @click.stop>
      <header>
        <strong>{{ t('review.trigger') }}</strong>
        <span v-if="batch">{{ t('review.rows_count', { count: batch.rows.length }) }}</span>
        <button type="button" @click="close">{{ t('common.close') }}</button>
      </header>
      <p v-if="pending">{{ pending }}</p>
      <template v-if="batch">
        <p>{{ t('review.intro_line') }}<br>
          <small>{{ t('review.intro_sub') }}</small>
        </p>
        <div class="review-tools">
          <button class="apply" @click="run(large ? exportFile : copyList)">{{ large ? t('review.export_prompt_file') : t('review.copy_prompt') }}</button>
          <button @click="run(pasteReply)">{{ t('review.paste_reply') }}</button>
        </div>
        <details>
          <summary>{{ large ? t('review.details_large') : t('review.details_normal') }}</summary>
          <div class="review-tools">
            <button v-if="!large" @click="run(exportFile)">{{ t('review.export_short') }}</button>
            <button @click="input?.click()">{{ t('review.import_file') }}</button>
            <input ref="input" type="file" accept=".json,.txt" hidden @change="fileChanged">
          </div>
          <textarea :aria-label="t('review.prompt_aria')" readonly :value="batch.prompt" />
        </details>
      </template>
      <p v-if="message" role="status">{{ message }}</p>
      <footer v-if="catalog.review.undo && !pending">
        <button @click="run(undo)">{{ t('review.undo_btn') }}</button>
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
