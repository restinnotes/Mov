use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum MarkerSource { User, BilibiliViewPoint, BilibiliComment, Imported }

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct PlaybackMarker {
    pub id: String,
    pub track_key: String,
    pub position_ms: i64,
    pub label: Option<String>,
    pub source: MarkerSource,
    pub source_ref: Option<String>,
    pub created_at: i64,
    pub updated_at: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ParsedTimestampMarker { pub position_ms: i64, pub label: Option<String> }

pub fn parse_timestamp_markers(text: &str, duration_ms: Option<i64>) -> Vec<ParsedTimestampMarker> {
    let mut out = Vec::new();
    let timestamp_re = regex::Regex::new(r"(?:(?:\d{1,2}:)?\d{1,2}[:：]\d{2})").expect("marker timestamp regex");
    let query_re = regex::Regex::new(r"[?&]t=(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?(?:([0-9]+))?").expect("marker query timestamp regex");
    for line in text.lines() {
        for matched in query_re.captures_iter(line) {
            let whole = matched.get(0).expect("query match");
            let hours = matched.get(1).and_then(|value| value.as_str().parse::<i64>().ok()).unwrap_or(0);
            let minutes = matched.get(2).and_then(|value| value.as_str().parse::<i64>().ok()).unwrap_or(0);
            let seconds = matched.get(3).and_then(|value| value.as_str().parse::<i64>().ok()).unwrap_or(0);
            let plain_seconds = matched.get(4).and_then(|value| value.as_str().parse::<i64>().ok());
            let total_seconds = if plain_seconds.is_some() && matched.get(1).is_none() && matched.get(2).is_none() && matched.get(3).is_none() {
                plain_seconds.unwrap_or(0)
            } else {
                if hours == 0 && minutes == 0 && seconds == 0 || minutes > 59 || seconds > 59 { continue; }
                hours.saturating_mul(3600).saturating_add(minutes.saturating_mul(60)).saturating_add(seconds)
            };
            let position_ms = total_seconds.saturating_mul(1000);
            if total_seconds > 24 * 60 * 60 || duration_ms.is_some_and(|duration| position_ms >= duration) { continue; }
            let label = line[whole.end()..].trim().trim_start_matches(['-', '–', '—', '|', ':', '：']).trim().to_string();
            out.push(ParsedTimestampMarker { position_ms, label: (!label.is_empty()).then_some(label.chars().take(256).collect()) });
        }
        for matched in timestamp_re.find_iter(line) {
            let end = matched.end();
            if line[..matched.start()].chars().last().is_some_and(|ch| ch.is_ascii_digit() || ch == '-' || ch == '+')
                || line[end..].chars().next().is_some_and(|ch| ch.is_ascii_digit()) {
                continue;
            }
            let raw = matched.as_str();
            if !raw.contains(':') && !raw.contains('：') { continue; }
            let parts: Vec<i64> = raw.replace('：', ":").split(':').filter_map(|p| p.parse().ok()).collect();
            if parts.len() < 2 || parts.len() > 3 { continue; }
            let valid = if parts.len() == 2 { parts[0] < 60 && parts[1] < 60 } else { parts[1] < 60 && parts[2] < 60 };
            if line[end..].chars().next().is_some_and(|ch| ch.is_ascii_alphabetic()) { continue; }
            if !valid { continue; }
            let seconds = if parts.len() == 2 { parts[0] * 60 + parts[1] } else { parts[0] * 3600 + parts[1] * 60 + parts[2] };
            let position_ms = seconds * 1000;
            if duration_ms.is_some_and(|duration| position_ms >= duration) { continue; }
            let mut label = line[end..].trim().trim_start_matches(['-', '–', '—', '|', ':', '：']).trim().to_string();
            if let Some(stripped) = label.strip_prefix('[').and_then(|value| value.split_once(']').map(|(_, rest)| rest)) { label = stripped.trim().to_string(); }
            out.push(ParsedTimestampMarker { position_ms, label: (!label.is_empty()).then_some(label.chars().take(256).collect()) });
        }
    }
    out.sort_by_key(|marker| marker.position_ms);
    let mut deduplicated: Vec<ParsedTimestampMarker> = Vec::with_capacity(out.len());
    for marker in out {
        if let Some(existing) = deduplicated.last_mut() {
            if existing.position_ms == marker.position_ms {
                if existing.label.is_none() && marker.label.is_some() { existing.label = marker.label; }
                continue;
            }
        }
        deduplicated.push(marker);
    }
    deduplicated
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn parses_clock_forms_and_rejects_invalid_seconds() {
        let result = parse_timestamp_markers("0:42\n14：32 Adagio\n1:02:35\n?t=872\n?t=1h2m35s\n12:60 bad", Some(4_000_000));
        assert_eq!(result.iter().map(|item| item.position_ms).collect::<Vec<_>>(), vec![42000, 872000, 3755000]);
        assert_eq!(result[1].label.as_deref(), Some("Adagio"));
    }

    #[test]
    fn keeps_label_and_deduplicates_same_position() {
        let result = parse_timestamp_markers("00:42\n00:42 - Intro", Some(42001));
        assert_eq!(result.len(), 1);
        assert_eq!(result[0].label.as_deref(), Some("Intro"));
    }
}
