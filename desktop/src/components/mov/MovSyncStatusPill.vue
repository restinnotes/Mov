<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { useSyncStore } from '@/stores/sync'
import { formatExactSyncTime, formatRelativeSyncTime } from '@/utils/relativeSyncTime'

const router = useRouter()
const syncStore = useSyncStore()

const status = computed(() => {
  if (!syncStore.isMovCloudConnected) return null
  if (syncStore.cloudSyncing || syncStore.isSyncing) {
    return {
      icon: 'progress_activity',
      spinning: true,
      failed: false,
      label: '同步中…',
      title: `正在同步 ${syncStore.webdav.username || 'Mov. 账号'}`,
    }
  }
  if (syncStore.webdav.vault === 'locked') {
    return {
      icon: 'lock',
      spinning: false,
      failed: true,
      label: '需恢复码',
      title: '云端已加密，点击前往设置输入恢复码',
    }
  }
  if (syncStore.cloudFailure) {
    return {
      icon: 'error',
      spinning: false,
      failed: true,
      label: '同步失败',
      title: `${formatExactSyncTime(syncStore.cloudFailure.time)} 同步失败 · ${syncStore.cloudFailure.hint}（点击重试）`,
    }
  }
  if (syncStore.webdav.lastSyncTime) {
    const rel = formatRelativeSyncTime(syncStore.webdav.lastSyncTime)
    return {
      icon: 'cloud_done',
      spinning: false,
      failed: false,
      label: rel === '刚刚' ? '刚刚同步' : `${rel}同步`,
      title: `上次同步 ${formatExactSyncTime(syncStore.webdav.lastSyncTime)}（点击立即同步）`,
    }
  }
  return {
    icon: 'cloud_sync',
    spinning: false,
    failed: false,
    label: '未同步',
    title: `已登录 ${syncStore.webdav.username || 'Mov. 账号'}（点击立即同步）`,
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
  background: var(--mov-tint-strong, rgba(255, 255, 255, 0.1));
  color: var(--mov-text, inherit);
}

.mov-sync-pill.failed {
  color: #e57373;
  border-color: rgba(229, 115, 115, 0.4);
  background: rgba(229, 115, 115, 0.12);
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
