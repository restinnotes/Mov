<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import SourceInspector from '@/components/SourceInspector.vue'
import MovIcon from './MovIcon.vue'

const { t } = useI18n()
const ws = useMovWorkspaceStore()
</script>

<template>
  <aside id="mov-side" :aria-label="t('mov.info_and_queue')">
    <div class="side-top">
      <b>{{ t('mov.now_playing') }}</b>
      <button class="side-close" :title="t('mov.close_side_panel')" @click="ws.setSidePanel(false)">
        <MovIcon name="close" :size="18" />
      </button>
    </div>
    <div class="side-body">
      <SourceInspector />
    </div>
  </aside>
</template>

<style scoped lang="scss">
#mov-side {
  grid-row: 2;
  grid-column: 3;
  width: clamp(310px, 25vw, 420px);
  background: var(--mov-side-bg);
  border-left: 1px solid var(--mov-line);
  display: flex;
  flex-direction: column;
  min-height: 0;
  z-index: 4;
}

.side-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 16px 10px;
  border-bottom: 1px solid var(--mov-line);
  font-size: 13.5px;
  color: var(--mov-low);
  flex: none;
}

.side-close {
  width: 28px;
  height: 28px;
  border-radius: 6px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--mov-sub);
  background: none;
  border: 0;
  cursor: pointer;

  &:hover {
    background: var(--mov-hover);
    color: var(--mov-gold);
  }
}

.side-body {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: 10px 16px 12px;
  overflow: hidden;

  :deep(.si) {
    padding-left: 0;
    border-left: 0;
    color: var(--mov-text);
  }
}

@media (max-width: 1240px) {
  #mov-side {
    position: absolute;
    top: 60px;
    bottom: clamp(80px, 10.2vh, 96px);
    right: 0;
    box-shadow: -12px 0 36px rgba(0, 0, 0, 0.45);
  }
}
</style>
