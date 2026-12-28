/** A row takes focus on click. Its own controls retain their native gestures. */
export function trackRowBindings(activate: () => void, selecting = false) {
  return {
    tabindex: 0,
    'data-track-row': '',
    onClick(event: MouseEvent) {
      // Existing playlist handlers toggle the checkbox while in selection mode.
      if (selecting && event.detail <= 1) activate()
    },
    onDblclick(event: MouseEvent) {
      if (selecting || event.button !== 0) return
      if (event.target instanceof Element &&
          event.target.closest('button, a, input, select, textarea, [role="button"], [contenteditable]')) return
      activate()
    },
    onKeydown(event: KeyboardEvent) {
      if (event.target !== event.currentTarget || event.key !== 'Enter' || event.repeat) return
      event.preventDefault()
      activate()
    },
  }
}
