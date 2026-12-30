import { createI18n } from 'vue-i18n'
import zhCN from './zh-CN.json'

// Until all desktop views are translated, keep the UI independent of system,
// saved and synced locale choices. Classical metadata has its own preference.
export default createI18n({
  legacy: false,
  locale: 'zh-CN',
  fallbackLocale: 'zh-CN',
  messages: { 'zh-CN': zhCN },
})
