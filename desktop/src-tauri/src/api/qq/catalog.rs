use super::client::{qq_filename_candidates, QqMusicClient, QqSearchResult, QqSongUrl};
use super::protocol::{self, field};
use crate::{
    error::{AppError, AppResult},
    state::AppState,
};
use serde_json::{json, Value};
use tauri::State;

fn clean(v: &Value, k: &str) -> String {
    field(v, k)
        .replace("<em>", "")
        .replace("</em>", "")
        .replace("&amp;", "&")
}
fn list(v: &Value, k: &str) -> AppResult<Vec<Value>> {
    v[k].as_array()
        .cloned()
        .ok_or_else(|| AppError::Api(format!("QQ missing {k}")))
}
fn song(v: &Value) -> Option<QqSearchResult> {
    let mid = field(v, "mid");
    if mid.is_empty() {
        return None;
    }
    let singers = v["singer"].as_array()?;
    let pay = &v["pay"];
    Some(QqSearchResult {
        song_mid: mid,
        song_name: clean(v, "name"),
        artists: singers.iter().map(|s| clean(s, "name")).collect(),
        album_name: clean(&v["album"], "name"),
        album_mid: v["album"]["mid"].as_str().map(String::from),
        singer_mid: singers
            .first()
            .and_then(|s| s["mid"].as_str())
            .map(String::from),
        duration_ms: v["interval"].as_u64().unwrap_or_default() * 1000,
        fee: if pay["pay_play"] == 1 || pay["pay_month"] == 1 {
            1
        } else if v["fnote"] == 4009 || v["action"]["msgid"] == 23 {
            2
        } else {
            0
        },
    })
}
fn row(v: &Value) -> Option<Value> {
    let s = song(v)?;
    let mid = s.album_mid.unwrap_or_default();
    Some(
        json!({"id":format!("qq:{}",s.song_mid),"title":s.song_name,"artist":s.artists.join(" / "),
        "album":s.album_name,"album_id":v["album"]["id"],"duration_ms":s.duration_ms,"source":"qq",
        "cover_url":format!("https://y.gtimg.cn/music/photo_new/T002R500x500M000{mid}.jpg"),
        "disc":v["index_cd"].as_i64().unwrap_or_default()+1,"number":v["index_album"],
        "year":v["time_public"],"fee":s.fee}),
    )
}
fn collection(v: &Value, kind: &str) -> Option<Value> {
    let mut normalized;
    let v = if kind == "mine" {
        normalized = v.clone();
        for (key, aliases) in [
            ("title", &["dirName", "name", "dissname"][..]),
            ("nick", &["nickname"][..]),
            ("picurl", &["picUrl", "cover", "logo"][..]),
            ("songnum", &["songNum", "song_cnt"][..]),
        ] {
            if field(v, key).is_empty() {
                if let Some(alias) = aliases.iter().find(|&&k| !field(v, k).is_empty()) {
                    normalized[key] = v[*alias].clone();
                }
            }
        }
        &normalized
    } else {
        v
    };
    let (id, title, artist, cover, count, date) = match kind {
        "album" => (
            "albummid",
            "name",
            "singer",
            "pic",
            "song_num",
            "publish_date",
        ),
        "mine" => ("tid", "title", "nick", "picurl", "songnum", ""),
        _ => (
            "dissid",
            "dissname",
            "nickname",
            "logo",
            "songnum",
            "createtime",
        ),
    };
    let mut key = field(v, id);
    if key.is_empty() {
        key = field(v, "id")
    }
    if key.is_empty() || key == "0" {
        return None;
    }
    Some(
        json!({"key":key,"numeric":field(v,"id"),"title":clean(v,title),"artist":clean(v,artist),
        "cover_url":field(v,cover).replacen("http://","https://",1),"count":v[count],"year":field(v,date).chars().take(4).collect::<String>()}),
    )
}
impl QqMusicClient {
    async fn query(
        &self,
        q: &str,
        kind: &str,
        page: u32,
        limit: u32,
    ) -> AppResult<(Vec<Value>, bool)> {
        let (t, k) = match kind {
            "album" => (2, "item_album"),
            "playlist" => (3, "item_songlist"),
            _ => (0, "item_song"),
        };
        let d=self.rpc("music.search.SearchCgiService","DoSearchForQQMusicMobile",json!({
            "query":q,"search_type":t,"page_num":page,"num_per_page":limit,"highlight":false,"grp":true,
            "searchid":chrono::Utc::now().timestamp_micros().to_string()
        }),&Value::Null).await?;
        if d["meta"]["is_filter"].as_i64().unwrap_or(0) < 0 {
            return Err(AppError::Api("QQ search unavailable".into()));
        }
        let rows = list(&d["body"], k)?;
        let more = !rows.is_empty()
            && d["meta"]["nextpage"] != -1
            && (rows.len() >= limit as usize
                || d["meta"]["nextpage"].as_u64().unwrap_or(0) > page as u64);
        Ok((rows, more))
    }
    pub async fn search(&self, q: &str, page: u32, limit: u32) -> AppResult<Vec<QqSearchResult>> {
        Ok(self
            .query(q, "song", page, limit)
            .await?
            .0
            .iter()
            .filter_map(song)
            .collect())
    }
    async fn tracks(&self, id: &str, album: bool) -> AppResult<Vec<Value>> {
        let mut rows = Vec::new();
        let mut offset = 0;
        loop {
            let (d, key, total) = if album {
                let mut param = json!({"begin":offset,"num":100});
                if let Ok(id) = id.parse::<u64>() {
                    param["albumId"] = json!(id)
                } else {
                    param["albumMid"] = json!(id)
                }
                (
                    self.rpc(
                        "music.musichallAlbum.AlbumSongList",
                        "GetAlbumSongList",
                        param,
                        &Value::Null,
                    )
                    .await?,
                    "songList",
                    "totalNum",
                )
            } else {
                let auth = self.session(None).await.unwrap_or_default();
                (self.rpc("music.srfDissInfo.DissInfo","CgiGetDiss",json!({"disstid":id.parse::<u64>().unwrap_or_default(),"song_begin":offset,"song_num":100,"orderlist":true}),&auth).await?,"songlist","total_song_num")
            };
            let batch = list(&d, key)?;
            let n = batch.len();
            offset += n;
            rows.extend(
                batch
                    .iter()
                    .filter_map(|i| row(if album { &i["songInfo"] } else { i })),
            );
            if offset >= d[total].as_u64().unwrap_or_default() as usize && d["hasmore"] != true {
                break;
            }
            if n == 0 || offset >= 100000 {
                return Err(AppError::Api("QQ incomplete track list".into()));
            }
        }
        if album {
            rows.sort_by_key(|row| {
                (
                    row["disc"].as_u64().unwrap_or(1),
                    row["number"]
                        .as_u64()
                        .filter(|n| *n > 0)
                        .unwrap_or(u64::MAX),
                )
            });
        }
        Ok(rows)
    }
    pub async fn get_song_url(&self, mid: &str, quality: &str) -> AppResult<QqSongUrl> {
        let d = self
            .rpc(
                "music.pf_song_detail_svr",
                "get_song_detail_yqq",
                json!({"song_mid":mid}),
                &Value::Null,
            )
            .await?;
        let info = &d["track_info"];
        let media = info["file"]["media_mid"]
            .as_str()
            .filter(|s| !s.is_empty())
            .unwrap_or(mid);
        let mut auth = self.session(None).await.unwrap_or_default();
        let mut reason = if song(info).is_some_and(|s| s.fee == 1) {
            "vip"
        } else {
            "unavailable"
        };
        for attempt in 0..2 {
            let logged = !auth.is_null() && auth["expired"] != true;
            let candidates =
                qq_filename_candidates(media, if logged { quality } else { "standard" });
            let names: Vec<_> = candidates.iter().map(|c| &c.0).collect();
            let n = names.len();
            let data = match self.rpc("vkey.GetVkeyServer","CgiGetVkey",json!({"guid":"10000","songmid":vec![mid;n],
                "songtype":vec![info["type"].as_u64().unwrap_or_default();n],"filename":names,
                "uin":if logged{field(&auth,"str_musicid")}else{"0".into()},"loginflag":if logged{1}else{0},"platform":"20"}),&auth).await {
                Err(AppError::Api(msg)) if attempt == 0 && logged && msg == "qq_expired" => {
                    auth = self.session(Some(&auth)).await?;
                    continue;
                }
                result => result?,
            };
            let entries = list(&data, "midurlinfo")?;
            for (name, bitrate, format) in candidates {
                for item in &entries {
                    if item["songmid"] != mid {
                        continue;
                    }
                    if item["pneed"] == 1 || item["pneedbuy"] == 1 {
                        reason = "vip"
                    }
                    if !field(item, "opi30surl").is_empty()
                        || field(item, "purl").starts_with("RS02")
                    {
                        reason = "preview"
                    }
                    if let Some(url) = full_url(item, &name, &data["sip"]) {
                        return Ok(QqSongUrl {
                            url: Some(url),
                            bitrate,
                            format,
                        });
                    }
                }
            }
            if attempt == 0
                && logged
                && entries
                    .iter()
                    .any(|i| matches!(i["result"].as_i64(), Some(1000 | 104400 | 104401)))
            {
                auth = self.session(Some(&auth)).await?;
                continue;
            }
            break;
        }
        if auth["expired"] == true {
            reason = "expired"
        }
        Err(AppError::Api(format!("qq_{reason}")))
    }
}
fn full_url(item: &Value, name: &str, sip: &Value) -> Option<String> {
    if item["result"] != 0
        || item["is_preview"] == 1
        || item["is_preview"] == true
        || !field(item, "ekey").is_empty()
    {
        return None;
    }
    let p = item["purl"].as_str()?;
    let base = sip
        .as_array()?
        .iter()
        .filter_map(Value::as_str)
        .find(|s| s.starts_with("https://"))
        .unwrap_or("https://dl.stream.qqmusic.qq.com/");
    let url = url::Url::parse(base).ok()?.join(p).ok()?;
    let host = url.host_str()?;
    (url.scheme() == "https"
        && (host.ends_with(".qq.com") || host.ends_with(".qqmusic.com"))
        && url.path_segments()?.next_back()? == name
        && !p.contains("trial")
        && !p.contains("preview"))
    .then(|| url.to_string())
}

#[tauri::command]
pub async fn qq_browse(
    state: State<'_, AppState>,
    kind: String,
    query: String,
    page: u32,
) -> AppResult<Value> {
    let client = state.qq();
    let (items, more) = match kind.as_str() {
        "albumTracks" | "playlistTracks" => {
            (client.tracks(&query, kind == "albumTracks").await?, false)
        }
        "mine" => {
            let auth = client.checked_session().await?;
            if auth.is_null() || auth["expired"] == true {
                return Err(AppError::Api("qq_expired".into()));
            }
            let v = client
                .rpc(
                    "music.musicasset.PlaylistBaseRead",
                    "GetPlaylistByUin",
                    json!({"uin":auth["str_musicid"]}),
                    &auth,
                )
                .await?;
            let mut playlists = list(&v, "v_playlist")?;
            if let Some(euin) = auth["encryptUin"].as_str() {
                let mut offset = 0;
                loop {
                    let favorites = client
                        .rpc(
                            "music.musicasset.PlaylistFavRead",
                            "CgiGetPlaylistFavInfo",
                            json!({"uin":euin,"offset":offset,"size":50}),
                            &auth,
                        )
                        .await?;
                    let batch = list(&favorites, "v_list")?;
                    if batch.is_empty() {
                        break;
                    }
                    offset += batch.len();
                    playlists.extend(batch);
                    if favorites["hasmore"] != 1 || offset >= 10000 {
                        break;
                    }
                }
            }
            (
                playlists
                    .iter()
                    .filter_map(|v| collection(v, "mine"))
                    .collect(),
                false,
            )
        }
        _ => {
            let (values, more) = client.query(&query, &kind, page, 20).await?;
            (
                values
                    .iter()
                    .filter_map(|v| {
                        if kind == "song" {
                            row(v)
                        } else {
                            collection(v, &kind)
                        }
                    })
                    .collect(),
                more,
            )
        }
    };
    Ok(json!({"items":items,"more":more}))
}
#[tauri::command]
pub async fn qq_account(
    state: State<'_, AppState>,
    action: String,
    input: Option<String>,
) -> AppResult<String> {
    match action.as_str() {
        "logout" => {
            protocol::logout().await?;
            Ok(String::new())
        }
        "import" => protocol::import(&state.qq(), &input.unwrap_or_default()).await,
        _ => {
            let auth = state.qq().checked_session().await?;
            Ok(if auth["expired"] == true {
                "expired".into()
            } else {
                field(&auth, "str_musicid")
            })
        }
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[tokio::test]
    #[ignore = "Requires the public QQ Music catalog"]
    async fn public_catalog() {
        let client = QqMusicClient::new(&reqwest::Client::new());
        let (albums, _) = client.query("Furtwängler", "album", 1, 20).await.unwrap();
        assert!(!albums.is_empty());
        let tracks = client.tracks("000bJpjc2qzNOO", true).await.unwrap();
        assert_eq!(tracks.len(), 4);
        assert_eq!(tracks[0]["number"], 1);
        assert_eq!(tracks[3]["number"], 4);
        assert!(!client.search("Karajan", 1, 20).await.unwrap().is_empty());
    }

    #[test]
    fn metadata() {
        let v = json!({"mid":"abc","singer":[{"name":"A"}],"name":"<em>X</em>","index_cd":1,"pay":{"pay_play":1}});
        let s = row(&v).unwrap();
        assert_eq!(s["disc"], 2);
        assert_eq!(s["title"], "X");
        assert_eq!(s["fee"], 1);
        assert_eq!(
            collection(
                &json!({"albummid":"abc","publish_date":"1963-01-01"}),
                "album"
            )
            .unwrap()["year"],
            "1963"
        );
    }
    #[test]
    fn rejects_samples() {
        let sip = json!(["https://dl.stream.qqmusic.qq.com/"]);
        for path in [
            "RS02abc.mp3",
            "M500abc.mgg",
            "https://other.example/M500abc.mp3",
            "M500abc.mp3?preview=1",
        ] {
            assert!(full_url(&json!({"result":0,"purl":path}), "M500abc.mp3", &sip).is_none());
        }
        assert!(full_url(
            &json!({"result":0,"purl":"M500abc.mp3?vkey=x"}),
            "M500abc.mp3",
            &sip
        )
        .is_some());
    }
}
