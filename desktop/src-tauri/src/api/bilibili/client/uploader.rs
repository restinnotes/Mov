use super::{locale, AppError, AppResult, BTreeMap, BiliClient, BiliMusicUpdateItem, Deserialize, Serialize, Value};

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BiliUploaderProfile {
    pub mid: u64,
    pub name: String,
    pub face_url: String,
    pub sign: String,
    pub top_photo_url: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BiliUploaderVideoPage {
    pub page: u32,
    pub page_size: u32,
    pub total: u64,
    pub has_more: bool,
    pub items: Vec<BiliMusicUpdateItem>,
}

fn normalize_https(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.starts_with("//") {
        format!("https:{trimmed}")
    } else {
        trimmed.replacen("http://", "https://", 1)
    }
}

fn parse_duration_ms(raw: &str) -> u64 {
    let mut total: u64 = 0;
    for part in raw.trim().split(':') {
        let Ok(num) = part.trim().parse::<u64>() else {
            return 0;
        };
        total = total.saturating_mul(60).saturating_add(num);
    }
    total.saturating_mul(1000)
}

fn strip_html_tags(raw: &str) -> String {
    let mut out = String::with_capacity(raw.len());
    let mut in_tag = false;
    for ch in raw.chars() {
        match ch {
            '<' => in_tag = true,
            '>' => in_tag = false,
            _ if !in_tag => out.push(ch),
            _ => {}
        }
    }
    out.replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .trim()
        .to_string()
}

impl BiliClient {
    pub async fn get_uploader_profile(&self, mid: u64) -> AppResult<BiliUploaderProfile> {
        if mid == 0 {
            return Err(AppError::Other("Invalid uploader mid".into()));
        }
        let params = BTreeMap::from([
            ("mid".into(), mid.to_string()),
            ("platform".into(), "web".into()),
            ("web_location".into(), "1550101".into()),
        ]);
        let response = self
            .wbi_get_with_locale("https://api.bilibili.com/x/space/wbi/acc/info", params, true)
            .await?;
        let data = &response["data"];
        if data.is_null() {
            return Err(AppError::Api("Missing uploader profile data".into()));
        }
        Ok(parse_uploader_profile(data, mid))
    }

    pub async fn get_uploader_videos(
        &self,
        mid: u64,
        page: u32,
        page_size: u32,
        order: &str,
        keyword: &str,
    ) -> AppResult<BiliUploaderVideoPage> {
        if mid == 0 {
            return Err(AppError::Other("Invalid uploader mid".into()));
        }
        let safe_page = page.max(1);
        let safe_size = page_size.clamp(1, 30);
        let safe_order = match order.trim() {
            "click" | "stow" | "pubdate" => order.trim(),
            _ => "pubdate",
        };
        let params = BTreeMap::from([
            ("mid".into(), mid.to_string()),
            ("pn".into(), safe_page.to_string()),
            ("ps".into(), safe_size.to_string()),
            ("order".into(), safe_order.to_string()),
            ("keyword".into(), keyword.trim().to_string()),
        ]);
        let response = self
            .wbi_get_with_locale("https://api.bilibili.com/x/space/wbi/arc/search", params, true)
            .await?;
        let data = &response["data"];
        if data.is_null() {
            return Err(AppError::Api("Missing uploader video page data".into()));
        }
        Ok(parse_uploader_video_page(data, safe_page, safe_size, mid))
    }
}

fn parse_uploader_profile(data: &Value, fallback_mid: u64) -> BiliUploaderProfile {
    let mid = data["mid"].as_u64().filter(|&m| m > 0).unwrap_or(fallback_mid);
    BiliUploaderProfile {
        mid,
        name: data["name"].as_str().unwrap_or("").trim().to_string(),
        face_url: normalize_https(data["face"].as_str().unwrap_or("")),
        sign: data["sign"].as_str().unwrap_or("").trim().to_string(),
        top_photo_url: normalize_https(data["top_photo"].as_str().unwrap_or("")),
    }
}

fn parse_uploader_video_page(
    data: &Value,
    requested_page: u32,
    requested_page_size: u32,
    fallback_mid: u64,
) -> BiliUploaderVideoPage {
    let vlist = data["list"]["vlist"].as_array().cloned().unwrap_or_default();
    let items: Vec<BiliMusicUpdateItem> = vlist
        .iter()
        .filter_map(|video| {
            let aid = video["aid"].as_u64().unwrap_or(0);
            let bvid = video["bvid"].as_str().unwrap_or("").trim();
            let raw_title = strip_html_tags(video["title"].as_str().unwrap_or(""));
            let translated_title = video["translated_title"]
                .as_str()
                .map(strip_html_tags)
                .filter(|s| !s.is_empty());
            let (title, original_title) =
                locale::prefer_translated(translated_title.as_deref(), &raw_title);
            if aid == 0 || bvid.is_empty() || title.is_empty() {
                return None;
            }
            Some(BiliMusicUpdateItem {
                bvid: bvid.to_string(),
                aid,
                title,
                author: video["author"].as_str().unwrap_or("").trim().to_string(),
                author_mid: video["mid"].as_u64().filter(|&m| m > 0).unwrap_or(fallback_mid),
                author_avatar: String::new(),
                cover: normalize_https(video["pic"].as_str().unwrap_or("")),
                duration_ms: parse_duration_ms(video["length"].as_str().unwrap_or("")),
                pubdate: video["created"].as_i64().unwrap_or(0),
                partition_name: String::new(),
                original_title,
            })
        })
        .collect();
    let page_obj = &data["page"];
    let page = page_obj["pn"].as_u64().map(|v| v as u32).unwrap_or(requested_page).max(1);
    let page_size = page_obj["ps"].as_u64().map(|v| v as u32).unwrap_or(requested_page_size).max(1);
    let total = page_obj["count"].as_u64().unwrap_or(items.len() as u64).max(items.len() as u64);
    BiliUploaderVideoPage {
        page,
        page_size,
        total,
        has_more: (page as u64).saturating_mul(page_size as u64) < total,
        items,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn parses_uploader_profile_and_video_page() {
        let profile = parse_uploader_profile(
            &json!({
                "mid": 123,
                "name": "古典唱片馆",
                "face": "//i0.hdslb.com/a.jpg",
                "sign": "分享历史录音",
                "top_photo": "http://i0.hdslb.com/b.jpg"
            }),
            999,
        );
        assert_eq!(profile.mid, 123);
        assert_eq!(profile.face_url, "https://i0.hdslb.com/a.jpg");
        assert_eq!(profile.top_photo_url, "https://i0.hdslb.com/b.jpg");

        let page = parse_uploader_video_page(
            &json!({
                "page": { "pn": 1, "ps": 20, "count": 45 },
                "list": {
                    "vlist": [{
                        "aid": 88,
                        "bvid": "BV1234567890",
                        "title": "<em>贝多芬</em> 第九交响曲",
                        "pic": "//i0.hdslb.com/c.jpg",
                        "length": "1:02:03",
                        "mid": 123,
                        "author": "古典唱片馆",
                        "created": 1700000000
                    }]
                }
            }),
            1,
            20,
            999,
        );
        assert!(page.has_more);
        assert_eq!(page.total, 45);
        assert_eq!(page.items.len(), 1);
        assert_eq!(page.items[0].title, "贝多芬 第九交响曲");
        assert_eq!(page.items[0].duration_ms, 3723000);
    }
}
