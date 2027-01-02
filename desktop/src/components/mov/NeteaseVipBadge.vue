<script setup lang="ts">
import { computed } from 'vue'
import { resolveNeteaseAccessTag, type NeteaseTrackLike } from '@/modules/netease/metadata'

const props = withDefaults(defineProps<{
  track?: NeteaseTrackLike | null
  fee?: number | null
  qqVip?: boolean
}>(), {
  track: null,
  fee: null,
})

const tag = computed(() =>
  props.qqVip
    ? { kind: 'vip', badge: 'VIP', label: 'QQ VIP', description: 'QQ VIP' }
    : props.fee !== null && props.fee !== undefined
    ? resolveNeteaseAccessTag(props.fee)
    : resolveNeteaseAccessTag(props.track),
)
</script>

<template>
  <span
    v-if="tag"
    class="netease-access-badge"
    :class="`netease-access-badge--${tag.kind}`"
    :title="tag.description"
    :aria-label="tag.label"
  >{{ tag.badge }}</span>
</template>

<style scoped>
.netease-access-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
  padding: 0 5px;
  height: 17px;
  border-radius: var(--mov-radius-badge, 4px);
  font-size: 10px;
  font-weight: 700;
  line-height: 1;
  letter-spacing: 0.03em;
  vertical-align: middle;
  user-select: none;
}

.netease-access-badge--vip {
  background: rgba(217, 59, 59, 0.16);
  border: 1px solid rgba(224, 75, 75, 0.52);
  color: #eb5757;
}

.netease-access-badge--paid {
  background: rgba(212, 138, 30, 0.16);
  border: 1px solid rgba(217, 144, 36, 0.52);
  color: #e2a03f;
}

:global(html.light-theme) .netease-access-badge--vip {
  background: rgba(179, 38, 30, 0.11);
  border-color: rgba(179, 38, 30, 0.42);
  color: #b3261e;
}

:global(html.light-theme) .netease-access-badge--paid {
  background: rgba(154, 91, 0, 0.12);
  border-color: rgba(154, 91, 0, 0.42);
  color: #9a5b00;
}
</style>
