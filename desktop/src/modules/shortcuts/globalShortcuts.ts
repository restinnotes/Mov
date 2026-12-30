// 全局键盘快捷键
//
// 设计约束：
// - 只保留高频且不易误触的按键，避免打字或听长乐章时误切
// - 中文输入法候选态（isComposing）与输入框聚焦时一律让位
// - 有原生对话框/弹层时只保留 Escape，其余交给弹层自己处理
// - macOS 用 ⌘，Windows / Linux 用 Ctrl（见 platform.ts）

import {
  hasNoModifier,
  hasOnlyAltModifier,
  hasOnlyPrimaryModifier,
  isEditableTarget,
  primaryModifierLabel,
} from './platform'

export interface ShortcutActions {
  togglePlay: () => void
  next: () => void
  previous: () => void
  openNowPlaying: () => boolean
  closeNowPlaying: () => boolean
  navigateBack: () => boolean
  navigateForward: () => boolean
  closeOverlay: () => boolean
  focusLocal: () => boolean
  focusSearch: () => void
  isOverlayOpen: () => boolean
}

export interface ShortcutDescriptor {
  id: string
  keys: string[]
}

/// 快捷键清单，供设置页展示；标签在 i18n 的 shortcuts.* 下
export function shortcutDescriptors(): ShortcutDescriptor[] {
  const mod = primaryModifierLabel
  return [
    { id: 'toggle_play', keys: ['Space'] },
    { id: 'open_now_playing', keys: ['↑'] },
    { id: 'close_now_playing', keys: ['↓'] },
    { id: 'previous', keys: [`${mod}`, '←'] },
    { id: 'next', keys: [`${mod}`, '→'] },
    { id: 'nav_back', keys: ['Alt', '←'] },
    { id: 'nav_forward', keys: ['Alt', '→'] },
    { id: 'search_local', keys: [`${mod}`, 'F'] },
    { id: 'search', keys: [`${mod}`, 'K'] },
    { id: 'close', keys: ['Esc'] },
  ]
}

export function installGlobalShortcuts(actions: ShortcutActions): () => void {
  function handle(event: KeyboardEvent) {
    if (event.defaultPrevented || event.repeat || event.isComposing || event.keyCode === 229) return

    // Escape 是唯一在输入态也要响应的键：先让输入框失焦，再关弹层
    if (event.key === 'Escape') {
      if (isEditableTarget(event.target)) {
        ;(event.target as HTMLElement).blur()
        event.preventDefault()
        return
      }
      if (actions.closeOverlay()) event.preventDefault()
      return
    }

    // 输入框聚焦时仅允许 Ctrl+F / Ctrl+K 跳搜索，不劫持普通按键
    if (isEditableTarget(event.target) && !(hasOnlyPrimaryModifier(event)
      && ['k', 'f'].includes(event.key.toLowerCase()))) return

    // 弹层打开时不劫持全局播放键（含空格），交给弹层内部交互
    if (actions.isOverlayOpen()) return

    // Space activates the focused native control; never toggle the player as well.
    if ((event.key === ' ' || event.key === 'Spacebar') && event.target instanceof Element
      && event.target.closest('button, a[href], input, summary, [role=button], [role=menuitem]')) return

    if (hasOnlyPrimaryModifier(event)) {
      switch (event.key.toLowerCase()) {
        case 'arrowright':
          actions.next()
          break
        case 'arrowleft':
          actions.previous()
          break
        case 'f':
          if (!actions.focusLocal()) actions.focusSearch()
          break
        case 'k':
          actions.focusSearch()
          break
        default:
          return
      }
      event.preventDefault()
      return
    }

    if (hasOnlyAltModifier(event)) {
      if (event.key === 'ArrowLeft' && actions.navigateBack()) {
        event.preventDefault()
      } else if (event.key === 'ArrowRight' && actions.navigateForward()) {
        event.preventDefault()
      }
      return
    }

    if (!hasNoModifier(event)) return

    switch (event.key) {
      case ' ':
      case 'Spacebar':
        actions.togglePlay()
        event.preventDefault()
        return
      case 'ArrowUp':
        if (actions.openNowPlaying()) event.preventDefault()
        return
      case 'ArrowDown':
        if (actions.closeNowPlaying()) event.preventDefault()
        return
      default:
        return
    }
  }

  window.addEventListener('keydown', handle)
  return () => window.removeEventListener('keydown', handle)
}
