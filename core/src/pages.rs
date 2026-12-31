//! High-level YouTube Music page calls exposed to Android over UniFFI.
//!
//! Ported from `ytm-rs/src/ytm.rs`: anonymous and signed-in browse, search,
//! library, history, likes and account calls.

use std::path::PathBuf;
use std::sync::Arc;

use serde_json::{json, Value};

use crate::api::Api;
use crate::parse;
use crate::types::*;
use crate::CoreError;

/// Fixed continuation tokens of the saved playlists and albums grids.
const SAVED_PLAYLISTS: &str =
    "4qmFsgIrEhdGRW11c2ljX2xpa2VkX3BsYXlsaXN0cxoQZ2dNR0tnUUlBQkFCb0FZQg%3D%3D";
const SAVED_ALBUMS: &str =
    "4qmFsgIoEhRGRW11c2ljX2xpa2VkX2FsYnVtcxoQZ2dNR0tnUUlBQkFCb0FZQg%3D%3D";
/// Selection of the history shelf (newest first).
const HISTORY_PARAMS: &str = "oggECgIIAQ%3D%3D";

#[derive(uniffi::Object)]
pub struct YtmClient {
    api: Api,
}

#[uniffi::export]
impl YtmClient {
    /// True when a Google account session is active.
    pub fn signed_in(&self) -> bool {
        self.api.signed_in()
    }

    /// The current cookie header of the session, for the app's encrypted store.
    /// `None` when signed out. Never log this value.
    pub fn session_cookie(&self) -> Option<String> {
        self.api.cookie()
    }

    /// Restore a saved cookie header at startup, without a network check.
    /// Returns true when the session is active.
    pub fn restore_session(
        &self,
        cookie: String,
        session_index: u32,
        page_id: Option<String>,
        visitor_data: Option<String>,
    ) -> bool {
        self.api.restore_session(&cookie, session_index, page_id, visitor_data)
    }

    pub fn session_index(&self) -> u32 {
        self.api.session_index()
    }

    pub fn session_page_id(&self) -> Option<String> {
        self.api.session_page_id()
    }

    pub fn session_visitor_data(&self) -> Option<String> {
        self.api.session_visitor_data()
    }

    /// Forget the signed-in session.
    pub fn sign_out(&self) {
        self.api.sign_out();
    }
}

#[uniffi::export(async_runtime = "tokio")]
impl YtmClient {
    /// `data_dir` is a private app directory for the cached visitor ID.
    #[uniffi::constructor]
    pub fn new(data_dir: String) -> Arc<Self> {
        let _ = std::fs::create_dir_all(&data_dir);
        Arc::new(Self {
            api: Api::new(PathBuf::from(data_dir)),
        })
    }

    /// Check the cookies captured by the sign-in WebView with YouTube and keep
    /// the session. Returns the account name and photo.
    pub async fn sign_in(&self, cookie: String) -> Result<Account, CoreError> {
        self.api.sign_in(&cookie).await?;
        let account = match self.api.call_signed("account/account_menu", json!({})).await {
            Ok(v) => parse::parse_account_menu(&v),
            Err(_) => None,
        }
        .unwrap_or(Account {
            name: None,
            photo: None,
        });
        Ok(account)
    }

    /// The signed-in account's name and photo.
    pub async fn account(&self) -> Result<Account, CoreError> {
        let v = self.api.call_signed("account/account_menu", json!({})).await?;
        parse::parse_account_menu(&v)
            .ok_or_else(|| CoreError::Failed("Could not read the account".into()))
    }

    /// The Home feed. `params` selects a mood chip. Signed in, the feed is the
    /// account's own.
    pub async fn home(&self, params: Option<String>) -> Result<HomePage, CoreError> {
        let mut body = json!({ "browseId": "FEmusic_home" });
        if let Some(p) = params {
            body["params"] = json!(p);
        }
        let v = self.api.call_user("browse", body).await?;
        Ok(parse::parse_home(&v, false))
    }

    /// The next page of the Home feed.
    pub async fn home_more(&self, token: String) -> Result<HomePage, CoreError> {
        let v = self
            .api
            .call_user("browse", json!({ "continuation": token }))
            .await?;
        Ok(parse::parse_home_more(&v, false))
    }

    /// One page of a filtered search.
    pub async fn search(
        &self,
        query: String,
        filter: SearchFilter,
    ) -> Result<SearchPage, CoreError> {
        let v = self
            .api
            .call_user(
                "search",
                json!({ "query": query, "params": filter.params() }),
            )
            .await?;
        Ok(parse::parse_search(&v, filter))
    }

    /// The next page of a filtered search.
    pub async fn search_more(
        &self,
        token: String,
        filter: SearchFilter,
    ) -> Result<SearchPage, CoreError> {
        let v = self
            .api
            .call_user("search", json!({ "continuation": token }))
            .await?;
        Ok(parse::parse_search(&v, filter))
    }

    /// YouTube Music's own answer to a search: Top result, spelling, and the
    /// artists, albums and playlists it ranked.
    pub async fn search_lead(&self, query: String) -> Result<SearchLead, CoreError> {
        let v = self
            .api
            .call_user("search", json!({ "query": query }))
            .await?;
        Ok(parse::parse_lead(&v))
    }

    /// Search terms and likely hits for `input`.
    pub async fn suggestions(&self, input: String) -> Result<Suggestions, CoreError> {
        let v = self
            .api
            .call_user("music/get_search_suggestions", json!({ "input": input }))
            .await?;
        Ok(parse::parse_suggestions_page(&v))
    }

    /// An album page with its tracks.
    pub async fn album(&self, id: String) -> Result<Collection, CoreError> {
        let v = self
            .api
            .call_user("browse", json!({ "browseId": id }))
            .await?;
        parse::parse_album(&v, &id).ok_or_else(|| {
            CoreError::Failed("YouTube Music returned an empty album".into())
        })
    }

    /// A playlist or mix page, all pages loaded (mixes stop at the length in
    /// their header or 500 songs). `FEmusic_liked_videos` loads the library's
    /// saved songs, signed in.
    pub async fn playlist(&self, id: String) -> Result<Collection, CoreError> {
        if id == parse::LIBRARY_SONGS {
            let v = self
                .api
                .call_signed("browse", json!({ "browseId": parse::LIBRARY_SONGS }))
                .await?;
            let (mut pl, token) = parse::parse_library_songs(&v);
            self.more_tracks(&mut pl, token).await;
            return Ok(pl);
        }
        let browse = if id.starts_with("MPSP") {
            id.clone()
        } else {
            format!("VL{id}")
        };
        let v = self.api.call_user("browse", json!({ "browseId": browse })).await?;
        let Some((mut pl, first_token)) = parse::parse_playlist(&v, &id) else {
            return Err(CoreError::Failed(
                "YouTube Music returned an empty playlist".into(),
            ));
        };
        let all = if id.starts_with("RD") {
            pl.count.map_or(500, |c| c as usize)
        } else {
            usize::MAX
        };
        let mut token = first_token;
        let mut pages = 0;
        while pl.tracks.len() < all {
            let Some(t) = token.take() else { break };
            if pages >= 40 {
                break;
            }
            let more = self
                .api
                .call_user("browse", json!({ "continuation": t }))
                .await?;
            let Some((tracks, next)) = parse::parse_playlist_more(&more) else {
                break;
            };
            if tracks.is_empty() {
                break;
            }
            token = next;
            pl.tracks.extend(tracks);
            pages += 1;
        }
        pl.tracks.truncate(all);
        Ok(pl)
    }

    /// The playlists saved to the library (Library › Playlists).
    pub async fn library_playlists(&self) -> Result<Vec<Card>, CoreError> {
        let v = self
            .api
            .call_signed("browse", json!({ "continuation": SAVED_PLAYLISTS }))
            .await?;
        let (mut cards, token) = parse::parse_saved_page(&v);
        self.more_saved(&mut cards, token).await;
        Ok(cards)
    }

    /// The albums saved to the library (Library › Albums).
    pub async fn library_albums(&self) -> Result<Vec<Card>, CoreError> {
        let v = self
            .api
            .call_signed("browse", json!({ "continuation": SAVED_ALBUMS }))
            .await?;
        let (mut cards, token) = parse::parse_saved_page(&v);
        self.more_saved(&mut cards, token).await;
        Ok(cards)
    }

    /// The artists the account subscribes to (Library › Artists).
    pub async fn library_artists(&self) -> Result<Vec<Card>, CoreError> {
        let v = self
            .api
            .call_signed(
                "browse",
                json!({ "browseId": "FEmusic_library_corpus_artists" }),
            )
            .await?;
        let (mut cards, mut token) = parse::parse_subscribed_artists(&v);
        for _ in 0..100 {
            let Some(t) = token.take() else { break };
            let Ok(more) = self
                .api
                .call_signed("browse", json!({ "continuation": t }))
                .await
            else {
                break;
            };
            let (more, next) = parse::parse_subscribed_artists_more(&more);
            if more.is_empty() {
                break;
            }
            cards.extend(more);
            token = next;
        }
        Ok(cards)
    }

    /// Recently played songs, newest first.
    pub async fn history(&self) -> Result<Vec<Track>, CoreError> {
        let v = self
            .api
            .call_signed(
                "browse",
                json!({ "browseId": "FEmusic_history", "params": HISTORY_PARAMS }),
            )
            .await?;
        Ok(parse::parse_history(&v))
    }

    /// Like or un-like a song for the signed-in account.
    pub async fn like(&self, video_id: String, like: bool) -> Result<(), CoreError> {
        let endpoint = if like { "like/like" } else { "like/removelike" };
        write(&self.api, endpoint, json!({ "target": { "videoId": video_id } })).await
    }

    /// Dislike a song for the signed-in account.
    pub async fn dislike(&self, video_id: String) -> Result<(), CoreError> {
        write(
            &self.api,
            "like/dislike",
            json!({ "target": { "videoId": video_id } }),
        )
        .await
    }

    /// The signed-in account's rating of a song, when YouTube reports one.
    pub async fn rating(&self, video_id: String) -> Result<Option<Rating>, CoreError> {
        let v = self
            .api
            .call_signed("next", json!({ "videoId": video_id, "isAudioOnly": true }))
            .await?;
        Ok(parse::parse_song_rating(&v, &video_id))
    }

    /// An artist page: top songs, releases, videos, playlists and similar.
    pub async fn artist(&self, id: String) -> Result<ArtistPage, CoreError> {
        let v = self
            .api
            .call_user("browse", json!({ "browseId": id }))
            .await?;
        parse::parse_artist(&v, &id).ok_or_else(|| {
            CoreError::Failed("YouTube Music returned an empty artist page".into())
        })
    }

    /// A playable audio stream for a song or video id. Signed out: visionOS
    /// first, then iOS Producer for songs visionOS refuses.
    pub async fn stream(&self, video_id: String) -> Result<StreamInfo, CoreError> {
        crate::player::resolve_audio(&self.api, &video_id)
            .await
            .map_err(Into::into)
    }

    /// The HLS audio playlist for a song, for networks that cut the
    /// visionOS file URLs off at 1 MiB.
    pub async fn stream_hls(&self, video_id: String) -> Result<StreamInfo, CoreError> {
        crate::player::hls_audio(&self.api, &video_id)
            .await
            .map_err(Into::into)
    }

    /// A playable video stream for a song or video id. `max_height` limits the
    /// picture size; 0 picks the best up to 1080p.
    pub async fn video_stream(&self, video_id: String, max_height: u32) -> Result<VideoStream, CoreError> {
        crate::player::resolve_video(&self.api, &video_id, max_height)
            .await
            .map_err(Into::into)
    }

    /// The HLS master manifest for a song's video (all picture sizes and the
    /// audio track), for networks that cut the visionOS file URLs off at 1 MiB.
    pub async fn video_hls(&self, video_id: String) -> Result<VideoHls, CoreError> {
        crate::player::hls_video(&self.api, &video_id)
            .await
            .map_err(Into::into)
    }

    /// The next page of an artist's release shelf ("Show more").
    pub async fn artist_releases(
        &self,
        browse_id: String,
        params: String,
        continuation: Option<String>,
    ) -> Result<ReleasePage, CoreError> {
        let mut body = json!({ "browseId": browse_id, "params": params });
        if let Some(token) = &continuation {
            body["continuation"] = json!(token);
        }
        let v = self.api.call_user("browse", body).await?;
        parse::parse_artist_releases(&v, continuation.as_deref()).map_err(Into::into)
    }
}

impl YtmClient {
    /// Load the remaining pages of a library songs list into `pl`.
    async fn more_tracks(&self, pl: &mut Collection, mut token: Option<String>) {
        for _ in 0..40 {
            let Some(t) = token.take() else { break };
            let Ok(more) = self
                .api
                .call_signed("browse", json!({ "continuation": t }))
                .await
            else {
                break;
            };
            let Some((tracks, next)) = parse::parse_playlist_more(&more) else {
                break;
            };
            if tracks.is_empty() {
                break;
            }
            token = next;
            pl.tracks.extend(tracks);
        }
    }

    /// Load the remaining pages of a saved playlists or albums grid.
    async fn more_saved(&self, cards: &mut Vec<Card>, mut token: Option<String>) {
        for _ in 0..100 {
            let Some(t) = token.take() else { break };
            // A later page failing keeps the pages already loaded.
            let Ok(v) = self
                .api
                .call_signed("browse", json!({ "continuation": t }))
                .await
            else {
                break;
            };
            let (more, next) = parse::parse_saved_more(&v);
            if more.is_empty() {
                break;
            }
            cards.extend(more);
            token = next;
        }
    }
}

/// A signed-in edit: fails when YouTube rejects the change.
async fn write(api: &Api, endpoint: &str, body: Value) -> Result<(), CoreError> {
    let value = api.call_signed(endpoint, body).await?;
    if value["status"].as_str().is_some_and(|s| !s.contains("SUCCEEDED")) {
        return Err(CoreError::Failed("YouTube Music rejected the change".into()));
    }
    Ok(())
}
