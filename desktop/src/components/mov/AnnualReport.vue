<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { usePlaybackStatsStore, type TrackStat } from '@/stores/playbackStats'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { statToTrackInfo } from '@/modules/classical/smartPlaylists'
import { basicSourceFromTrack } from '@/modules/classical/recognitionEngine'
import { classicalListeningRows, type SourceMeasure } from '@/modules/classical/presentation'
import type { RecordingRecognition } from '@/modules/classical/types'

defineEmits<{ close: [] }>()
type Source = 'bilibili' | 'netease' | 'youtube' | 'qq' | 'local' | 'other'
type Composer = { name: string; minutes: number }
interface Report { minutes: number; days: number; composers: Composer[]; sources: Record<Source, number> }
interface Community { available: boolean; participants: number; minutes: number; composers: Composer[] }
const labels = { bilibili: 'B 站', netease: '网易云', youtube: 'YouTube', qq: 'QQ 音乐', local: '本地', other: '其他' }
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
  .filter(([, n]) => n > 0).map(([s, n]) => labels[s as Source] + ' ' + n + ' 分钟').join(' · '))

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
  } catch { error.value = '无法读取本机统计。' }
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
      message.value = action === 'submit' ? '已提交这份摘要。再次提交将替换它。' : '已撤回这台设备本年度的贡献。'
    }
  } catch (e) { error.value = '操作未确认，请稍后重试。' + String(e) }
  finally { pending.value = false }
}
</script>

<template>
  <Teleport to="body">
    <div class="annual-overlay" @click.self="$emit('close')">
      <section role="dialog" aria-modal="true" aria-label="年度聆听报告" @keydown.esc="$emit('close')">
        <header>
          <h2>{{ year }} 年 · 我的聆听</h2>
          <button :disabled="pending" @click="year = year === thisYear ? thisYear - 1 : thisYear">看 {{ year === thisYear ? thisYear - 1 : thisYear }} 年</button>
          <button @click="$emit('close')">关闭</button>
        </header>
        <p>只统计这台设备保留的日记录（最多 400 天），上一年可能不完整。</p>
        <template v-if="current">
          <h3>听了 {{ current.days }} 天，共 {{ current.minutes }} 分钟</h3>
          <p>{{ sourceText || '各来源均未满一分钟' }}</p>
          <ol><li v-for="c in current.composers" :key="c.name">{{ c.name }} · {{ c.minutes }} 分钟</li></ol>
          <h3>自愿参与社区年报</h3>
          <p>仅提交上面显示的年份、天数、分钟数、来源和已识别的作曲家（最多 20 位）。服务端能读取摘要，使用独立的随机凭据去重和撤回。音乐偏好可能关联到个人。请在清除本机凭据前撤回。</p>
          <label v-if="current.minutes"><input type="checkbox" v-model="agree" /> 我同意本次提交，供社区汇总展示</label>
          <p v-else>听满一分钟后可提交。</p>
          <div class="actions">
            <button :disabled="pending || !agree || !current.minutes" @click="request('submit')">提交这份摘要</button>
            <button :disabled="pending" @click="request('withdraw')">撤回本年度贡献</button>
            <button :disabled="pending" @click="request('read')">查看社区年报</button>
          </div>
        </template>
        <p role="status">{{ pending ? '正在处理…' : error || message }}</p>
        <template v-if="community">
          <template v-if="community.available">
            <h3>{{ community.participants }} 台设备 · {{ community.minutes }} 分钟</h3>
            <ol><li v-for="c in community.composers" :key="c.name">{{ c.name }} · {{ c.minutes }} 分钟</li></ol>
          </template>
          <p v-else>参与设备满 10 台后才展示汇总。</p>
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
