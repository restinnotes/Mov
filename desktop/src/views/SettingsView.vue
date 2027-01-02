<script setup lang="ts">
import { useReleasesStore } from '@/stores/releases'
import ClassicalReview from '@/components/ClassicalReview.vue'
import OpenStatsCard from '@/components/mov/OpenStatsCard.vue'
import MovAccountBindingSection from '@/components/mov/MovAccountBindingSection.vue'
import { ref, computed, defineAsyncComponent, nextTick, onBeforeUnmount, onMounted, watch } from 'vue'
import { storeToRefs } from 'pinia'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { openUrl } from '@tauri-apps/plugin-opener'
import { open as dialogOpen } from '@tauri-apps/plugin-dialog'
import { invoke } from '@tauri-apps/api/core'
import { writeText } from '@tauri-apps/plugin-clipboard-manager'
import {
  MAX_MEDIA_CACHE_SIZE_MB,
  MIN_MEDIA_CACHE_SIZE_MB,
  useSettingsStore,
} from '@/stores/settings'
import { useAuthStore } from '@/stores/auth'
import { useSyncStore, type SyncFrequency } from '@/stores/sync'
import { useDownloadStore } from '@/stores/download'
import { usePlayerStore } from '@/stores/player'
import { useToastStore } from '@/stores/toast'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { ClassicalLowPower } from '@/classical'
import type { NowPlayingBackgroundMode } from '@/modules/playback/nowPlayingVisual'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'
import MovIcon from '@/components/mov/MovIcon.vue'
import { DEFAULT_DOWNLOAD_NAME_TEMPLATE, DEFAULT_LT_SERVER } from '@/stores/settings'
import StorageManagementDialog from '@/components/StorageManagementDialog.vue'
import EditableRangeValue from '@/components/ui/EditableRangeValue.vue'
import {
  clearBrowserCache,
  mergeBrowserCacheUsage,
  type StorageCacheClearOptions,
  type StorageUsageSummary,
} from '@/utils/storage'
import { switchThemeWithRipple, type ThemeMode } from '@/utils/theme'
import { THEME_COLORS, getSwatchColor, applyThemeColor, getSavedThemeColor, switchThemeColorWithRipple } from '@/utils/themeColor'
import { shortcutDescriptors } from '@/modules/shortcuts/globalShortcuts'
import { resetDesktopCoachHints } from '@/composables/useMovCoachHint'
import { formatExactSyncTime, formatRelativeSyncTime } from '@/utils/relativeSyncTime'
import { createLogger } from '@/utils/logger'

const log = createLogger('settings-view')

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const settings = useSettingsStore()
const movWorkspace = useMovWorkspaceStore()
const auth = useAuthStore()
const syncStore = useSyncStore()
const releases = useReleasesStore()
const downloadStore = useDownloadStore()
const player = usePlayerStore()
const toast = useToastStore()
const {
  darkMode, themeColor: selectedColor, locale, coverStyle, coverAspectMode,
  defaultScreen, showCoverBadge, showNowPlayingTitle, showToolbarDock,
  showQualitySwitch, showAudioCodec, showAudioSpec, lyricFontScale,
  crossfade, normalizeVolume,
  fadeIn, fadeInDuration, fadeOutDuration,
  crossfadeNext, crossfadeInDuration, crossfadeOutDuration,
  keepProgress, keepPlaybackMode, trackClickMode,
  showTranslation, lyricBlur, lyricBlurAmount,
  cloudMusicOffset, qqMusicOffset,
  advancedLyrics, nowPlayingBackgroundMode, dynamicColor,
  coverBlurAmount, coverBlurDarken,
  neteaseQuality, qqMusicQuality, youtubeQuality, biliQuality,
  bypassProxy, internationalizationEnabled, biliTranslateEnabled,
  bilibiliEnabled, neteaseEnabled, qqEnabled, youtubeEnabled,
  backgroundImageUri, backgroundImageBlur, backgroundImageAlpha,
  devModeEnabled, logToFile, logLevel,
  maxCacheSize, downloadNameTemplate, downloadDir,
  ltServerUrl, ltNickname, ltAllowMemberControl, ltAutoPauseOnMemberChange, ltShareAudioLinks,
  classicalMetadataLanguage,
} = storeToRefs(settings)

const uiLanguageOptions = [
  { value: 'zh-CN', label: '简体中文' },
  { value: 'en', label: 'English' },
  { value: 'zh-TW', label: '繁體中文' },
  { value: 'ja', label: '日本語' },
] as const

const syncFrequencyOptions = computed<Array<{ value: SyncFrequency; label: string }>>(() => [
  { value: 'immediate', label: t('settings.sync_immediate') },
  { value: 'every_10_minutes', label: t('settings.sync_every_10_minutes') },
  { value: 'every_15_minutes', label: t('settings.sync_every_15_minutes') },
  { value: 'every_30_minutes', label: t('settings.sync_every_30_minutes') },
])

const logLevelOptions = computed<Array<{ value: string; label: string }>>(() => [
  { value: 'off', label: t('settings.log_level_off') },
  { value: 'error', label: t('settings.log_level_error') },
  { value: 'warn', label: t('settings.log_level_warn') },
  { value: 'info', label: t('settings.log_level_info') },
  { value: 'debug', label: t('settings.log_level_debug') },
  { value: 'trace', label: t('settings.log_level_trace') },
])

async function openLogDir() {
  try {
    const dir = await invoke<string>('get_log_dir')
    // 走后端 reveal_in_file_manager，避免依赖 opener:allow-reveal-item-in-dir 权限
    // （capability 只授了 opener:allow-open-url，revealItemInDir 会被 ACL 拒绝）
    await invoke('reveal_in_file_manager', { path: dir })
  } catch (error) {
    log.error('failed to open log dir:', error)
    toast.error(t('settings.open_log_dir_failed'))
  }
}

// 折叠过渡 hooks（轻快短时长，避免夸张慢展开）
function onExpandEnter(el: Element) {
  const e = el as HTMLElement
  e.style.overflow = 'hidden'
  e.style.height = '0'
  e.style.opacity = '0'
  // 强制 reflow
  void e.offsetHeight
  e.style.transition = 'height 140ms cubic-bezier(0.2, 0, 0, 1), opacity 120ms ease'
  e.style.height = e.scrollHeight + 'px'
  e.style.opacity = '1'
}
function onExpandAfterEnter(el: Element) {
  const e = el as HTMLElement
  e.style.height = ''
  e.style.overflow = ''
  e.style.transition = ''
}
function onExpandLeave(el: Element) {
  const e = el as HTMLElement
  e.style.overflow = 'hidden'
  e.style.height = e.scrollHeight + 'px'
  void e.offsetHeight
  e.style.transition = 'height 110ms cubic-bezier(0.3, 0, 0.8, 0.15), opacity 90ms ease'
  e.style.height = '0'
  e.style.opacity = '0'
}
function onExpandAfterLeave(el: Element) {
  const e = el as HTMLElement
  e.style.height = ''
  e.style.overflow = ''
  e.style.transition = ''
  e.style.opacity = ''
}

// 分组切换 out-in 过渡：新面板插入布局后立即恢复滚动位置
// 此时元素已占位但尚未淡入完成，不会产生可见的滚动跳动；
// 若在旧面板离场期间恢复，scrollHeight 不足会导致 scrollTop 被截断
function onPanelEnter() {
  void restoreSettingsScrollPosition(activeSettingsSection.value)
}

const presetColors = THEME_COLORS.map(c => ({
  key: c.key,
  color: c.dark['--md-primary'],
  onColor: c.dark['--md-on-primary'],
}))

const activeColorKey = ref(selectedColor.value || getSavedThemeColor())

watch(selectedColor, value => {
  activeColorKey.value = value
})

const nowPlayingBgModeOptions = computed<Array<{ value: NowPlayingBackgroundMode; title: string; desc: string }>>(() => [
  {
    value: 'solid_accent',
    title: t('settings.np_bg_solid_title'),
    desc: t('settings.np_bg_solid_desc'),
  },
  {
    value: 'cover_blur',
    title: t('settings.np_bg_cover_blur_title'),
    desc: t('settings.np_bg_cover_blur_desc'),
  },
  {
    value: 'hyper_balanced',
    title: t('settings.np_bg_hyper_balanced_title'),
    desc: t('settings.np_bg_hyper_balanced_desc'),
  },
  {
    value: 'hyper_full',
    title: t('settings.np_bg_hyper_full_title'),
    desc: t('settings.np_bg_hyper_full_desc'),
  },
])

// 文件日志开关仅在下次启动生效（受插件限制）：用户切换时提示需重启。
// 用 @change 而非 watch，避免启动 hydrate 时误触发提示
function onLogToFileChange() {
  toast.show(t('settings.log_to_file_restart_hint'), 'info')
}

// 头像地址可能短暂失效，记录具体失败地址，换地址后仍允许重新加载
const failedAvatarUrls = ref<Record<string, string | null>>({})

function isAvatarLoadFailed(platform: string, avatarUrl: string | null) {
  return Boolean(avatarUrl && failedAvatarUrls.value[platform] === avatarUrl)
}

function handleAvatarError(platform: string, avatarUrl: string | null) {
  if (!avatarUrl) return
  failedAvatarUrls.value = { ...failedAvatarUrls.value, [platform]: avatarUrl }
}

function handleColorSwitch(key: string, event: MouseEvent) {
  activeColorKey.value = key
  selectedColor.value = key
  const rect = (event.currentTarget as HTMLElement).getBoundingClientRect()
  const x = rect.left + rect.width / 2
  const y = rect.top + rect.height / 2
  switchThemeColorWithRipple(key, x, y, false)
}

function toggleSection(key: string) {
  const next = new Set(expandedSections.value)
  if (next.has(key)) next.delete(key)
  else next.add(key)
  expandedSections.value = next
  persistSettingsUiState()
}
function isExpanded(key: string) { return expandedSections.value.has(key) }

const darkModeOptions = computed(() => [
  { value: 'system', label: t('settings.dark_mode_system'), icon: 'brightness_auto' },
  { value: 'dark', label: t('settings.dark_mode_on'), icon: 'dark_mode' },
  { value: 'light', label: t('settings.dark_mode_off'), icon: 'light_mode' },
])

const darkModeThumbIndex = computed(() => {
  const idx = darkModeOptions.value.findIndex(o => o.value === darkMode.value)
  return idx < 0 ? 0 : idx
})

// 拇指位移：36px 宽 + 2px gap
const darkModeThumbStyle = computed(() => ({
  transform: `translateX(${darkModeThumbIndex.value * 38}px)`,
}))

function handleDarkModeSwitch(mode: ThemeMode, event: MouseEvent) {
  const rect = (event.currentTarget as HTMLElement).getBoundingClientRect()
  const x = rect.left + rect.width / 2
  const y = rect.top + rect.height / 2
  // 同步改 mode：拇指 650ms 滑动；ripple 不再禁用 .pill-thumb 的 transition
  darkMode.value = mode as any
  document.documentElement.classList.add('theme-ripple-active')
  void switchThemeWithRipple(mode, x, y, false)
}

const defaultScreenOptions = computed(() => [
  { value: 'home', label: t('nav.home') },
  { value: 'explore', label: t('nav.explore') },
  { value: 'library', label: t('nav.library') },
])

const neteaseQualityOptions = computed(() => [
  { value: 'standard', label: t('settings.q_standard') },
  { value: 'high', label: t('settings.q_high') },
  { value: 'exhigh', label: t('settings.q_exhigh') },
  { value: 'lossless', label: t('settings.q_lossless') },
  { value: 'hires', label: t('settings.q_hires') },
  { value: 'jyeffect', label: t('settings.q_surround') },
  { value: 'sky', label: t('settings.q_sky') },
  { value: 'jymaster', label: t('settings.q_master') },
])

const qqQualityOptions = computed(() => [
  { value: 'standard', label: t('settings.q_standard') },
  { value: 'high', label: t('settings.q_high') },
  { value: 'lossless', label: t('settings.q_lossless') },
])

const youtubeQualityOptions = computed(() => [
  { value: 'low', label: t('settings.q_low') },
  { value: 'medium', label: t('settings.q_medium') },
  { value: 'high', label: t('settings.q_high_yt') },
  { value: 'very_high', label: t('settings.q_very_high') },
])

const biliQualityOptions = computed(() => [
  { value: 'low', label: t('settings.q_smooth') },
  { value: 'medium', label: t('settings.q_standard') },
  { value: 'high', label: t('settings.q_good') },
  { value: 'lossless', label: t('settings.q_lossless') },
  { value: 'hires', label: t('settings.q_hires') },
  { value: 'dolby', label: t('settings.q_dolby') },
])

type OnlineQualitySource = 'netease' | 'qq' | 'youtube' | 'bilibili'
const qualitySwitching = ref(false)

function qualityForSource(source: OnlineQualitySource): string {
  if (source === 'netease') return neteaseQuality.value
  if (source === 'qq') return qqMusicQuality.value
  if (source === 'youtube') return youtubeQuality.value
  return biliQuality.value
}

function setQualityForSource(source: OnlineQualitySource, value: string) {
  if (source === 'netease') neteaseQuality.value = value
  else if (source === 'qq') qqMusicQuality.value = value
  else if (source === 'youtube') youtubeQuality.value = value
  else biliQuality.value = value
}

async function handleQualityChange(source: OnlineQualitySource, value: string) {
  const previous = qualityForSource(source)
  if (previous === value || qualitySwitching.value) return

  setQualityForSource(source, value)
  const track = player.currentTrack
  const isCurrentSource = !!track && track.id.startsWith(`${source}:`)
  if (!track || player.isLoadingAudio || player.isPlayingFromDownload || !isCurrentSource) return

  qualitySwitching.value = true
  try {
    await player.replayWithQuality()
  } catch (error) {
    setQualityForSource(source, previous)
    const message = error instanceof Error ? error.message : String(error)
    toast.error(message)
  } finally {
    qualitySwitching.value = false
  }
}

type SettingsSectionId =
  | 'sync_accounts'
  | 'sources_accounts'
  | 'appearance'
  | 'playback'
  | 'storage'
  | 'listen_together'
  | 'about'

const SETTINGS_UI_STATE_KEY = 'mov:settings-ui-state'
const SETTINGS_SECTION_IDS: SettingsSectionId[] = [
  'sync_accounts', 'sources_accounts', 'appearance', 'playback', 'storage', 'listen_together', 'about',
]

function normalizeSettingsSectionId(raw?: string): SettingsSectionId | undefined {
  if (!raw) return undefined
  if (SETTINGS_SECTION_IDS.includes(raw as SettingsSectionId)) return raw as SettingsSectionId
  switch (raw) {
    case 'accounts':
    case 'backup':
      return 'sync_accounts'
    case 'personalization':
    case 'language':
    case 'motion':
    case 'lyrics':
      return 'appearance'
    case 'quality':
      return 'playback'
    case 'network':
      return 'storage'
    default:
      return undefined
  }
}

type SettingsUiState = {
  activeSection?: SettingsSectionId
  expandedSections?: string[]
  visitedSections?: string[]
  scrollPositions?: Record<string, number>
}

function readSettingsUiState(): SettingsUiState {
  try {
    const parsed = JSON.parse(localStorage.getItem(SETTINGS_UI_STATE_KEY) || '{}') as SettingsUiState
    const activeSection = normalizeSettingsSectionId(parsed.activeSection)
    return activeSection ? { ...parsed, activeSection } : {}
  } catch {
    return {}
  }
}

const savedSettingsUiState = readSettingsUiState()
const expandedSections = ref<Set<string>>(
  new Set(savedSettingsUiState.expandedSections || []),
)
const visitedSettingsSections = ref<Set<string>>(
  new Set(savedSettingsUiState.visitedSections || ['sync_accounts']),
)
const initialQuerySection = normalizeSettingsSectionId(
  typeof route.query.section === 'string' ? route.query.section : undefined,
)
const activeSettingsSection = ref<SettingsSectionId>(
  initialQuerySection || savedSettingsUiState.activeSection || 'sync_accounts',
)

watch(
  () => route.query.section,
  (raw) => {
    const target = normalizeSettingsSectionId(typeof raw === 'string' ? raw : undefined)
    if (target) selectSettingsSection(target)
  },
)
const sectionScrollPositions = ref<Record<string, number>>(savedSettingsUiState.scrollPositions || {})
const settingsContentRef = ref<HTMLElement | null>(null)

function persistSettingsUiState() {
  try {
    localStorage.setItem(SETTINGS_UI_STATE_KEY, JSON.stringify({
      activeSection: activeSettingsSection.value,
      expandedSections: Array.from(expandedSections.value),
      visitedSections: Array.from(visitedSettingsSections.value),
      scrollPositions: sectionScrollPositions.value,
    }))
  } catch {
    // UI 状态保存失败不影响设置项
  }
}

function rememberSettingsScrollPosition() {
  const container = settingsContentRef.value
  if (!container) return
  sectionScrollPositions.value = {
    ...sectionScrollPositions.value,
    [activeSettingsSection.value]: container.scrollTop,
  }
}

async function restoreSettingsScrollPosition(section: SettingsSectionId) {
  await nextTick()
  const container = settingsContentRef.value
  if (!container) return
  container.scrollTo({
    top: Math.max(0, sectionScrollPositions.value[section] || 0),
    behavior: 'auto',
  })
}

const hasActiveAltSync = computed(
  () => syncStore.github.configured || (syncStore.webdav.configured && !syncStore.isMovCloudConnected),
)

const settingsSections = computed<{ id: SettingsSectionId; label: string; icon: string; badge?: string }[]>(() => [
  { id: 'sync_accounts', label: t('settings.sec_sync_accounts'), icon: 'cloud_done' },
  { id: 'sources_accounts', label: t('settings.sec_sources_accounts'), icon: 'tune' },
  { id: 'appearance', label: t('settings.sec_appearance'), icon: 'palette' },
  { id: 'playback', label: t('settings.sec_playback'), icon: 'headphones' },
  { id: 'storage', label: t('settings.sec_storage'), icon: 'storage' },
  { id: 'listen_together', label: t('listen_together.title_short'), icon: 'group', badge: t('settings.experimental_badge') },
  { id: 'about', label: t('settings.about'), icon: 'info' },
])

function selectSettingsSection(id: SettingsSectionId) {
  if (id === activeSettingsSection.value) return
  rememberSettingsScrollPosition()
  activeSettingsSection.value = id
  if (!visitedSettingsSections.value.has(id)) {
    const defaults: Record<SettingsSectionId, string[]> = {
      sync_accounts: hasActiveAltSync.value ? ['alt_sync'] : [],
      sources_accounts: [],
      appearance: [],
      playback: [],
      storage: [],
      listen_together: ['listen_together'],
      about: [],
    }
    expandedSections.value = new Set([...expandedSections.value, ...defaults[id]])
    visitedSettingsSections.value = new Set([...visitedSettingsSections.value, id])
  }
  persistSettingsUiState()
  // 滚动位置恢复改由面板过渡的 onPanelEnter 钩子触发（等新面板插入布局后再恢复）
}

// Only show withdrawal on devices that retained a legacy contribution credential.
const legacyYears = ref<number[]>([])
const withdrawing = ref(false)
onMounted(async () => {
  try {
    const years = await invoke<number[]>('mov_legacy_contribution_years')
    if (Array.isArray(years)) legacyYears.value = years
  } catch (error) {
    log.warn('Unable to check local contribution credentials', error)
  }
})

async function withdrawLegacy(year: number) {
  if (withdrawing.value) return
  withdrawing.value = true
  try {
    await invoke('mov_withdraw_contribution', { year })
    legacyYears.value = legacyYears.value.filter(y => y !== year)
    toast.success(t('settings.legacy_withdraw_success'))
  } catch {
    toast.error(t('settings.legacy_withdraw_failed'))
  } finally {
    withdrawing.value = false
  }
}

// 启动时检查登录状态
onMounted(async () => {
  auth.checkStatus()
  await syncStore.loadConfigs()
  if (hasActiveAltSync.value && !expandedSections.value.has('alt_sync')) {
    expandedSections.value = new Set([...expandedSections.value, 'alt_sync'])
  }
  downloadStore.initEvents()
  downloadStore.loadDownloads()
  // 加载构建信息
  loadBuildInfo()
  // 加载默认下载目录
  loadDefaultDownloadDir()
  void restoreSettingsScrollPosition(activeSettingsSection.value)
})

onBeforeUnmount(() => {
  rememberSettingsScrollPosition()
  persistSettingsUiState()
  // 开发者模式 7-tap 计时器兜底清理
  if (tapTimer) clearTimeout(tapTimer)
})

// 网络：绕过代理
async function handleBypassProxyChange(val: boolean) {
  bypassProxy.value = val
  try {
    await invoke('set_bypass_proxy', { bypass: val })
  } catch (e) {
    log.error('Failed to set bypass proxy:', e)
  }
}

// 一起听
const showResetLtIdentityConfirm = ref(false)

function confirmResetLtIdentity() {
  showResetLtIdentityConfirm.value = false
  localStorage.removeItem('neri:lt-uuid')
  toast.success(t('listen_together.identity_reset'))
}

const showConfigExportWarning = ref(false)

async function confirmConfigExport() {
  showConfigExportWarning.value = false
  await syncStore.exportConfig()
}

async function importConfig() {
  await syncStore.importConfig()
}

// 下载管理
const activeDownloadCount = computed(() => downloadStore.downloading.size)
const completedDownloadCount = computed(() => downloadStore.downloads.length)
const activeDownloadTasks = computed(() => downloadStore.activeDownloads)

function formatDownloadSize(bytes?: number): string {
  if (typeof bytes !== 'number') return ''
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

function activeDownloadStatusText(status: string) {
  switch (status) {
    case 'resolving': return t('download.resolving')
    case 'cancelling': return t('download.cancelling')
    case 'cancelled': return t('download.cancelled')
    case 'error': return t('download.download_failed')
    case 'already_exists': return t('download.already_exists')
    default: return t('download.downloading')
  }
}

function activeDownloadProgressText(task: {
  status: string
  progress?: number
  downloadedBytes?: number
  totalBytes?: number
  message?: string
}) {
  if (task.status === 'resolving' || task.status === 'cancelling' || task.status === 'cancelled' || task.status === 'already_exists') {
    return activeDownloadStatusText(task.status)
  }
  if (task.status === 'error') {
    return task.message
      ? `${activeDownloadStatusText(task.status)} · ${task.message}`
      : activeDownloadStatusText(task.status)
  }

  const downloaded = typeof task.downloadedBytes === 'number' ? formatDownloadSize(task.downloadedBytes) : ''
  const total = typeof task.totalBytes === 'number' && task.totalBytes > 0 ? formatDownloadSize(task.totalBytes) : ''
  const percent = typeof task.progress === 'number' ? `${task.progress}%` : ''

  if (downloaded && total && percent) return `${downloaded} / ${total} · ${percent}`
  if (downloaded && total) return `${downloaded} / ${total}`
  if (downloaded && percent) return `${downloaded} · ${percent}`
  return activeDownloadStatusText(task.status)
}

// 下载目录
const defaultDownloadDir = ref('')

async function loadDefaultDownloadDir() {
  try {
    defaultDownloadDir.value = await invoke<string>('get_default_download_dir')
  } catch (e) {
    log.error('Failed to get default download dir:', e)
  }
}

const displayDownloadDir = computed(() => downloadDir.value || defaultDownloadDir.value || '...')

async function selectDownloadDir() {
  try {
    const result = await dialogOpen({ directory: true })
    if (result) {
      const path = typeof result === 'string' ? result : (result as any).path || String(result)
      const validated = await invoke<string>('set_download_dir', { path })
      downloadDir.value = validated
      toast.success(t('settings.download_dir_changed'))
    }
  } catch (e: any) {
    log.error('Failed to set download dir:', e)
    toast.error(t('settings.download_dir_invalid'))
  }
}

function resetDownloadDir() {
  downloadDir.value = ''
}

// 下载文件名格式
const showDownloadTemplateDialog = ref(false)
const pendingTemplate = ref('')

function openDownloadTemplateDialog() {
  pendingTemplate.value = downloadNameTemplate.value || DEFAULT_DOWNLOAD_NAME_TEMPLATE
  showDownloadTemplateDialog.value = true
}

function replaceTemplateToken(template: string, token: string, value: string): string {
  return template.split(token).join(value)
}

const templatePreview = computed(() => {
  let preview = pendingTemplate.value || DEFAULT_DOWNLOAD_NAME_TEMPLATE
  for (const [token, value] of [
    ['{title}', t('settings.download_sample_title')], ['%title%', t('settings.download_sample_title')],
    ['{artist}', t('settings.download_sample_artist')], ['%artist%', t('settings.download_sample_artist')],
    ['{album}', t('settings.download_sample_album')], ['%album%', t('settings.download_sample_album')],
    ['{source}', 'netease'], ['%source%', 'netease'],
  ]) {
    preview = replaceTemplateToken(preview, token, value)
  }
  return preview
})

function applyDownloadTemplate() {
  downloadNameTemplate.value = pendingTemplate.value.trim() || DEFAULT_DOWNLOAD_NAME_TEMPLATE
  showDownloadTemplateDialog.value = false
}

function resetDownloadTemplate() {
  pendingTemplate.value = DEFAULT_DOWNLOAD_NAME_TEMPLATE
  downloadNameTemplate.value = DEFAULT_DOWNLOAD_NAME_TEMPLATE
  showDownloadTemplateDialog.value = false
}

function cancelAllDownloads() {
  downloadStore.cancelAllDownloads()
}

function cancelDownload(trackId: string) {
  downloadStore.cancelDownload(trackId)
}

function goToDownloads() {
  router.push('/downloads')
}

const showStorageManagement = ref(false)
const storageLoading = ref(false)
const storageClearing = ref(false)
const storageSummary = ref<StorageUsageSummary | null>(null)

async function loadStorageUsage() {
  storageLoading.value = true
  try {
    const result = await invoke<StorageUsageSummary>('get_storage_usage', {
      downloadDir: downloadDir.value || null,
    })
    storageSummary.value = mergeBrowserCacheUsage(result)
  } catch (error) {
    log.error('Failed to read storage usage:', error)
    toast.error(t('settings.storage_load_failed'))
  } finally {
    storageLoading.value = false
  }
}

async function openStorageManagement() {
  showStorageManagement.value = true
  await loadStorageUsage()
}

async function clearStorageCache(options: StorageCacheClearOptions) {
  storageClearing.value = true
  try {
    const result = await invoke<{ clearedBytes: number; deletedFiles: number; failedCount: number }>(
      'clear_storage_cache',
      { options },
    )
    clearBrowserCache(options)
    const mb = ((result.clearedBytes || 0) / 1024 / 1024).toFixed(1)
    if (result.failedCount > 0) {
      toast.show(t('settings.storage_cache_partial', { mb, count: result.failedCount }), 'info')
    } else if (result.clearedBytes === 0) {
      toast.show(t('settings.storage_cache_empty'), 'info')
    } else {
      toast.success(t('settings.storage_cache_cleared', { mb }))
    }
    await loadStorageUsage()
  } catch (error) {
    log.error('Failed to clear storage cache:', error)
    toast.error(t('settings.storage_cache_failed'))
  } finally {
    storageClearing.value = false
  }
}

// YouTube 国际化
const intlChecking = ref(false)

async function handleIntlToggle(val: boolean) {
  const prev = internationalizationEnabled.value
  internationalizationEnabled.value = val
  if (val) {
    intlChecking.value = true
    try {
      // 简单连通性检测：尝试调用 YouTube API
      await invoke('get_youtube_audio_url', { videoId: 'dQw4w9WgXcQ' })
    } catch {
      // 失败时回退
      internationalizationEnabled.value = prev
      toast.error(t('settings.intl_check_failed'))
    } finally {
      intlChecking.value = false
    }
  }
}

// 键盘快捷键说明（修饰键按平台自动切换 ⌘ / Ctrl）
const keyboardShortcuts = computed(() =>
  shortcutDescriptors().map((item) => ({
    ...item,
    label: t(`shortcuts.${item.id}`),
  })),
)

const trackClickModeOptions = computed(() => [
  { value: 'double' as const, label: t('settings.track_click_double') },
  { value: 'single' as const, label: t('settings.track_click_single') },
])

// 封面样式选项
const coverStyleOptions = computed(() => [
  { value: 'disc', label: t('settings.cover_style_disc') },
  { value: 'card', label: t('settings.cover_style_card') },
])

// 封面比例选项
const coverAspectOptions = computed(() => [
  { value: 'square' as const, label: t('settings.cover_aspect_square') },
  { value: 'platform' as const, label: t('settings.cover_aspect_platform') },
])

// 背景图片选择
async function selectBackgroundImage() {
  try {
    const result = await dialogOpen({
      multiple: false,
      filters: [{ name: 'Images', extensions: ['png', 'jpg', 'jpeg', 'webp', 'bmp'] }],
    })
    if (result) {
      backgroundImageUri.value = typeof result === 'string' ? result : (result as any).path || String(result)
    }
  } catch (e) {
    log.error('Failed to select image:', e)
  }
}

function clearBackgroundImage() {
  backgroundImageUri.value = ''
}

// 开发者模式：7-tap 解锁
const versionTapCount = ref(0)
let tapTimer: ReturnType<typeof setTimeout> | null = null

function handleVersionTap() {
  toggleSection('about')
  if (devModeEnabled.value) return // 已解锁
  versionTapCount.value++
  if (tapTimer) clearTimeout(tapTimer)
  tapTimer = setTimeout(() => { versionTapCount.value = 0 }, 3000)

  const remaining = 7 - versionTapCount.value
  if (remaining <= 0) {
    devModeEnabled.value = true
    versionTapCount.value = 0
    toast.success(t('settings.dev_mode_toast'))
  } else if (remaining <= 3) {
    toast.success(t('settings.dev_mode_tap_hint', { count: remaining }))
  }
}

// 构建信息
interface BuildInfo {
  app_version: string
  build_uuid: string
  build_timestamp: string
  version: string
}

const buildInfo = ref<BuildInfo | null>(null)

async function loadBuildInfo() {
  try {
    buildInfo.value = await invoke('get_build_info')
  } catch (e) {
    log.error('Failed to load build info:', e)
  }
}

async function copyBuildValue(value: string | undefined | null, event?: Event) {
  event?.stopPropagation()
  const text = value?.trim()
  if (!text) return
  try {
    await writeText(text)
    toast.success(t('settings.build_info_copied'))
  } catch (e) {
    log.error('Failed to copy build info:', e)
    toast.error(t('settings.build_info_copy_failed'))
  }
}

// GitHub 同步引导（对齐 Android）
const showGitHubDialog = ref(false)
const githubPhase = ref<1 | 2>(1) // 当前步骤：1=token 验证，2=仓库选择
const githubToken = ref('')
const githubUsername = ref('')
const githubIsValidating = ref(false)
const githubRepoMode = ref<'create' | 'existing'>('create')
const githubNewRepoName = ref('mov-backup')
const githubExistingRepo = ref('') // owner/repo 格式
const githubIsSettingRepo = ref(false)
const GITHUB_TOKEN_URL = 'https://github.com/settings/tokens/new?scopes=repo&description=Mov%20Backup'
const PROJECT_REPOSITORY_URL = 'https://github.com/restinnotes/Mov'

function openGitHubSetup() {
  githubPhase.value = 1
  githubToken.value = ''
  githubUsername.value = ''
  githubRepoMode.value = 'create'
  githubNewRepoName.value = 'mov-backup'
  githubExistingRepo.value = ''
  syncStore.dialogError = null
  showGitHubDialog.value = true
}

async function githubValidateToken() {
  if (!githubToken.value.trim()) return
  githubIsValidating.value = true
  syncStore.dialogError = null
  const username = await syncStore.validateGitHubToken(githubToken.value)
  githubIsValidating.value = false
  if (username) {
    githubUsername.value = username
    githubPhase.value = 2
  }
}

async function githubFinishSetup() {
  githubIsSettingRepo.value = true
  syncStore.dialogError = null
  let ok = false
  if (githubRepoMode.value === 'create') {
    ok = await syncStore.createGitHubRepo(githubNewRepoName.value || 'mov-backup')
  } else {
    // 解析 owner/repo 格式
    const parts = githubExistingRepo.value.split('/')
    if (parts.length === 2 && parts[0] && parts[1]) {
      ok = await syncStore.useExistingGitHubRepo(parts[0], parts[1])
    } else {
      syncStore.dialogError = t('settings.github_repo_format_hint')
    }
  }
  githubIsSettingRepo.value = false
  if (ok) showGitHubDialog.value = false
}

async function openExternalUrl(url: string) {
  try {
    await openUrl(url)
  } catch (error) {
    log.error('Failed to open external URL', error)
    toast.error(t('settings.open_external_link_failed'))
  }
}

async function openGitHubTokenPage() {
  await openExternalUrl(GITHUB_TOKEN_URL)
}

// 只在本机生成和展示恢复码。加密密钥由 Rust 存入系统凭据库。
function makeCode() {
  return Array.from(crypto.getRandomValues(new Uint8Array(32)), n => n.toString(16).padStart(2, '0')).join('').match(/.{8}/g)!.join('-')
}
const newCode = ref('')
const savedCode = ref(false)
const registerEncrypted = ref(true)
const keyMode = ref<'create' | 'restore' | 'view' | 'upgrade' | null>(null)
const recovery = ref('')
const upgradePassword = ref('')
async function copyRecoveryCode(code: string) {
  if (!code) return
  try {
    await writeText(code)
    toast.success(t('settings.recovery_copied'))
  } catch {
    try {
      await navigator.clipboard.writeText(code)
      toast.success(t('settings.recovery_copied'))
    } catch {
      toast.error(t('settings.recovery_copy_failed'))
    }
  }
}
async function showKey(mode: 'create' | 'restore' | 'view' | 'upgrade') {
  savedCode.value = false
  upgradePassword.value = ''
  if (mode === 'view') {
    const code = await syncStore.exportRecoveryCode()
    if (!code) return
    recovery.value = code
    keyMode.value = 'view'
    return
  }
  keyMode.value = mode
  recovery.value = mode === 'create' ? makeCode() : ''
}
function closeKey() {
  keyMode.value = null
  recovery.value = ''
  upgradePassword.value = ''
}
async function applyKey() {
  if (keyMode.value === 'view') {
    closeKey()
    return
  }
  if (keyMode.value === 'upgrade') {
    if (!upgradePassword.value) return
    if (await syncStore.upgradeE2ee(upgradePassword.value)) closeKey()
    return
  }
  if (keyMode.value === 'create' && !savedCode.value) return
  if (await syncStore.setKey(recovery.value, keyMode.value === 'create')) closeKey()
}
watch(() => syncStore.webdav.username, closeKey)
const showMovCloudDialog = ref(false)
const MovManual = defineAsyncComponent(() => import('@/components/mov/MovManual.vue'))
const manualPage = ref<'guide' | 'privacy' | null>(null)
watch(() => route.hash, hash => {
  if (hash !== '#guide' || route.name !== 'settings') return
  manualPage.value = 'guide'
  // Consume the intent so Help works again after the reader is closed.
  void router.replace({ path: route.path, query: route.query })
}, { immediate: true })
const movCloudMode = ref<'login' | 'register'>('login')
const movCloudUsername = ref('')
const movCloudPassword = ref('')
const movCloudPasswordConfirm = ref('')
const movCloudSubmitting = ref(false)

function openMovCloudDialog(mode: 'login' | 'register' = 'login') {
  syncStore.dialogError = null
  movCloudMode.value = mode
  movCloudUsername.value = ''
  movCloudPassword.value = ''
  movCloudPasswordConfirm.value = ''
  movCloudSyncLibrary.value = true
  movCloudSyncPlatforms.value = true
  showMovCloudDialog.value = true
}

const movCloudSyncLibrary = ref(true)
const movCloudSyncPlatforms = ref(true)

async function submitMovCloudAuth() {
  const u = movCloudUsername.value.trim()
  const p = movCloudPassword.value
  const minLen = movCloudMode.value === 'register' ? 8 : 6
  if (!u || p.length < minLen || movCloudSubmitting.value) return
  if (movCloudMode.value === 'register' && p !== movCloudPasswordConfirm.value) {
    syncStore.dialogError = t('settings.mov_cloud_password_mismatch')
    return
  }
  movCloudSubmitting.value = true
  const ok = await syncStore.movCloudAuth(
    movCloudMode.value,
    u,
    p,
    movCloudSyncLibrary.value,
    undefined,
    {
      autoSync: movCloudSyncLibrary.value,
      syncPlatformCreds: movCloudSyncPlatforms.value,
      encrypt: true,
    },
  )
  movCloudSubmitting.value = false
  if (ok) {
    showMovCloudDialog.value = false
    movCloudPassword.value = ''
    movCloudPasswordConfirm.value = ''
    if (syncStore.webdav.vault === 'locked') {
      void showKey('restore')
    }
  }
}

// WebDAV 同步对话框状态 + 常用服务一键预设（降低普通用户配置门槛）
const showWebDavDialog = ref(false)
const webdavUrl = ref('')
const webdavUsername = ref('')
const webdavPassword = ref('')
const webdavBasePath = ref('')
const webdavConfiguring = ref(false)
const webdavPreset = ref<'jianguoyun' | 'alist' | 'custom'>('jianguoyun')

const WEBDAV_PRESETS = computed(() => [
  {
    key: 'jianguoyun' as const,
    label: t('settings.webdav_preset_jianguoyun'),
    url: 'https://dav.jianguoyun.com/dav',
    basePath: 'Mov',
    usernamePlaceholder: t('settings.webdav_preset_jianguoyun_user'),
    passwordPlaceholder: t('settings.webdav_preset_jianguoyun_pass'),
    tip: t('settings.webdav_preset_jianguoyun_tip'),
  },
  {
    key: 'alist' as const,
    label: 'Alist / OpenList',
    url: 'https://your-alist-domain/dav',
    basePath: 'Mov',
    usernamePlaceholder: t('settings.webdav_preset_alist_user'),
    passwordPlaceholder: t('settings.webdav_preset_alist_pass'),
    tip: t('settings.webdav_preset_alist_tip'),
  },
  {
    key: 'custom' as const,
    label: t('settings.webdav_preset_custom'),
    url: '',
    basePath: 'Mov',
    usernamePlaceholder: t('settings.webdav_username'),
    passwordPlaceholder: t('settings.webdav_password'),
    tip: t('settings.webdav_preset_custom_tip'),
  },
])

const activeWebDavPreset = computed(
  () => WEBDAV_PRESETS.value.find(p => p.key === webdavPreset.value) || WEBDAV_PRESETS.value[0],
)

function applyWebDavPreset(key: 'jianguoyun' | 'alist' | 'custom') {
  webdavPreset.value = key
  const preset = WEBDAV_PRESETS.value.find(p => p.key === key)
  if (!preset) return
  if (preset.url) webdavUrl.value = preset.url
  webdavBasePath.value = preset.basePath
}

function openWebDavDialog() {
  syncStore.dialogError = null
  if (syncStore.webdav.configured && !syncStore.isMovCloudConnected) {
    webdavUrl.value = syncStore.webdav.serverUrl || ''
    webdavUsername.value = syncStore.webdav.username || ''
    webdavBasePath.value = syncStore.webdav.basePath || ''
    webdavPassword.value = ''
    if (webdavUrl.value.includes('jianguoyun.com')) webdavPreset.value = 'jianguoyun'
    else if (webdavUrl.value.includes('/dav')) webdavPreset.value = 'alist'
    else webdavPreset.value = 'custom'
  } else {
    webdavUsername.value = ''
    webdavPassword.value = ''
    applyWebDavPreset('jianguoyun')
  }
  showWebDavDialog.value = true
}

async function configureWebDav() {
  if (!webdavUrl.value.trim() || !webdavUsername.value.trim()) return
  webdavConfiguring.value = true
  const ok = await syncStore.configureWebDav(
    webdavUrl.value, webdavUsername.value, webdavPassword.value, webdavBasePath.value || undefined,
  )
  webdavConfiguring.value = false
  if (ok) {
    showWebDavDialog.value = false
    webdavUrl.value = ''
    webdavUsername.value = ''
    webdavPassword.value = ''
    webdavBasePath.value = ''
  }
}

function formatSyncTime(ms: number): string {
  return formatRelativeSyncTime(ms)
}

const qqId = ref('')
const qqInput = ref('')
const qqBusy = ref(false)
const qqFailed = ref(false)
const qqImporting = ref(false)
async function qqAccount(action: 'login' | 'logout' | 'import' | 'status') {
  if (qqBusy.value) return
  qqBusy.value = true
  qqFailed.value = false
  try {
    qqId.value = action === 'login'
      ? await invoke<string>('login_qq')
      : await invoke<string>('qq_account', { action, input: action === 'import' ? qqInput.value : null })
    qqInput.value = ''
    qqImporting.value = false
  } catch {
    qqFailed.value = true
  } finally {
    qqBusy.value = false
  }
}
onMounted(() => void qqAccount('status'))

// 启用的音源
const sourceToggleItems = computed(() => [
  { key: 'bilibili' as const, label: t('source.bilibili_short'), checked: bilibiliEnabled.value },
  { key: 'netease' as const, label: t('source.netease'), checked: neteaseEnabled.value },
  { key: 'qq' as const, label: t('qq.source'), checked: qqEnabled.value },
  { key: 'youtube' as const, label: 'YouTube', checked: youtubeEnabled.value },
])

function toggleAudioSource(key: 'bilibili' | 'netease' | 'qq' | 'youtube', next: boolean) {
  if (!settings.setSourceEnabled(key, next)) {
    toast.show(t('settings.keep_one_source'), 'info')
  }
}

// 平台账号配置（YouTube 移入下方高级选项，公开搜索与播放无需登录）
const platformAccounts = computed(() => [
  { key: 'netease', label: t('settings.netease_account'), iconSvg: '/icons/ic_netease.svg', auth: auth.netease, login: auth.loginNetease },
  { key: 'bilibili', label: t('settings.bilibili_account'), iconSvg: '/icons/ic_bilibili.svg', auth: auth.bilibili, login: auth.loginBilibili },
].filter(item => settings.isSourceEnabled(item.key)))
const showAdvancedYouTubeAccount = ref(false)
watch(() => auth.youtube.loggedIn, (loggedIn) => {
  if (loggedIn) showAdvancedYouTubeAccount.value = true
}, { immediate: true })

// 退出登录确认对话框
const showLogoutConfirm = ref(false)
const logoutTargetKey = ref('')
const logoutTargetLabel = ref('')

function requestLogout(key: string, label: string) {
  logoutTargetKey.value = key
  logoutTargetLabel.value = label
  showLogoutConfirm.value = true
}

async function confirmLogout() {
  showLogoutConfirm.value = false
  await auth.logout(logoutTargetKey.value)
}

// 清除 GitHub 配置确认
const showClearGitHubConfirm = ref(false)
async function confirmClearGitHub() {
  showClearGitHubConfirm.value = false
  await syncStore.disconnectGitHub()
}

// 切换省流模式前确认，避免用户误解已有云端文件格式
const showDataSaverConfirm = ref(false)
const pendingDataSaverValue = ref<boolean | null>(null)

function requestDataSaverChange(event: Event) {
  const target = event.target as HTMLInputElement | null
  if (!target || target.checked === syncStore.github.dataSaver) return
  pendingDataSaverValue.value = target.checked
  showDataSaverConfirm.value = true
}

function cancelDataSaverChange() {
  pendingDataSaverValue.value = null
  showDataSaverConfirm.value = false
}

function confirmDataSaverChange() {
  if (pendingDataSaverValue.value !== null) {
    syncStore.github.dataSaver = pendingDataSaverValue.value
  }
  cancelDataSaverChange()
}
</script>

<template>
  <div class="settings-view">
    <MovManual v-if="manualPage" :start="manualPage" @close="manualPage = null" @external="openExternalUrl" />
    <header class="mov-page-head">
      <h1 class="mov-page-title">{{ t('settings.title') }}</h1>
    </header>
    <nav class="settings-nav mov-scroll" :aria-label="t('settings.title')">
      <button
        v-for="item in settingsSections"
        :key="item.id"
        class="settings-nav-item"
        type="button"
        :aria-current="activeSettingsSection === item.id ? 'page' : undefined"
        @click="selectSettingsSection(item.id)"
      >
        <span class="material-symbols-rounded" aria-hidden="true">{{ item.icon }}</span>
        <span class="settings-nav-label">{{ item.label }}</span>
        <span v-if="item.badge" class="settings-nav-badge">{{ item.badge }}</span>
      </button>
    </nav>

    <div ref="settingsContentRef" class="settings-content-scroll mov-scroll">
      <Transition name="settings-panel" mode="out-in" @enter="onPanelEnter">
        <div :key="activeSettingsSection" class="settings-panels">

        <!-- 1. 账号与云同步（默认首页：先 Mov. 云同步，再音乐平台账号，最后折叠备选同步与备份） -->
        <div v-show="activeSettingsSection === 'sync_accounts'" class="settings-section-panel">
          <div class="section-label">
            <span class="material-symbols-rounded" style="font-size: 18px">cloud_done</span>
            <span>{{ t('settings.mov_cloud_title') }}</span>
            <span class="section-badge recommended">{{ t('settings.recommended_badge') }}</span>
          </div>
          <p class="settings-section-intro">{{ t('settings.mov_cloud_intro') }}</p>

          <div
            class="setting-card mov-cloud-card"
            :class="{ connected: syncStore.isMovCloudConnected }"
            style="cursor: pointer"
            @click="syncStore.isMovCloudConnected ? syncStore.syncWebDav() : openMovCloudDialog('login')"
          >
            <div class="setting-icon-wrap accent"><span class="material-symbols-rounded">cloud_done</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.mov_cloud_account') }}</div>
              <div class="setting-desc">
                <template v-if="syncStore.isMovCloudConnected">
                  {{ t('settings.mov_cloud_signed_in', { name: syncStore.webdav.username || t('settings.mov_cloud_account_default') }) }}
                  <span v-if="syncStore.webdav.lastSyncTime" :title="formatExactSyncTime(syncStore.webdav.lastSyncTime)">{{ t('settings.mov_cloud_last_sync_suffix', { time: formatSyncTime(syncStore.webdav.lastSyncTime) }) }}</span>
                  <span v-else>{{ t('settings.mov_cloud_never_synced_suffix') }}</span>
                </template>
                <template v-else>{{ t('settings.mov_cloud_guest_desc') }}</template>
              </div>
              <div class="account-status" role="status" :class="{
                connected: syncStore.isMovCloudConnected,
                failed: !syncStore.cloudSyncing && (syncStore.cloudFailure || syncStore.webdav.vault === 'locked')
              }">
                <span class="account-status-dot"></span>
                <template v-if="!syncStore.isMovCloudConnected">{{ t('settings.mov_cloud_not_signed_in') }}</template>
                <template v-else-if="syncStore.cloudSyncing">{{ t('settings.mov_cloud_syncing') }}</template>
                <template v-else-if="syncStore.webdav.vault === 'locked'">{{ t('settings.mov_cloud_locked') }}</template>
                <template v-else-if="syncStore.cloudFailure">
                  {{ t('settings.mov_cloud_failed', { time: formatSyncTime(syncStore.cloudFailure.time), hint: syncStore.cloudFailure.hint }) }}{{ syncStore.pending ? t('settings.mov_cloud_retry_later') : '' }}
                </template>
                <template v-else>{{ syncStore.webdav.autoSync ? t('settings.mov_cloud_auto_on') : t('settings.mov_cloud_manual_only') }}</template>
              </div>
            </div>
            <span v-if="syncStore.cloudSyncing && syncStore.isMovCloudConnected" class="material-symbols-rounded spinning" style="font-size: 20px">progress_activity</span>
            <template v-else-if="syncStore.isMovCloudConnected">
              <button class="m3-chip sm" type="button" :disabled="syncStore.isSyncing || syncStore.webdav.vault === 'locked'" @click.stop="syncStore.syncWebDav()">{{ syncStore.cloudFailure ? t('settings.retry') : t('settings.sync_now') }}</button>
              <button class="account-logout-btn" type="button" @click.stop="syncStore.movCloudLogout()">
                <span class="material-symbols-rounded" style="font-size: 16px">logout</span>
                {{ t('settings.sign_out') }}
              </button>
            </template>
            <template v-else>
              <button class="account-login-btn" type="button" @click.stop="openMovCloudDialog('login')">{{ t('settings.login_or_register') }}</button>
            </template>
          </div>

          <div v-if="syncStore.isMovCloudConnected" class="setting-card sub-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">sync</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.auto_sync') }}</div>
              <div class="setting-desc">{{ t('settings.auto_sync_desc') }}</div>
            </div>
            <label class="m3-switch"><input type="checkbox" v-model="syncStore.webdav.autoSync" /><span class="track"><span class="thumb"><span v-if="syncStore.webdav.autoSync" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
          </div>

          <template v-if="syncStore.isMovCloudConnected">
            <div class="setting-card sub-card">
              <div class="setting-icon-wrap"><span class="material-symbols-rounded">devices</span></div>
              <div class="setting-info">
                <div class="setting-title">{{ t('settings.handoff_title') }}</div>
                <div class="setting-desc">{{ t('settings.handoff_desc') }}</div>
              </div>
              <label class="m3-switch"><input type="checkbox" :checked="syncStore.webdav.handoff" @change="syncStore.setHandoff(($event.target as HTMLInputElement).checked)" /><span class="track"><span class="thumb"></span></span></label>
            </div>
            <!-- 高级与安全（默认折叠：端到端加密、恢复码、平台授权同步、已登录设备、同步频率） -->
            <div class="section-label clickable" style="margin-top: 12px" @click="toggleSection('mov_advanced')">
              <span class="material-symbols-rounded" style="font-size: 18px">shield</span>
              <span>{{ t('settings.advanced_security') }}</span>
              <span class="material-symbols-rounded section-arrow" :class="{ expanded: isExpanded('mov_advanced') }">expand_more</span>
            </div>
            <p v-if="!isExpanded('mov_advanced')" class="settings-section-intro">
              {{ t('settings.advanced_security_intro') }}
            </p>
            <Transition @enter="onExpandEnter" @after-enter="onExpandAfterEnter" @leave="onExpandLeave" @after-leave="onExpandAfterLeave"><div v-if="isExpanded('mov_advanced')">
              <MovAccountBindingSection
                @request-upgrade="showKey('upgrade')"
                @request-unlock="showKey('restore')"
                @request-view-recovery="showKey('view')"
              />
              <div class="setting-card sub-card sync-frequency-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">timer</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.sync_frequency') }}</div>
                  <div class="setting-desc">{{ t('settings.sync_frequency_desc') }}</div>
                  <div class="chip-wrap">
                    <button
                      v-for="option in syncFrequencyOptions"
                      :key="option.value"
                      class="m3-chip sm"
                      :class="{ active: syncStore.syncFrequency === option.value }"
                      type="button"
                      @click="syncStore.syncFrequency = option.value"
                    >{{ option.label }}</button>
                  </div>
                </div>
              </div>
            </div></Transition>
          </template>
          <div v-for="year in legacyYears" :key="year" class="setting-card sub-card">
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.legacy_summary_title', { year }) }}</div>
              <div class="setting-desc">{{ t('settings.legacy_summary_desc') }}</div>
            </div>
            <button class="m3-chip sm" :disabled="withdrawing" @click="withdrawLegacy(year)">{{ t('settings.withdraw') }}</button>
          </div>

          <div v-if="!syncStore.isMovCloudConnected && hasActiveAltSync" class="setting-card sub-card sync-frequency-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">timer</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.sync_frequency') }}</div>
              <div class="setting-desc">{{ t('settings.sync_frequency_desc') }}</div>
              <div class="chip-wrap">
                <button
                  v-for="option in syncFrequencyOptions"
                  :key="option.value"
                  class="m3-chip sm"
                  :class="{ active: syncStore.syncFrequency === option.value }"
                  type="button"
                  @click="syncStore.syncFrequency = option.value"
                >{{ option.label }}</button>
              </div>
            </div>
          </div>

          <!-- 备选同步方式与本地备份（高级，默认折叠，GitHub/WebDAV 降级置于此） -->
          <div class="section-label clickable" @click="toggleSection('alt_sync')">
            <span class="material-symbols-rounded" style="font-size: 18px">backup</span>
            <span>{{ t('settings.alt_sync_title') }}</span>
            <span class="section-badge">{{ t('settings.alternative_badge') }}</span>
            <span class="material-symbols-rounded section-arrow" :class="{ expanded: isExpanded('alt_sync') }">expand_more</span>
          </div>
          <p v-if="!isExpanded('alt_sync')" class="settings-section-intro">
            {{ t('settings.alt_sync_intro') }}
          </p>

          <Transition @enter="onExpandEnter" @after-enter="onExpandAfterEnter" @leave="onExpandLeave" @after-leave="onExpandAfterLeave"><div v-if="isExpanded('alt_sync')">
            <!-- 自定义 WebDAV -->
            <div class="setting-card" style="cursor: pointer" @click="(syncStore.webdav.configured && !syncStore.isMovCloudConnected) ? syncStore.syncWebDav() : openWebDavDialog()">
              <div class="setting-icon-wrap"><span class="material-symbols-rounded">dns</span></div>
              <div class="setting-info">
                <div class="setting-title">{{ t('settings.custom_webdav_title') }}</div>
                <div class="setting-desc">
                  <template v-if="syncStore.webdav.configured && !syncStore.isMovCloudConnected">
                    {{ syncStore.webdav.serverUrl }}
                    <span v-if="syncStore.webdav.lastSyncTime"> · {{ formatSyncTime(syncStore.webdav.lastSyncTime) }}</span>
                  </template>
                  <template v-else-if="syncStore.isMovCloudConnected">{{ t('settings.custom_webdav_using_cloud') }}</template>
                  <template v-else>{{ t('settings.webdav_sync_desc') }}</template>
                </div>
              </div>
              <span v-if="syncStore.isSyncing && !syncStore.isMovCloudConnected" class="material-symbols-rounded spinning" style="font-size: 20px">progress_activity</span>
              <template v-else-if="syncStore.webdav.configured && !syncStore.isMovCloudConnected">
                <button class="sync-disconnect-btn" :title="t('settings.edit_webdav')" @click.stop="openWebDavDialog()">
                  <span class="material-symbols-rounded" style="font-size: 18px">edit</span>
                </button>
                <button class="sync-disconnect-btn" :title="t('settings.disconnect_webdav')" @click.stop="syncStore.disconnectWebDav()">
                  <span class="material-symbols-rounded" style="font-size: 18px">link_off</span>
                </button>
              </template>
              <span v-else class="material-symbols-rounded" style="font-size: 20px; opacity: 0.3">chevron_right</span>
            </div>

            <div v-if="syncStore.webdav.configured && !syncStore.isMovCloudConnected" class="setting-card sub-card">
              <div class="setting-icon-wrap"><span class="material-symbols-rounded">sync</span></div>
              <div class="setting-info">
                <div class="setting-title">{{ t('settings.auto_sync') }}</div>
                <div class="setting-desc">{{ t('settings.auto_sync_desc') }}</div>
              </div>
              <label class="m3-switch"><input type="checkbox" v-model="syncStore.webdav.autoSync" /><span class="track"><span class="thumb"><span v-if="syncStore.webdav.autoSync" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
            </div>

            <!-- GitHub 同步（备选） -->
            <template v-if="!syncStore.github.configured">
              <div class="setting-card" style="cursor: pointer" @click="openGitHubSetup">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">cloud_sync</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.github_sync_alt') }}</div>
                  <div class="setting-desc">{{ t('settings.github_sync_dev_desc') }}</div>
                </div>
                <span class="material-symbols-rounded" style="font-size: 20px; opacity: 0.3">chevron_right</span>
              </div>
            </template>
            <template v-else>
              <div class="setting-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">cloud_sync</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.github_sync') }}</div>
                  <div class="setting-desc">{{ syncStore.github.owner }}/{{ syncStore.github.repo }}</div>
                </div>
                <span class="sync-status-pill configured">{{ t('settings.sync_configured') }}</span>
              </div>

              <div class="setting-card sub-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">sync</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.auto_sync') }}</div>
                  <div class="setting-desc">{{ t('settings.auto_sync_desc') }}</div>
                </div>
                <label class="m3-switch"><input type="checkbox" v-model="syncStore.github.autoSync" /><span class="track"><span class="thumb"><span v-if="syncStore.github.autoSync" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
              </div>

              <div class="setting-card sub-card" style="cursor: pointer" @click="syncStore.syncGitHub()">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">cloud_upload</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.sync_now') }}</div>
                  <div class="setting-desc">
                    <template v-if="syncStore.github.lastSyncTime">{{ t('settings.last_sync', { time: formatSyncTime(syncStore.github.lastSyncTime) }) }}</template>
                    <template v-else>{{ t('settings.not_synced') }}</template>
                  </div>
                </div>
                <span v-if="syncStore.isSyncing" class="material-symbols-rounded spinning" style="font-size: 20px">progress_activity</span>
                <span v-else class="sync-action-label">{{ t('settings.sync_action') }}</span>
              </div>

              <div class="setting-card sub-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">download</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.data_saver') }}</div>
                  <div class="setting-desc">{{ t('settings.data_saver_desc') }}</div>
                </div>
                <label class="m3-switch"><input type="checkbox" :checked="syncStore.github.dataSaver" @change="requestDataSaverChange" /><span class="track"><span class="thumb"><span v-if="syncStore.github.dataSaver" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
              </div>

              <div class="setting-card sub-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">error</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.silent_failures') }}</div>
                  <div class="setting-desc">{{ t('settings.silent_failures_desc') }}</div>
                </div>
                <label class="m3-switch"><input type="checkbox" v-model="syncStore.github.silentFailures" /><span class="track"><span class="thumb"><span v-if="syncStore.github.silentFailures" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
              </div>

              <div class="setting-card sub-card" style="justify-content: center;">
                <button class="clear-config-btn" @click="showClearGitHubConfirm = true">
                  <span class="material-symbols-rounded" style="font-size: 16px">delete_outline</span>
                  {{ t('settings.clear_config') }}
                </button>
              </div>
            </template>

            <!-- 本地文件导入导出 -->
            <div class="setting-card" style="cursor: pointer" @click="syncStore.exportPlaylists()">
              <div class="setting-icon-wrap"><span class="material-symbols-rounded">upload_file</span></div>
              <div class="setting-info">
                <div class="setting-title">{{ t('settings.export_playlist') }}</div>
                <div class="setting-desc">{{ t('settings.export_playlist_desc') }}</div>
              </div>
              <span class="material-symbols-rounded" style="font-size: 20px; opacity: 0.3">chevron_right</span>
            </div>

            <div class="setting-card" style="cursor: pointer" @click="syncStore.importPlaylists()">
              <div class="setting-icon-wrap"><span class="material-symbols-rounded">download</span></div>
              <div class="setting-info">
                <div class="setting-title">{{ t('settings.import_playlist') }}</div>
                <div class="setting-desc">{{ t('settings.import_playlist_desc') }}</div>
              </div>
              <span class="material-symbols-rounded" style="font-size: 20px; opacity: 0.3">chevron_right</span>
            </div>

            <div class="setting-card" style="cursor: pointer" @click="showConfigExportWarning = true">
              <div class="setting-icon-wrap"><span class="material-symbols-rounded">settings_backup_restore</span></div>
              <div class="setting-info">
                <div class="setting-title">{{ t('settings.export_config') }}</div>
                <div class="setting-desc">{{ t('settings.export_config_desc') }}</div>
              </div>
              <span class="material-symbols-rounded" style="font-size: 20px; opacity: 0.3">chevron_right</span>
            </div>

            <div class="setting-card" style="cursor: pointer" @click="importConfig">
              <div class="setting-icon-wrap"><span class="material-symbols-rounded">restore</span></div>
              <div class="setting-info">
                <div class="setting-title">{{ t('settings.import_config') }}</div>
                <div class="setting-desc">{{ t('settings.import_config_desc') }}</div>
              </div>
              <span class="material-symbols-rounded" style="font-size: 20px; opacity: 0.3">chevron_right</span>
            </div>
            <ClassicalReview />
          </div></Transition>
        </div>

        <!-- 1b. 音源与平台登录（外部音乐平台与本机账号） -->
        <div v-show="activeSettingsSection === 'sources_accounts'" class="settings-section-panel">
          <div class="section-label">
            <span class="material-symbols-rounded" style="font-size: 18px">tune</span>
            <span>{{ t('settings.enabled_sources') }}</span>
          </div>
          <p class="settings-section-intro">{{ t('settings.enabled_sources_desc') }}</p>
          <div class="setting-card">
            <div class="setting-info" style="display: flex; flex-direction: column; gap: 10px; width: 100%;">
              <div
                v-for="src in sourceToggleItems"
                :key="src.key"
                style="display: flex; align-items: center; justify-content: space-between; gap: 12px;"
              >
                <div style="display: flex; align-items: center; gap: 10px;">
                  <MovSourceMark :source="src.key" :size="20" colored />
                  <span class="setting-title" style="margin: 0;">{{ src.label }}</span>
                </div>
                <label class="m3-switch">
                  <input
                    type="checkbox"
                    :checked="src.checked"
                    :disabled="src.checked && settings.enabledSourceCount() <= 1"
                    @change="toggleAudioSource(src.key, ($event.target as HTMLInputElement).checked)"
                  />
                  <span class="track"><span class="thumb"><span v-if="src.checked" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span>
                </label>
              </div>
            </div>
          </div>

          <div class="section-label">
            <span class="material-symbols-rounded" style="font-size: 18px">account_circle</span>
            <span>{{ t('settings.platform_accounts') }}</span>
          </div>
          <p class="settings-section-intro">{{ t('settings.platform_accounts_intro') }}</p>

          <div v-if="qqEnabled" class="setting-card account-card qq-account">
            <div class="setting-icon-wrap"><MovSourceMark source="qq" :size="22" colored /></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('qq.source') }}</div>
              <div class="setting-desc">{{ t('qq.authHint') }}</div>
              <div class="account-status" :class="{ connected: qqId && qqId !== 'expired' }">
                {{ qqId === 'expired' ? t('qq.expired') : qqId ? t('qq.check') + ' ' + qqId : t('qq.guest') }}
              </div>
              <div v-if="qqFailed" role="alert">{{ t('qq.invalid') }}</div>
              <form v-if="qqImporting" @submit.prevent="qqAccount('import')">
                <input v-model="qqInput" type="password" autocomplete="off" :placeholder="t('qq.credential')" :aria-label="t('qq.credential')" />
                <button class="m3-chip sm" :disabled="qqBusy || !qqInput">{{ t('qq.import') }}</button>
                <button type="button" class="m3-chip sm" @click="qqImporting = false; qqInput = ''">{{ t('qq.cancel') }}</button>
              </form>
            </div>
            <div class="qq-actions">
              <button v-if="qqId" class="account-logout-btn" :disabled="qqBusy" @click="qqAccount('logout')">{{ t('qq.logout') }}</button>
              <button v-if="!qqImporting" class="m3-chip sm" :disabled="qqBusy" @click="qqImporting = true">{{ t('qq.import') }}</button>
              <button class="account-login-btn" :disabled="qqBusy" @click="qqAccount('login')">{{ t('qq.login') }}</button>
            </div>
          </div>
          <div
            v-for="account in platformAccounts"
            :key="account.key"
            class="setting-card account-card"
          >
            <div class="setting-icon-wrap">
              <MovSourceMark :source="account.key" :size="22" colored />
            </div>
            <div class="setting-info">
              <div class="setting-title">{{ account.label }}</div>
              <div class="setting-desc" v-if="account.auth.loggedIn">
                {{ t('settings.signed_in_as', { name: account.auth.nickname || '—' }) }}
              </div>
              <div class="setting-desc" v-else-if="auth.loggingIn === account.key">
                {{ t('settings.signing_in') }}
              </div>
              <div class="account-status" :class="{ connected: account.auth.loggedIn }">
                <span class="account-status-dot"></span>
                {{ account.auth.loggedIn ? t('settings.account_connected') : t('settings.account_not_connected') }}
              </div>
            </div>
            <template v-if="account.auth.loggedIn">
              <BilibiliCoverImage
                v-if="account.key === 'bilibili' && account.auth.avatarUrl"
                :src="account.auth.avatarUrl"
                class="account-avatar"
              >
                <span class="material-symbols-rounded account-avatar account-avatar-fallback">account_circle</span>
              </BilibiliCoverImage>
              <img
                v-else-if="account.auth.avatarUrl && !isAvatarLoadFailed(account.key, account.auth.avatarUrl)"
                :src="account.auth.avatarUrl"
                class="account-avatar"
                referrerpolicy="no-referrer"
                @error="handleAvatarError(account.key, account.auth.avatarUrl)"
              />
              <span v-else class="material-symbols-rounded account-avatar account-avatar-fallback">account_circle</span>
              <button class="account-logout-btn" @click="requestLogout(account.key, account.label)">
                <span class="material-symbols-rounded" style="font-size: 16px">logout</span>
                {{ t('settings.sign_out') }}
              </button>
            </template>
            <template v-else>
              <button
                class="account-login-btn"
                :disabled="auth.loggingIn === account.key"
                @click="account.login()"
              >
                <span v-if="auth.loggingIn === account.key" class="material-symbols-rounded spin" style="font-size: 18px">progress_activity</span>
                <span v-else>{{ t('settings.sign_in') }}</span>
              </button>
            </template>
          </div>

          <div v-if="youtubeEnabled" class="setting-card sub-card" style="cursor: pointer" @click="showAdvancedYouTubeAccount = !showAdvancedYouTubeAccount">
            <div class="setting-icon-wrap"><MovSourceMark source="youtube" :size="20" colored /></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.youtube_advanced_title') }}</div>
              <div class="setting-desc">{{ t('settings.youtube_advanced_desc') }}</div>
            </div>
            <span class="material-symbols-rounded">{{ showAdvancedYouTubeAccount ? 'expand_less' : 'expand_more' }}</span>
          </div>

          <div v-if="youtubeEnabled && showAdvancedYouTubeAccount" class="setting-card account-card sub-card">
            <div class="setting-icon-wrap"><MovSourceMark source="youtube" :size="22" colored /></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.youtube_account') }}</div>
              <div class="setting-desc" v-if="auth.youtube.loggedIn">
                {{ t('settings.signed_in_as', { name: auth.youtube.nickname || '—' }) }}
              </div>
              <div class="setting-desc" v-else-if="auth.loggingIn === 'youtube'">
                {{ t('settings.signing_in') }}
              </div>
              <div class="account-status" :class="{ connected: auth.youtube.loggedIn }">
                <span class="account-status-dot"></span>
                {{ auth.youtube.loggedIn ? t('settings.account_connected') : t('settings.account_not_connected') }}
              </div>
            </div>
            <template v-if="auth.youtube.loggedIn">
              <img
                v-if="auth.youtube.avatarUrl && !isAvatarLoadFailed('youtube', auth.youtube.avatarUrl)"
                :src="auth.youtube.avatarUrl"
                class="account-avatar"
                referrerpolicy="no-referrer"
                @error="handleAvatarError('youtube', auth.youtube.avatarUrl)"
              />
              <span v-else class="material-symbols-rounded account-avatar account-avatar-fallback">account_circle</span>
              <button class="account-logout-btn" @click="requestLogout('youtube', t('settings.youtube_account'))">
                <span class="material-symbols-rounded" style="font-size: 16px">logout</span>
                {{ t('settings.sign_out') }}
              </button>
            </template>
            <template v-else>
              <button
                class="account-login-btn"
                :disabled="auth.loggingIn === 'youtube'"
                @click="auth.loginYoutube()"
              >
                <span v-if="auth.loggingIn === 'youtube'" class="material-symbols-rounded spin" style="font-size: 18px">progress_activity</span>
                <span v-else>{{ t('settings.sign_in') }}</span>
              </button>
            </template>
          </div>

          <div v-if="!ClassicalLowPower.enabled" class="setting-card sub-card">
            <div class="setting-icon-wrap"><MovSourceMark source="youtube" :size="20" colored /></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.internationalization') }}</div>
              <div class="setting-desc">
                <template v-if="intlChecking">{{ t('settings.intl_checking') }}</template>
                <template v-else>{{ t('settings.internationalization_desc') }}</template>
              </div>
            </div>
            <label class="m3-switch">
              <input type="checkbox" :checked="internationalizationEnabled" @change="handleIntlToggle(($event.target as HTMLInputElement).checked)" />
              <span class="track"><span class="thumb">
                <span v-if="intlChecking" class="material-symbols-rounded spinning" style="font-size: 14px">progress_activity</span>
                <span v-else-if="internationalizationEnabled" class="material-symbols-rounded" style="font-size: 14px">check</span>
              </span></span>
            </label>
          </div>
        </div>

        <!-- 2. 外观与显示 -->
        <div v-show="activeSettingsSection === 'appearance'" class="settings-section-panel">
          <div class="section-label">
            <span class="material-symbols-rounded" style="font-size: 18px">translate</span>
            <span>{{ t('settings.language_section') }}</span>
          </div>

          <div class="setting-card">
            <div class="setting-icon-wrap accent"><span class="material-symbols-rounded">language</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.ui_language') }}</div>
              <div class="setting-desc">{{ t('settings.ui_language_desc') }}</div>
            </div>
            <div class="chip-row">
              <button
                v-for="opt in uiLanguageOptions"
                :key="opt.value"
                class="m3-chip"
                :class="{ active: locale === opt.value }"
                @click="locale = opt.value"
              >{{ opt.label }}</button>
            </div>
          </div>

          <div v-if="bilibiliEnabled" class="setting-card">
            <div class="setting-icon-wrap"><MovSourceMark source="bilibili" :size="20" colored /></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.bili_translate') }}</div>
              <div class="setting-desc">{{ t('settings.bili_translate_desc') }}</div>
            </div>
            <label class="m3-switch">
              <input type="checkbox" v-model="biliTranslateEnabled" />
              <span class="track"><span class="thumb"><span v-if="biliTranslateEnabled" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span>
            </label>
          </div>

          <div v-if="ClassicalLowPower.enabled" class="setting-card">
            <div class="setting-icon-wrap accent"><span class="material-symbols-rounded">music_note</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.classical_meta_lang') }}</div>
              <div class="setting-desc">{{ t('settings.classical_meta_lang_desc') }}</div>
            </div>
            <div class="chip-row">
              <button
                class="m3-chip"
                :class="{ active: classicalMetadataLanguage === 'zh' }"
                @click="classicalMetadataLanguage = 'zh'"
              >{{ t('settings.lang_chinese') }}</button>
              <button
                class="m3-chip"
                :class="{ active: classicalMetadataLanguage === 'en' }"
                @click="classicalMetadataLanguage = 'en'"
              >{{ t('settings.lang_english') }}</button>
            </div>
          </div>

          <div class="section-label">
            <span class="material-symbols-rounded" style="font-size: 18px">palette</span>
            <span>{{ t('settings.appearance') }}</span>
          </div>

          <div class="setting-card">
            <div class="setting-icon-wrap">
              <span class="material-symbols-rounded filled">dark_mode</span>
            </div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.dark_mode') }}</div>
              <div class="setting-desc">{{ darkModeOptions.find(o => o.value === darkMode)?.label }}</div>
            </div>
            <div class="dark-mode-pills">
              <span
                class="pill-thumb"
                :style="darkModeThumbStyle"
                aria-hidden="true"
              />
              <button
                v-for="opt in darkModeOptions"
                :key="opt.value"
                class="pill"
                :class="{ active: darkMode === opt.value }"
                @click="handleDarkModeSwitch(opt.value as ThemeMode, $event)"
              >
                <span class="material-symbols-rounded" style="font-size: 16px">{{ opt.icon }}</span>
              </button>
            </div>
          </div>

          <div class="setting-card">
            <div class="setting-icon-wrap">
              <span class="material-symbols-rounded filled">format_paint</span>
            </div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.theme_color') }}</div>
              <div class="setting-desc">{{ t('settings.theme_color_static_desc') }}</div>
              <div class="color-row" :style="dynamicColor ? { opacity: 0.4, pointerEvents: 'none' } : undefined">
                <button
                  v-for="c in presetColors" :key="c.key"
                  class="color-dot"
                  :class="{ selected: activeColorKey === c.key }"
                  :style="{ background: c.color }"
                  @click="handleColorSwitch(c.key, $event)"
                >
                  <span v-if="activeColorKey === c.key" class="material-symbols-rounded" :style="{ fontSize: '16px', color: c.onColor }">check</span>
                </button>
              </div>
            </div>
          </div>

          <div class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">colorize</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.dynamic_color') }}</div>
              <div class="setting-desc">{{ t('settings.dynamic_color_desc') }}</div>
            </div>
            <label class="m3-switch"><input type="checkbox" v-model="dynamicColor" /><span class="track"><span class="thumb"><span v-if="dynamicColor" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
          </div>

          <div class="setting-card np-bg-mode-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">wallpaper</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.np_visual_section') }}</div>
              <div class="setting-desc">{{ t('settings.np_visual_section_desc') }}</div>
              <div class="np-bg-mode-list">
                <button
                  v-for="opt in nowPlayingBgModeOptions"
                  :key="opt.value"
                  type="button"
                  class="np-bg-mode-option"
                  :class="{ active: nowPlayingBackgroundMode === opt.value }"
                  @click="settings.setNowPlayingBackgroundMode(opt.value)"
                >
                  <div class="np-bg-mode-option__text">
                    <span class="np-bg-mode-option__title">{{ opt.title }}</span>
                    <span class="np-bg-mode-option__desc">{{ opt.desc }}</span>
                  </div>
                  <span v-if="nowPlayingBackgroundMode === opt.value" class="material-symbols-rounded np-bg-mode-option__check">check_circle</span>
                </button>
              </div>
            </div>
          </div>

          <template v-if="nowPlayingBackgroundMode === 'cover_blur'">
            <div class="setting-card sub-card">
              <div class="setting-info">
                <div class="setting-title">{{ t('settings.blur_amount') }}</div>
                <EditableRangeValue
                  v-model="coverBlurAmount"
                  class="setting-desc"
                  :min="0"
                  :max="500"
                  :step="5"
                  :display-value="coverBlurAmount.toFixed(0)"
                  :aria-label="t('settings.blur_amount')"
                />
              </div>
              <input type="range" class="m3-slider" v-model.number="coverBlurAmount" min="0" max="500" step="5" />
            </div>
            <div class="setting-card sub-card">
              <div class="setting-info">
                <div class="setting-title">{{ t('settings.bg_darken') }}</div>
                <EditableRangeValue
                  v-model="coverBlurDarken"
                  class="setting-desc"
                  :min="0"
                  :max="0.8"
                  :step="0.05"
                  :inputScale="100"
                  :display-value="`${(coverBlurDarken * 100).toFixed(0)}%`"
                  input-suffix="%"
                  :aria-label="t('settings.bg_darken')"
                />
              </div>
              <input type="range" class="m3-slider" v-model.number="coverBlurDarken" min="0" max="0.8" step="0.05" />
            </div>
          </template>

          <div class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">aspect_ratio</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.cover_aspect_mode') }}</div>
              <div class="setting-desc">
                {{ coverAspectMode === 'platform' ? t('settings.cover_aspect_platform_desc') : t('settings.cover_aspect_square_desc') }}
              </div>
            </div>
            <div class="chip-row">
              <button v-for="o in coverAspectOptions" :key="o.value" class="m3-chip" :class="{ active: coverAspectMode === o.value }" @click="coverAspectMode = o.value">{{ o.label }}</button>
            </div>
          </div>

          <div class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">home</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.default_screen') }}</div>
              <div class="setting-desc">{{ defaultScreenOptions.find(o => o.value === defaultScreen)?.label }}</div>
            </div>
            <div class="chip-row">
              <button v-for="o in defaultScreenOptions" :key="o.value" class="m3-chip" :class="{ active: defaultScreen === o.value }" @click="defaultScreen = o.value as any">{{ o.label }}</button>
            </div>
          </div>

          <!-- 更多界面细节、快捷键与背景动效（默认折叠） -->
          <div class="section-label clickable" @click="toggleSection('personal')">
            <span class="material-symbols-rounded" style="font-size: 18px">tune</span>
            <span>{{ t('settings.more_appearance') }}</span>
            <span class="material-symbols-rounded section-arrow" :class="{ expanded: isExpanded('personal') }">expand_more</span>
          </div>

          <Transition @enter="onExpandEnter" @after-enter="onExpandAfterEnter" @leave="onExpandLeave" @after-leave="onExpandAfterLeave"><div v-if="isExpanded('personal')">
            <div class="setting-card shortcut-card">
              <div class="setting-icon-wrap"><span class="material-symbols-rounded">keyboard</span></div>
              <div class="setting-info">
                <div class="setting-title">{{ t('shortcuts.title') }}</div>
                <div class="setting-desc">{{ t('shortcuts.desc') }}</div>
                <ul class="shortcut-list">
                  <li v-for="item in keyboardShortcuts" :key="item.id" class="shortcut-row">
                    <span class="shortcut-label">{{ item.label }}</span>
                    <span class="shortcut-keys">
                      <kbd v-for="key in item.keys" :key="key">{{ key }}</kbd>
                    </span>
                  </li>
                </ul>
              </div>
            </div>

            <template v-if="!ClassicalLowPower.enabled">
              <div class="setting-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">badge</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.cover_badge') }}</div>
                  <div class="setting-desc">{{ t('settings.cover_badge_desc') }}</div>
                </div>
                <label class="m3-switch"><input type="checkbox" v-model="showCoverBadge" /><span class="track"><span class="thumb"><span v-if="showCoverBadge" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
              </div>

              <div class="setting-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">title</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.np_title') }}</div>
                  <div class="setting-desc">{{ t('settings.np_title_desc') }}</div>
                </div>
                <label class="m3-switch"><input type="checkbox" v-model="showNowPlayingTitle" /><span class="track"><span class="thumb"><span v-if="showNowPlayingTitle" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
              </div>

              <div class="setting-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">dock_to_bottom</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.np_toolbar') }}</div>
                  <div class="setting-desc">{{ t('settings.np_toolbar_desc') }}</div>
                </div>
                <label class="m3-switch"><input type="checkbox" v-model="showToolbarDock" /><span class="track"><span class="thumb"><span v-if="showToolbarDock" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
              </div>

              <div class="setting-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">high_quality</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.quality_switch') }}</div>
                  <div class="setting-desc">{{ t('settings.quality_switch_desc') }}</div>
                </div>
                <label class="m3-switch"><input type="checkbox" v-model="showQualitySwitch" /><span class="track"><span class="thumb"><span v-if="showQualitySwitch" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
              </div>

              <div class="setting-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">audio_file</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.audio_codec') }}</div>
                  <div class="setting-desc">{{ t('settings.audio_codec_desc') }}</div>
                </div>
                <label class="m3-switch"><input type="checkbox" v-model="showAudioCodec" /><span class="track"><span class="thumb"><span v-if="showAudioCodec" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
              </div>

              <div class="setting-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">equalizer</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.audio_spec') }}</div>
                  <div class="setting-desc">{{ t('settings.audio_spec_desc') }}</div>
                </div>
                <label class="m3-switch"><input type="checkbox" v-model="showAudioSpec" /><span class="track"><span class="thumb"><span v-if="showAudioSpec" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
              </div>

              <div class="setting-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">album</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.cover_style') }}</div>
                </div>
                <div class="chip-row">
                  <button v-for="o in coverStyleOptions" :key="o.value" class="m3-chip" :class="{ active: coverStyle === o.value }" @click="coverStyle = o.value as any">{{ o.label }}</button>
                </div>
              </div>
            </template>

            <div class="setting-card">
              <div class="setting-icon-wrap"><span class="material-symbols-rounded">wallpaper</span></div>
              <div class="setting-info">
                <div class="setting-title">{{ t('settings.background_image') }}</div>
                <div class="setting-desc">{{ backgroundImageUri ? backgroundImageUri.split(/[\\/]/).pop() : t('settings.background_image_desc') }}</div>
              </div>
              <div class="chip-row">
                <button class="m3-chip sm" @click="selectBackgroundImage">{{ t('settings.select_image') }}</button>
                <button v-if="backgroundImageUri" class="m3-chip sm" @click="clearBackgroundImage">{{ t('settings.clear_image') }}</button>
              </div>
            </div>

            <template v-if="backgroundImageUri">
              <div class="setting-card sub-card">
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.bg_blur') }}</div>
                  <EditableRangeValue
                    v-model="backgroundImageBlur"
                    class="setting-desc"
                    :min="0"
                    :max="100"
                    :step="5"
                    :display-value="`${backgroundImageBlur}px`"
                    input-suffix="px"
                    :aria-label="t('settings.bg_blur')"
                  />
                </div>
                <input type="range" class="m3-slider" v-model.number="backgroundImageBlur" min="0" max="100" step="5" />
              </div>
              <div class="setting-card sub-card">
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.bg_opacity') }}</div>
                  <EditableRangeValue
                    v-model="backgroundImageAlpha"
                    class="setting-desc"
                    :min="0"
                    :max="1"
                    :step="0.05"
                    :inputScale="100"
                    :display-value="`${(backgroundImageAlpha * 100).toFixed(0)}%`"
                    input-suffix="%"
                    :aria-label="t('settings.bg_opacity')"
                  />
                </div>
                <input type="range" class="m3-slider" v-model.number="backgroundImageAlpha" min="0" max="1" step="0.05" />
              </div>
            </template>

            <template v-if="!ClassicalLowPower.lyricsDisabled">
              <div class="setting-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">animation</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.advanced_lyrics') }}</div>
                  <div class="setting-desc">{{ t('settings.advanced_lyrics_desc') }}</div>
                </div>
                <label class="m3-switch"><input type="checkbox" v-model="advancedLyrics" /><span class="track"><span class="thumb"><span v-if="advancedLyrics" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
              </div>
              <div class="setting-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">format_size</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.lyric_font_size') }}</div>
                  <EditableRangeValue
                    v-model="lyricFontScale"
                    class="setting-desc"
                    :min="0.5"
                    :max="1.5"
                    :step="0.1"
                    :display-value="`${lyricFontScale.toFixed(1)}x`"
                    input-suffix="x"
                    :aria-label="t('settings.lyric_font_size')"
                  />
                </div>
                <input type="range" class="m3-slider" v-model.number="lyricFontScale" min="0.5" max="1.5" step="0.1" />
              </div>
              <div class="setting-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">translate</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.show_translation') }}</div>
                  <div class="setting-desc">{{ t('settings.show_translation_desc') }}</div>
                </div>
                <label class="m3-switch"><input type="checkbox" v-model="showTranslation" /><span class="track"><span class="thumb"><span v-if="showTranslation" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
              </div>
              <div class="setting-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">blur_on</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.lyric_blur') }}</div>
                  <div class="setting-desc">{{ t('settings.lyric_blur_desc') }}</div>
                </div>
                <label class="m3-switch"><input type="checkbox" v-model="lyricBlur" /><span class="track"><span class="thumb"><span v-if="lyricBlur" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
              </div>
              <div v-if="lyricBlur" class="setting-card sub-card">
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.blur_strength') }}</div>
                  <EditableRangeValue
                    v-model="lyricBlurAmount"
                    class="setting-desc"
                    :min="0"
                    :max="8"
                    :step="0.5"
                    :display-value="`${lyricBlurAmount.toFixed(1)}px`"
                    input-suffix="px"
                    :aria-label="t('settings.blur_strength')"
                  />
                </div>
                <input type="range" class="m3-slider" v-model.number="lyricBlurAmount" min="0" max="8" step="0.5" />
              </div>
              <div v-if="neteaseEnabled" class="setting-card">
                <div class="setting-icon-wrap"><MovSourceMark source="netease" :size="20" colored /></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.netease_offset') }}</div>
                  <EditableRangeValue
                    v-model="cloudMusicOffset"
                    class="setting-desc"
                    :min="-2000"
                    :max="2000"
                    :step="50"
                    :display-value="`${cloudMusicOffset >= 0 ? '+' : ''}${cloudMusicOffset}ms`"
                    input-suffix="ms"
                    :aria-label="t('settings.netease_offset')"
                  />
                </div>
                <input type="range" class="m3-slider" v-model.number="cloudMusicOffset" min="-2000" max="2000" step="50" />
              </div>
              <div v-if="qqEnabled" class="setting-card">
                <div class="setting-icon-wrap"><MovSourceMark source="qq" :size="20" colored /></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.qq_offset') }}</div>
                  <EditableRangeValue
                    v-model="qqMusicOffset"
                    class="setting-desc"
                    :min="-2000"
                    :max="2000"
                    :step="50"
                    :display-value="`${qqMusicOffset >= 0 ? '+' : ''}${qqMusicOffset}ms`"
                    input-suffix="ms"
                    :aria-label="t('settings.qq_offset')"
                  />
                </div>
                <input type="range" class="m3-slider" v-model.number="qqMusicOffset" min="-2000" max="2000" step="50" />
              </div>
            </template>
          </div></Transition>
        </div>

        <!-- 3. 播放与音质（续播记忆 + 各平台音质直接露出，淡入淡出等进阶折叠） -->
        <div v-show="activeSettingsSection === 'playback'" class="settings-section-panel">
          <div class="section-label">
            <span class="material-symbols-rounded" style="font-size: 18px">play_circle</span>
            <span>{{ t('settings.playback_habits') }}</span>
          </div>

          <div class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">mouse</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.track_click_mode') }}</div>
              <div class="setting-desc">{{ t('settings.track_click_mode_desc') }}</div>
            </div>
            <div class="chip-row">
              <button
                v-for="o in trackClickModeOptions"
                :key="o.value"
                class="m3-chip"
                :class="{ active: trackClickMode === o.value }"
                @click="trackClickMode = o.value"
              >{{ o.label }}</button>
            </div>
          </div>

          <div class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">history</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.keep_progress') }}</div>
              <div class="setting-desc">{{ t('settings.keep_progress_desc') }}</div>
            </div>
            <label class="m3-switch"><input type="checkbox" v-model="keepProgress" /><span class="track"><span class="thumb"><span v-if="keepProgress" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
          </div>

          <div class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">repeat</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.keep_mode') }}</div>
              <div class="setting-desc">{{ t('settings.keep_mode_desc') }}</div>
            </div>
            <label class="m3-switch"><input type="checkbox" v-model="keepPlaybackMode" /><span class="track"><span class="thumb"><span v-if="keepPlaybackMode" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
          </div>

          <div class="section-label">
            <span class="material-symbols-rounded" style="font-size: 18px">headphones</span>
            <span>{{ t('settings.audio_quality') }}</span>
          </div>
          <p class="settings-section-intro">{{ t('settings.audio_quality_intro') }}</p>

          <div v-if="bilibiliEnabled" class="setting-card quality-card">
            <div class="setting-icon-wrap"><MovSourceMark source="bilibili" :size="22" colored /></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.bili_quality') }}</div>
              <div class="chip-wrap">
                <button v-for="o in biliQualityOptions" :key="o.value" class="m3-chip sm" :class="{ active: biliQuality === o.value }" :disabled="qualitySwitching" @click="handleQualityChange('bilibili', o.value)">{{ o.label }}</button>
              </div>
            </div>
          </div>

          <div v-if="neteaseEnabled" class="setting-card quality-card">
            <div class="setting-icon-wrap"><MovSourceMark source="netease" :size="22" colored /></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.netease_quality') }}</div>
              <div class="chip-wrap">
                <button v-for="o in neteaseQualityOptions" :key="o.value" class="m3-chip sm" :class="{ active: neteaseQuality === o.value }" :disabled="qualitySwitching" @click="handleQualityChange('netease', o.value)">{{ o.label }}</button>
              </div>
            </div>
          </div>

          <div v-if="youtubeEnabled" class="setting-card quality-card">
            <div class="setting-icon-wrap"><MovSourceMark source="youtube" :size="22" colored /></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.youtube_quality') }}</div>
              <div class="chip-wrap">
                <button v-for="o in youtubeQualityOptions" :key="o.value" class="m3-chip sm" :class="{ active: youtubeQuality === o.value }" :disabled="qualitySwitching" @click="handleQualityChange('youtube', o.value)">{{ o.label }}</button>
              </div>
            </div>
          </div>

          <div v-if="qqEnabled" class="setting-card quality-card">
            <div class="setting-icon-wrap"><MovSourceMark source="qq" :size="22" colored /></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.qq_quality') }}</div>
              <div class="chip-wrap">
                <button v-for="o in qqQualityOptions" :key="o.value" class="m3-chip sm" :class="{ active: qqMusicQuality === o.value }" :disabled="qualitySwitching" @click="handleQualityChange('qq', o.value)">{{ o.label }}</button>
              </div>
            </div>
          </div>

          <!-- 古典模式已禁用交叉淡入淡出，直接平铺「自动音量均衡」，不套误导性的「淡入淡出（进阶）」折叠壳 -->
          <div v-if="ClassicalLowPower.enabled" class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">graphic_eq</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.normalize') }}</div>
              <div class="setting-desc">{{ t('settings.normalize_desc') }}</div>
            </div>
            <label class="m3-switch"><input type="checkbox" v-model="normalizeVolume" /><span class="track"><span class="thumb"><span v-if="normalizeVolume" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
          </div>

          <template v-else>
            <div class="section-label clickable" @click="toggleSection('playback_advanced')">
              <span class="material-symbols-rounded" style="font-size: 18px">graphic_eq</span>
              <span>{{ t('settings.playback_advanced') }}</span>
              <span class="material-symbols-rounded section-arrow" :class="{ expanded: isExpanded('playback_advanced') }">expand_more</span>
            </div>

            <Transition @enter="onExpandEnter" @after-enter="onExpandAfterEnter" @leave="onExpandLeave" @after-leave="onExpandAfterLeave"><div v-if="isExpanded('playback_advanced')">
              <div class="setting-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">graphic_eq</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.normalize') }}</div>
                  <div class="setting-desc">{{ t('settings.normalize_desc') }}</div>
                </div>
                <label class="m3-switch"><input type="checkbox" v-model="normalizeVolume" /><span class="track"><span class="thumb"><span v-if="normalizeVolume" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
              </div>

              <div class="setting-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">swap_horiz</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.crossfade') }}</div>
                  <div class="setting-desc">{{ t('settings.crossfade_desc') }}</div>
                </div>
                <label class="m3-switch"><input type="checkbox" v-model="crossfade" /><span class="track"><span class="thumb"><span v-if="crossfade" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
              </div>

              <div class="setting-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">volume_up</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.fade_in') }}</div>
                  <div class="setting-desc">{{ t('settings.fade_in_desc') }}</div>
                </div>
                <label class="m3-switch"><input type="checkbox" v-model="fadeIn" /><span class="track"><span class="thumb"><span v-if="fadeIn" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
              </div>

              <template v-if="fadeIn || crossfade">
                <div class="setting-card sub-card">
                  <div class="setting-info">
                    <div class="setting-title">{{ t('settings.fade_in_duration') }}</div>
                    <EditableRangeValue
                      v-model="fadeInDuration"
                      class="setting-desc"
                      :min="0"
                      :max="3000"
                      :step="100"
                      :display-value="`${fadeInDuration}ms`"
                      input-suffix="ms"
                      :aria-label="t('settings.fade_in_duration')"
                    />
                  </div>
                  <input type="range" class="m3-slider" v-model.number="fadeInDuration" min="0" max="3000" step="100" />
                </div>
                <div class="setting-card sub-card">
                  <div class="setting-info">
                    <div class="setting-title">{{ t('settings.fade_out_duration') }}</div>
                    <EditableRangeValue
                      v-model="fadeOutDuration"
                      class="setting-desc"
                      :min="0"
                      :max="3000"
                      :step="100"
                      :display-value="`${fadeOutDuration}ms`"
                      input-suffix="ms"
                      :aria-label="t('settings.fade_out_duration')"
                    />
                  </div>
                  <input type="range" class="m3-slider" v-model.number="fadeOutDuration" min="0" max="3000" step="100" />
                </div>
              </template>

              <div class="setting-card">
                <div class="setting-icon-wrap"><span class="material-symbols-rounded">sync_alt</span></div>
                <div class="setting-info">
                  <div class="setting-title">{{ t('settings.crossfade_next') }}</div>
                  <div class="setting-desc">{{ t('settings.crossfade_next_desc') }}</div>
                </div>
                <label class="m3-switch"><input type="checkbox" v-model="crossfadeNext" /><span class="track"><span class="thumb"><span v-if="crossfadeNext" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
              </div>

              <template v-if="crossfadeNext">
                <div class="setting-card sub-card">
                  <div class="setting-info">
                    <div class="setting-title">{{ t('settings.crossfade_in_duration') }}</div>
                    <EditableRangeValue
                      v-model="crossfadeInDuration"
                      class="setting-desc"
                      :min="0"
                      :max="3000"
                      :step="100"
                      :display-value="`${crossfadeInDuration}ms`"
                      input-suffix="ms"
                      :aria-label="t('settings.crossfade_in_duration')"
                    />
                  </div>
                  <input type="range" class="m3-slider" v-model.number="crossfadeInDuration" min="0" max="3000" step="100" />
                </div>
                <div class="setting-card sub-card">
                  <div class="setting-info">
                    <div class="setting-title">{{ t('settings.crossfade_out_duration') }}</div>
                    <EditableRangeValue
                      v-model="crossfadeOutDuration"
                      class="setting-desc"
                      :min="0"
                      :max="3000"
                      :step="100"
                      :display-value="`${crossfadeOutDuration}ms`"
                      input-suffix="ms"
                      :aria-label="t('settings.crossfade_out_duration')"
                    />
                  </div>
                  <input type="range" class="m3-slider" v-model.number="crossfadeOutDuration" min="0" max="3000" step="100" />
                </div>
              </template>
            </div></Transition>
          </template>
        </div>

        <!-- 4. 存储、下载与网络（常用代理开关 + 下载/缓存合并，诊断日志折叠） -->
        <div v-show="activeSettingsSection === 'storage'" class="settings-section-panel">
          <div class="section-label">
            <span class="material-symbols-rounded" style="font-size: 18px">wifi</span>
            <span>{{ t('settings.network_section') }}</span>
          </div>

          <div class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">vpn_lock</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.bypass_proxy') }}</div>
              <div class="setting-desc">{{ t('settings.bypass_proxy_desc') }}</div>
            </div>
            <label class="m3-switch">
              <input type="checkbox" :checked="bypassProxy" @change="handleBypassProxyChange(($event.target as HTMLInputElement).checked)" />
              <span class="track"><span class="thumb"><span v-if="bypassProxy" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span>
            </label>
          </div>

          <div class="section-label">
            <span class="material-symbols-rounded" style="font-size: 18px">download</span>
            <span>{{ t('settings.downloads_storage_section') }}</span>
          </div>

          <template v-if="activeDownloadCount > 0">
            <div class="setting-card download-summary-card">
              <div class="setting-icon-wrap"><span class="material-symbols-rounded">downloading</span></div>
              <div class="setting-info">
                <div class="setting-title">{{ t('download.active_tasks', { count: activeDownloadCount }) }}</div>
                <div class="setting-desc">{{ completedDownloadCount > 0 ? t('player.track_count', { count: completedDownloadCount }) : t('settings.no_active_downloads') }}</div>
              </div>
              <button class="m3-chip sm" style="color: var(--md-error); border-color: var(--md-error)" @click="cancelAllDownloads">{{ t('settings.cancel_all_downloads') }}</button>
            </div>
            <div
              v-for="task in activeDownloadTasks"
              :key="'settings-download-' + task.trackId"
              class="setting-card sub-card active-download-card"
            >
              <div class="setting-icon-wrap">
                <span class="material-symbols-rounded">{{ task.status === 'resolving' ? 'network_node' : task.status === 'error' ? 'error' : task.status === 'cancelled' ? 'cancel' : 'downloading' }}</span>
              </div>
              <div class="setting-info">
                <div class="setting-title">{{ task.title }}</div>
                <div class="setting-desc">{{ task.artist }} · {{ activeDownloadProgressText(task) }}</div>
                <div
                  class="settings-download-progress"
                  :class="{
                    indeterminate: task.status === 'downloading' && !task.totalBytes,
                    error: task.status === 'error',
                    muted: task.status === 'cancelling' || task.status === 'cancelled' || task.status === 'already_exists',
                  }"
                >
                  <div
                    class="settings-download-progress-fill"
                    :style="{ width: `${Math.max(4, task.status === 'cancelled' || task.status === 'already_exists' ? 100 : task.progress ?? 0)}%` }"
                  />
                </div>
              </div>
              <button
                class="download-cancel-btn"
                :disabled="task.status === 'cancelling' || task.status === 'cancelled' || task.status === 'error' || task.status === 'already_exists'"
                @click="cancelDownload(task.trackId)"
              >
                <span class="material-symbols-rounded">close</span>
              </button>
            </div>
          </template>
          <div v-else class="setting-card" style="cursor: pointer" @click="goToDownloads">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">folder_open</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.go_to_downloads') }}</div>
              <div class="setting-desc">{{ completedDownloadCount > 0 ? t('player.track_count', { count: completedDownloadCount }) : t('settings.no_active_downloads') }}</div>
            </div>
            <span class="material-symbols-rounded" style="font-size: 20px; opacity: 0.3">chevron_right</span>
          </div>

          <div class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">folder</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.download_dir') }}</div>
              <div class="setting-desc" style="word-break: break-all">{{ displayDownloadDir }}</div>
            </div>
            <div class="chip-row">
              <button class="m3-chip sm" :disabled="activeDownloadCount > 0" @click="selectDownloadDir">{{ t('settings.download_dir_select') }}</button>
              <button v-if="downloadDir" class="m3-chip sm" :disabled="activeDownloadCount > 0" @click="resetDownloadDir">{{ t('settings.download_dir_reset') }}</button>
            </div>
          </div>

          <div class="setting-card" style="cursor: pointer" @click="openDownloadTemplateDialog">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">text_fields</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.download_format') }}</div>
              <div class="setting-desc">{{ downloadNameTemplate }}</div>
            </div>
            <span class="material-symbols-rounded" style="font-size: 20px; opacity: 0.3">edit</span>
          </div>

          <div class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">sd_storage</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.cache_limit') }}</div>
              <EditableRangeValue
                v-model="maxCacheSize"
                class="setting-desc"
                :min="MIN_MEDIA_CACHE_SIZE_MB"
                :max="MAX_MEDIA_CACHE_SIZE_MB"
                :step="256"
                :display-value="maxCacheSize >= 1024 ? `${(maxCacheSize / 1024).toFixed(1)} GB` : `${maxCacheSize} MB`"
                input-suffix="MB"
                :aria-label="t('settings.cache_limit')"
              />
            </div>
            <input
              v-model.number="maxCacheSize"
              type="range"
              class="m3-slider"
              :min="MIN_MEDIA_CACHE_SIZE_MB"
              :max="MAX_MEDIA_CACHE_SIZE_MB"
              step="256"
            />
          </div>

          <div class="setting-card" style="cursor: pointer" @click="openStorageManagement">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">database</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.storage_usage_title') }}</div>
              <div class="setting-desc">{{ t('settings.storage_usage_desc') }}</div>
            </div>
            <span class="material-symbols-rounded" style="font-size: 20px; opacity: 0.3">chevron_right</span>
          </div>

          <div class="section-label clickable" @click="toggleSection('logs')">
            <span class="material-symbols-rounded" style="font-size: 18px">description</span>
            <span>{{ t('settings.logs_title') }}{{ t('settings.logs_troubleshoot_suffix') }}</span>
            <span class="material-symbols-rounded section-arrow" :class="{ expanded: isExpanded('logs') }">expand_more</span>
          </div>

          <Transition @enter="onExpandEnter" @after-enter="onExpandAfterEnter" @leave="onExpandLeave" @after-leave="onExpandAfterLeave"><div v-if="isExpanded('logs')">
            <div class="setting-card">
              <div class="setting-icon-wrap"><span class="material-symbols-rounded">edit_note</span></div>
              <div class="setting-info">
                <div class="setting-title">{{ t('settings.log_to_file') }}</div>
                <div class="setting-desc">{{ t('settings.log_to_file_desc') }}</div>
              </div>
              <label class="m3-switch"><input type="checkbox" v-model="logToFile" @change="onLogToFileChange" /><span class="track"><span class="thumb"><span v-if="logToFile" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span></label>
            </div>

            <div class="setting-card">
              <div class="setting-icon-wrap"><span class="material-symbols-rounded">tune</span></div>
              <div class="setting-info">
                <div class="setting-title">{{ t('settings.log_level') }}</div>
                <div class="setting-desc">{{ t('settings.log_level_desc') }}</div>
                <div class="chip-row" style="margin-top: 8px">
                  <button v-for="opt in logLevelOptions" :key="opt.value" class="m3-chip sm" :class="{ active: logLevel === opt.value }" @click="logLevel = opt.value">{{ opt.label }}</button>
                </div>
              </div>
            </div>

            <div class="setting-card" style="cursor: pointer" @click="openLogDir">
              <div class="setting-icon-wrap"><span class="material-symbols-rounded">folder_open</span></div>
              <div class="setting-info">
                <div class="setting-title">{{ t('settings.open_log_dir') }}</div>
                <div class="setting-desc">{{ t('settings.open_log_dir_desc') }}</div>
              </div>
              <span class="material-symbols-rounded" style="font-size: 20px; opacity: 0.3">chevron_right</span>
            </div>
          </div></Transition>
        </div>

        <!-- 5. 一起听（实验性） -->
        <div v-show="activeSettingsSection === 'listen_together'" class="settings-section-panel">
          <div class="section-label">
            <span class="material-symbols-rounded" style="font-size: 18px">group</span>
            <span>{{ t('listen_together.title_short') }}</span>
            <span class="section-badge">{{ t('settings.experimental_badge') }}</span>
          </div>
          <p class="settings-section-intro">{{ t('listen_together.settings_intro') }}</p>

          <div class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">dns</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('listen_together.server_url') }}</div>
              <div class="setting-desc">{{ ltServerUrl && ltServerUrl !== DEFAULT_LT_SERVER ? ltServerUrl : t('listen_together.default_server') }}</div>
            </div>
            <input
              type="text"
              class="lt-url-input"
              :value="ltServerUrl === DEFAULT_LT_SERVER ? '' : ltServerUrl"
              :placeholder="t('listen_together.default_server')"
              :title="ltServerUrl || DEFAULT_LT_SERVER"
              @change="ltServerUrl = ($event.target as HTMLInputElement).value.trim() || DEFAULT_LT_SERVER"
            />
          </div>

          <div class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">badge</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('listen_together.nickname') }}</div>
            </div>
            <input
              type="text"
              class="lt-url-input lt-input-left"
              style="width: 140px"
              :value="ltNickname"
              @change="ltNickname = ($event.target as HTMLInputElement).value"
              maxlength="20"
              :placeholder="t('listen_together.nickname_placeholder')"
              :aria-label="t('listen_together.nickname')"
            />
          </div>

          <div class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">tune</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('listen_together.allow_member_control') }}</div>
              <div class="setting-desc">{{ t('listen_together.allow_member_control_desc') }}</div>
            </div>
            <label class="m3-switch">
              <input type="checkbox" v-model="ltAllowMemberControl" />
              <span class="track"><span class="thumb"><span v-if="ltAllowMemberControl" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span>
            </label>
          </div>

          <div class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">pause_circle</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('listen_together.auto_pause_on_change') }}</div>
              <div class="setting-desc">{{ t('listen_together.auto_pause_on_change_desc') }}</div>
            </div>
            <label class="m3-switch">
              <input type="checkbox" v-model="ltAutoPauseOnMemberChange" />
              <span class="track"><span class="thumb"><span v-if="ltAutoPauseOnMemberChange" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span>
            </label>
          </div>

          <div class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">link</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('listen_together.share_audio_links') }}</div>
              <div class="setting-desc">{{ t('listen_together.share_audio_links_desc') }}</div>
            </div>
            <label class="m3-switch">
              <input type="checkbox" v-model="ltShareAudioLinks" />
              <span class="track"><span class="thumb"><span v-if="ltShareAudioLinks" class="material-symbols-rounded" style="font-size: 14px">check</span></span></span>
            </label>
          </div>

          <div class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">restart_alt</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('listen_together.reset_identity') }}</div>
              <div class="setting-desc">{{ t('listen_together.reset_identity_desc') }}</div>
            </div>
            <button class="m3-chip sm danger" @click="showResetLtIdentityConfirm = true">{{ t('listen_together.reset_btn') }}</button>
          </div>
        </div>

        <!-- 6. 关于 -->
        <div v-show="activeSettingsSection === 'about'" class="settings-section-panel">
          <div class="section-label">
            <span class="material-symbols-rounded" style="font-size: 18px">info</span>
            <span>{{ t('settings.about') }}</span>
          </div>

          <button type="button" class="setting-card manual-entry" @click="resetDesktopCoachHints(); movWorkspace.showOnboardingModal = true">
            <span class="setting-icon-wrap"><MovIcon name="smart" :size="20" /></span>
            <span class="setting-info">
              <span class="setting-title">{{ t('settings.onboarding_title') }}</span>
              <span class="setting-desc">{{ t('settings.onboarding_desc') }}</span>
            </span>
            <span class="material-symbols-rounded">chevron_right</span>
          </button>
          <div class="setting-card">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">update</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.auto_update_title') }}</div>
              <div class="setting-desc">{{ releases.status || t('settings.auto_update_desc') }}</div>
            </div>
            <button class="m3-chip sm" :disabled="releases.busy" @click="releases.check(true)">{{ releases.busy ? t('settings.checking_update') : t('settings.check_update') }}</button>
            <button v-if="releases.available" class="m3-chip sm" @click="releases.download()">{{ t('settings.go_download') }}</button>
            <label class="m3-switch"><input type="checkbox" v-model="releases.automatic" /><span class="track"><span class="thumb"></span></span></label>
          </div>
          <OpenStatsCard />
          <div class="setting-card about-card" @click="handleVersionTap" style="cursor: pointer">
            <div class="setting-icon-wrap accent">
              <img src="/app-icon.png" alt="Mov." style="width: 24px; height: 24px; border-radius: 4px;" />
            </div>
            <div class="setting-info">
              <div class="setting-title">Mov.{{ devModeEnabled ? ' (dev)' : '' }}</div>
              <div class="setting-desc mono-build-value">
                {{ t('settings.version_info', {
                  version: buildInfo?.version || 'dev',
                }) }}
              </div>
            </div>
            <button
              type="button"
              class="about-copy-btn"
              :title="t('settings.copy_build_version')"
              :aria-label="t('settings.copy_build_version')"
              @click="copyBuildValue(buildInfo?.version, $event)"
            >
              <span class="material-symbols-rounded">content_copy</span>
            </button>
            <span class="material-symbols-rounded section-arrow" :class="{ expanded: isExpanded('about') }" style="font-size: 20px; opacity: 0.3">expand_more</span>
          </div>

          <Transition @enter="onExpandEnter" @after-enter="onExpandAfterEnter" @leave="onExpandLeave" @after-leave="onExpandAfterLeave"><div v-if="isExpanded('about') && buildInfo">
            <div
              class="setting-card sub-card copyable-setting-card"
              :title="t('settings.copy_build_uuid')"
              @click="copyBuildValue(buildInfo.build_uuid, $event)"
            >
              <div class="setting-icon-wrap"><span class="material-symbols-rounded">fingerprint</span></div>
              <div class="setting-info">
                <div class="setting-title">{{ t('settings.build_uuid') }}</div>
                <div class="setting-desc mono-build-value">{{ buildInfo.build_uuid }}</div>
              </div>
              <span class="material-symbols-rounded copy-hint-icon">content_copy</span>
            </div>
            <div
              class="setting-card sub-card copyable-setting-card"
              :title="t('settings.copy_build_time')"
              @click="copyBuildValue(buildInfo.build_timestamp, $event)"
            >
              <div class="setting-icon-wrap"><span class="material-symbols-rounded">schedule</span></div>
              <div class="setting-info">
                <div class="setting-title">{{ t('settings.build_time') }}</div>
                <div class="setting-desc">{{ buildInfo.build_timestamp }}</div>
              </div>
              <span class="material-symbols-rounded copy-hint-icon">content_copy</span>
            </div>
          </div></Transition>

          <div class="setting-card" style="cursor: pointer" @click="openExternalUrl(PROJECT_REPOSITORY_URL)">
            <div class="setting-icon-wrap"><span class="material-symbols-rounded">code</span></div>
            <div class="setting-info">
              <div class="setting-title">{{ t('settings.github') }}</div>
              <div class="setting-desc">{{ t('settings.github_desc') }}</div>
            </div>
            <span class="material-symbols-rounded" style="font-size: 20px; opacity: 0.3">open_in_new</span>
          </div>
        </div>

        </div>
      </Transition>
    </div>

    <!-- GitHub 两阶段配置对话框 -->
    <Teleport to="body">
      <div v-if="showGitHubDialog" class="dialog-overlay" @click.self="showGitHubDialog = false">
        <div class="dialog-card" style="width: 420px">
          <h3 class="dialog-title">{{ t('settings.github_sync_config') }}</h3>

          <!-- Token 验证 -->
          <div class="phase-section">
            <div class="phase-header">
              <span class="phase-number" :class="{ done: githubPhase === 2 }">{{ githubPhase === 2 ? '✓' : '1' }}</span>
              <span class="phase-label">{{ t('settings.github_step1') }}</span>
            </div>

            <div v-if="githubPhase === 1" class="phase-body">
              <div class="dialog-field">
                <label>GitHub Personal Access Token</label>
                <input v-model="githubToken" type="password" placeholder="ghp_xxxxxxxxxxxx" @keyup.enter="githubValidateToken" />
              </div>
              <p class="field-hint">{{ t('settings.github_token_hint') }}</p>
              <button type="button" class="text-link-btn" @click="openGitHubTokenPage">
                <span class="material-symbols-rounded" style="font-size: 16px">open_in_new</span>
                {{ t('settings.github_create_token') }}
              </button>
            </div>
            <div v-else class="phase-done-info">
              <span class="material-symbols-rounded" style="font-size: 16px; color: var(--md-primary)">check_circle</span>
              <span>{{ githubUsername }}</span>
            </div>
          </div>

          <!-- 仓库选择 -->
          <div v-if="githubPhase === 2" class="phase-section">
            <div class="phase-header">
              <span class="phase-number">2</span>
              <span class="phase-label">{{ t('settings.github_step2') }}</span>
            </div>
            <div class="phase-body">
              <div class="radio-group">
                <label class="radio-option" :class="{ active: githubRepoMode === 'create' }" @click="githubRepoMode = 'create'">
                  <span class="radio-dot" :class="{ checked: githubRepoMode === 'create' }"></span>
                  {{ t('settings.github_create_repo') }}
                </label>
                <div v-if="githubRepoMode === 'create'" class="dialog-field" style="margin-left: 28px; margin-top: 8px">
                  <input v-model="githubNewRepoName" type="text" placeholder="mov-backup" />
                </div>

                <label class="radio-option" :class="{ active: githubRepoMode === 'existing' }" @click="githubRepoMode = 'existing'">
                  <span class="radio-dot" :class="{ checked: githubRepoMode === 'existing' }"></span>
                  {{ t('settings.github_use_existing') }}
                </label>
                <div v-if="githubRepoMode === 'existing'" class="dialog-field" style="margin-left: 28px; margin-top: 8px">
                  <input v-model="githubExistingRepo" type="text" :placeholder="t('settings.github_repo_format_hint')" />
                </div>
              </div>
            </div>
          </div>

          <p v-if="syncStore.dialogError" class="dialog-error">{{ syncStore.dialogError }}</p>

          <div class="dialog-actions">
            <button class="dialog-btn" @click="showGitHubDialog = false">{{ t('settings.cancel') }}</button>
            <button v-if="githubPhase === 1" class="dialog-btn primary" :disabled="githubIsValidating || !githubToken.trim()" @click="githubValidateToken">
              <span v-if="githubIsValidating" class="material-symbols-rounded spinning" style="font-size: 16px">progress_activity</span>
              <span v-else>{{ t('settings.github_verify_token') }}</span>
            </button>
            <button v-else class="dialog-btn primary" :disabled="githubIsSettingRepo" @click="githubFinishSetup">
              <span v-if="githubIsSettingRepo" class="material-symbols-rounded spinning" style="font-size: 16px">progress_activity</span>
              <span v-else>{{ t('settings.github_done') }}</span>
            </button>
          </div>
        </div>
      </div>
    </Teleport>

    <!-- Mov. 官方云同步账号登录/注册对话框 -->
    <Teleport to="body">
      <div v-if="showMovCloudDialog" class="dialog-overlay" @click.self="showMovCloudDialog = false">
        <div class="dialog-card" style="width: 460px; max-height: 90vh; overflow: auto">
          <h3 class="dialog-title">{{ t('settings.mov_cloud_account') }}</h3>
          <div class="webdav-presets">
            <button
              type="button"
              class="m3-chip sm"
              :class="{ active: movCloudMode === 'login' }"
              @click="movCloudMode = 'login'; syncStore.dialogError = null"
            >
              {{ t('settings.mov_cloud_login_tab') }}
            </button>
            <button
              type="button"
              class="m3-chip sm"
              :class="{ active: movCloudMode === 'register' }"
              @click="movCloudMode = 'register'; syncStore.dialogError = null"
            >
              {{ t('settings.mov_cloud_register_tab') }}
            </button>
          </div>
          <p class="field-hint webdav-preset-tip">
            {{ movCloudMode === 'register' ? t('settings.mov_cloud_register_tip') : t('settings.mov_cloud_login_tip') }}
            <button class="m3-chip sm" type="button" @click="manualPage = 'privacy'">{{ t('settings.privacy_notes') }}</button>
          </p>
          <div class="dialog-field">
            <label>{{ t('settings.username_or_email') }}</label>
            <input v-model="movCloudUsername" type="text" :placeholder="t('settings.username_placeholder')" @keyup.enter="submitMovCloudAuth" />
          </div>
          <div class="dialog-field">
            <label>{{ t('settings.password') }}</label>
            <input v-model="movCloudPassword" type="password" :placeholder="movCloudMode === 'register' ? t('settings.password_register_placeholder') : t('settings.password_login_placeholder')" @keyup.enter="submitMovCloudAuth" />
          </div>
          <div v-if="movCloudMode === 'register'" class="dialog-field">
            <label>{{ t('settings.confirm_password') }}</label>
            <input v-model="movCloudPasswordConfirm" type="password" :placeholder="t('settings.confirm_password_placeholder')" @keyup.enter="submitMovCloudAuth" />
          </div>
          <label class="cloud-choice">
            <input type="checkbox" v-model="movCloudSyncLibrary" />
            <span>{{ t('settings.mov_cloud_sync_library_opt') }}</span>
          </label>
          <label class="cloud-choice">
            <input type="checkbox" v-model="movCloudSyncPlatforms" />
            <span>{{ t('settings.mov_cloud_sync_platforms_opt') }}</span>
          </label>
          <p v-if="movCloudMode === 'register'" class="field-hint">{{ t('settings.mov_cloud_password_remember_hint') }}</p>
          <p class="field-hint" style="margin-top: 6px">{{ t('settings.mov_cloud_proxy_hint') }}</p>
          <p v-if="syncStore.dialogError" class="dialog-error">{{ syncStore.dialogError }}</p>
          <div class="dialog-actions">
            <button class="dialog-btn" @click="showMovCloudDialog = false">{{ t('settings.cancel') }}</button>
            <button
              class="dialog-btn primary"
              :disabled="movCloudSubmitting || !movCloudUsername.trim() || movCloudPassword.length < (movCloudMode === 'register' ? 8 : 6) || (movCloudMode === 'register' && movCloudPassword !== movCloudPasswordConfirm)"
              @click="submitMovCloudAuth"
            >
              <span v-if="movCloudSubmitting" class="material-symbols-rounded spinning" style="font-size: 16px">progress_activity</span>
              <span v-else>{{ movCloudMode === 'register' ? t('settings.register_and_sync') : t('settings.login_and_sync') }}</span>
            </button>
          </div>
        </div>
      </div>
    </Teleport>

    <Teleport to="body">
      <div v-if="keyMode" class="dialog-overlay" @click.self="closeKey">
        <div class="dialog-card" style="width:440px">
          <h3 class="dialog-title">
            {{ keyMode === 'view' ? t('settings.key_title_view') : keyMode === 'upgrade' ? (syncStore.webdav.vault === 'on' ? t('settings.key_title_upgrade') : t('settings.key_title_enable')) : keyMode === 'create' ? t('settings.key_title_create') : t('settings.key_title_restore') }}
          </h3>
          <div v-if="keyMode === 'view'">
            <p class="field-hint">{{ t('settings.key_view_hint') }}</p>
            <div class="recovery-copy-row">
              <code class="recovery-code">{{ recovery }}</code>
              <button type="button" class="m3-chip sm" @click="copyRecoveryCode(recovery)">{{ t('settings.copy') }}</button>
            </div>
          </div>
          <div v-else-if="keyMode === 'upgrade'" class="dialog-field">
            <p class="field-hint">{{ t('settings.key_upgrade_hint') }}</p>
            <label>{{ t('settings.current_password') }}</label>
            <input type="password" v-model="upgradePassword" autocomplete="current-password" :placeholder="t('settings.current_password_placeholder')" @keyup.enter="applyKey" />
          </div>
          <div v-else-if="keyMode === 'create'">
            <p class="field-hint">{{ t('settings.key_create_hint') }}</p>
            <div class="recovery-copy-row">
              <code class="recovery-code">{{ recovery }}</code>
              <button type="button" class="m3-chip sm" @click="copyRecoveryCode(recovery)">{{ t('settings.copy') }}</button>
            </div>
            <label class="cloud-choice"><input type="checkbox" v-model="savedCode" />{{ t('settings.key_saved_confirm') }}</label>
          </div>
          <div v-else class="dialog-field">
            <label>{{ t('settings.key_restore_label', { name: syncStore.webdav.username }) }}</label>
            <input type="password" v-model="recovery" autocomplete="off" :placeholder="t('settings.key_restore_placeholder')" @keyup.enter="applyKey" />
          </div>
          <div class="dialog-actions">
            <button class="dialog-btn" @click="closeKey">{{ keyMode === 'view' ? t('common.close') : t('settings.cancel') }}</button>
            <button
              v-if="keyMode !== 'view'"
              class="dialog-btn primary"
              :disabled="syncStore.isSyncing || (keyMode === 'upgrade' ? upgradePassword.length < 8 : (!recovery || (keyMode === 'create' && !savedCode)))"
              @click="applyKey"
            >
              {{ keyMode === 'upgrade' ? t('settings.upgrade_and_sync') : keyMode === 'create' ? t('settings.encrypt_and_sync') : t('settings.unlock_and_sync') }}
            </button>
          </div>
        </div>
      </div>
    </Teleport>
    <!-- WebDAV 配置对话框 -->
    <Teleport to="body">
      <div v-if="showWebDavDialog" class="dialog-overlay" @click.self="showWebDavDialog = false">
        <div class="dialog-card" style="width: 440px">
          <h3 class="dialog-title">{{ t('settings.webdav_sync') }}</h3>
          <div class="webdav-presets">
            <button
              v-for="p in WEBDAV_PRESETS"
              :key="p.key"
              type="button"
              class="m3-chip sm"
              :class="{ active: webdavPreset === p.key }"
              @click="applyWebDavPreset(p.key)"
            >
              {{ p.label }}
            </button>
          </div>
          <p class="field-hint webdav-preset-tip">{{ activeWebDavPreset.tip }}</p>
          <div class="dialog-field">
            <label>{{ t('settings.webdav_server') }}</label>
            <input v-model="webdavUrl" type="url" placeholder="https://dav.jianguoyun.com/dav" />
          </div>
          <div class="dialog-field">
            <label>{{ t('settings.webdav_username') }}</label>
            <input v-model="webdavUsername" type="text" :placeholder="activeWebDavPreset.usernamePlaceholder" />
          </div>
          <div class="dialog-field">
            <label>{{ t('settings.webdav_password') }}</label>
            <input v-model="webdavPassword" type="password" :placeholder="activeWebDavPreset.passwordPlaceholder" />
          </div>
          <div class="dialog-field">
            <label>{{ t('settings.webdav_path') }}</label>
            <input v-model="webdavBasePath" type="text" placeholder="Mov" />
          </div>
          <p v-if="syncStore.dialogError" class="dialog-error">{{ syncStore.dialogError }}</p>
          <div class="dialog-actions">
            <button class="dialog-btn" @click="showWebDavDialog = false">{{ t('settings.cancel') }}</button>
            <button class="dialog-btn primary" :disabled="webdavConfiguring || !webdavUrl.trim() || !webdavUsername.trim()" @click="configureWebDav">
              <span v-if="webdavConfiguring" class="material-symbols-rounded spinning" style="font-size: 16px">progress_activity</span>
              <span v-else>{{ t('settings.connect') }}</span>
            </button>
          </div>
        </div>
      </div>
    </Teleport>

    <!-- 退出登录确认对话框 -->
    <Teleport to="body">
      <div v-if="showLogoutConfirm" class="dialog-overlay" @click.self="showLogoutConfirm = false">
        <div class="dialog-card" style="width: 340px">
          <h3 class="dialog-title">{{ t('settings.logout_confirm_title') }}</h3>
          <p class="dialog-desc">{{ t('settings.logout_confirm_msg', { platform: logoutTargetLabel }) }}</p>
          <div class="dialog-actions">
            <button class="dialog-btn" @click="showLogoutConfirm = false">{{ t('settings.cancel') }}</button>
            <button class="dialog-btn danger" @click="confirmLogout">{{ t('settings.sign_out') }}</button>
          </div>
        </div>
      </div>
    </Teleport>

    <!-- 清除 GitHub 配置确认 -->
    <Teleport to="body">
      <div v-if="showClearGitHubConfirm" class="dialog-overlay" @click.self="showClearGitHubConfirm = false">
        <div class="dialog-card" style="width: 340px">
          <h3 class="dialog-title">{{ t('settings.clear_config_title') }}</h3>
          <p class="dialog-desc">{{ t('settings.clear_config_msg') }}</p>
          <div class="dialog-actions">
            <button class="dialog-btn" @click="showClearGitHubConfirm = false">{{ t('settings.cancel') }}</button>
            <button class="dialog-btn danger" @click="confirmClearGitHub">{{ t('settings.clear_config_confirm') }}</button>
          </div>
        </div>
      </div>
    </Teleport>

    <!-- 切换省流模式确认 -->
    <Teleport to="body">
      <div v-if="showDataSaverConfirm" class="dialog-overlay" @click.self="cancelDataSaverChange">
        <div class="dialog-card" style="width: 380px">
          <div class="dialog-icon warning">
            <span class="material-symbols-rounded">warning</span>
          </div>
          <h3 class="dialog-title">{{ t('settings.data_saver_warning_title') }}</h3>
          <p class="dialog-desc">{{ t('settings.data_saver_warning_message') }}</p>
          <div class="dialog-actions">
            <button class="dialog-btn" @click="cancelDataSaverChange">{{ t('settings.cancel') }}</button>
            <button class="dialog-btn primary" @click="confirmDataSaverChange">{{ t('settings.data_saver_warning_confirm') }}</button>
          </div>
        </div>
      </div>
    </Teleport>

    <!-- 一起听身份重置确认 -->
    <Teleport to="body">
      <div v-if="showResetLtIdentityConfirm" class="dialog-overlay" @click.self="showResetLtIdentityConfirm = false">
        <div class="dialog-card" style="width: 380px">
          <div class="dialog-icon warning">
            <span class="material-symbols-rounded">restart_alt</span>
          </div>
          <h3 class="dialog-title">{{ t('listen_together.reset_identity_confirm_title') }}</h3>
          <p class="dialog-desc">{{ t('listen_together.reset_identity_confirm_desc') }}</p>
          <div class="dialog-actions">
            <button class="dialog-btn" @click="showResetLtIdentityConfirm = false">{{ t('settings.cancel') }}</button>
            <button class="dialog-btn danger" @click="confirmResetLtIdentity">{{ t('listen_together.reset_btn') }}</button>
          </div>
        </div>
      </div>
    </Teleport>

    <!-- 配置导出敏感信息确认 -->
    <Teleport to="body">
      <div v-if="showConfigExportWarning" class="dialog-overlay" @click.self="showConfigExportWarning = false">
        <div class="dialog-card config-warning-dialog">
          <div class="dialog-icon danger">
            <span class="material-symbols-rounded">warning</span>
          </div>
          <h3 class="dialog-title">{{ t('settings.export_config_warning_title') }}</h3>
          <p class="dialog-desc">{{ t('settings.export_config_warning_desc') }}</p>
          <div class="warning-list">
            <div><span class="material-symbols-rounded">key</span>{{ t('settings.export_config_warning_credentials') }}</div>
            <div><span class="material-symbols-rounded">cloud_sync</span>{{ t('settings.export_config_warning_sync') }}</div>
            <div><span class="material-symbols-rounded">lock</span>{{ t('settings.export_config_warning_private') }}</div>
          </div>
          <div class="dialog-actions">
            <button class="dialog-btn" @click="showConfigExportWarning = false">{{ t('settings.cancel') }}</button>
            <button class="dialog-btn danger" @click="confirmConfigExport">{{ t('settings.export_config_warning_confirm') }}</button>
          </div>
        </div>
      </div>
    </Teleport>

    <!-- 下载文件名格式编辑对话框 -->
    <Teleport to="body">
      <div v-if="showDownloadTemplateDialog" class="dialog-overlay" @click.self="showDownloadTemplateDialog = false">
        <div class="dialog-card" style="width: 420px">
          <h3 class="dialog-title">{{ t('settings.download_format') }}</h3>
          <p class="dialog-desc">{{ t('settings.download_format_desc') }}</p>
          <div class="dialog-field">
            <label>{{ t('settings.download_format_template') }}</label>
          <input v-model="pendingTemplate" type="text" :placeholder="DEFAULT_DOWNLOAD_NAME_TEMPLATE" />
          </div>
          <p class="field-hint">{{ t('settings.download_format_supported') }}</p>
          <div class="template-preview">
            <span class="preview-label">{{ t('settings.download_format_preview') }}</span>
            <span class="preview-value">{{ templatePreview }}</span>
          </div>
          <div class="dialog-actions">
            <button class="dialog-btn" @click="resetDownloadTemplate">{{ t('settings.download_format_reset') }}</button>
            <button class="dialog-btn" @click="showDownloadTemplateDialog = false">{{ t('settings.cancel') }}</button>
            <button class="dialog-btn primary" @click="applyDownloadTemplate">{{ t('settings.download_format_apply') }}</button>
          </div>
        </div>
      </div>
    </Teleport>

    <StorageManagementDialog
      v-model:open="showStorageManagement"
      :loading="storageLoading"
      :clearing="storageClearing"
      :active-download-count="activeDownloadCount"
      :summary="storageSummary"
      @clear="clearStorageCache"
    />
  </div>
</template>

<style scoped lang="scss">
@use '@/styles/settings-controls';

.settings-view {
  display: grid;
  grid-template-columns: clamp(146px, 18%, 204px) minmax(0, 1fr);
  grid-template-rows: auto minmax(0, 1fr);
  column-gap: clamp(14px, 2%, 26px);
  height: 100%;
  max-width: 1240px;
  padding: var(--mov-page-top) var(--mov-side-pad) 0;
}

.mov-page-head {
  grid-column: 1 / -1;
  justify-content: space-between;
  margin-bottom: 20px;
}

.settings-guide {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px;
  border-radius: 999px;
  border: 1px solid color-mix(in srgb, var(--mov-gold) 32%, var(--mov-line));
  background: color-mix(in srgb, var(--mov-tint) 65%, transparent);
  font-size: var(--mov-sub-size);
  font-weight: 500;
  color: var(--mov-gold);
  cursor: pointer;
  transition: background var(--duration-short), border-color var(--duration-short);

  .material-symbols-rounded { font-size: 17px; }
  &:hover {
    background: var(--mov-tint);
    border-color: color-mix(in srgb, var(--mov-gold) 55%, var(--mov-line));
  }
}

.settings-nav {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 0 10px 12px 0;
  border-right: 1px solid var(--mov-line);
  scrollbar-color: var(--md-outline) transparent;
}

.settings-nav-item {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: none;
  min-height: 40px;
  padding: 8px 10px;
  border-radius: 6px;
  color: var(--mov-low);
  font-size: var(--mov-row-title-size);
  text-align: left;

  .material-symbols-rounded { font-size: 18px; }
  &:hover { background: var(--mov-hover); }
  &:focus-visible { outline-offset: -2px; }
  &[aria-current] {
    background: var(--mov-tint);
    color: var(--mov-gold);
    font-weight: 600;
  }
}

.settings-nav-label {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.settings-nav-badge {
  flex-shrink: 0;
  padding: 1px 6px;
  border-radius: 999px;
  font-size: 10px;
  font-weight: 600;
  line-height: 15px;
  background: var(--md-surface-container-highest);
  color: var(--md-on-surface-variant);
}

.settings-content-scroll {
  min-width: 0;
  min-height: 0;
  overflow-x: hidden;
  padding: 0 4px 32px 0;
  scrollbar-color: var(--md-outline) transparent;
  container: settings / inline-size;
}

.settings-panel-enter-active {
  transition: opacity 110ms ease;
}

.settings-panel-leave-active {
  transition: opacity 60ms ease;
}

.settings-panel-enter-from,
.settings-panel-leave-to {
  opacity: 0;
}

.settings-section-intro {
  margin: 0 0 12px;
  color: var(--mov-sub);
  font-size: var(--mov-sub-size);
  line-height: 1.55;
}

.section-label {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 16px;
  font-weight: 600;
  color: var(--mov-text);
  margin: 26px 0 8px;

  > .material-symbols-rounded:first-child { color: var(--mov-gold); }
  &:first-child { margin-top: 0; }
}

.about-card { cursor: pointer; }
.manual-entry { width: 100%; color: inherit; text-align: left; cursor: pointer; font: inherit; }
.manual-entry .setting-desc { display: block; }

.about-copy-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  margin-left: auto;
  border: none;
  border-radius: 999px;
  background: transparent;
  color: var(--md-on-surface-variant);
  opacity: 0.45;
  cursor: pointer;
  flex-shrink: 0;
  transition: opacity var(--duration-short), background var(--duration-short), color var(--duration-short);

  .material-symbols-rounded {
    font-size: 18px;
  }

  &:hover {
    opacity: 0.9;
    color: var(--md-primary);
    background: color-mix(in srgb, var(--md-primary) 10%, transparent);
  }
}

.copyable-setting-card {
  cursor: pointer;
  user-select: none;

  &:hover .copy-hint-icon {
    opacity: 0.7;
  }
}

.mono-build-value {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 11px;
  word-break: break-all;
}

.copy-hint-icon {
  font-size: 14px;
  opacity: 0.35;
  flex-shrink: 0;
  transition: opacity var(--duration-short);
}

/* 账号卡片 */
.platform-icon {
  display: block;
  width: 24px;
  height: 24px;
  background: var(--md-on-surface-variant);
  mask-size: contain;
  mask-repeat: no-repeat;
  mask-position: center;
  flex-shrink: 0;
}

.account-avatar {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  object-fit: cover;
  flex-shrink: 0;
}

.account-avatar-fallback {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: var(--md-surface-container-highest);
  color: var(--md-on-surface-variant);
  font-size: 20px;
}

.account-status {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  margin-top: 7px;
  color: var(--md-on-surface-variant);
  font-size: 11px;
}

.account-status.connected { color: var(--md-primary); }
.account-status.failed { color: var(--md-error); }

.account-status-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}

.qq-actions, .qq-account form {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.qq-account form input { min-width: 0; max-width: 100%; }

.account-login-btn {
  padding: 6px 16px;
  border-radius: var(--radius-full);
  font-size: 13px;
  font-weight: 500;
  font-family: inherit;
  background: var(--md-primary);
  color: var(--md-on-primary);
  cursor: pointer;
  transition: opacity var(--duration-short);
  white-space: nowrap;
  flex-shrink: 0;

  &:hover { opacity: 0.85; }
  &:disabled { opacity: 0.5; cursor: not-allowed; }
}

.account-logout-btn {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 6px 14px;
  border-radius: var(--radius-full);
  font-size: 13px;
  font-weight: 500;
  font-family: inherit;
  color: var(--md-error, #FFB4AB);
  flex-shrink: 0;
  transition: background var(--duration-short);
  white-space: nowrap;

  &:hover { background: color-mix(in srgb, var(--md-error, #FFB4AB) 12%, transparent); }
}

@keyframes spin { to { transform: rotate(360deg); } }
.spin { animation: spin 1s linear infinite; }

.download-summary-card {
  border-color: color-mix(in srgb, var(--md-primary) 24%, var(--md-outline-variant));
}

.active-download-card {
  align-items: flex-start;

  .setting-icon-wrap {
    width: 36px;
    height: 36px;
  }
}

.settings-download-progress {
  position: relative;
  height: 6px;
  margin-top: 8px;
  border-radius: 999px;
  overflow: hidden;
  background: var(--md-surface-container-highest);
}

.settings-download-progress-fill {
  height: 100%;
  min-width: 4px;
  border-radius: inherit;
  background: linear-gradient(90deg, var(--md-primary), color-mix(in srgb, var(--md-primary) 70%, white));
  transition: width 180ms ease;
}

.settings-download-progress.indeterminate .settings-download-progress-fill {
  width: 36% !important;
  animation: settings-download-indeterminate 1.2s ease-in-out infinite;
}

.settings-download-progress.error .settings-download-progress-fill {
  background: var(--md-error);
}

.settings-download-progress.muted .settings-download-progress-fill {
  background: var(--md-outline);
}

.download-cancel-btn {
  width: 30px;
  height: 30px;
  border-radius: var(--radius-full);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--md-error);
  flex-shrink: 0;
  transition: background var(--duration-short);

  &:hover {
    background: color-mix(in srgb, var(--md-error) 12%, transparent);
  }

  &:disabled {
    opacity: 0.45;
    pointer-events: none;
  }

  .material-symbols-rounded {
    font-size: 18px;
  }
}

@keyframes settings-download-indeterminate {
  0% { transform: translateX(-100%); }
  100% { transform: translateX(280%); }
}

/* 深色模式切换胶囊：滑动拇指 */
.dark-mode-pills {
  position: relative;
  display: grid;
  grid-template-columns: repeat(3, 36px);
  background: var(--md-surface-container-highest);
  border-radius: var(--radius-full);
  padding: 3px;
  gap: 2px;
}

.pill-thumb {
  position: absolute;
  top: 3px;
  bottom: 3px;
  left: 3px;
  width: 36px;
  border-radius: var(--radius-full);
  background: var(--md-primary);
  transition: transform 180ms cubic-bezier(0.2, 0, 0, 1);
  pointer-events: none;
  z-index: 0;
  will-change: transform;
  box-shadow: 0 1px 4px color-mix(in srgb, var(--md-primary) 35%, transparent);
}

.pill {
  width: 36px;
  height: 32px;
  border-radius: var(--radius-full);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--md-on-surface-variant);
  position: relative;
  z-index: 1;
  transition: color 180ms cubic-bezier(0.2, 0, 0, 1);

  &.active {
    color: var(--md-on-primary);
  }
  &:hover:not(.active) { color: var(--md-on-surface); }
}

/* 主题色选择 */
.color-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 8px;
}

.color-dot {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 2px solid transparent;
  transition: transform 120ms ease, border-color 120ms ease;

  &:hover { transform: scale(1.06); }
  &.selected { border-color: var(--md-on-surface); }
}

/* 折叠区段箭头 */
.section-label.clickable {
  cursor: pointer;
  user-select: none;

  &:hover { opacity: 0.8; }
}

.section-arrow {
  margin-left: auto;
  font-size: 18px !important;
  transition: transform 140ms var(--ease-standard);
  opacity: 0.5;

  &.expanded { transform: rotate(180deg); }
}

/* 子级设置卡片 */
.sub-card {
  margin-left: 54px;
  background: var(--md-surface-container-low) !important;
}

.setting-card.sync-frequency-card {
  margin-left: 0;
}

/* M3 Chip 选择器 */
.chip-row, .chip-wrap {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.chip-row { flex-shrink: 0; }
.chip-wrap { margin-top: 8px; }

.quality-card {
  flex-wrap: wrap;
}

/* 一起听服务器地址输入 */
.lt-url-input {
  width: 200px;
  padding: 4px 10px;
  border-radius: var(--radius-full);
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-container-highest);
  color: var(--md-on-surface);
  font-size: 12px;
  text-align: right;
  outline: none;
  flex-shrink: 0;
  transition: border-color 150ms;
  &:focus { border-color: var(--md-primary); }

  /* 左对齐变体：昵称等普通文本输入，右对齐只适合 URL */
  &.lt-input-left { text-align: left; }
}

/* M3 Slider */
.m3-slider {
  appearance: none;
  width: 120px;
  height: 4px;
  border-radius: 2px;
  background: var(--md-surface-container-highest);
  outline: none;
  cursor: pointer;
  flex-shrink: 0;

  &::-webkit-slider-thumb {
    appearance: none;
    width: 16px;
    height: 16px;
    border-radius: 50%;
    background: var(--md-primary);
    cursor: pointer;
    transition: transform var(--duration-short);
  }

  &::-webkit-slider-thumb:hover { transform: scale(1.08); }
}

/* 同步断开按钮 */
.sync-disconnect-btn {
  width: 32px;
  height: 32px;
  border-radius: var(--radius-full);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--md-error);
  transition: background var(--duration-short);
  flex-shrink: 0;

  &:hover { background: color-mix(in srgb, var(--md-error) 10%, transparent); }
}

/* 同步状态标签 */
.sync-status-pill {
  font-size: 11px;
  font-weight: 500;
  padding: 4px 10px;
  border-radius: var(--radius-full);
  flex-shrink: 0;

  &.configured {
    background: color-mix(in srgb, var(--md-primary) 12%, transparent);
    color: var(--md-primary);
  }
}

.sync-action-label {
  font-size: 13px;
  font-weight: 500;
  color: var(--md-primary);
  flex-shrink: 0;
}

.clear-config-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 20px;
  border-radius: var(--radius-full);
  font-size: 13px;
  font-weight: 500;
  color: var(--md-error);
  transition: background var(--duration-short);
  cursor: pointer;

  &:hover { background: color-mix(in srgb, var(--md-error) 10%, transparent); }
}

.spinning {
  animation: spin 1s linear infinite;
}

@keyframes spin { to { transform: rotate(360deg); } }

/* 对话框 */
.dialog-overlay {
  position: fixed;
  inset: 0;
  z-index: 10000;
  background: rgba(0, 0, 0, 0.5);
  display: flex;
  align-items: center;
  justify-content: center;
  -webkit-backdrop-filter: blur(4px);
  backdrop-filter: blur(4px);
  animation: overlay-fade-in 120ms ease;
}

@keyframes overlay-fade-in {
  from { opacity: 0; }
  to { opacity: 1; }
}

.cloud-choice { display:flex; align-items:center; gap:8px; margin:12px 0; font-size:13px; }
.recovery-copy-row { display:flex; align-items:center; gap:8px; margin:8px 0; }
.recovery-copy-row .recovery-code { flex:1; margin:0; }
.recovery-code { display:block; user-select:text; overflow-wrap:anywhere; padding:12px; border-radius:10px; margin:10px 0; background:var(--md-surface); }
.dialog-card {
  background: var(--md-surface-container-high);
  border-radius: var(--radius-xl);
  padding: 24px;
  width: 380px;
  max-width: 90vw;
  box-shadow: 0 8px 32px rgba(0, 0, 0, 0.2);
  animation: dialog-scale-in 140ms cubic-bezier(0.2, 0, 0, 1);
  transform-origin: center;
}

@keyframes dialog-scale-in {
  from { opacity: 0; transform: scale(0.98); }
  to { opacity: 1; transform: scale(1); }
}

.dialog-title {
  font-size: 18px;
  font-weight: 600;
  margin-bottom: 20px;
}

.dialog-icon {
  width: 42px;
  height: 42px;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 14px;
  border-radius: 50%;
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);

  &.warning {
    background: color-mix(in srgb, var(--md-tertiary, #7d5260) 16%, transparent);
    color: var(--md-tertiary, #7d5260);
  }

  &.danger {
    background: color-mix(in srgb, var(--md-error) 16%, transparent);
    color: var(--md-error);
  }
}

.config-warning-dialog {
  width: 430px;
}

.warning-list {
  display: flex;
  flex-direction: column;
  gap: 9px;
  margin-top: 16px;
  padding: 12px 14px;
  border-radius: var(--radius-md);
  background: color-mix(in srgb, var(--md-error) 7%, var(--md-surface-container));
  color: var(--md-on-surface-variant);
  font-size: 12px;

  div {
    display: flex;
    align-items: center;
    gap: 8px;
  }

  .material-symbols-rounded {
    color: var(--md-error);
    font-size: 17px;
  }
}

.dialog-field {
  margin-bottom: 14px;

  label {
    display: block;
    font-size: 12px;
    font-weight: 500;
    color: var(--md-on-surface-variant);
    margin-bottom: 6px;
  }

  input {
    width: 100%;
    padding: 10px 14px;
    border-radius: var(--radius-md);
    border: 1px solid var(--md-outline-variant);
    background: var(--md-surface-container);
    color: var(--md-on-surface);
    font-size: 13px;
    font-family: inherit;
    outline: none;
    transition: border-color var(--duration-short);

    &:focus {
      border-color: var(--md-primary);
    }

    &::placeholder {
      color: var(--md-on-surface-variant);
      opacity: 0.5;
    }
  }
}

.dialog-error {
  font-size: 12px;
  color: var(--md-error);
  margin-bottom: 12px;
}

.dialog-desc {
  font-size: 13px;
  color: var(--md-on-surface-variant);
  line-height: 1.5;
  margin-bottom: 4px;
}

.dialog-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 20px;
}

.dialog-btn {
  padding: 8px 20px;
  border-radius: var(--radius-full);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: background var(--duration-short);
  color: var(--md-on-surface);
  display: flex;
  align-items: center;
  gap: 6px;

  &:hover { background: var(--md-surface-container-highest); }

  &.primary {
    background: var(--md-primary);
    color: var(--md-on-primary);

    &:hover { opacity: 0.9; }
    &:disabled { opacity: 0.5; cursor: not-allowed; }
  }

  &.danger {
    background: var(--md-error);
    color: var(--md-on-error, #fff);

    &:hover { opacity: 0.9; }
  }
}

/* 两阶段引导样式 */
.phase-section {
  margin-bottom: 18px;
  padding: 14px;
  border-radius: var(--radius-lg);
  background: var(--md-surface-container);
}

.phase-header {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}

.phase-number {
  width: 24px;
  height: 24px;
  border-radius: var(--radius-full);
  background: var(--md-primary);
  color: var(--md-on-primary);
  font-size: 12px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;

  &.done {
    background: color-mix(in srgb, var(--md-primary) 20%, transparent);
    color: var(--md-primary);
  }
}

.phase-label {
  font-size: 14px;
  font-weight: 600;
}

.phase-body {
  padding-left: 34px;
}

.phase-done-info {
  display: flex;
  align-items: center;
  gap: 8px;
  padding-left: 34px;
  font-size: 13px;
  color: var(--md-on-surface-variant);
}

.field-hint {
  font-size: 11px;
  color: var(--md-on-surface-variant);
  opacity: 0.7;
  margin: 4px 0 8px;
}

.text-link-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 500;
  color: var(--md-primary);
  cursor: pointer;
  padding: 4px 0;
  transition: opacity var(--duration-short);

  &:hover { opacity: 0.8; }
}

.radio-group {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.radio-option {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
  cursor: pointer;
  padding: 6px 0;
  color: var(--md-on-surface);

  &.active { font-weight: 500; }
}

.radio-dot {
  width: 18px;
  height: 18px;
  border-radius: var(--radius-full);
  border: 2px solid var(--md-outline);
  position: relative;
  flex-shrink: 0;
  transition: border-color var(--duration-short);

  &.checked {
    border-color: var(--md-primary);

    &::after {
      content: '';
      position: absolute;
      inset: 3px;
      border-radius: var(--radius-full);
      background: var(--md-primary);
    }
  }
}

.template-preview {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 14px;
  border-radius: var(--radius-md);
  background: var(--md-surface-container);
  margin-bottom: 12px;

  .preview-label {
    font-size: 11px;
    color: var(--md-on-surface-variant);
    opacity: 0.7;
  }
  .preview-value {
    font-size: 13px;
    font-weight: 500;
    color: var(--md-on-surface);
    word-break: break-all;
  }
}

@container settings (max-width: 540px) {
  .sub-card { margin-left: 16px; }
  .setting-card:has(> .chip-row), .qq-account {
    flex-wrap: wrap;
    > .chip-row, > .qq-actions { flex: 1 0 100%; padding-left: 46px; }
  }
  .lt-url-input { width: 135px; }
}

/* 快捷键说明 */
.shortcut-card { align-items: flex-start; }

.shortcut-list {
  list-style: none;
  margin: 12px 0 0;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 6px 20px;
}

.shortcut-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-height: 26px;
}

.shortcut-label {
  font-size: 13px;
  color: var(--md-on-surface-variant);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.shortcut-keys {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
}

.shortcut-keys kbd {
  min-width: 24px;
  padding: 2px 7px;
  border-radius: var(--radius-sm, 8px);
  background: var(--md-surface-container-highest);
  border: 1px solid var(--md-outline-variant, rgba(255, 255, 255, 0.12));
  border-bottom-width: 2px;
  font-family: inherit;
  font-size: 11px;
  font-weight: 600;
  line-height: 16px;
  text-align: center;
  color: var(--md-on-surface);
}

.section-badge {
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 10px;
  font-weight: 600;
  letter-spacing: 0.2px;
  text-transform: none;
  background: var(--md-surface-container-highest);
  color: var(--md-on-surface-variant);

  &.recommended {
    background: color-mix(in srgb, var(--md-primary) 16%, transparent);
    color: var(--md-primary);
  }
}

.mov-cloud-card {
  border: 1px solid color-mix(in srgb, var(--md-primary) 26%, transparent);
  background: color-mix(in srgb, var(--md-primary-container) 22%, var(--md-surface-container));

  &:hover {
    background: color-mix(in srgb, var(--md-primary-container) 32%, var(--md-surface-container-high));
  }

  &.connected {
    border-color: color-mix(in srgb, var(--md-primary) 38%, transparent);
  }
}

.webdav-presets {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 10px;
}

.webdav-preset-tip {
  margin: 0 0 14px;
  line-height: 1.55;
  padding: 9px 11px;
  border-radius: 8px;
  background: var(--md-surface-container-high);
  border: 1px solid var(--md-outline-variant);
}

.np-bg-mode-card {
  align-items: flex-start;
}

.np-bg-mode-list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
  margin-top: 12px;
}

@media (max-width: 720px) {
  .np-bg-mode-list {
    grid-template-columns: minmax(0, 1fr);
  }
}

.np-bg-mode-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  width: 100%;
  padding: 10px 12px;
  border-radius: 12px;
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-container-high);
  color: var(--md-on-surface);
  text-align: left;
  cursor: pointer;
  transition: border-color 0.16s ease, background 0.16s ease;

  &:hover {
    border-color: color-mix(in srgb, var(--md-primary) 42%, var(--md-outline-variant));
    background: color-mix(in srgb, var(--md-primary) 8%, var(--md-surface-container-high));
  }

  &.active {
    border-color: var(--md-primary);
    background: color-mix(in srgb, var(--md-primary) 14%, var(--md-surface-container-high));
  }
}

.np-bg-mode-option__text {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.np-bg-mode-option__title {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--md-on-surface);
}

.np-bg-mode-option__desc {
  font-size: 12px;
  line-height: 1.4;
  color: var(--md-on-surface-variant);
}

.np-bg-mode-option__check {
  flex: none;
  font-size: 18px;
  color: var(--md-primary);
}
</style>
