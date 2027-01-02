<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { useSourceInspectorStore } from '@/stores/sourceInspector'
import { useToastStore } from '@/stores/toast'
import { displayAlbum } from '@/stores/player'
import {
  classicalPlayerTitle,
  classicalRecordingCredit,
  unescapeRecordingText,
} from '@/modules/classical/presentation'
import {
  extractTrackBvid,
  extractTrackCid,
  extractVideoTitle,
} from '@/modules/playback/biliParts'
import {
  externalVideoLabel,
  hasExternalVideo,
  openExternalVideo,
} from '@/modules/sourceInspector/openOriginal'
import {
  isNeteaseTrack,
  openNeteaseTrackAlbum,
  openNeteaseTrackArtist,
  resolveNeteaseAccessTag,
} from '@/modules/netease/navigation'
import { resolveTrackSource } from '@/utils/trackSource'
import { formatTrackDuration } from '@/utils/timeFormat'
import MovIcon from './MovIcon.vue'
import MovSourceMark from './MovSourceMark.vue'
import NeteaseVipBadge from './NeteaseVipBadge.vue'

const { t } = useI18n()
const router = useRouter()
const ws = useMovWorkspaceStore()
const classical = useClassicalCatalogStore()
const inspector = useSourceInspectorStore()
const toast = useToastStore()

const target = computed(() => ws.originalTitleTarget)
const track = computed(() => target.value?.track ?? null)
const source = computed(() => resolveTrackSource(track.value))
const isNetease = computed(() => isNeteaseTrack(track.value))
const albumLabel = computed(() => {
  const raw = track.value?.album || ''
  if (!raw || source.value === 'bilibili') return ''
  return displayAlbum(raw)
})
const bvid = computed(() => extractTrackBvid(track.value))
const cid = computed(() => extractTrackCid(track.value))
const canOpenExternalVideo = computed(() => hasExternalVideo(track.value))
const externalButtonLabel = computed(() => externalVideoLabel(track.value))
const neteaseAccessTag = computed(() => resolveNeteaseAccessTag(track.value))

const display = computed(() => (track.value ? classical.displayForTrack(track.value) : null))
const playerTitle = computed(() => (display.value ? classicalPlayerTitle(display.value) : null))
const credit = computed(() => (track.value ? classicalRecordingCredit(track.value) : null))

const normalizedTitle = computed(() => unescapeRecordingText(playerTitle.value?.headline || '').trim())
const normalizedSub = computed(() =>
  [playerTitle.value?.composer, playerTitle.value?.performer, playerTitle.value?.details]
    .filter((s): s is string => Boolean(s))
    .join(' · '),
)

const rawTrackTitle = computed(() => {
  const t = track.value
  if (!t) return ''
  return unescapeRecordingText(classical.displayTitleForTrack(t) || t.title || '').trim()
})

const submissionTitle = computed(() => {
  const t = track.value
  if (!t || source.value !== 'bilibili') return ''
  const explicit = target.value?.submissionTitle?.trim()
  if (explicit) return unescapeRecordingText(explicit)
  if (bvid.value && inspector.info?.bvid && inspector.info.bvid.toLowerCase() === bvid.value.toLowerCase()) {
    const fetched = inspector.info.title?.trim()
    if (fetched) return unescapeRecordingText(fetched)
  }
  const fromAlbum = extractVideoTitle(t).trim()
  return fromAlbum ? unescapeRecordingText(fromAlbum) : ''
})

const hasDistinctSubmission = computed(() =>
  Boolean(submissionTitle.value) &&
  submissionTitle.value.toLowerCase() !== rawTrackTitle.value.toLowerCase(),
)

const primaryCopyText = computed(() => {
  if (hasDistinctSubmission.value && rawTrackTitle.value) {
    return `${submissionTitle.value} / ${rawTrackTitle.value}`
  }
  return submissionTitle.value || rawTrackTitle.value
})

const uploaderOrArtist = computed(() => {
  if (!track.value) return ''
  if (source.value === 'bilibili') {
    if (target.value?.uploader?.trim()) return target.value.uploader.trim()
    if (bvid.value && inspector.info?.bvid?.toLowerCase() === bvid.value.toLowerCase() && inspector.info.owner?.trim()) {
      return inspector.info.owner.trim()
    }
    return credit.value?.uploader || track.value.artist || ''
  }
  return track.value.artist || ''
})

const sourceName = computed(() => {
  switch (source.value) {
    case 'bilibili': return 'Bilibili'
    case 'netease': return t('source.netease')
    case 'youtube': return 'YouTube'
    case 'qq': return t('qq.source')
    case 'local': return t('original_title.local_file')
    default: return ''
  }
})

const durationText = computed(() =>
  track.value?.durationMs ? formatTrackDuration(track.value.durationMs) : '',
)

async function copyText(text: string, label?: string) {
  if (!text) return
  try {
    await navigator.clipboard.writeText(text)
    toast.show(t('original_title.copied', { label: label || t('original_title.original_title') }))
  } catch {
    toast.error(t('original_title.copy_failed'))
  }
}

function openExternal() {
  if (!track.value) return
  void openExternalVideo(track.value)
}

function openNeteaseAlbum() {
  if (!track.value || !isNetease.value) return
  void openNeteaseTrackAlbum(track.value, router, ws, toast)
}

function openNeteaseArtist() {
  if (!track.value || !isNetease.value) return
  void openNeteaseTrackArtist(track.value, router, ws, toast)
}
</script>

<template>
  <Teleport to="body">
    <div
      v-if="ws.showOriginalTitleModal && track"
      class="mov-modal-backdrop"
      @click.self="ws.closeOriginalTitleDialog()"
    >
      <div class="orig-card" role="dialog" aria-modal="true" :aria-label="t('original_title.title')">
        <div class="orig-head">
          <div class="orig-head-title">
            <MovSourceMark :source="source" :size="16" />
            <h3>{{ t('original_title.title') }}</h3>
          </div>
          <button class="mov-modal-close" :title="t('original_title.close_esc')" @click="ws.closeOriginalTitleDialog()">
            <MovIcon name="close" :size="18" />
          </button>
        </div>

        <div class="orig-body mov-scroll">
          <!-- 规范化展示对照 -->
          <div
            v-if="normalizedTitle && normalizedTitle.toLowerCase() !== rawTrackTitle.toLowerCase()"
            class="orig-normalized"
          >
            <span class="orig-label">{{ t('original_title.normalized_display') }}</span>
            <p class="orig-norm-title">{{ normalizedTitle }}</p>
            <p v-if="normalizedSub" class="orig-norm-sub">{{ normalizedSub }}</p>
          </div>

          <!-- 投稿原题（B站且与分P不同时） -->
          <div v-if="hasDistinctSubmission" class="orig-block">
            <div class="orig-block-head">
              <span class="orig-label">{{ t('original_title.submission_title') }}</span>
              <button class="copy-mini" @click="copyText(submissionTitle, t('original_title.submission_title'))">
                <MovIcon name="copy" :size="13" />
                <span>{{ t('original_title.copy') }}</span>
              </button>
            </div>
            <p class="orig-raw">{{ submissionTitle }}</p>
          </div>

          <!-- 分 P 原题 / 原始标题 -->
          <div class="orig-block">
            <div class="orig-block-head">
              <span class="orig-label">
                {{ source === 'bilibili' ? (hasDistinctSubmission ? t('original_title.current_part_title') : t('original_title.submission_title')) : t('original_title.raw_title') }}
              </span>
              <button class="copy-mini" @click="copyText(rawTrackTitle, t('original_title.original_title'))">
                <MovIcon name="copy" :size="13" />
                <span>{{ t('original_title.copy') }}</span>
              </button>
            </div>
            <p class="orig-raw">{{ rawTrackTitle || '—' }}</p>
          </div>

          <!-- 曲目元信息 -->
          <dl class="orig-meta">
            <div v-if="uploaderOrArtist">
              <dt>{{ source === 'bilibili' ? t('original_title.uploader') : t('source.artist') }}</dt>
              <dd>
                <button v-if="isNetease" type="button" class="orig-meta-link" @click="openNeteaseArtist">
                  {{ uploaderOrArtist }}
                </button>
                <template v-else>{{ uploaderOrArtist }}</template>
              </dd>
            </div>
            <div v-if="albumLabel || isNetease">
              <dt>{{ t('source.album') }}</dt>
              <dd>
                <button v-if="isNetease" type="button" class="orig-meta-link" @click="openNeteaseAlbum">
                  {{ albumLabel || t('source.viewBelongingAlbum') }}
                </button>
                <template v-else>{{ albumLabel }}</template>
              </dd>
            </div>
            <div v-if="sourceName">
              <dt>{{ t('original_title.source') }}</dt>
              <dd>{{ sourceName }}</dd>
            </div>
            <div v-if="neteaseAccessTag">
              <dt>{{ t('original_title.playback_access') }}</dt>
              <dd class="orig-vip-dd">
                <NeteaseVipBadge :track="track" />
                <span>{{ neteaseAccessTag.description }}</span>
              </dd>
            </div>
            <div v-if="durationText">
              <dt>{{ t('original_title.duration') }}</dt>
              <dd class="tnum">{{ durationText }}</dd>
            </div>
            <div v-if="bvid">
              <dt>BV</dt>
              <dd class="mono">{{ bvid }}</dd>
            </div>
            <div v-if="cid">
              <dt>CID</dt>
              <dd class="mono">{{ cid }}</dd>
            </div>
          </dl>
        </div>

        <div class="orig-foot">
          <button
            v-if="canOpenExternalVideo"
            class="orig-btn ghost"
            @click="openExternal"
          >
            <MovIcon name="out" :size="14" />
            <span>{{ externalButtonLabel }}</span>
          </button>
          <template v-else-if="isNetease">
            <button class="orig-btn ghost" @click="openNeteaseAlbum">
              <MovIcon name="album" :size="14" />
              <span>{{ t('source.viewAlbum') }}</span>
            </button>
            <button class="orig-btn ghost" @click="openNeteaseArtist">
              <MovIcon name="artist" :size="14" />
              <span>{{ t('source.viewArtist') }}</span>
            </button>
          </template>
          <div class="orig-foot-spacer" />
          <button class="orig-btn ghost" @click="copyText(primaryCopyText, t('original_title.original_title'))">
            <MovIcon name="copy" :size="14" />
            <span>{{ t('original_title.copy_original') }}</span>
          </button>
          <button class="orig-btn primary" @click="ws.closeOriginalTitleDialog()">{{ t('common.close') }}</button>
        </div>
      </div>
    </div>
  </Teleport>
</template>

<style scoped lang="scss">
.orig-card {
  width: min(500px, 92vw);
  max-height: min(78vh, 640px);
  display: flex;
  flex-direction: column;
  background: var(--mov-surface);
  color: var(--mov-text);
  border: 1px solid var(--mov-line);
  border-radius: 12px;
  padding: 18px 20px 16px;
  box-shadow: 0 24px 64px rgba(0, 0, 0, 0.58);
}

.orig-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
  flex: none;
}

.orig-head-title {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: var(--mov-gold);

  h3 {
    margin: 0;
    font: 600 17px/1.2 var(--mov-serif);
    color: var(--mov-text);
  }
}

.orig-body {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding-right: 2px;
}

.orig-normalized {
  padding: 10px 12px;
  border-radius: 8px;
  background: color-mix(in srgb, var(--mov-gold) 7%, var(--mov-base));
  border: 1px solid color-mix(in srgb, var(--mov-gold) 22%, transparent);
}

.orig-norm-title {
  margin: 4px 0 0;
  font: 600 14.5px/1.35 var(--mov-serif);
  color: var(--mov-text);
  user-select: text;
}

.orig-norm-sub {
  margin: 3px 0 0;
  font-size: 12.5px;
  color: var(--mov-sub);
  user-select: text;
}

.orig-block {
  padding: 11px 12px;
  border-radius: 8px;
  background: var(--mov-base);
  border: 1px solid var(--mov-line);
}

.orig-block-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 6px;
}

.orig-label {
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--mov-gold);
}

.copy-mini {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 8px;
  border-radius: 5px;
  border: 1px solid var(--mov-line);
  background: transparent;
  color: var(--mov-sub);
  font-size: 11.5px;
  cursor: pointer;

  &:hover {
    color: var(--mov-gold);
    border-color: color-mix(in srgb, var(--mov-gold) 45%, transparent);
    background: var(--mov-tint);
  }
}

.orig-raw {
  margin: 0;
  font-size: 14px;
  line-height: 1.55;
  color: var(--mov-text);
  word-break: break-word;
  user-select: text;
}

.orig-meta {
  margin: 2px 0 0;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(140px, 1fr));
  gap: 8px 14px;
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--mov-base);
  border: 1px solid var(--mov-line);

  dt {
    font-size: 11px;
    color: var(--mov-sub);
    margin-bottom: 2px;
  }

  dd {
    margin: 0;
    font-size: 13px;
    color: var(--mov-low);
    word-break: break-all;
    user-select: text;
  }

  .orig-meta-link {
    background: none;
    border: 0;
    padding: 0;
    font: inherit;
    color: var(--mov-gold);
    text-align: left;
    cursor: pointer;

    &:hover {
      text-decoration: underline;
    }
  }

  .tnum {
    font-variant-numeric: tabular-nums;
  }

  .mono {
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 12px;
  }

  .orig-vip-dd {
    display: inline-flex;
    align-items: center;
    flex-wrap: wrap;
    gap: 6px;
  }
}

.orig-foot {
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px solid var(--mov-line);
  display: flex;
  align-items: center;
  gap: 8px;
  flex: none;
}

.orig-foot-spacer {
  flex: 1;
}

.orig-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 34px;
  padding: 0 14px;
  border-radius: var(--mov-radius-control);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  border: 1px solid transparent;
  transition: background 0.14s, color 0.14s, border-color 0.14s;

  &.ghost {
    border-color: var(--mov-line);
    background: var(--mov-base);
    color: var(--mov-low);

    &:hover {
      background: var(--mov-tint);
      border-color: color-mix(in srgb, var(--mov-gold) 45%, transparent);
      color: var(--mov-gold);
    }
  }

  &.primary {
    background: var(--mov-gold);
    color: var(--mov-gold-ink);
    font-weight: 600;

    &:hover {
      filter: brightness(1.06);
    }
  }
}
</style>
