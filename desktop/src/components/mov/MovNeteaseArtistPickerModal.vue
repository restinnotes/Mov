<script setup lang="ts">
import { onMounted, onUnmounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { navigateToNeteaseArtist, type NeteaseArtistRef } from '@/modules/netease/navigation'
import MovIcon from './MovIcon.vue'

const { t } = useI18n()
const router = useRouter()
const ws = useMovWorkspaceStore()

async function selectArtist(artist: NeteaseArtistRef) {
  ws.closeNeteaseArtistPicker()
  await navigateToNeteaseArtist(artist, router, ws)
}

function handleKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape' && ws.showArtistPickerModal) {
    e.preventDefault()
    e.stopPropagation()
    ws.closeNeteaseArtistPicker()
  }
}

onMounted(() => document.addEventListener('keydown', handleKeydown, true))
onUnmounted(() => document.removeEventListener('keydown', handleKeydown, true))
</script>

<template>
  <Teleport to="body">
    <div
      v-if="ws.showArtistPickerModal && ws.artistPickerCandidates.length > 0"
      class="mov-modal-backdrop"
      @click.self="ws.closeNeteaseArtistPicker()"
    >
      <div class="mov-modal-card artist-picker-card" role="dialog" aria-modal="true" :aria-label="t('mov.choose_artist')">
        <div class="mov-modal-head">
          <h3>{{ t('mov.choose_artist') }}</h3>
          <button class="mov-modal-close" :title="t('original_title.close_esc')" @click="ws.closeNeteaseArtistPicker()">
            <MovIcon name="close" :size="18" />
          </button>
        </div>

        <div class="mov-modal-list artist-picker-list mov-scroll">
          <button
            v-for="artist in ws.artistPickerCandidates"
            :key="artist.id"
            class="mov-modal-option artist-picker-option"
            @click="selectArtist(artist)"
          >
            <MovIcon name="artist" :size="16" />
            <span class="mov-trunc">{{ artist.name }}</span>
            <MovIcon name="right" :size="15" class="option-arrow" />
          </button>
        </div>
      </div>
    </div>
  </Teleport>
</template>

<style scoped lang="scss">
.artist-picker-card {
  width: min(380px, 92vw);
}

.artist-picker-list {
  max-height: min(56vh, 360px);
}

.artist-picker-option {
  display: flex;
  align-items: center;
  gap: 10px;

  .option-arrow {
    margin-left: auto;
    opacity: 0.55;
  }
}
</style>
