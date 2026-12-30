<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { invoke } from '@tauri-apps/api/core'
import { usePlaybackStatsStore, type TrackStat } from '@/stores/playbackStats'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { statToTrackInfo } from '@/modules/classical/smartPlaylists'
import { basicSourceFromTrack } from '@/modules/classical/recognitionEngine'
import { classicalListeningRows, type SourceMeasure } from '@/modules/classical/presentation'
import { openStatsSourceLabel } from '@/modules/classical/openStats'
import type { RecordingRecognition } from '@/modules/classical/types'

defineEmits<{ close: [] }>()
const { t } = useI18n()
type Source = 'bilibili' | 'netease' | 'youtube' | 'qq' | 'local' | 'other'
type Composer = { name: string; minutes: number }
interface Report { minutes: number; days: number; composers: Composer[]; sources: Record<Source, number> }
interface Community { available: boolean; participants: number; minutes: number; composers: Composer[] }
const thisYear = new Date().getFullYear()
const year = ref(thisYear)
const current = ref<Report>()
const community = ref<Community>()
const error = ref('')
const message = ref('')
const agree = ref(false)
const pending = ref(false)
const catalog = useClassicalCatalogStore()
const stats = usePlaybackStatsStore()
const sourceText = computed(() => current.value && Object.entries(current.value.sources)
  .filter(([, n]) => n > 0).map(([s, n]) => t('annual.source_minutes', { source: openStatsSourceLabel(s as Source), minutes: n })).join(' · '))

watch(year, async y => {
  pending.value = true
  error.value = message.value = ''
  current.value = community.value = undefined
  agree.value = false
  try {
    await Promise.allSettled([catalog.ensureLoaded(), stats.flushAndRefresh()])
    const data = await invoke<{ days: number; totalListenMs: number; items: TrackStat[] }>('mov_annual_report', { year: y })
    const engine = catalog.compiled?.engine
    const measures: SourceMeasure[] = []
    const evidence = new Map<string, RecordingRecognition>()
    const sources = { bilibili: 0, netease: 0, youtube: 0, qq: 0, local: 0, other: 0 }
    for (const item of data.items) {
      const track = statToTrackInfo(item)
      const name = String(track?.source || String(item.id).split(':')[0])
      const src = Object.prototype.hasOwnProperty.call(sources, name) ? name as Source : 'other'
      sources[src] += item.totalListenMs
      if (!track || !engine) continue
      measures.push({ key: item.identityKey, title: '', ms: item.totalListenMs, plays: item.playCount })
      evidence.set(item.identityKey, engine.recognizeListening(basicSourceFromTrack(track)))
    }
    for (const key of Object.keys(sources) as Source[]) sources[key] = Math.floor(sources[key] / 60000)
    const names = new Set<string>()
    const composers = classicalListeningRows(measures, evidence, 'COMPOSER')
      .filter(row => {
        if (!row.key.startsWith('id:') || !row.label || row.ms < 60000 || names.has(row.label) ||
          !/^[\p{L}\p{M} .’'·・-]{1,80}$/u.test(row.label) || row.label.trim() !== row.label) return false
        names.add(row.label)
        return true
      })
      .slice(0, 20).map(row => ({ name: row.label!, minutes: Math.floor(row.ms / 60000) }))
    current.value = { days: data.days, minutes: Math.floor(data.totalListenMs / 60000), composers, sources }
  } catch { error.value = t('annual.load_failed') }
  finally { pending.value = false }
}, { immediate: true })

async function request(action: 'submit' | 'withdraw' | 'read') {
  if (pending.value || (action === 'submit' && (!agree.value || !current.value?.minutes))) return
  pending.value = true
  error.value = message.value = ''
  try {
    const result = await invoke<Community>('mov_community', {
      action, year: year.value, summary: action === 'submit' ? current.value : undefined,
    })
    if (action === 'read') community.value = result
    else {
      agree.value = false
      community.value = undefined
      message.value = action === 'submit' ? t('annual.submitted_msg') : t('annual.withdrawn_msg')
    }
  } catch (e) { error.value = t('annual.action_failed', { error: String(e) }) }
  finally { pending.value = false }
}
</script>

<template>
  <Teleport to="body">
    <div class="annual-overlay" @click.self="$emit('close')">
      <section role="dialog" aria-modal="true" :aria-label="t('annual.dialog_label')" @keydown.esc="$emit('close')">
        <header>
          <h2>{{ t('annual.title', { year }) }}</h2>
          <button :disabled="pending" @click="year = year === thisYear ? thisYear - 1 : thisYear">{{ t('annual.switch_year', { year: year === thisYear ? thisYear - 1 : thisYear }) }}</button>
          <button @click="$emit('close')">{{ t('common.close') }}</button>
        </header>
        <p>{{ t('annual.local_limit_note') }}</p>
        <template v-if="current">
          <h3>{{ t('annual.summary_heading', { days: current.days, minutes: current.minutes }) }}</h3>
          <p>{{ sourceText || t('annual.under_one_min') }}</p>
          <ol><li v-for="c in current.composers" :key="c.name">{{ t('annual.composer_minutes', { name: c.name, minutes: c.minutes }) }}</li></ol>
          <h3>{{ t('annual.community_heading') }}</h3>
          <p>{{ t('annual.community_desc') }}</p>
          <label v-if="current.minutes"><input type="checkbox" v-model="agree" /> {{ t('annual.agree_label') }}</label>
          <p v-else>{{ t('annual.need_one_min') }}</p>
          <div class="actions">
            <button :disabled="pending || !agree || !current.minutes" @click="request('submit')">{{ t('annual.submit_btn') }}</button>
            <button :disabled="pending" @click="request('withdraw')">{{ t('annual.withdraw_btn') }}</button>
            <button :disabled="pending" @click="request('read')">{{ t('annual.read_btn') }}</button>
          </div>
        </template>
        <p role="status">{{ pending ? t('onboarding.processing') : error || message }}</p>
        <template v-if="community">
          <template v-if="community.available">
            <h3>{{ t('annual.community_heading_stats', { participants: community.participants, minutes: community.minutes }) }}</h3>
            <ol><li v-for="c in community.composers" :key="c.name">{{ t('annual.composer_minutes', { name: c.name, minutes: c.minutes }) }}</li></ol>
          </template>
          <p v-else>{{ t('annual.community_threshold') }}</p>
        </template>
      </section>
    </div>
  </Teleport>
</template>
<style scoped>
.annual-overlay { position:fixed; inset:0; display:grid; place-items:center; z-index:3100; background:#0008; }
section { background:var(--md-surface-container-high); color:var(--md-on-surface); padding:26px; width:min(580px,90vw); max-height:85vh; overflow:auto; border-radius:22px; font-size:14px; line-height:1.6; }
header,.actions { display:flex; flex-wrap:wrap; align-items:center; gap:10px; }
h2 { flex:1; font-size:20px; }
h3 { margin:18px 0 6px; font-size:16px; }
p { margin:10px 0; color:var(--md-on-surface-variant); }
ol { padding-left:22px; }
button { color:var(--md-primary); background:var(--md-surface); padding:7px 12px; border-radius:18px; }
button:disabled { opacity:.5; }
.actions { margin-top:16px; }
</style>
