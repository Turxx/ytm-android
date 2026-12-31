//! YouTube Music InnerTube transport (the `WEB_REMIX` client).
//!
//! Ported from `ytm-rs/src/ytmapi.rs` and the signed-in `Session` of
//! `ytm-rs/src/webmusic.rs`: reads the current client version and visitor ID
//! from music.youtube.com, then POSTs to `/youtubei/v1/<endpoint>` as the web
//! client does. A signed-in session (captured by the Android sign-in WebView)
//! adds the cookie, `SAPISIDHASH` authorization and account headers.

use std::path::PathBuf;
use std::sync::atomic::{AtomicU64, Ordering::Relaxed};
use std::sync::RwLock;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use anyhow::{anyhow, bail, Result};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use sha1::{Digest, Sha1};
use tokio::sync::Mutex;

pub const ORIGIN: &str = "https://music.youtube.com";
/// Used until the live version is read from music.youtube.com.
const FALLBACK_VERSION: &str = "1.20261006.10.00";
/// How long a scraped client version and visitor ID are trusted.
const REFRESH_SECS: u64 = 24 * 3600;
/// Accepts YouTube's cookie consent, so anonymous requests get content.
pub(crate) const CONSENT: &str = "SOCS=CAISAiAD";
/// Browser user agent, as ytm-rs sends (`webmusic::UA`).
pub const UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36";

/// Client version and visitor ID read from music.youtube.com, cached on disk.
#[derive(Default, Clone, Serialize, Deserialize)]
struct Web {
    version: String,
    visitor_data: String,
    /// Unix seconds when read.
    at: u64,
}

/// The signed-in Google session: the youtube.com cookies the sign-in WebView
/// captured, and which account and channel they belong to.
#[derive(Clone)]
pub struct Session {
    cookie: String,
    session_index: u32,
    /// Brand channel to act as (`X-Goog-PageId`), when it isn't the account's own.
    page_id: Option<String>,
    /// The signed-in browser's visitor ID.
    visitor_data: Option<String>,
}

impl Session {
    pub fn new(
        cookie: String,
        session_index: u32,
        page_id: Option<String>,
        visitor_data: Option<String>,
    ) -> Self {
        Self {
            cookie,
            session_index,
            page_id,
            visitor_data,
        }
    }

    fn get(&self, name: &str) -> Option<&str> {
        self.cookie
            .split(';')
            .find_map(|kv| kv.trim().strip_prefix(name)?.strip_prefix('='))
    }

    /// Whether the cookie header carries a first-party SAPISID cookie needed
    /// by music.youtube.com.
    pub fn has_auth_cookie(&self) -> bool {
        ["SAPISID", "__Secure-1PAPISID"]
            .iter()
            .any(|name| self.get(name).is_some_and(|v| !v.trim().is_empty()))
    }

    /// `SAPISIDHASH` authorization, as the web clients send it.
    fn authorization(&self, origin: &str) -> Result<String> {
        let ts = unix_secs();
        let parts: Vec<String> = [
            ("SAPISIDHASH", "SAPISID"),
            ("SAPISID1PHASH", "__Secure-1PAPISID"),
            ("SAPISID3PHASH", "__Secure-3PAPISID"),
        ]
        .iter()
        .filter_map(|(scheme, cookie)| {
            let sid = self.get(cookie)?;
            let hash = Sha1::digest(format!("{ts} {sid} {origin}"));
            Some(format!("{scheme} {ts}_{hash:x}"))
        })
        .collect();
        anyhow::ensure!(!parts.is_empty(), "signed-in session has no SAPISID cookie");
        Ok(parts.join(" "))
    }

    /// Add the signed-in headers for a request to `origin`.
    fn sign(&self, req: reqwest::RequestBuilder, origin: &str) -> Result<reqwest::RequestBuilder> {
        let mut req = req
            .header("Cookie", &self.cookie)
            .header("Authorization", self.authorization(origin)?)
            .header("X-Goog-AuthUser", self.session_index.to_string());
        if let Some(p) = &self.page_id {
            req = req.header("X-Goog-PageId", p);
        }
        Ok(req)
    }

    /// Google keeps a signed-in session alive by replacing its cookies as it is
    /// used (`__Secure-1PSIDTS`, `SIDCC`, …). The session with these
    /// `Set-Cookie` headers applied, when they change anything. Only
    /// youtube.com-wide cookies count, and deletions are left out.
    pub fn updated<'a>(&self, set_cookies: impl IntoIterator<Item = &'a str>) -> Option<Self> {
        let year = 1970 + unix_secs() / 31_556_952;
        let mut jar: Vec<(String, String)> = self
            .cookie
            .split(';')
            .filter_map(|kv| kv.trim().split_once('=').map(|(k, v)| (k.to_owned(), v.to_owned())))
            .collect();
        let mut changed = false;
        for line in set_cookies {
            let mut parts = line.split(';');
            let Some((name, value)) = parts.next().and_then(|kv| kv.trim().split_once('=')) else {
                continue;
            };
            let attr = |key: &str| {
                parts
                    .clone()
                    .find_map(|a| {
                        a.trim()
                            .split_once('=')
                            .filter(|(k, _)| k.eq_ignore_ascii_case(key))
                            .map(|(_, v)| v.trim())
                    })
            };
            let wide = attr("domain")
                .is_some_and(|d| d.trim_start_matches('.').eq_ignore_ascii_case("youtube.com"));
            let gone = value.is_empty()
                || attr("max-age").is_some_and(|a| a.parse::<i64>().is_ok_and(|a| a <= 0))
                || attr("expires")
                    .and_then(|e| e.split(|c: char| !c.is_ascii_digit()).find(|t| t.len() == 4)?.parse::<u64>().ok())
                    .is_some_and(|y| y < year);
            if !wide || gone {
                continue;
            }
            match jar.iter_mut().find(|(k, _)| k == name) {
                Some((_, v)) if v == value => {}
                Some((_, v)) => {
                    *v = value.to_owned();
                    changed = true;
                }
                None => {
                    jar.push((name.to_owned(), value.to_owned()));
                    changed = true;
                }
            }
        }
        changed.then(|| Self {
            cookie: jar
                .iter()
                .map(|(k, v)| format!("{k}={v}"))
                .collect::<Vec<_>>()
                .join("; "),
            ..self.clone()
        })
    }
}

pub struct Api {
    file: PathBuf,
    web: Mutex<Option<Web>>,
    http: reqwest::Client,
    /// When reading the page last failed (unix seconds).
    failed_at: AtomicU64,
    /// The signed-in account, when there is one.
    session: RwLock<Option<Session>>,
}

impl Api {
    pub fn new(data_dir: PathBuf) -> Self {
        let file = data_dir.join("ytmapi.json");
        let web = std::fs::read(&file)
            .ok()
            .and_then(|b| serde_json::from_slice::<Web>(&b).ok())
            .map(|w| Web {
                version: if w.version.is_empty() {
                    FALLBACK_VERSION.to_owned()
                } else {
                    w.version
                },
                ..w
            });
        let http = reqwest::Client::builder()
            .connect_timeout(Duration::from_secs(10))
            .build()
            .unwrap_or_else(|_| reqwest::Client::new());
        Self {
            file,
            web: Mutex::new(web),
            http,
            failed_at: AtomicU64::new(0),
            session: RwLock::new(None),
        }
    }

    /// The shared HTTP client.
    pub fn http(&self) -> &reqwest::Client {
        &self.http
    }

    /// The signed-in session, when there is one.
    pub fn session(&self) -> Option<Session> {
        self.session.read().unwrap().clone()
    }

    pub fn signed_in(&self) -> bool {
        self.session.read().unwrap().is_some()
    }

    pub fn session_index(&self) -> u32 {
        self.session.read().unwrap().as_ref().map(|s| s.session_index).unwrap_or(0)
    }

    pub fn session_page_id(&self) -> Option<String> {
        self.session.read().unwrap().as_ref().and_then(|s| s.page_id.clone())
    }

    pub fn session_visitor_data(&self) -> Option<String> {
        self.session.read().unwrap().as_ref().and_then(|s| s.visitor_data.clone())
    }

    /// The cookie header of the signed-in session (for the app's encrypted store).
    pub fn cookie(&self) -> Option<String> {
        self.session.read().unwrap().as_ref().map(|s| s.cookie.clone())
    }

    /// Headers for a signed-in youtube.com request: cookie, SAPISIDHASH
    /// authorization, auth user index and the browser's visitor ID.
    pub fn player_session(&self, origin: &str) -> Option<(String, String, u32, Option<String>)> {
        let s = self.session()?;
        let auth = s.authorization(origin).ok()?;
        Some((s.cookie, auth, s.session_index, s.visitor_data))
    }

    /// Forget the signed-in session.
    pub fn sign_out(&self) {
        *self.session.write().unwrap() = None;
    }

    /// Put a saved cookie header back into the core without a network check.
    /// Used at startup so playback is signed in at once, even when YouTube's
    /// validation page is slow or behind a traffic check. `sign_in` refreshes
    /// the full session details later.
    pub fn restore_session(
        &self,
        cookie: &str,
        session_index: u32,
        page_id: Option<String>,
        visitor_data: Option<String>,
    ) -> bool {
        let cookie = cookie.trim();
        if cookie.is_empty() {
            return false;
        }
        let session = Session::new(cookie.to_owned(), session_index, page_id, visitor_data);
        if !session.has_auth_cookie() {
            return false;
        }
        *self.session.write().unwrap() = Some(session);
        true
    }

    /// Check a cookie header from the sign-in WebView with YouTube and read
    /// which account and channel it is for. The session is kept in memory.
    /// Ported from `ytmapi::session_from_cookie`.
    pub async fn sign_in(&self, cookie: &str) -> Result<Session> {
        let cookie = cookie.trim().to_owned();
        anyhow::ensure!(!cookie.is_empty(), "No cookies were captured");
        let resp = self
            .http
            .get("https://www.youtube.com/results?search_query=")
            .header("User-Agent", UA)
            .header("Cookie", &cookie)
            .timeout(Duration::from_secs(15))
            .send()
            .await?;
        let set_cookies: Vec<String> = resp
            .headers()
            .get_all("set-cookie")
            .iter()
            .filter_map(|c| c.to_str().ok().map(str::to_owned))
            .collect();
        let status = resp.status();
        let html = resp.text().await?;
        if !status.is_success() {
            bail!(ApiError {
                status: status.as_u16(),
                msg: String::new(),
            });
        }
        let lower_html = html.to_ascii_lowercase();
        if ["google.com/sorry", "unusual traffic", "recaptcha", "not a bot"]
            .iter()
            .any(|m| lower_html.contains(m))
        {
            bail!("Google's traffic check blocked the sign-in check. Try again in a moment.");
        }
        anyhow::ensure!(
            html.contains("\"USER_SESSION_ID\":\""),
            "YouTube did not recognise a signed-in session in those cookies"
        );
        // `datasyncId` is "<page>||<user>" for a brand channel and "<user>||"
        // for the account's own channel; requests for a brand channel name it
        // in X-Goog-PageId.
        let page_id = between(&html, "\"datasyncId\":\"", "\"").and_then(|d| {
            let (page, user) = d.split_once("||")?;
            (!user.is_empty()).then(|| page.to_owned())
        });
        let session_index = between(&html, "\"SESSION_INDEX\":\"", "\"")
            .and_then(|s| s.parse().ok())
            .unwrap_or(0);
        let visitor_data = between(&html, "\"VISITOR_DATA\":\"", "\"")
            .filter(|v| !v.is_empty())
            .map(str::to_owned);
        let mut session = Session::new(cookie, session_index, page_id, visitor_data);
        if let Some(updated) = session.updated(set_cookies.iter().map(String::as_str)) {
            session = updated;
        }
        anyhow::ensure!(
            session.has_auth_cookie(),
            "The captured cookies are missing the SAPISID sign-in cookie"
        );
        *self.session.write().unwrap() = Some(session.clone());
        Ok(session)
    }

    /// Keep the cookies Google replaced while answering a request made as `used`.
    fn keep(&self, used: &Session, set_cookies: Vec<String>) {
        if set_cookies.is_empty() {
            return;
        }
        let mut slot = self.session.write().unwrap();
        let Some(current) = slot.as_ref() else { return };
        if current.cookie != used.cookie {
            return;
        }
        if let Some(new) = current.updated(set_cookies.iter().map(String::as_str)) {
            *slot = Some(new);
        }
    }

    /// The anonymous visitor ID, refreshed when `fresh` is true.
    pub async fn visitor_data(&self, fresh: bool) -> String {
        self.web(fresh).await.visitor_data
    }

    /// The cached client version and visitor ID, read from music.youtube.com
    /// when missing, a day old, or `fresh`.
    async fn web(&self, fresh: bool) -> Web {
        let mut slot = self.web.lock().await;
        let now = unix_secs();
        let stale = fresh
            || slot.as_ref().map_or(true, |w| {
                now.saturating_sub(w.at) > REFRESH_SECS || w.visitor_data.is_empty()
            });
        let backing_off = now.saturating_sub(self.failed_at.load(Relaxed)) < 30;
        if stale && !(backing_off && !fresh) {
            match self.read_web().await {
                Ok(w) => {
                    let _ = std::fs::write(
                        &self.file,
                        serde_json::to_vec(&w).unwrap_or_default(),
                    );
                    *slot = Some(w);
                }
                Err(e) => {
                    self.failed_at.store(now, Relaxed);
                    crate::log(&format!("couldn't read music.youtube.com: {e:#}"));
                }
            }
        }
        slot.clone().unwrap_or_else(|| Web {
            version: FALLBACK_VERSION.to_owned(),
            visitor_data: String::new(),
            at: 0,
        })
    }

    async fn read_web(&self) -> Result<Web> {
        let resp = self
            .http
            .get(ORIGIN)
            .header("User-Agent", UA)
            .header("Cookie", CONSENT)
            .timeout(Duration::from_secs(20))
            .send()
            .await?
            .error_for_status()?;
        let cookie = resp.headers().get_all("set-cookie").iter().find_map(|c| {
            let v = c
                .to_str()
                .ok()?
                .strip_prefix("__Secure-YEC=")?
                .split(';')
                .next()?;
            (!v.is_empty()).then(|| v.to_owned())
        });
        let html = resp.text().await?;
        let visitor_data = cookie
            .or_else(|| between(&html, "\"VISITOR_DATA\":\"", "\"").map(str::to_owned))
            .ok_or_else(|| anyhow!("no visitor data on the page"))?;
        let lower = html.to_ascii_lowercase();
        if ["google.com/sorry", "unusual traffic", "recaptcha"]
            .iter()
            .any(|m| lower.contains(m))
        {
            bail!("Google's bot check stopped the request");
        }
        let full_page = html.contains("\"INNERTUBE_CONTEXT_GL\"") || html.len() >= 100_000;
        if !full_page {
            bail!("YouTube Music is not available on this network");
        }
        let version = between(&html, "\"INNERTUBE_CLIENT_VERSION\":\"", "\"")
            .or_else(|| between(&html, "\"INNERTUBE_CONTEXT_CLIENT_VERSION\":\"", "\""))
            .unwrap_or(FALLBACK_VERSION)
            .to_owned();
        Ok(Web {
            version,
            visitor_data,
            at: unix_secs(),
        })
    }

    /// POST `body` to `/youtubei/v1/<endpoint>` anonymously. Retries a refused
    /// request with backoff, with a fresh visitor ID on a 400 or the last try,
    /// as ytm-rs does.
    pub async fn call(&self, endpoint: &str, body: Value) -> Result<Value> {
        self.call_with(endpoint, body, false).await
    }

    /// Like [`Api::call`], as the signed-in account when there is one.
    pub async fn call_user(&self, endpoint: &str, body: Value) -> Result<Value> {
        self.call_with(endpoint, body, true).await
    }

    /// Like [`Api::call`], and fails when signed out.
    pub async fn call_signed(&self, endpoint: &str, body: Value) -> Result<Value> {
        if !self.signed_in() {
            bail!("Sign in first");
        }
        self.call_with(endpoint, body, true).await
    }

    async fn call_with(&self, endpoint: &str, body: Value, signed: bool) -> Result<Value> {
        let account = if signed { self.session() } else { None };
        let Some(account) = account else {
            return self.call_anonymous(endpoint, &body).await;
        };
        match self.call_once_signed(endpoint, &body, &account).await {
            Err(e) if is_signed_in_retryable(&e) => {
                let mut last = e;
                for wait in [700u64, 2_000, 4_000] {
                    tokio::time::sleep(Duration::from_millis(wait + unix_ms() % 300)).await;
                    let current = self.session().unwrap_or_else(|| account.clone());
                    match self.call_once_signed(endpoint, &body, &current).await {
                        Err(e) if is_signed_in_retryable(&e) => last = e,
                        r => return r,
                    }
                }
                Err(last)
            }
            r => r,
        }
    }

    async fn call_anonymous(&self, endpoint: &str, body: &Value) -> Result<Value> {
        match self.call_once(endpoint, body, false).await {
            Err(e) if is_retryable(&e) => {
                let mut last = e;
                for (i, wait) in [500u64, 1_500, 3_000].into_iter().enumerate() {
                    let stale = last
                        .downcast_ref::<ApiError>()
                        .is_some_and(|a| a.status == 400);
                    let fresh = stale || i == 2;
                    tokio::time::sleep(Duration::from_millis(wait + unix_ms() % 300)).await;
                    match self.call_once(endpoint, body, fresh).await {
                        Err(e) if is_retryable(&e) => last = e,
                        r => return r,
                    }
                }
                Err(last)
            }
            r => r,
        }
    }

    async fn call_once(&self, endpoint: &str, body: &Value, fresh: bool) -> Result<Value> {
        let web = self.web(fresh).await;
        let payload = payload(body, &web.version, &web.visitor_data);
        let mut req = self
            .http
            .post(format!("{ORIGIN}/youtubei/v1/{endpoint}?prettyPrint=false"))
            .header("User-Agent", UA)
            .header("Origin", ORIGIN)
            .header("X-Origin", ORIGIN)
            .header("Referer", ORIGIN)
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", &web.version)
            .header("Cookie", CONSENT)
            .header("Accept-Language", "en-US,en;q=0.9")
            .timeout(Duration::from_secs(15));
        if !web.visitor_data.is_empty() {
            req = req.header("X-Goog-Visitor-Id", &web.visitor_data);
        }
        let resp = req.json(&payload).send().await?;
        let status = resp.status();
        let text = resp.text().await?;
        if !status.is_success() {
            let msg = serde_json::from_str::<Value>(&text)
                .ok()
                .and_then(|v| v["error"]["message"].as_str().map(str::to_owned))
                .unwrap_or_default();
            bail!(ApiError {
                status: status.as_u16(),
                msg,
            });
        }
        Ok(serde_json::from_str(&text)?)
    }

    async fn call_once_signed(
        &self,
        endpoint: &str,
        body: &Value,
        account: &Session,
    ) -> Result<Value> {
        let web = self.web(false).await;
        let payload = payload(body, &web.version, &web.visitor_data);
        let mut req = self
            .http
            .post(format!("{ORIGIN}/youtubei/v1/{endpoint}?prettyPrint=false"))
            .header("User-Agent", UA)
            .header("Origin", ORIGIN)
            .header("X-Origin", ORIGIN)
            .header("Referer", ORIGIN)
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", &web.version)
            .header("Accept-Language", "en-US,en;q=0.9")
            .timeout(Duration::from_secs(15));
        let visitor = account
            .visitor_data
            .clone()
            .unwrap_or_else(|| web.visitor_data.clone());
        if !visitor.is_empty() {
            req = req.header("X-Goog-Visitor-Id", &visitor);
        }
        req = account.sign(req, ORIGIN)?;
        let resp = req.json(&payload).send().await?;
        let set_cookies: Vec<String> = resp
            .headers()
            .get_all("set-cookie")
            .iter()
            .filter_map(|c| c.to_str().ok().map(str::to_owned))
            .collect();
        self.keep(account, set_cookies);
        let status = resp.status();
        let text = resp.text().await?;
        if !status.is_success() {
            let msg = serde_json::from_str::<Value>(&text)
                .ok()
                .and_then(|v| v["error"]["message"].as_str().map(str::to_owned))
                .unwrap_or_default();
            bail!(ApiError {
                status: status.as_u16(),
                msg,
            });
        }
        let v: Value = serde_json::from_str(&text)?;
        if logged_out(&v) {
            bail!("Your YouTube sign-in has expired. Sign in again.");
        }
        Ok(v)
    }
}

/// The request context for one call.
fn payload(body: &Value, version: &str, visitor_data: &str) -> Value {
    let mut payload = body.clone();
    payload["context"] = json!({
        "client": {
            "clientName": "WEB_REMIX",
            "clientVersion": version,
            "platform": "DESKTOP",
            "originalUrl": ORIGIN,
            "visitorData": visitor_data,
            "hl": "en",
            "gl": "US",
            "timeZone": "UTC",
            "utcOffsetMinutes": 0,
        },
        "request": {"useSsl": true},
        "user": {"lockedSafetyMode": false},
    });
    payload
}

/// Whether YouTube answered as signed out (ported from `ytmapi::logged_out`).
pub fn logged_out(v: &Value) -> bool {
    v["responseContext"]["serviceTrackingParams"]
        .as_array()
        .into_iter()
        .flatten()
        .flat_map(|s| s["params"].as_array().into_iter().flatten())
        .any(|p| p["key"] == "logged_in" && p["value"] == "0")
}

#[derive(Debug)]
pub struct ApiError {
    pub status: u16,
    pub msg: String,
}

impl std::fmt::Display for ApiError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        if self.msg.is_empty() {
            write!(f, "YouTube Music answered HTTP {}", self.status)
        } else {
            write!(
                f,
                "YouTube Music answered HTTP {}: {}",
                self.status, self.msg
            )
        }
    }
}

impl std::error::Error for ApiError {}

fn is_retryable(e: &anyhow::Error) -> bool {
    match e.downcast_ref::<ApiError>() {
        Some(a) => a.status == 400 || a.status == 403 || a.status == 429 || a.status >= 500,
        None => e
            .downcast_ref::<reqwest::Error>()
            .is_some_and(reqwest::Error::is_timeout),
    }
}

fn is_signed_in_retryable(e: &anyhow::Error) -> bool {
    match e.downcast_ref::<ApiError>() {
        Some(a) => matches!(a.status, 403 | 429 | 500..=504),
        None => e
            .downcast_ref::<reqwest::Error>()
            .is_some_and(reqwest::Error::is_timeout),
    }
}

/// The text between `start` and the next `end`.
pub fn between<'a>(s: &'a str, start: &str, end: &str) -> Option<&'a str> {
    let i = s.find(start)? + start.len();
    let j = s[i..].find(end)?;
    Some(&s[i..i + j])
}

pub fn unix_secs() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

pub fn unix_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn session(cookie: &str) -> Session {
        Session::new(cookie.to_owned(), 0, None, None)
    }

    #[test]
    fn session_reads_auth_cookie() {
        assert!(session("SAPISID=abc; SID=xyz").has_auth_cookie());
        assert!(session("__Secure-1PAPISID=abc").has_auth_cookie());
        assert!(!session("PREF=f1=50000000; SOCS=CAISAiAD").has_auth_cookie());
        assert!(!session("SAPISID=").has_auth_cookie());
    }

    #[test]
    fn authorization_signs_with_sapisidhash() {
        let s = session("SAPISID=abc123; __Secure-3PAPISID=def456");
        let auth = s.authorization(ORIGIN).expect("authorization");
        let parts: Vec<&str> = auth.split(' ').collect();
        assert_eq!(parts[0], "SAPISIDHASH");
        let two: Vec<&str> = auth.split_whitespace().collect();
        assert_eq!(two.len(), 4, "two schemes: {auth}");
        assert_eq!(two[2], "SAPISID3PHASH");
        let ts = two[1].split('_').next().unwrap();
        let expected = format!("{ts} abc123 {ORIGIN}");
        let hash = format!("{:x}", Sha1::digest(expected));
        assert_eq!(two[1], format!("{ts}_{hash}"));
    }

    #[test]
    fn authorization_fails_without_sapisid() {
        assert!(session("SID=xyz").authorization(ORIGIN).is_err());
    }

    #[test]
    fn updated_merges_wide_youtube_cookies_only() {
        let s = session("SAPISID=abc; SID=old");
        let updated = s
            .updated([
                "SID=new; Domain=.youtube.com; Path=/; Max-Age=31536000",
                "OTHER=1; Domain=.google.com; Path=/",
                "SID=; Domain=.youtube.com; Path=/; Max-Age=0",
                "SID=deleted; Domain=.youtube.com; Path=/; Max-Age=0",
                "SID=expired; Domain=.youtube.com; Path=/; Expires=Thu, 01 Jan 1990 00:00:00 GMT",
                "FRESH=yes; Domain=youtube.com; Path=/",
            ])
            .expect("cookies changed");
        assert!(updated.cookie.contains("SID=new"));
        assert!(updated.cookie.contains("FRESH=yes"));
        assert!(!updated.cookie.contains("OTHER=1"));
        assert!(!updated.cookie.contains("deleted"));
        assert!(s.updated(["SID=old; Domain=.youtube.com"]).is_none());
    }

    #[test]
    fn restore_session_keeps_saved_session_details() {
        use std::fs;
        let dir = std::env::temp_dir().join("ytm_restore_test");
        let _ = fs::remove_dir_all(&dir);
        let api = Api::new(dir.clone());
        assert!(!api.signed_in());
        assert!(api.restore_session("SAPISID=abc; SID=xyz", 7, Some("page123".to_owned()), Some("visitor9".to_owned())));
        assert!(api.signed_in());
        assert_eq!(api.session_index(), 7);
        assert_eq!(api.session_page_id().as_deref(), Some("page123"));
        assert_eq!(api.session_visitor_data().as_deref(), Some("visitor9"));
        assert!(!api.restore_session("PREF=f1=50000000", 0, None, None));
        assert!(api.signed_in());
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn logged_out_reads_service_tracking_params() {
        let out = json!({
            "responseContext": {"serviceTrackingParams": [
                {"service": "GFEEDBACK", "params": [{"key": "logged_in", "value": "0"}]}
            ]}
        });
        assert!(logged_out(&out));
        let inside = json!({
            "responseContext": {"serviceTrackingParams": [
                {"service": "GFEEDBACK", "params": [{"key": "logged_in", "value": "1"}]}
            ]}
        });
        assert!(!logged_out(&inside));
    }
}
