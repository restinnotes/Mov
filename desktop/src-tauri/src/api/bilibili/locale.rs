//! B 站原生多语言（`x-bili-locale-json`）偏好与工具函数。
//!
//! 仅当启用翻译且界面语言属于 B 站原生支持的非中文语种时，才往 URL Query
//! 注入 `x-bili-locale-json`（WBI 接口照常纳入签名）。中文环境不附带该参数。

use std::collections::BTreeMap;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::RwLock;

pub const QUERY_PARAM: &str = "x-bili-locale-json";

const SUPPORTED_TARGET_LANGUAGES: &[&str] = &["en", "ja", "es", "pt", "id", "th", "ar", "vi"];

static AUTO_TRANSLATE_ENABLED: AtomicBool = AtomicBool::new(true);
static APP_LOCALE: RwLock<String> = RwLock::new(String::new());

pub fn set_locale_preferences(enabled: bool, locale: &str) {
    AUTO_TRANSLATE_ENABLED.store(enabled, Ordering::Release);
    if let Ok(mut slot) = APP_LOCALE.write() {
        *slot = locale.trim().to_string();
    }
}

pub fn resolve_target_language(locale: &str, enabled: bool) -> Option<&'static str> {
    if !enabled {
        return None;
    }
    let normalized = locale.trim().replace('_', "-");
    let primary = normalized.split('-').next().unwrap_or("").to_ascii_lowercase();
    SUPPORTED_TARGET_LANGUAGES
        .iter()
        .copied()
        .find(|&code| code == primary)
}

pub fn current_target_language() -> Option<&'static str> {
    let enabled = AUTO_TRANSLATE_ENABLED.load(Ordering::Acquire);
    let locale = APP_LOCALE
        .read()
        .map(|v| v.clone())
        .unwrap_or_default();
    resolve_target_language(&locale, enabled)
}

pub fn build_locale_json(lang: &str) -> String {
    serde_json::json!({
        "c_locale": { "language": lang },
        "always_translate": true
    })
    .to_string()
}

pub fn apply_locale_param(params: &mut BTreeMap<String, String>) -> Option<&'static str> {
    let lang = current_target_language()?;
    params
        .entry(QUERY_PARAM.to_string())
        .or_insert_with(|| build_locale_json(lang));
    Some(lang)
}

pub fn localize_referer(referer: &str, lang: Option<&str>) -> String {
    let Some(target) = lang.filter(|s| !s.is_empty()) else {
        return referer.to_string();
    };
    if referer.trim_end_matches('/') == "https://www.bilibili.com" {
        format!("https://www.bilibili.com/{target}/")
    } else {
        referer.to_string()
    }
}

/// 返回 `(display_text, original_text_or_none)`。
/// 仅当译文非空且与原文不同时才保留 `original_text_or_none`。
pub fn prefer_translated(translated: Option<&str>, original: &str) -> (String, Option<String>) {
    let clean_orig = original.trim();
    if let Some(clean_trans) = translated.map(str::trim).filter(|s| !s.is_empty()) {
        if clean_trans != clean_orig {
            let orig = (!clean_orig.is_empty()).then(|| clean_orig.to_string());
            return (clean_trans.to_string(), orig);
        }
    }
    (clean_orig.to_string(), None)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn resolves_only_supported_non_chinese_languages() {
        assert_eq!(resolve_target_language("en", true), Some("en"));
        assert_eq!(resolve_target_language("en-US", true), Some("en"));
        assert_eq!(resolve_target_language("ja_JP", true), Some("ja"));
        assert_eq!(resolve_target_language("es-ES", true), Some("es"));
        assert_eq!(resolve_target_language("zh-CN", true), None);
        assert_eq!(resolve_target_language("zh-TW", true), None);
        assert_eq!(resolve_target_language("", true), None);
        assert_eq!(resolve_target_language("fr", true), None);
        assert_eq!(resolve_target_language("en", false), None);
    }

    #[test]
    fn locale_json_referer_and_param_injection_work_sequentially() {
        let json: serde_json::Value = serde_json::from_str(&build_locale_json("en")).unwrap();
        assert_eq!(json["c_locale"]["language"], "en");
        assert_eq!(json["always_translate"], true);

        assert_eq!(
            localize_referer("https://www.bilibili.com", Some("en")),
            "https://www.bilibili.com/en/"
        );
        assert_eq!(
            localize_referer("https://www.bilibili.com/", Some("ja")),
            "https://www.bilibili.com/ja/"
        );
        assert_eq!(
            localize_referer("https://space.bilibili.com/123", Some("en")),
            "https://space.bilibili.com/123"
        );
        assert_eq!(
            localize_referer("https://www.bilibili.com/", None),
            "https://www.bilibili.com/"
        );

        let (disp, orig) = prefer_translated(Some("Yundi Li"), "李云迪");
        assert_eq!(disp, "Yundi Li");
        assert_eq!(orig.as_deref(), Some("李云迪"));
        assert_eq!(prefer_translated(Some("Same"), "Same"), ("Same".into(), None));
        assert_eq!(prefer_translated(Some("  "), "原文"), ("原文".into(), None));

        // 全局状态顺序断言
        set_locale_preferences(true, "zh-CN");
        let mut p = BTreeMap::new();
        assert_eq!(apply_locale_param(&mut p), None);
        assert!(!p.contains_key(QUERY_PARAM));

        set_locale_preferences(true, "en");
        assert_eq!(apply_locale_param(&mut p), Some("en"));
        assert!(p.contains_key(QUERY_PARAM));

        set_locale_preferences(false, "en");
        let mut p2 = BTreeMap::new();
        assert_eq!(apply_locale_param(&mut p2), None);
        assert!(!p2.contains_key(QUERY_PARAM));

        // 复位默认
        set_locale_preferences(true, "zh-CN");
    }
}
