<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { useSyncStore } from '@/stores/sync'
import { formatExactSyncTime, formatRelativeSyncTime } from '@/utils/relativeSyncTime'

const { t } = useI18n()
const router = useRouter()
const syncStore = useSyncStore()

const status = computed(() => {
  if (!syncStore.isMovCloudConnected) return null
  const accountName = syncStore.webdav.username || t('settings.mov_cloud_account_default')
  if (syncStore.cloudSyncing || syncStore.isSyncing) {
    return {
      icon: 'progress_activity',
      spinning: true,
      failed: false,
      label: t('mov.sync_syncing'),
      title: t('mov.sync_syncing_title', { name: accountName }),
    }
  }
  if (syncStore.webdav.vault === 'locked') {
    return {
      icon: 'lock',
      spinning: false,
      failed: true,
      label: t('mov.sync_need_key'),
      title: t('mov.sync_need_key_title'),
    }
  }
  if (syncStore.cloudFailure) {
    return {
      icon: 'error',
      spinning: false,
      failed: true,
      label: t('mov.sync_failed'),
      title: t('mov.sync_failed_title', {
        time: formatExactSyncTime(syncStore.cloudFailure.time),
        hint: syncStore.cloudFailure.hint,
      }),
    }
  }
  if (syncStore.webdav.lastSyncTime) {
    const rel = formatRelativeSyncTime(syncStore.webdav.lastSyncTime)
    const justNow = t('time.just_now')
    return {
      icon: 'cloud_done',
      spinning: false,
      failed: false,
      label: rel === justNow ? t('mov.sync_just_synced') : t('mov.sync_synced_ago', { time: rel }),
      title: t('mov.sync_last_title', { time: formatExactSyncTime(syncStore.webdav.lastSyncTime) }),
    }
  }
  return {
    icon: 'cloud_sync',
    spinning: false,
    failed: false,
    label: t('mov.sync_not_synced'),
    title: t('mov.sync_signed_in_title', { name: accountName }),
  }
})

function onClick() {
  if (!syncStore.isMovCloudConnected) return
  if (syncStore.webdav.vault === 'locked') {
    void router.push({ name: 'settings' })
    return
  }
  void syncStore.syncWebDav(false)
}
</script>

<template>
  <button
    v-if="status"
    class="mov-sync-pill"
    :class="{ failed: status.failed }"
    type="button"
    :title="status.title"
    @click.stop="onClick"
  >
    <span class="material-symbols-rounded pill-icon" :class="{ spinning: status.spinning }">{{ status.icon }}</span>
    <span>{{ status.label }}</span>
  </button>
</template>

<style scoped>
.mov-sync-pill {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 9px;
  border-radius: 999px;
  border: 1px solid var(--mov-line, rgba(255, 255, 255, 0.12));
  background: var(--mov-tint, rgba(255, 255, 255, 0.05));
  color: var(--mov-sub, inherit);
  font: inherit;
  font-size: 12px;
  line-height: 1.4;
  white-space: nowrap;
  cursor: pointer;
  flex-shrink: 0;
  transition: background 0.15s ease, color 0.15s ease;
}

.mov-sync-pill:hover {
  background: var(--mov-hover, rgba(128, 128, 128, 0.12));
  color: var(--mov-text, inherit);
}

.mov-sync-pill.failed {
  color: var(--md-error);
  border-color: color-mix(in srgb, var(--md-error) 42%, transparent);
  background: color-mix(in srgb, var(--md-error) 12%, transparent);
}

.pill-icon {
  font-size: 14px;
}

.pill-icon.spinning {
  animation: mov-pill-spin 0.9s linear infinite;
}

@keyframes mov-pill-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>
