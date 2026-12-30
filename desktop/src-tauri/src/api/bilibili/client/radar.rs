use super::{locale, AppError, AppResult, BTreeMap, BiliClient, BiliMusicUpdateItem, OnceLock, Value};
use regex::Regex;

impl BiliClient {
    pub async fn verify_radar_account(&self, mid: u64) -> AppResult<()> {
        check_radar_account(&self.get_user_info().await?, mid)
    }

    pub async fn classical_radar_page(&self, page: u32) -> AppResult<Vec<BiliMusicUpdateItem>> {
        let page = page.max(1);
        let fresh_type = if page == 1 { "3" } else { "4" };
        let fetch_row = (page.saturating_sub(1)).saturating_mul(4).saturating_add(1);
        let params = BTreeMap::from([
            ("ps".into(), "30".into()),
            ("y_num".into(), "5".into()),
            ("feed_version".into(), "V8".into()),
            ("fresh_type".into(), fresh_type.into()),
            ("fresh_idx".into(), page.to_string()),
            ("fresh_idx_1h".into(), page.to_string()),
            ("fetch_row".into(), fetch_row.to_string()),
            ("web_location".into(), "1430650".into()),
        ]);
        let response = self
            .wbi_get_with_locale(
                "https://api.bilibili.com/x/web-interface/wbi/index/top/feed/rcmd",
                params,
                true,
            )
            .await
            .map_err(|err| {
                if err.to_string().contains("(-101)") {
                    AppError::Other("BILI_RADAR_LOGIN_REQUIRED".into())
                } else {
                    err
                }
            })?;
        let items = response["data"]["item"]
            .as_array()
            .ok_or_else(|| AppError::Api("Missing Bilibili home feed".into()))?;
        Ok(items.iter().filter_map(|item| radar_video(item, true)).collect())
    }

    pub async fn classical_radar_related(&self, bvid: &str) -> AppResult<Vec<BiliMusicUpdateItem>> {
        let bvid = bvid.trim();
        if !bvid.starts_with("BV") {
            return Ok(Vec::new());
        }
        let params = BTreeMap::from([("bvid".into(), bvid.to_string())]);
        let response = self
            .plain_get_with_origin_localized(
                "https://api.bilibili.com/x/web-interface/archive/related",
                params,
                "https://www.bilibili.com/",
                "https://www.bilibili.com",
            )
            .await?;
        let items = response["data"]
            .as_array()
            .ok_or_else(|| AppError::Api("Missing Bilibili related videos".into()))?;
        Ok(items.iter().filter_map(|item| radar_video(item, false)).collect())
    }
}

fn check_radar_account(nav: &Value, mid: u64) -> AppResult<()> {
    match nav["code"].as_i64() {
        Some(0) if mid > 0 && nav["data"]["isLogin"] == true && nav["data"]["mid"] == mid => Ok(()),
        Some(0 | -101) => Err(AppError::Other("BILI_RADAR_LOGIN_REQUIRED".into())),
        _ => Err(AppError::Api("Bilibili session verification failed".into())),
    }
}

// Android also loads this list. Each nonempty line is an independent alternative.
fn radar_video(item: &Value, require_goto_av: bool) -> Option<BiliMusicUpdateItem> {
    static PATTERN: OnceLock<Regex> = OnceLock::new();
    let pattern = PATTERN.get_or_init(|| {
        let rules = include_str!("../../../../radar/bili_classical_patterns.txt");
        let alternatives = rules
            .lines()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .collect::<Vec<_>>();
        Regex::new(&format!("(?i){}", alternatives.join("|"))).unwrap()
    });
    static EXCLUDED: OnceLock<Regex> = OnceLock::new();
    let excluded = EXCLUDED.get_or_init(|| {
        let rules = include_str!("../../../../radar/bili_radar_exclusions.txt").trim();
        Regex::new(&format!("(?i){rules}")).unwrap()
    });
    let bvid = item["bvid"].as_str()?.trim();
    let aid = item["id"].as_u64().or_else(|| item["aid"].as_u64())?;
    let raw_title = item["title"].as_str()?.trim();
    let translated_title = item["translated_title"]
        .as_str()
        .map(str::trim)
        .filter(|s| !s.is_empty());
    let owner = &item["owner"];
    let author = owner["name"].as_str().unwrap_or("").trim();
    let is_excluded = excluded.is_match(raw_title)
        || translated_title.is_some_and(|t| excluded.is_match(t));
    let matches_pattern = pattern.is_match(raw_title)
        || translated_title.is_some_and(|t| pattern.is_match(t))
        || pattern.is_match(author);
    if (require_goto_av && item["goto"] != "av")
        || !item["ad_info"].is_null()
        || !bvid.starts_with("BV")
        || aid == 0
        || raw_title.is_empty()
        || is_excluded
        || !matches_pattern
    {
        return None;
    }
    let (title, original_title) = locale::prefer_translated(translated_title, raw_title);
    let https = |v: &Value| match v.as_str().unwrap_or("") {
        url if url.starts_with("//") => format!("https:{url}"),
        url => url.replacen("http://", "https://", 1),
    };
    Some(BiliMusicUpdateItem {
        bvid: bvid.into(),
        aid,
        title,
        author: author.into(),
        author_mid: owner["mid"].as_u64().unwrap_or(0),
        author_avatar: https(&owner["face"]),
        cover: https(&item["pic"]),
        duration_ms: item["duration"].as_u64().unwrap_or(0).saturating_mul(1000),
        pubdate: item["pubdate"].as_i64().unwrap_or(0),
        partition_name: item["tname"].as_str().unwrap_or("").trim().into(),
        original_title,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn radar_requires_matching_live_account() {
        let nav = json!({"code":0, "data":{"mid":8, "isLogin":true}});
        assert!(check_radar_account(&nav, 8).is_ok());
        assert!(check_radar_account(&nav, 9).is_err());
        assert!(check_radar_account(&json!({"code":-101}), 8).is_err());
        assert!(check_radar_account(&json!({"code":0,"data":{"mid":8,"isLogin":false}}), 8).is_err());
        assert_ne!(check_radar_account(&json!({"code":-352}), 8).unwrap_err().to_string(), "BILI_RADAR_LOGIN_REQUIRED");
    }

    #[test]
    fn radar_only_accepts_playable_classical_recommendations() {
        let mut item = json!({"goto":"av", "id":42, "bvid":"BV1234567890", "duration":90,
            "pic":"//i.example/cover", "owner":{"mid":5, "name":"UP"}});
        for title in [
            "柏林爱乐乐团",
            "贝多芬第五交响曲",
            "BACH / BWV 1007",
            "Op. 27 No. 2",
            "鋼琴協奏曲", "富特文格勒 1942", "历史录音",
        ] {
            item["title"] = json!(title);
            let video = radar_video(&item, true).unwrap();
            assert_eq!((video.aid, video.duration_ms), (42, 90000));
            assert_eq!(video.cover, "https://i.example/cover");
        }
        for title in ["迈巴赫试驾", "古典园林", "新番 OP", "钢琴翻弹", "游戏音乐会", "肖邦钢琴教程", "Bachelor"] {
            item["title"] = json!(title);
            assert!(radar_video(&item, true).is_none());
        }
        item["owner"]["name"] = json!("London Symphony Orchestra");
        assert!(radar_video(&item, true).is_some());
        item["goto"] = json!("live");
        assert!(radar_video(&item, true).is_none());
        item["goto"] = json!("av");
        item["ad_info"] = json!({});
        assert!(radar_video(&item, true).is_none());

        // Related archive items omit `goto` and use `aid`
        let related = json!({"aid":77, "bvid":"BV1999999999", "title":"富特文格勒 1942 贝多芬第九交响曲 历史录音",
            "duration":4200, "pic":"http://i.example/r.jpg", "tname":"演奏", "owner":{"mid":9, "name":"老唱片馆"}});
        let parsed = radar_video(&related, false).unwrap();
        assert_eq!(parsed.aid, 77);
        assert_eq!(parsed.cover, "https://i.example/r.jpg");
        assert_eq!(parsed.partition_name, "演奏");
    }
}
