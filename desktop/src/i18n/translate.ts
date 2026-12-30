type Translator = (key: string, params?: Record<string, string | number>) => string

let activeTranslator: Translator | null = null

export function setTranslator(fn: Translator) {
  activeTranslator = fn
}

export function tr(
  key: string,
  fallback: string,
  params?: Record<string, string | number>,
): string {
  if (activeTranslator) {
    return params ? activeTranslator(key, params) : activeTranslator(key)
  }
  if (!params) return fallback
  return fallback.replace(/\{(\w+)\}/g, (_, k) =>
    params[k] !== undefined ? String(params[k]) : `{${k}}`,
  )
}
