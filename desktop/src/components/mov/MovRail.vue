<script setup lang="ts">
import { computed, defineAsyncComponent, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { openUrl } from '@tauri-apps/plugin-opener'
import { returnToParent } from '@/utils/returnToParent'
import { useMovWorkspaceStore, type RailPlaylistItem } from '@/stores/movWorkspace'
import { useSyncStore } from '@/stores/sync'
import { useToastStore } from '@/stores/toast'
import MovIcon from './MovIcon.vue'
import { useDownloadStore } from '@/stores/download'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import { displayPlaylistName } from '@/modules/library/shelves'

const MovManual = defineAsyncComponent(() => import('./MovManual.vue'))

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const ws = useMovWorkspaceStore()
const syncStore = useSyncStore()
const downloads = useDownloadStore()
const toast = useToastStore()
const manualOpen = ref(false)

async function openExternalUrl(url: string) {
  try {
    await openUrl(url)
  } catch {
    toast.error(t('settings.open_external_link_failed'))
  }
}

const hasSyncIssue = computed(() =>
  syncStore.isMovCloudConnected &&
  (syncStore.webdav.vault === 'locked' || Boolean(syncStore.cloudFailure)),
)
const activeCount = computed(() => downloads.activeDownloads.filter(task =>
  task.status === 'resolving' || task.status === 'downloading' || task.status === 'cancelling',
).length)

const dropTargetId = ref<number | null>(null)

const primaryNav = computed(() => [
  { name: 'home', icon: 'home', label: t('mov.nav_home') },
  { name: 'explore', icon: 'compass', label: t('mov.nav_explore') },
  { name: 'library', icon: 'lib', label: t('mov.nav_library') },
])

const musicNav = computed(() => [
  { name: 'smart', icon: 'smart', label: t('mov.nav_smart') },
  { name: 'recent', icon: 'history', label: t('mov.nav_recent') },
  { name: 'downloads', icon: 'download', label: t('mov.nav_downloads') },
  { name: 'playback-stats', icon: 'stats', label: t('mov.nav_stats') },
])

const visiblePlaylists = computed(() => ws.railPlaylists)

function isActiveNav(name: string): boolean {
  if (name === 'home') return route.name === 'home' || route.name === 'music-feed' || route.name === 'bili-radar'
  if (name === 'library') {
    return route.name === 'library' || route.name === 'bili-playlist' || route.name === 'netease-playlist' || route.name === 'netease-album' || route.name === 'netease-artist' || route.name === 'youtube-playlist' || route.name === 'favorite-playlist'
  }
  return route.name === name
}

function isPlaylistActive(pl: RailPlaylistItem): boolean {
  return route.name === 'local-playlist' && String(route.params.id) === String(pl.id)
}

function navigate(name: string) {
  if (route.name === name) {
    if (name === 'smart' && (route.query.topic || route.query.list)) {
      returnToParent(router, 'smart')
    }
    return
  }
  void router.push({ name })
}

function openPlaylist(pl: RailPlaylistItem) {
  ws.recordBrowsed({
    key: `local:${pl.id}`,
    title: displayPlaylistName(pl.name, t),
    coverUrl: pl.cover_url || '',
    subtitle: t('mov.track_count_short', { count: pl.track_count }),
    route: { name: 'local-playlist', params: { id: pl.id } },
  })
  void router.push({ name: 'local-playlist', params: { id: pl.id } })
}

function onDragOver(e: DragEvent, pl: RailPlaylistItem) {
  if (!ws.dragTracks.length) return
  e.preventDefault()
  if (e.dataTransfer) e.dataTransfer.dropEffect = 'copy'
  dropTargetId.value = pl.id
}

function onDragLeave(pl: RailPlaylistItem) {
  if (dropTargetId.value === pl.id) dropTargetId.value = null
}

async function onDrop(e: DragEvent, pl: RailPlaylistItem) {
  e.preventDefault()
  const items = [...ws.dragTracks]
  ws.dragTracks = []
  dropTargetId.value = null
  if (!items.length) return
  await ws.addTracksToPlaylist(pl.id, items, displayPlaylistName(pl.name, t))
}
</script>

<template>
  <nav id="mov-rail" :class="{ slim: ws.railSlim, accept: ws.dragTracks.length > 0 }" :aria-label="t('mov.nav_primary_label')">
    <div class="rail-heading" data-tauri-drag-region>
      <button class="brand" :title="t('mov.nav_home')" data-tauri-drag-region="false" @click="navigate('home')">
        <span class="mov-brand-glyph" aria-hidden="true" />
        <span class="brand-text">Mov.</span>
      </button>
    </div>

    <div class="mov-rail-scroll mov-scroll">
      <button
        v-for="item in primaryNav"
        :key="item.name"
        class="nav"
        :class="{ on: isActiveNav(item.name) }"
        :title="item.label"
        @click="navigate(item.name)"
      >
        <MovIcon :name="item.icon" :size="18" />
        <span class="nav-label">{{ item.label }}</span>
      </button>

      <div class="railcap">{{ t('mov.nav_my_music') }}</div>
      <button
        v-for="item in musicNav"
        :key="item.name"
        class="nav"
        :class="{ on: isActiveNav(item.name) }"
        :title="item.label"
        @click="navigate(item.name)"
      >
        <MovIcon :name="item.icon" :size="18" />
        <span class="nav-label">{{ item.label }}</span>
        <small v-if="item.name === 'downloads' && activeCount" class="pl-count">{{ activeCount }}</small>
      </button>

      <div class="railcap">
        <span>{{ t('mov.nav_my_playlists') }}</span>
        <button class="railcap-btn" :title="t('mov.nav_browse_all_playlists')" @click="navigate('library')">
          <MovIcon name="right" :size="15" />
        </button>
      </div>

      <button
        v-for="pl in visiblePlaylists"
        :key="pl.id"
        class="nav pl"
        :class="{ on: isPlaylistActive(pl), dropTarget: dropTargetId === pl.id }"
        :title="displayPlaylistName(pl.name, t)"
        @click="openPlaylist(pl)"
        @dragover="onDragOver($event, pl)"
        @dragleave="onDragLeave(pl)"
        @drop="onDrop($event, pl)"
      >
        <span class="pl-pic">
          <BilibiliCoverImage v-if="pl.cover_url" :src="pl.cover_url" loading="lazy">
            <MovIcon name="queue" :size="14" />
          </BilibiliCoverImage>
          <MovIcon v-else name="queue" :size="14" />
        </span>
        <span class="pl-name mov-trunc">{{ displayPlaylistName(pl.name, t) }}</span>
        <small class="pl-count">{{ pl.track_count }}</small>
      </button>
    </div>

    <div class="rail-prefs">
      <button
        class="nav"
        :title="t('settings.user_guide')"
        @click="manualOpen = true"
      >
        <MovIcon name="book" :size="18" />
        <span class="nav-label">{{ t('settings.user_guide') }}</span>
      </button>
      <button
        class="nav"
        :class="{ on: route.name === 'settings' }"
        :title="hasSyncIssue ? t('mov.nav_settings_sync_issue') : t('mov.nav_settings')"
        @click="navigate('settings')"
      >
        <span style="position: relative; display: inline-flex; align-items: center;">
          <MovIcon name="gear" :size="18" />
          <span
            v-if="hasSyncIssue"
            :aria-label="t('mov.nav_sync_issue_label')"
            style="position: absolute; top: -2px; right: -3px; width: 7px; height: 7px; border-radius: 50%; background: #e57373;"
          />
        </span>
        <span class="nav-label">{{ t('mov.nav_settings') }}</span>
      </button>
    </div>
    <MovManual v-if="manualOpen" start="guide" @close="manualOpen = false" @external="openExternalUrl" />
  </nav>
</template>

<style scoped lang="scss">
#mov-rail {
  background: var(--mov-rail-bg);
  grid-row: 1 / 3;
  grid-column: 1;
  display: flex;
  flex-direction: column;
  padding: 0 14px;
  border-right: 1px solid var(--mov-line);
  min-height: 0;
  min-width: 0;
  user-select: none;
  z-index: 3;
}

.rail-heading {
  display: flex;
  flex: none;
  height: clamp(62px, 8.5vh, 80px);
}
.brand {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: flex-start;
  gap: 10px;
  font: 700 30px/1 var(--mov-serif);
  min-width: 0;
  padding: 0 10px;
  color: var(--mov-text);
  letter-spacing: -1.2px;
  flex: none;
  background: none;
  border: 0;
  cursor: pointer;

  &:hover {
    color: var(--mov-gold);
  }
}

.mov-rail-scroll {
  flex: 1;
  min-height: 0;
}
html:not(.platform-mac) .mov-rail-scroll {
  scrollbar-width: none;
  &::-webkit-scrollbar { display: none; }
}

.nav {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: flex-start;
  gap: 13px;
  border-radius: var(--mov-radius-control);
  height: 38px;
  padding: 0 13px;
  margin: 0 0 2px;
  font-size: 14px;
  white-space: nowrap;
  color: var(--mov-low);
  background: none;
  border: 0;
  cursor: pointer;
  transition: background 0.15s, color 0.15s;

  &:hover {
    background: var(--mov-hover);
    color: var(--mov-gold);
  }

  &.on {
    background: var(--mov-tint);
    color: var(--mov-gold);
    font-weight: 500;
  }
}

.railcap {
  margin: 16px 12px 8px;
  font-size: 12px;
  color: var(--mov-sub);
  letter-spacing: 0.08em;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.railcap-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  border-radius: var(--mov-radius-control);
  color: var(--mov-sub);
  &:hover {
    background: var(--mov-hover);
    color: var(--mov-gold);
  }
}

.nav.pl {
  height: 40px;
  font-size: 13px;
  gap: 11px;
  padding-left: 10px;
}

.pl-pic {
  width: 28px;
  height: 28px;
  border-radius: 6px;
  overflow: hidden;
  flex: none;
  background: var(--mov-surface);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--mov-sub);

  :deep(img) {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
  }
}

.pl-name {
  flex: 1;
  min-width: 0;
  text-align: left;
}

.pl-count {
  font-size: 11px;
  color: var(--mov-sub);
  font-variant-numeric: tabular-nums;
}

.rail-prefs {
  padding: 10px 0 12px;
  flex: none;
  border-top: 1px solid var(--mov-line);
}

.rail-sync-btn {
  height: 32px;
  font-size: 12px;
  color: var(--mov-sub);

  &.failed {
    color: var(--md-error);
  }
}

.rail-sync-icon {
  font-size: 16px;
  flex: none;

  &.spinning {
    animation: rail-sync-spin 1s linear infinite;
  }
}

@keyframes rail-sync-spin {
  from { transform: rotate(0deg); }
  to { transform: rotate(360deg); }
}

#mov-rail.accept .nav.pl {
  background: color-mix(in srgb, var(--mov-gold) 6%, transparent);
  outline: 1px dashed color-mix(in srgb, var(--mov-gold) 35%, transparent);
}

#mov-rail.accept .nav.pl.dropTarget {
  background: color-mix(in srgb, var(--mov-gold) 18%, transparent);
  color: var(--mov-gold);
  outline: 1px solid var(--mov-gold);
}

#mov-rail.slim {
  padding: 0 9px;

  .brand,
  .nav,
  .nav.pl {
    padding: 0;
    gap: 0;
    justify-content: center;
  }

  .brand-text,
  .nav-label,
  .pl-name,
  .pl-count,
  .railcap-btn {
    display: none;
  }

  .railcap {
    margin: 12px 6px;
    border-top: 1px solid var(--mov-line);
    font-size: 0;
    height: 1px;
  }
}

@media (max-width: 820px) {
  #mov-rail {
    padding: 0 9px;

    .brand,
    .nav,
    .nav.pl {
      padding: 0;
      gap: 0;
      justify-content: center;
    }

    .brand-text,
    .nav-label,
    .pl-name,
    .pl-count,
    .railcap-btn {
      display: none;
    }

    .railcap {
      margin: 12px 6px;
      border-top: 1px solid var(--mov-line);
      font-size: 0;
      height: 1px;
    }
  }
}
/* Keep both the glyph and its button hit box out of the native traffic lights.
   A 72px rail cannot fit both; Home remains the first navigation item below it. */
html.platform-mac:not(.mac-fullscreen) .rail-heading {
  padding-inline-start: calc(var(--mov-traffic-inset) - 14px);
}
html.platform-mac:not(.mac-fullscreen) #mov-rail.slim .rail-heading { padding-inline-start: 0; }
html.platform-mac:not(.mac-fullscreen) #mov-rail.slim .brand { visibility: hidden; }
@media (max-width: 820px) {
  html.platform-mac:not(.mac-fullscreen) .rail-heading { padding-inline-start: 0; }
  html.platform-mac:not(.mac-fullscreen) .brand { visibility: hidden; }
}
</style>
