import type { Router } from 'vue-router'

// A named “返回…” link must also work when the detail was opened from another page.
export function returnToParent(router: Router, name: 'smart' | 'home') {
  if (router.options.history.state.back === router.resolve({ name }).fullPath) {
    router.back()
  } else {
    void router.replace({ name })
  }
}
