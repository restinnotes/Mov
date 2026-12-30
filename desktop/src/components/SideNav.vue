<script setup lang="ts">
import { computed, ref, onMounted, onBeforeUnmount } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { listen, type UnlistenFn } from '@tauri-apps/api/event'
import { ClassicalLowPower } from '@/classical'
import { useRouter, useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { useSettingsStore } from '@/stores/settings'
import { displayPlaylistName } from '@/modules/library/shelves'

const router = useRouter()
const route = useRoute()
const { t } = useI18n()
const settings = useSettingsStore()

const navItems = computed(() => {
  const items = [
    { path: '/', section: 'home', icon: 'home', key: 'nav.home' },
    { path: '/explore', section: 'explore', icon: 'explore', key: 'nav.explore' },
    { path: '/library', section: 'library', icon: 'library_music', key: 'nav.library' },
    { path: '/settings', section: 'settings', icon: 'settings', key: 'nav.settings' },
  ]
  if (settings.devModeEnabled) {
    items.push({ path: '/debug', section: 'debug', icon: 'bug_report', key: 'settings.debug' })
  }
  return items
})

const lists = ref<{ id:number; name:string; track_count:number }[]>([])
let dispose: UnlistenFn | undefined
let alive=true, generation=0
async function refreshLists() {
  const g=++generation
  try {
    const next=await invoke<typeof lists.value>('list_playlists')
    if (alive && g===generation && Array.isArray(next)) lists.value=next
  } catch { /* Library has its own retry UI. Keep last good sidebar state. */ }
}
onMounted(async()=>{
  if (!ClassicalLowPower.enabled) return
  try {
    const off=await listen('playlists-changed',refreshLists)
    if (!alive) { off(); return }
    dispose=off
  } catch { /* browser preview has no native listener */ }
  await refreshLists()
})
onBeforeUnmount(()=>{alive=false;dispose?.()})
// 按路由的归属板块判高亮：歌单/歌手/统计等二级页都标了 section=library，
// 进详情后音乐库 TAB 保持点亮；精确比 path 会在任何二级路由上全部熄灭
const activeSection = computed(() => (route.meta.section as string) ?? route.name)
</script>

<template>
  <nav class="side-nav" :class="{'mov-side':ClassicalLowPower.enabled}">
    <div class="nav-list">
      <div
        v-for="item in navItems"
        :key="item.path"
        class="nav-item"
        :class="{ active: activeSection === item.section }"
        role="link"
        tabindex="0"
        :aria-current="activeSection === item.section ? 'page' : undefined"
        @click="router.push(item.path)"
        @keydown.enter="router.push(item.path)"
        @keydown.space.prevent="router.push(item.path)"
      >
        <div class="nav-pill">
          <span class="material-symbols-rounded" :class="{ filled: activeSection === item.section }">
            {{ item.icon }}
          </span>
        </div>
        <span class="nav-label">{{ t(item.key) }}</span>
      </div>
    </div>
    <template v-if="ClassicalLowPower.enabled">
      <div class="mov-group"><span>{{ t('nav.my_music') }}</span></div>
      <RouterLink class="side-link" to="/recent" :title="t('nav.recent')"><span class="material-symbols-rounded">history</span><span>{{ t('nav.recent') }}</span></RouterLink>
      <RouterLink class="side-link" to="/smart" :title="t('nav.smart_playlists')"><span class="material-symbols-rounded">library_music</span><span>{{ t('nav.smart_playlists') }}</span></RouterLink>
      <RouterLink class="side-link" to="/stats" :title="t('nav.stats')"><span class="material-symbols-rounded">bar_chart</span><span>{{ t('nav.stats') }}</span></RouterLink>
      <div class="mov-group"><span>{{ t('nav.my_playlists') }}</span></div>
      <RouterLink v-for="list in lists" :key="list.id" class="side-link" :title="displayPlaylistName(list.name, t)" :to="{name:'local-playlist',params:{id:list.id}}">
        <span class="material-symbols-rounded">queue_music</span><span>{{ displayPlaylistName(list.name, t) }}</span><small>{{ list.track_count }}</small>
      </RouterLink>
    </template>
  </nav>
</template>

<style scoped lang="scss">
.side-nav {
  width: 80px;
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  background: var(--md-surface-container-low);
  border-right: 1px solid var(--md-surface-container-high);
  flex-shrink: 0;
  padding: 12px 0;
}

.nav-list {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
}

.nav-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  cursor: pointer;
  padding: 4px 0;
  transition: transform var(--duration-short) var(--ease-standard);

  &:active { transform: scale(0.92); }

  &:hover .nav-pill {
    background: var(--md-surface-container-highest);
  }

  &.active .nav-pill {
    background: var(--md-primary-container);
    color: var(--md-on-primary-container);
  }

  &.active .nav-label {
    font-weight: 700;
    color: var(--md-on-surface);
  }
}

.nav-pill {
  width: 56px;
  height: 32px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: var(--radius-xl);
  color: var(--md-on-surface-variant);
  transition: background var(--duration-short) var(--ease-standard),
              color var(--duration-short) var(--ease-standard);
}

.nav-label {
  font-size: 11px;
  font-weight: 500;
  color: var(--md-on-surface-variant);
  transition: all var(--duration-short);
}

.mov-side { width:var(--mov-rail,225px); align-items:stretch; gap:2px; padding:10px 12px; overflow-y:auto; background:var(--md-surface-container-low); }
.mov-side .nav-list { align-items:stretch; }
.mov-side .nav-item,.side-link { display:flex; flex-direction:row; justify-content:flex-start; align-items:center; gap:12px; min-height:38px; padding:4px 12px; border-radius:7px; text-decoration:none; color:var(--md-on-surface-variant); }
.mov-side .nav-pill { width:24px; height:26px; background:none; }
.mov-side .nav-label { font-size:14px; }
.mov-side .nav-item.active,.side-link.router-link-exact-active { color:var(--np-primary,var(--md-primary)); background:var(--md-primary-container); }
.mov-group { padding:18px 10px 5px; font-size:11px; letter-spacing:.12em; color:var(--md-on-surface-variant); }
.side-link span:nth-child(2) { overflow:hidden; white-space:nowrap; text-overflow:ellipsis; }
.side-link small { margin-left:auto; color:var(--md-on-surface-variant); }
@media(max-width:880px){.mov-side .nav-label,.side-link span:nth-child(2),.side-link small,.mov-group span{display:none}.mov-side .nav-item,.side-link{justify-content:center;padding:5px}.mov-group{padding:4px; border-bottom:1px solid var(--md-outline-variant)}}
</style>
