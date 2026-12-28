<script setup lang="ts">
import { computed } from 'vue'
import type { TrackInfo } from '@/stores/player'
import { useTrackDownload } from '@/stores/trackDownload'
import MovIcon from './MovIcon.vue'

const props = defineProps<{ track?: TrackInfo | null }>()
const download = useTrackDownload()
const action = computed(() => download.actionFor(props.track))
</script>

<template>
  <button v-if="action" class="icon-btn mov-download" type="button"
    :class="{ on: action.file || action.task }" :disabled="action.disabled"
    :title="action.label" :aria-label="action.label" @click.stop="track && download.activate(track)"
    @dblclick.stop>
    <span v-if="action.progress" class="percent">{{ action.progress }}</span>
    <MovIcon v-else :name="action.icon" :size="18" />
  </button>
  <button v-else-if="!track" class="icon-btn mov-download" type="button" disabled
    :title="$t('download.download')" :aria-label="$t('download.download')">
    <MovIcon name="download" :size="18" />
  </button>
</template>

<style scoped>
.percent {
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}
</style>
