import { onBeforeUnmount, onDeactivated, ref } from 'vue'
import { t } from '@/i18n'
import { fetchBiliVideoPagesDetailed } from '@/modules/playback/biliParts'
import { useToastStore } from '@/stores/toast'

export function useBiliPartsActivation() {
  const toast = useToastStore()
  const pending = ref<string | null>(null)
  let generation = 0

  function cancel() {
    generation++
    pending.value = null
  }
  onBeforeUnmount(cancel)
  onDeactivated(cancel)

  function prepare(bvid?: string | null) {
    if (pending.value && pending.value !== bvid) cancel()
    if (bvid && !pending.value) void fetchBiliVideoPagesDetailed(bvid)
  }

  async function resolve(bvid: string) {
    const token = ++generation
    pending.value = bvid
    const result = await fetchBiliVideoPagesDetailed(bvid)
    if (generation !== token) return null
    pending.value = null
    if (result.status !== 'ok' || !result.pages.length) {
      toast.error(t('bili_parts.load_failed_dblclick'))
      return null
    }
    return result.pages
  }

  return { pending, prepare, resolve, cancel }
}
