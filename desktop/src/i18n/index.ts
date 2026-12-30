import { createI18n } from 'vue-i18n'
import { setTranslator } from './translate'

export const SUPPORTED_LOCALES = ['zh-CN', 'en', 'zh-TW', 'ja'] as const
export type SupportedLocale = (typeof SUPPORTED_LOCALES)[number]

type LocaleMessages = Record<string, unknown>

const localeLoaders: Record<SupportedLocale, () => Promise<{ default: LocaleMessages }>> = {
  'zh-CN': () => import('./zh-CN.json'),
  en: () => import('./en.json'),
  'zh-TW': () => import('./zh-TW.json'),
  ja: () => import('./ja.json'),
}

const loadedLocales = new Set<SupportedLocale>()
const inflightLocales = new Map<SupportedLocale, Promise<void>>()

export function normalizeSupportedLocale(value?: string | null): SupportedLocale {
  if (value && (SUPPORTED_LOCALES as readonly string[]).includes(value)) {
    return value as SupportedLocale
  }
  const lower = (value || '').toLowerCase()
  if (lower === 'zh-tw' || lower.startsWith('zh-hant') || lower === 'zh-hk' || lower === 'zh-mo') {
    return 'zh-TW'
  }
  if (lower.startsWith('zh')) return 'zh-CN'
  if (lower.startsWith('ja')) return 'ja'
  return 'en'
}

export function detectInitialLocale(): SupportedLocale {
  if (typeof localStorage !== 'undefined') {
    const stored = localStorage.getItem('locale')
    if (stored && (SUPPORTED_LOCALES as readonly string[]).includes(stored)) {
      return stored as SupportedLocale
    }
  }
  const language = typeof navigator !== 'undefined' ? navigator.language : 'zh-CN'
  return normalizeSupportedLocale(language)
}

const initialLocale = detectInitialLocale()

const i18n = createI18n({
  legacy: false,
  locale: initialLocale,
  fallbackLocale: {
    'zh-TW': ['zh-CN', 'en'],
    ja: ['en', 'zh-CN'],
    default: ['en', 'zh-CN'],
  },
  messages: {},
})

export async function ensureLocaleLoaded(locale: string): Promise<SupportedLocale> {
  const normalized = normalizeSupportedLocale(locale)
  if (loadedLocales.has(normalized)) return normalized
  let pending = inflightLocales.get(normalized)
  if (!pending) {
    pending = localeLoaders[normalized]()
      .then((mod) => {
        i18n.global.setLocaleMessage(normalized, mod.default as any)
        loadedLocales.add(normalized)
      })
      .finally(() => {
        inflightLocales.delete(normalized)
      })
    inflightLocales.set(normalized, pending)
  }
  await pending
  return normalized
}

export function applyLocale(locale: string): SupportedLocale {
  const normalized = normalizeSupportedLocale(locale)
  const commit = () => {
    if (i18n.global.locale.value !== normalized) {
      i18n.global.locale.value = normalized
    }
    if (typeof document !== 'undefined') {
      document.documentElement.lang = normalized
    }
  }
  if (loadedLocales.has(normalized)) {
    commit()
  } else {
    void ensureLocaleLoaded(normalized).then(commit)
  }
  return normalized
}

export function t(key: string, params?: Record<string, string | number>): string {
  return params ? i18n.global.t(key, params) : i18n.global.t(key)
}

setTranslator(t)

export default i18n
