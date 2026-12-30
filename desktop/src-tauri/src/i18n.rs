//! 后端用户可见文案的运行时语言偏好。
//!
//! 跟随前端加载/保存的 UI locale（由 `commands::settings_cmd::apply_runtime_settings` 同步）：
//! - 以 `"zh"` 开头（`zh-CN` / `zh-TW` / `zh` 等）返回中文；
//! - 其余语言（`en` / `ja` 等）返回英文；
//! - 未初始化前默认 `"zh-CN"`（与 `AppSettings::default().locale` 对齐）。

use std::sync::RwLock;

const DEFAULT_LOCALE: &str = "zh-CN";

static UI_LOCALE: RwLock<String> = RwLock::new(String::new());

#[cfg(test)]
thread_local! {
    static TEST_LOCALE_OVERRIDE: std::cell::RefCell<Option<String>> = const { std::cell::RefCell::new(None) };
}

pub fn set_locale(locale: &str) {
    if let Ok(mut slot) = UI_LOCALE.write() {
        *slot = locale.trim().to_string();
    }
}

pub fn current_locale() -> String {
    #[cfg(test)]
    if let Some(override_locale) = TEST_LOCALE_OVERRIDE.with(|cell| cell.borrow().clone()) {
        return override_locale;
    }

    let stored = UI_LOCALE.read().map(|v| v.clone()).unwrap_or_default();
    if stored.is_empty() {
        DEFAULT_LOCALE.to_string()
    } else {
        stored
    }
}

pub fn is_zh() -> bool {
    let locale = current_locale();
    let trimmed = locale.trim();
    if trimmed.is_empty() {
        return true;
    }
    trimmed
        .split(['-', '_'])
        .next()
        .is_some_and(|primary| primary.eq_ignore_ascii_case("zh"))
}

pub fn msg<'a>(zh: &'a str, en: &'a str) -> &'a str {
    if is_zh() {
        zh
    } else {
        en
    }
}

pub fn t<'a>(zh: &'a str, en: &'a str) -> &'a str {
    msg(zh, en)
}

#[cfg(test)]
pub(crate) fn with_locale_for_test<T>(locale: &str, f: impl FnOnce() -> T) -> T {
    struct Guard(Option<String>);
    impl Drop for Guard {
        fn drop(&mut self) {
            let previous = self.0.take();
            TEST_LOCALE_OVERRIDE.with(|cell| {
                *cell.borrow_mut() = previous;
            });
        }
    }

    let previous = TEST_LOCALE_OVERRIDE
        .with(|cell| cell.borrow_mut().replace(locale.trim().to_string()));
    let _guard = Guard(previous);
    f()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn global_locale_switching_and_defaults_work() {
        set_locale("");
        assert_eq!(current_locale(), "zh-CN");
        assert!(is_zh());
        assert_eq!(msg("中文", "English"), "中文");

        set_locale("zh-TW");
        assert_eq!(current_locale(), "zh-TW");
        assert!(is_zh());
        assert_eq!(t("你好", "Hello"), "你好");

        set_locale("en");
        assert_eq!(current_locale(), "en");
        assert!(!is_zh());
        assert_eq!(msg("中文", "English"), "English");

        set_locale("ja");
        assert_eq!(current_locale(), "ja");
        assert!(!is_zh());
        assert_eq!(t("你好", "Hello"), "Hello");

        set_locale("zh-CN");
        assert_eq!(current_locale(), "zh-CN");
        assert!(is_zh());
    }

    #[test]
    fn thread_local_override_isolates_locale_tests() {
        with_locale_for_test("en-US", || {
            assert_eq!(current_locale(), "en-US");
            assert!(!is_zh());
            assert_eq!(msg("中文", "English"), "English");

            with_locale_for_test("zh_Hans", || {
                assert!(is_zh());
                assert_eq!(msg("中文", "English"), "中文");
            });

            assert!(!is_zh());
        });
    }
}
