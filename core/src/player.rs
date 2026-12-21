//! Audio stream resolution for playback.
//!
//! Ported from `ytm-rs/src/innertube.rs`: an anonymous InnerTube `/player` call
//! with the visionOS client (plain Opus/AAC URLs), the iOS Producer client for
//! songs visionOS refuses (Made for Kids songs and other unavailable videos),
//! and HLS audio (itag 234) for networks that cut the file URLs off at 1 MiB.

use anyhow::{anyhow, bail, Result};
use base64::Engine;
use serde_json::{json, Value};

use crate::api::{Api, CONSENT};
use crate::types::{StreamInfo, VideoHls, VideoStream};

/// The visionOS client's user agent and stream header (as ytm-rs sends it).
pub const VISIONOS_UA: &str = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15";
/// The iOS Producer client's user agent (plays Made for Kids songs).
pub const IOS_PRODUCER_UA: &str = "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)";

const HL: &str = "en";
const GL: &str = "US";
const PLAYER_URL: &str = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false";

/// A client the player is asked as, with the profile yt-dlp uses for it.
struct Client {
    name: &'static str,
    /// `X-YouTube-Client-Name`.
    id: &'static str,
    version: &'static str,
    ua: &'static str,
    model: &'static str,
    os: &'static str,
    os_version: &'static str,
}

const VISIONOS: Client = Client {
    name: "VISIONOS",
    id: "101",
    version: "1.02",
    ua: VISIONOS_UA,
    model: "RealityDevice17,1",
    os: "visionOS",
    os_version: "26.5.23O471",
};

const IOS_PRODUCER: Client = Client {
    name: "IOS_PRODUCER",
    id: "92",
    version: "0.147.945",
    ua: IOS_PRODUCER_UA,
    model: "iPhone16,2",
    os: "iPhone",
    os_version: "18.3.2.22D82",
};

/// Android client, used as a fallback when the other clients hit a bot check.
const ANDROID_UA: &str =
    "com.google.android.youtube/19.44.38 (Linux; U; Android 14; en_US) gzip";
const ANDROID: Client = Client {
    name: "ANDROID",
    id: "3",
    version: "19.44.38",
    ua: ANDROID_UA,
    model: "SM-S928B",
    os: "Android",
    os_version: "14",
};

/// The audio format a stream is picked in.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
enum Want {
    /// To play: whichever sounds best, Opus or AAC.
    Play,
    /// AAC only.
    Aac,
}

/// The player's `playabilityStatus` when it won't play the video: `status` is
/// LOGIN_REQUIRED, UNPLAYABLE, ERROR and so on, `reason` the words it gives.
#[derive(Debug)]
pub struct Refused {
    pub status: String,
    pub reason: String,
}

impl std::fmt::Display for Refused {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "{}: {}", self.status, self.reason)
    }
}

impl std::error::Error for Refused {}

fn needs_account(e: &anyhow::Error) -> bool {
    let msg = e.to_string();
    msg.contains("LOGIN_REQUIRED") || msg.contains("Premium")
}

/// YouTube answered with "Sign in to confirm you're not a bot" (or a similar
/// traffic check). A fresh visitor ID or another client can get past it.
fn is_bot_check(e: &anyhow::Error) -> bool {
    let msg = e.to_string().to_ascii_lowercase();
    msg.contains("not a bot")
        || msg.contains("unusual traffic")
        || msg.contains("confirm you")
}

fn not_available(e: &anyhow::Error) -> bool {
    e.downcast_ref::<Refused>()
        .is_some_and(|r| matches!(r.status.as_str(), "ERROR" | "UNPLAYABLE"))
}

/// Resolves a playable audio stream for `video_id`, signed out.
///
/// Tries visionOS (Opus itag 251, else AAC 140/139). If visionOS refuses the
/// song (unavailable, Made for Kids), tries the iOS Producer client (AAC).
pub async fn resolve_audio(api: &Api, video_id: &str) -> Result<StreamInfo> {
    let vd = api.visitor_data(false).await;
    match visionos_stream(api, video_id, &vd, Want::Play).await {
        Ok(s) => Ok(s),
        Err(e) if needs_account(&e) => {
            // A bot check or Premium song: try the other clients before giving up.
            if let Ok(s) = ios_producer_stream(api, video_id).await {
                return Ok(s);
            }
            if let Ok(s) = android_stream(api, video_id).await {
                return Ok(s);
            }
            if is_bot_check(&e) {
                bail!(
                    "YouTube asked for a sign-in check for this song. Sign in with your YouTube account, or try another song. ({e})"
                )
            }
            bail!("Sign in to play this song ({e})")
        }
        Err(e) if not_available(&e) => match ios_producer_stream(api, video_id).await {
            Ok(s) => {
                crate::log(&format!(
                    "{video_id}: visionOS said {e}; iOS Producer plays it"
                ));
                Ok(s)
            }
            Err(ios) => Err(anyhow!(
                "This song is not available ({e}; iOS Producer: {ios})"
            )),
        },
        // Any other refusal from visionOS (for example an HTTP 400 when the
        // request was signed in) also gets the other clients as a fallback.
        Err(e) => {
            if let Ok(s) = ios_producer_stream(api, video_id).await {
                crate::log(&format!("{video_id}: visionOS said {e}; iOS Producer plays it"));
                return Ok(s);
            }
            if let Ok(s) = android_stream(api, video_id).await {
                crate::log(&format!("{video_id}: visionOS said {e}; Android plays it"));
                return Ok(s);
            }
            Err(e)
        }
    }
}

/// Resolves a video stream for `video_id` signed out. Picks the best MP4
/// video (muxed if it already has sound, else video-only with a separate
/// AAC/Opus audio stream) with a height up to `max_height` pixels; 0 means
/// up to 1080p.
pub async fn resolve_video(api: &Api, video_id: &str, max_height: u32) -> Result<VideoStream> {
    let resp = visionos_response(api, video_id, &VISIONOS).await?;
    let empty: Vec<Value> = Vec::new();
    let muxed = resp["streamingData"]["formats"]
        .as_array()
        .unwrap_or(&empty);
    let adaptive = resp["streamingData"]["adaptiveFormats"]
        .as_array()
        .unwrap_or(&empty);
    let limit = if max_height == 0 { 1080 } else { max_height };

    // (format, muxed, height)
    let mut candidates: Vec<(&Value, bool, u32)> = Vec::new();
    for (list, is_muxed) in [(muxed, true), (adaptive, false)] {
        for f in list {
            if f["url"].as_str().is_none() {
                continue;
            }
            let mime = f["mimeType"].as_str().unwrap_or("");
            if !mime.starts_with("video/mp4") {
                continue;
            }
            let h = f["height"].as_u64().unwrap_or(0) as u32;
            if h == 0 {
                continue;
            }
            candidates.push((f, is_muxed, h));
        }
    }
    if candidates.is_empty() {
        bail!("No video is available for this song");
    }
    // Best under the limit; when none fits, the smallest picture there is.
    let mut fitting: Vec<&(&Value, bool, u32)> = candidates.iter().filter(|c| c.2 <= limit).collect();
    if fitting.is_empty() {
        let min_h = candidates.iter().map(|c| c.2).min().unwrap_or(0);
        fitting = candidates.iter().filter(|c| c.2 == min_h).collect();
    }
    // Highest picture wins; muxed wins a tie.
    fitting.sort_by(|a, b| b.2.cmp(&a.2).then(b.1.cmp(&a.1)));
    let &(f, is_muxed, height) = fitting[0];
    let url = f["url"].as_str().unwrap_or("").to_owned();
    let audio_url = if is_muxed {
        None
    } else {
        // Best audio for the video: Opus (251) first, then AAC (140), then HE-AAC (139).
        let audio = audio_format(adaptive, 251)
            .or_else(|| audio_format(adaptive, 140))
            .or_else(|| audio_format(adaptive, 139));
        Some(
            audio.and_then(|a| a["url"].as_str())
                .ok_or_else(|| anyhow!("video has no audio stream to pair with"))?
                .to_owned(),
        )
    };
    let duration_ms = f["approxDurationMs"]
        .as_str()
        .and_then(|d| d.parse().ok())
        .unwrap_or(0);
    crate::log(&format!(
        "visionOS: {video_id} video itag {} ({height}p, {})",
        f["itag"].as_u64().unwrap_or(0),
        if is_muxed { "muxed" } else { "video only" }
    ));
    Ok(VideoStream {
        url,
        audio_url,
        user_agent: VISIONOS_UA.to_owned(),
        duration_ms,
        itag: f["itag"].as_u64().unwrap_or(0) as u32,
        height,
    })
}

/// Resolves the HLS audio playlist (itag 234, AAC-LC) for `video_id`.
/// Used where visionOS file URLs are cut off at 1 MiB.
pub async fn hls_audio(api: &Api, video_id: &str) -> Result<StreamInfo> {
    let resp = visionos_response(api, video_id, &VISIONOS).await?;
    let master_url = resp["streamingData"]["hlsManifestUrl"]
        .as_str()
        .ok_or_else(|| anyhow!("no HLS manifest in visionOS player response"))?;
    let http = api.http();
    let get = |url: String| async move {
        let r = http
            .get(url)
            .header("User-Agent", VISIONOS_UA)
            .timeout(std::time::Duration::from_secs(10))
            .send()
            .await?
            .error_for_status()?;
        anyhow::Ok(r.text().await?)
    };
    let formats = resp["streamingData"]["adaptiveFormats"]
        .as_array()
        .map(Vec::as_slice)
        .unwrap_or_default();
    let aac = audio_format(formats, 140);
    let track = aac.and_then(|f| f["audioTrack"]["id"].as_str());
    let master = get(master_url.to_owned()).await?;
    let playlist_url = hls_audio_playlist(&master, "234", track)
        .ok_or_else(|| anyhow!("no AAC audio (234) in the HLS manifest"))?;
    let duration_ms = aac
        .and_then(|f| f["approxDurationMs"].as_str()?.parse().ok())
        .unwrap_or(0);
    crate::log(&format!("visionOS: {video_id} HLS itag 234"));
    Ok(StreamInfo {
        url: playlist_url,
        user_agent: VISIONOS_UA.to_owned(),
        duration_ms,
        size: 0,
        opus: false,
        itag: 234,
        bitrate: None,
        loudness_db: loudness(&resp, aac.unwrap_or(&Value::Null)),
        hls: true,
    })
}

/// Resolves the HLS master manifest for `video_id`: every picture size and
/// the AAC audio rendition. Used where visionOS file URLs are cut off at 1 MiB.
pub async fn hls_video(api: &Api, video_id: &str) -> Result<VideoHls> {
    let resp = visionos_response(api, video_id, &VISIONOS).await?;
    let url = resp["streamingData"]["hlsManifestUrl"]
        .as_str()
        .ok_or_else(|| anyhow!("no HLS manifest in visionOS player response"))?;
    let formats = resp["streamingData"]["adaptiveFormats"]
        .as_array()
        .map(Vec::as_slice)
        .unwrap_or_default();
    let duration_ms = formats
        .iter()
        .find_map(|f| f["approxDurationMs"].as_str()?.parse::<u64>().ok())
        .unwrap_or(0);
    crate::log(&format!("visionOS: {video_id} HLS video"));
    Ok(VideoHls {
        url: url.to_owned(),
        user_agent: VISIONOS_UA.to_owned(),
        duration_ms,
    })
}

/// The visionOS player response for `video_id`. A stale or flagged visitor ID
/// is the usual cause of a refusal, so retry once with a fresh visitor ID;
/// on a bot check, try the signed-in account first when there is one.
async fn visionos_response(api: &Api, video_id: &str, client: &Client) -> Result<Value> {
    let vd = api.visitor_data(false).await;
    match player(api, video_id, &vd, client).await {
        Ok(r) => Ok(r),
        Err(e) if needs_account(&e) && !is_bot_check(&e) => Err(e),
        Err(e) => {
            if is_bot_check(&e) && api.signed_in() {
                crate::log(&format!(
                    "visionOS player: {e}; retrying with the signed-in account"
                ));
                if let Ok(r) = player_signed(api, video_id, client).await {
                    return Ok(r);
                }
            }
            crate::log(&format!(
                "visionOS player: {e}; retrying with new visitor data"
            ));
            let vd = api.visitor_data(true).await;
            player(api, video_id, &vd, client).await
        }
    }
}

async fn visionos_stream(
    api: &Api,
    video_id: &str,
    _vd: &str,
    want: Want,
) -> Result<StreamInfo> {
    let resp = visionos_response(api, video_id, &VISIONOS).await?;
    stream_from_response(&resp, &VISIONOS, want)
}

async fn ios_producer_stream(api: &Api, video_id: &str) -> Result<StreamInfo> {
    let vd = api.visitor_data(false).await;
    player_stream(api, video_id, &vd, &IOS_PRODUCER, Want::Aac).await
}

async fn android_stream(api: &Api, video_id: &str) -> Result<StreamInfo> {
    let vd = api.visitor_data(true).await;
    player_stream(api, video_id, &vd, &ANDROID, Want::Aac).await
}

async fn player_stream(
    api: &Api,
    video_id: &str,
    visitor_data: &str,
    client: &Client,
    want: Want,
) -> Result<StreamInfo> {
    let resp = player(api, video_id, visitor_data, client).await?;
    stream_from_response(&resp, client, want)
}

fn stream_from_response(
    resp: &Value,
    client: &Client,
    want: Want,
) -> Result<StreamInfo> {
    let formats = resp["streamingData"]["adaptiveFormats"]
        .as_array()
        .map(Vec::as_slice)
        .unwrap_or_default();
    // Opus in WebM (251) when it's wanted; AAC-LC in MP4 (140), HE-AAC (139).
    let itags: &[u64] = if want == Want::Aac {
        &[140, 139]
    } else {
        &[251, 140, 139]
    };
    itags
        .iter()
        .find_map(|itag| {
            let f = audio_format(formats, *itag)?;
            let url = f["url"].as_str()?.to_owned();
            Some(StreamInfo {
                url,
                user_agent: client.ua.to_owned(),
                size: f["contentLength"].as_str()?.parse().ok().unwrap_or(0),
                duration_ms: f["approxDurationMs"]
                    .as_str()
                    .and_then(|d| d.parse().ok())
                    .unwrap_or(0),
                loudness_db: loudness(resp, f),
                opus: *itag == 251,
                itag: *itag as u32,
                bitrate: bitrate(f),
                hls: false,
            })
        })
        .ok_or_else(|| anyhow!("no audio stream in {} player response", client.name))
}

async fn player(
    api: &Api,
    video_id: &str,
    visitor_data: &str,
    client: &Client,
) -> Result<Value> {
    player_with(api, video_id, visitor_data, client, None).await
}

/// Player request with the signed-in account's cookie and SAPISIDHASH
/// authorization. Only used as a fallback when YouTube asks for a sign-in
/// check, because the anonymous clients are what normally play streams.
async fn player_signed(api: &Api, video_id: &str, client: &Client) -> Result<Value> {
    let auth = api.player_session("https://www.youtube.com");
    player_with(api, video_id, "", client, auth).await
}

async fn player_with(
    api: &Api,
    video_id: &str,
    visitor_data: &str,
    client: &Client,
    auth: Option<(String, String, u32, Option<String>)>,
) -> Result<Value> {
    let signed_visitor = auth
        .as_ref()
        .and_then(|(_, _, _, v)| v.as_deref())
        .filter(|v| !v.is_empty());
    let visitor = signed_visitor.unwrap_or(visitor_data);
    let body = json!({
        "context": {"client": {
            "clientName": client.name,
            "clientVersion": client.version,
            "deviceMake": "Apple",
            "deviceModel": client.model,
            "userAgent": client.ua,
            "osName": client.os,
            "osVersion": client.os_version,
            "hl": HL,
            "gl": GL,
            "visitorData": visitor,
        }},
        "videoId": video_id,
        "contentCheckOk": true,
        "racyCheckOk": true,
    });
    let mut req = api
        .http()
        .post(PLAYER_URL)
        .header("User-Agent", client.ua)
        .header("X-YouTube-Client-Name", client.id)
        .header("X-YouTube-Client-Version", client.version)
        .header("X-Goog-Visitor-Id", visitor)
        .header("Origin", "https://www.youtube.com")
        .timeout(std::time::Duration::from_secs(8));
    if let Some((cookie, authorization, user, _)) = &auth {
        req = req
            .header("Cookie", format!("{CONSENT}; {cookie}"))
            .header("Authorization", authorization)
            .header("X-Goog-AuthUser", user.to_string());
    }
    let resp: Value = req
        .json(&body)
        .send()
        .await?
        .error_for_status()?
        .json()
        .await?;
    let status = &resp["playabilityStatus"];
    if status["status"] != "OK" {
        return Err(Refused {
            status: status["status"]
                .as_str()
                .unwrap_or("UNPLAYABLE")
                .to_owned(),
            reason: status["reason"]
                .as_str()
                .unwrap_or("no reason given")
                .to_owned(),
        }
        .into());
    }
    Ok(resp)
}

/// A format's bitrate (bps) by its metadata: the average one where it gives that.
fn bitrate(format: &Value) -> Option<u64> {
    format["averageBitrate"]
        .as_u64()
        .or(format["bitrate"].as_u64())
        .filter(|&b| b > 0)
}

/// A format's loudness relative to YouTube's -14 LUFS target, falling back to
/// the track-level figure in `playerConfig.audioConfig`.
fn loudness(resp: &Value, format: &Value) -> Option<f32> {
    format["loudnessDb"].as_f64().map(|v| v as f32).or_else(|| {
        let a = &resp["playerConfig"]["audioConfig"];
        let track = a["trackAbsoluteLoudnessLkfs"]
            .as_f64()
            .or_else(|| a["perceptualLoudnessDb"].as_f64())?;
        Some((track - a["loudnessTargetLkfs"].as_f64().unwrap_or(-14.0)) as f32)
    })
}

/// The audio format with `itag`, in the video's own language. A video with
/// dubbed audio lists each itag once for every language, the dubs first. The
/// original track says so in its `xtags`; failing that, the default one.
fn audio_format(formats: &[Value], itag: u64) -> Option<&Value> {
    let same = || formats.iter().filter(move |f| f["itag"] == itag);
    same()
        .find(|f| f["xtags"].as_str().is_some_and(is_original))
        .or_else(|| same().find(|f| f["audioTrack"]["audioIsDefault"] == true))
        .or_else(|| same().next())
}

/// `xtags` (URL-safe base64 of a protobuf of key/value pairs) holds
/// `acont=original` for a video's original audio track, where a dub has
/// `acont=dubbed` or `acont=dubbed-auto`.
fn is_original(xtags: &str) -> bool {
    // The pair's key and value, each after its field tag and length.
    const PAIR: &[u8] = b"\x05acont\x12\x08original";
    base64::engine::general_purpose::URL_SAFE_NO_PAD
        .decode(xtags.trim_end_matches('='))
        .is_ok_and(|b| b.windows(PAIR.len()).any(|w| w == PAIR))
}

/// The URI of an HLS master playlist's audio rendition in `group`: the one of
/// `track` (an `audioTrack` id) when the video has dubs, which the group lists
/// too, and none of them marked default.
fn hls_audio_playlist(master: &str, group: &str, track: Option<&str>) -> Option<String> {
    let group = format!("GROUP-ID=\"{group}\"");
    // A rendition without a URI plays from the video variants: of no use here.
    let renditions = || {
        master.lines().filter(|l| {
            l.starts_with("#EXT-X-MEDIA:")
                && l.contains("TYPE=AUDIO")
                && l.contains(&group)
                && l.contains("URI=\"")
        })
    };
    let wanted = track.map(|t| format!("YT-EXT-AUDIO-CONTENT-ID=\"{t}\""));
    let l = wanted
        .and_then(|w| renditions().find(|l| l.contains(&w)))
        .or_else(|| renditions().next())?;
    let uri = &l[l.find("URI=\"")? + 5..];
    Some(uri[..uri.find('"')?].to_owned())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_dubbed_video_plays_its_original_track() {
        // xtags as YouTube sends them: acont=dubbed:lang=ar, acont=original:lang=en-US.
        let (dub, original) = (
            "Cg8KBWFjb250EgZkdWJiZWQKCgoEbGFuZxICYXI",
            "ChEKBWFjb250EghvcmlnaW5hbAoNCgRsYW5nEgVlbi1VUw",
        );
        assert!(is_original(original) && !is_original(dub) && !is_original("not base64!"));
        let f = |itag: u64, xtags: Option<&str>, id: &str, default: bool| {
            let mut f = json!({
                "itag": itag,
                "url": format!("https://a/{itag}/{id}"),
                "audioTrack": {"id": id, "audioIsDefault": default},
            });
            if let Some(x) = xtags {
                f["xtags"] = json!(x);
            }
            f
        };
        let dubbed = [
            f(140, Some(dub), "ar.3", false),
            f(140, Some(original), "en-US.4", true),
            f(251, Some(dub), "ar.3", true),
            f(251, Some(original), "en-US.4", false),
        ];
        assert_eq!(
            audio_format(&dubbed, 140).unwrap()["url"],
            "https://a/140/en-US.4"
        );
        // The original even where a dub is marked default.
        assert_eq!(
            audio_format(&dubbed, 251).unwrap()["url"],
            "https://a/251/en-US.4"
        );
        // Without xtags, the default track.
        let untagged = [f(140, None, "ar.3", false), f(140, None, "en.4", true)];
        assert_eq!(
            audio_format(&untagged, 140).unwrap()["url"],
            "https://a/140/en.4"
        );
        // A song with one track: its only format.
        let song = [json!({"itag": 140, "url": "https://a/140"})];
        assert_eq!(audio_format(&song, 140).unwrap()["url"], "https://a/140");
        assert_eq!(audio_format(&song, 251), None);
    }

    #[test]
    fn a_dubbed_videos_hls_plays_its_own_track() {
        let master = "#EXTM3U\n\
            #EXT-X-MEDIA:URI=\"https://m/234/ar\",TYPE=AUDIO,GROUP-ID=\"234\",LANGUAGE=\"ar\",NAME=\"Arabic - dubbed\",YT-EXT-AUDIO-CONTENT-ID=\"ar.3\",DEFAULT=NO\n\
            #EXT-X-MEDIA:URI=\"https://m/234/en\",TYPE=AUDIO,GROUP-ID=\"234\",LANGUAGE=\"en-US\",NAME=\"American English - original\",YT-EXT-AUDIO-CONTENT-ID=\"en-US.4\",DEFAULT=NO\n";
        assert_eq!(
            hls_audio_playlist(master, "234", Some("en-US.4")).as_deref(),
            Some("https://m/234/en")
        );
        assert_eq!(
            hls_audio_playlist(master, "234", None).as_deref(),
            Some("https://m/234/ar")
        );
        // One without a URI, first: skipped.
        let uriless = format!(
            "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"234\",NAME=\"Muxed\"\n{master}"
        );
        assert_eq!(
            hls_audio_playlist(&uriless, "234", None).as_deref(),
            Some("https://m/234/ar")
        );
        assert_eq!(hls_audio_playlist(master, "140", None), None);
    }

    #[test]
    fn pick_audio_prefers_opus_then_aac() {
        let resp = json!({
            "streamingData": {
                "adaptiveFormats": [
                    {"itag": 139, "url": "https://a/139", "contentLength": "1126625", "approxDurationMs": "182000"},
                    {"itag": 251, "url": "https://a/251", "contentLength": "2200000", "approxDurationMs": "182000"}
                ]
            }
        });
        let formats = resp["streamingData"]["adaptiveFormats"]
            .as_array()
            .unwrap();
        assert_eq!(audio_format(formats, 251).unwrap()["url"], "https://a/251");
        assert_eq!(audio_format(formats, 140), None);
        assert_eq!(loudness(&resp, &json!({"loudnessDb": -2.5})), Some(-2.5));
        assert_eq!(
            loudness(
                &json!({"playerConfig": {"audioConfig": {
                    "trackAbsoluteLoudnessLkfs": -12.0,
                    "loudnessTargetLkfs": -14.0
                }}}),
                &json!({})
            ),
            Some(2.0)
        );
    }

    #[test]
    fn refusal_kinds_are_told_apart() {
        let refused = |status: &str, reason: &str| -> anyhow::Error {
            Refused {
                status: status.into(),
                reason: reason.into(),
            }
            .into()
        };
        assert!(needs_account(&refused("LOGIN_REQUIRED", "Sign in to confirm")));
        assert!(needs_account(&refused("UNPLAYABLE", "Premium only")));
        assert!(!needs_account(&refused("ERROR", "This video is not available")));
        assert!(not_available(&refused("ERROR", "gone")));
        assert!(not_available(&refused("UNPLAYABLE", "Made for Kids")));
        assert!(!not_available(&refused("LOGIN_REQUIRED", "Sign in")));
        assert_eq!(
            refused("UNPLAYABLE", "gone").to_string(),
            "UNPLAYABLE: gone"
        );
    }
}
