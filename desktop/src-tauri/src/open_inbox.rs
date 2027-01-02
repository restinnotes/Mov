// The UI can subscribe after LaunchServices delivers application:openURLs:. Keep the
// paths in Rust until it drains the inbox; the event is only a wakeup, not the data.
use std::ffi::OsString;
use std::path::{Path, PathBuf};

const MAX_PENDING: usize = 512;

#[derive(Default)]
pub(crate) struct OpenInbox {
    paths: Vec<PathBuf>,
    omitted: usize,
}

impl OpenInbox {
    pub(crate) fn extend(&mut self, paths: impl IntoIterator<Item = PathBuf>) -> bool {
        let mut changed = false;
        for path in paths {
            if !path.is_absolute() {
                continue;
            }
            changed = true;
            if self.paths.len() < MAX_PENDING {
                self.paths.push(path);
            } else {
                self.omitted = self.omitted.saturating_add(1);
            }
        }
        changed
    }

    pub(crate) fn take(&mut self) -> (Vec<PathBuf>, usize) {
        (
            std::mem::take(&mut self.paths),
            std::mem::take(&mut self.omitted),
        )
    }
}

// argv[0] is the binary. Resolve relative file arguments against the *launching*
// process, not the first instance's cwd. Accept file:// URIs (e.g. Linux .desktop
// Exec=%U), while ignoring flags and network URLs; file manager/drop/picker
// selections, by contrast, report unsupported files to the UI.
fn resolve_argument_path(arg: OsString, cwd: &Path) -> Option<PathBuf> {
    if let Some(s) = arg.to_str() {
        if s.is_empty() || s.starts_with('-') {
            return None;
        }
        if s.contains("://") {
            let parsed = url::Url::parse(s).ok()?;
            return (parsed.scheme() == "file")
                .then(|| parsed.to_file_path().ok())
                .flatten();
        }
    }
    Some(cwd.join(arg))
}

pub(crate) fn argument_paths<A: Into<OsString>>(
    args: impl IntoIterator<Item = A>,
    cwd: &Path,
    audio_extensions: &[&str],
) -> Vec<PathBuf> {
    args.into_iter()
        .skip(1)
        .filter_map(|arg| resolve_argument_path(arg.into(), cwd))
        .filter(|path| {
            path.is_absolute()
                && path
                    .extension()
                    .and_then(|ext| ext.to_str())
                    .is_some_and(|ext| {
                        audio_extensions
                            .iter()
                            .any(|name| ext.eq_ignore_ascii_case(name))
                    })
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn second_instance_relative_paths_use_its_own_cwd_without_opening_flags_or_urls() {
        let args = [
            "Mov.",
            "-psn_0_1",
            "-NSDocumentRevisionsDebugMode",
            "YES",
            "第一首.WAV",
            "https://example.test/a.mp3",
            "/Volumes/唱片/b.m4a",
        ];
        let dir = std::env::temp_dir().join("mov-launch");
        let paths = argument_paths(args.map(String::from), &dir, &["wav", "m4a"]);
        assert!(paths.contains(&dir.join("第一首.WAV")));
        assert!(!paths
            .iter()
            .any(|path| path.to_string_lossy().contains("https:")));
        #[cfg(unix)]
        assert_eq!(
            paths,
            [dir.join("第一首.WAV"), "/Volumes/唱片/b.m4a".into()]
        );
    }

    #[test]
    fn cold_and_warm_batches_drain_once_in_order_and_report_overflow() {
        let dir = std::env::temp_dir();
        let mut queue = OpenInbox::default();
        assert!(!queue.extend(["relative.mp3".into()]));
        assert!(queue.extend([dir.join("a.mp3")]));
        assert!(queue.extend([dir.join("b.flac")]));
        assert_eq!(
            queue.take(),
            (vec![dir.join("a.mp3"), dir.join("b.flac")], 0)
        );
        queue.extend((0..MAX_PENDING + 3).map(|n| dir.join(n.to_string())));
        let (paths, extra) = queue.take();
        assert_eq!(paths.len(), MAX_PENDING);
        assert_eq!(extra, 3);
        assert_eq!(queue.take(), (vec![], 0));
    }

    #[test]
    fn desktop_file_uris_are_decoded_while_network_urls_stay_rejected() {
        let dir = std::env::temp_dir().join("mov-linux-launch");
        let target = dir.join("第三乐章 track 1.flac");
        let file_uri = url::Url::from_file_path(&target).unwrap().to_string();
        let args = [
            "mov-desktop",
            "--flag",
            &file_uri,
            "https://example.test/stream.flac",
            "http://example.test/a.mp3",
        ];
        let paths = argument_paths(args.map(String::from), &dir, &["flac", "mp3"]);
        assert_eq!(paths, vec![target]);
    }
}
