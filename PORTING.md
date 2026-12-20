# ytm-rs → ytm-android: Phase 1 Analysis

Status: analysis only. No code is written yet. This file waits for your approval.

Source analysed: `../ytm-rs` (upstream `https://github.com/grapedjuice/ytm-rs`, branch `main`,
commit `609ffd3f74fa2323ffa5b11afc49b77b538b7b6d`, `Cargo.toml` version `0.4.2`,
license `GPL-3.0-only`). The workspace did not contain `./ytm-rs` before this phase, so it
was fetched from upstream unchanged. It has not been modified.

## REA availability

REA (reverse-engineer-anything) is not available in this environment: there is no REA MCP
tool in this session and no REA skill installed in the workspace or in `~/.hermes/skills`.
A clone of `https://github.com/morluto/rea` also did not complete on this network in the
earlier attempt. Per the task rules, Phase 1 continues from source reading only. Runtime
observation with REA was not used, and no behavioural claim below goes beyond the source.

---

## 1. Module map and data flow

### 1.1 Desktop shape

`src/main.rs` starts one process that has four jobs:

1. Child-process modes for web views (`--login`, `--login-spotify`, `--turnstile`), because
   `tao`/`winit` cannot pump two windows in one process (`src/main.rs:85-118`).
2. A `eframe`/`egui` window (`src/main.rs:171-249`).
3. A `rodio` audio engine thread (`src/audio.rs:2007`, `audio::spawn`).
4. A two-worker `tokio` network runtime inside `Backend` (`src/backend.rs:1408-1416`).

The UI and backend talk through two crossbeam channels: `Req` (UI → backend,
`src/backend.rs:32`) and `Resp` (backend → UI, `src/backend.rs:609`). The audio engine has
its own `AudioCmd` / `AudioEvent` channels (`src/audio.rs:27,89`). `souvlaki` media
controls enter through a `media_tx` channel (`src/main.rs:236`, `src/media.rs:36-71`).

Per-frame flow: UI layout is rebuilt every frame (immediate-mode), drains `Resp`s, sends
new `Req`s, and draws the animated background shader behind everything
(`src/ui/mod.rs:1-4, 2727`).

### 1.2 Portable logic vs. desktop shell

The codebase already separates most network, parsing, and state logic from `egui`. The
portable pieces (candidates for the Rust core) are:

| Module | Role | Portability |
| --- | --- | --- |
| `ytmapi.rs` | InnerTube transport for `music.youtube.com` (`WEB_REMIX`): context, headers, visitor data, client version, retries, cookie rotation, channel switching, account check | Portable (HTTP only) |
| `ytm.rs` | All YouTube Music page/action calls and response parsing: home, moods, search, suggestions, album, playlist, artist, library, history, uploads, ratings, likes, playlists editing, radio, server queue, charts, new releases, account, channels, comments, related, lyrics tab, credits, upload entity | Portable |
| `innertube.rs` | Anonymous `/player` using visionOS and iOS Producer clients; album queue via Android VR; audio/video format picking; HLS manifest parsing | Portable |
| `webmusic.rs` | Signed-in web player (`WEB_REMIX`), `Session` struct (cookies, session index, page id, cache id, visitor data), SAPISIDHASH signing, cookie rotation, `Set-Cookie` merge, uploads, playlist cover upload, Premium check, RSS podcast feed detection | Portable except sign-in UI |
| `jsc.rs` | yt-dlp EJS solver in QuickJS (`rquickjs`): preprocess `base.js` once per player version, cache JS + bytecode, solve `n` and `sig` | Portable (QuickJS builds for Android) |
| `stream.rs` | Parallel, seek-aware HTTP block buffer; range requests; HLS segments; MPEG-TS transport stream; URL refresh on 403; alternate googlevideo host; windowed mode for >40 MB | Portable |
| `hls.rs`, `hls/transport.rs` | Unpack Apple packed audio / ADTS and MPEG-TS AAC; decode in sync with the buffer | Desktop-coupled to Symphonia; may be replaced by ExoPlayer HLS or kept in core |
| `audio_cache.rs` | "Keep played songs on disk": one `.cache` file per fully streamed song, LRU trim, epoch invalidation | Portable |
| `downloads.rs`, `m4a.rs`, `opus.rs`, `mp3.rs` | Offline downloads (.m4a AAC, .opus, .mp3), remux/transcode, cover/lyrics tag writing, index, folders, per-list keep | Mostly portable; MP3 encoder uses pure Rust (`rusty_mp3`), metadata crates are pure Rust |
| `lyrics.rs`, `lyrics_cache.rs`, `translate.rs` | All lyrics sources, parsers (LRC, TTML, QRC, YRC, enhanced LRC, plain), manual search, custom lyrics, romanization/translation, disk cache | Portable (pure Rust) |
| `sponsorblock.rs` | SponsorBlock skip segments by SHA-256 prefix | Portable |
| `heatmap.rs` | YouTube "Most replayed" graph | Portable |
| `hook.rs` | Hook/preview start calculation from lyrics/heatmap/title | Portable |
| `quality.rs` | Codec/bitrate/origin descriptions | Portable |
| `sources.rs` | User HTTP audio add-ons: manifest/search/stream protocol and SSRF guards | Portable |
| `proxy.rs` | System/custom HTTP/SOCKS proxy for all traffic; Tor circuit switching helpers | Partly portable; Tor-specific switching is desktop/network-specific |
| `jam.rs` | Listen together client, WebSocket, clock sync, state validation | Portable; protocol reused unchanged |
| `lastfm.rs`, `listenbrainz.rs`, `scrobble_store.rs` | Scrobbling, queues, credentials | Portable |
| `transfer/mod.rs`, `transfer/spotify.rs`, `transfer/sync.rs` | Spotify → YouTube Music transfer: Spotify token/TOTP/GraphQL, matching, review, private playlist creation, progress save | Portable |
| `theme presets` parsing (`preset.rs`) | Theme JSON model and installed themes | Data model is portable; renderer is not |
| `art.rs` | 64x64 palette/tint/blur processing for backdrop | Mostly portable (uses color math; currently returns `egui::Color32`) |
| `bidi.rs` | Right-to-left handling helpers | Portable |
| `link.rs`, `deeplink.rs` parsing | Parse YouTube/YouTube Music/jam/theme links | Parsing portable; OS handoff replaced |
| `locale.rs` | Language/country defaults | Portable |
| `vault.rs` | Secret storage abstraction (keyring + fallback file) | Replaced by Keystore-backed store |
| `lyrics-server/` | Cloudflare Worker caching proxy for the Better Lyrics API | Server side only; not shipped in the app |
| `server/` | Cloudflare Worker Jam relay (Durable Object per room) | Server side only; unchanged |
| `assets/` | Fonts, icons, 30 theme presets + covers, EJS solver JS | Reuse where licenses and size allow |

Desktop-only modules (to be replaced, adapted, or dropped): `ui/` (all egui pages),
`shader.rs`, `backdrop.rs`, `renderer.rs`, `video.rs`, `canvas.rs`, `audio.rs` (rodio/cpal
mixer and DSP), `media.rs` (souvlaki), `login.rs`, `turnstile.rs` (wry/tao windows),
`tray.rs`, `hotkeys.rs`, `notify.rs`, `awake.rs`, `autostart.rs`, `discord.rs`, `update.rs`,
`remote.rs`, `single-instance/deeplink` OS parts, `open.rs`, `macos.rs`, `dock_icon.rs`,
`appicon.rs` (Windows icon), `fullscreen.rs`, `occluded.rs`, `rtss.rs`,
`airplay.rs`/`airplay/*`, `chromecast.rs`, `destination.rs` (network speakers), `sing/*`
(ONNX child worker), `recognize/*` (loopback capture), `ytdlp.rs`, `node.rs`, `pdf-free`
Linux-specific process paths, `trim.rs` (allocator), `playlist_export.rs` file dialog parts.

### 1.3 High-level data flow (desktop)

```
 input (mouse/keyboard/media keys/deeplink)
        │
        ▼
 egui UI state (ui/mod.rs App)
   │  Req (crossbeam)                    ▲  Resp (crossbeam)
   ▼                                     │
 Backend (backend.rs, tokio runtime)
   ├── ytmapi::Api ──► music.youtube.com/youtubei/v1/{browse,search,next,...} (WEB_REMIX)
   ├── ytm::*        ──► parse responses into model::{Track,Card,Shelf,Target,...}
   ├── lyrics::Client ──► lyrics proxy / Unison / LRCLIB / NetEase / YouTube lyrics
   │                    └─► translate::Client ──► Unison / Google Translate
   ├── jam::Jam      ──► wss://ytm-rs-jam.grapedjuice.workers.dev/jam/{CODE}
   ├── transfer      ──► Spotify + YouTube Music search + playlist creation
   ├── downloads / audio_cache / vault / proxy / sources
   └── resolve stream:
         places = [Downloaded file, user sources, kept audio cache, YouTube]
         YouTube: visionOS (/player) → [signed-in webmusic, RSS feed, iOS Producer,
                  yt-dlp via Node/QuickJS, visionOS HLS] depending on refusal/account
         ──► stream::Shared (parallel range buffer)
         ──► stream::decoder (Symphonia / Opus / HLS AAC)
   │  AudioCmd (crossbeam)               ▲  AudioEvent (crossbeam)
   ▼                                     │
 Audio engine (rodio/cpal): mixer, EQ, limiter, normalize, reverb, tempo/pitch,
 stereo width/balance/mono, crossfeed, crossfade, gapless, skip silence, previews, A-B loop,
 sleep timer, network outputs (AirPlay / Chromecast)
        │
        ▼
 Output device (speakers/headphones/network) + media controls (souvlaki) + UI events
```

### 1.4 UI pages and features found in `ui/`

Sidebar/navigation pages: Home, Explore (new releases, charts, moods & genres), Search
(with suggestions, auto-mixed, in-library scopes), Library (Playlists, Songs/Liked Music,
Albums, Artists, Podcasts, History, Uploads, Downloads), album/playlist/artist pages,
Now playing overlay, Queue panel, Comments, Related, Lyrics, Settings (many sections),
Jam page, Spotify transfer, Recognize song, Sing, Themes store/install, keyboard shortcuts,
mini player, remote control server. Themes define layout, colors, lyrics style, cover
style, and page chrome (`src/preset.rs`). Touch gestures already exist (swipe scroll, swipe
player bar up, wheel seek/volume).

---

## 2. YouTube Music API calls, auth, cookies

### 2.1 Transport (`src/ytmapi.rs`)

- Base origin: `https://music.youtube.com` (`ORIGIN`, line 22). All calls are
  `POST {ORIGIN}/youtubei/v1/{endpoint}?prettyPrint=false`.
- Client identity: `WEB_REMIX`, `platform: DESKTOP`, `originalUrl` = origin, `visitorData`,
  `hl`, `gl`, `timeZone`, `utcOffsetMinutes` (lines 495-516). Headers:
  `User-Agent` = Chrome 140 UA (`webmusic::UA`), `Origin`, `X-Origin`, `Referer`,
  `X-YouTube-Client-Name: 67`, `X-YouTube-Client-Version: <scraped>`,
  `X-Goog-Visitor-Id` (lines 519-534).
- Client version and anonymous visitor data: scraped from `GET https://music.youtube.com`
  with cookie `SOCS=CAISAiAD`, reading `INNERTUBE_CLIENT_VERSION` /
  `INNERTUBE_CONTEXT_CLIENT_VERSION` and `VISITOR_DATA` (or `__Secure-YEC` cookie), cached
  in `<data>/ytmapi.json`, refreshed every 24 h (9 min under Tor), with a 30 s backoff on
  failure (lines 29-40, 297-371). Fallback version `1.20261006.10.00`.
- Anonymous requests send `Cookie: SOCS=CAISAiAD` (lines 536-539). Redirects to
  `consent.*` hosts are noted; the region stub page, bot check, and empty page map to
  distinct errors (lines 65-92).
- Retries: anonymous requests retried up to 3 times (500 ms, 1.5 s, 3 s) and refresh
  visitor data on HTTP 400 or last try (lines 436-462). Signed-in requests retried on 403
  with backoff; a run of refusals pauses signed-in requests (`paused_until`,
  `refusals`); throttling is tracked (lines 46-56). Signed-in 401/logged-out responses flip
  `signed_out` (lines 555-561).
- `call_signed_in` requires an account; `call_in_english` overrides `hl`; `call_as_google_account`
  forces the account's own channel; `call_youtube_signed_in` posts to
  `https://www.youtube.com/youtubei/v1/{endpoint}` as `WEB` client version
  `2.20251120.01.00` (used for `playlist/get_add_to_playlist`, lines 582-618).
- Restricted Mode sets `context.user.enableSafetyMode = true` (lines 512-514).
- Locale: `hl`/`gl` come from Settings › Song info (`locale.rs`).

### 2.2 Endpoints and browse ids used by `src/ytm.rs`

Endpoints observed: `browse`, `search`, `next`, `player`, `feedback`,
`music/get_search_suggestions`, `navigation/resolve_url`, `get_panel`, `like/like`,
`like/removelike`, `like/dislike`, `playlist/create`, `browse/edit_playlist`,
`playlist/get_add_to_playlist`, `account/accounts_list`, `account/account_menu`,
`comment/create_comment`, `comment/create_comment_reply`, `comment/perform_comment_action`
(the last three come from `src/backend.rs` `Req::CommentAction` and UI data).

Browse ids seen: `FEmusic_home`, `FEmusic_moods_and_genres`,
`FEmusic_moods_and_genres_category`, `FEmusic_charts`, `FEmusic_new_releases_albums`,
`FEmusic_history`, `FEmusic_liked_videos`, `FEmusic_liked_playlists`,
`FEmusic_library_corpus_artists`, `FEmusic_library_non_music_audio_list`,
`FEmusic_library_privately_owned_*`, `FEmusic_listen_again`, `OLAK5uy_*` album playlists,
`MPLY*` lyrics tab pages, `MPTR*` related tab pages, `MPSP*` podcast show pages,
`VL*` playlists, `MPRE*` albums, `UC*`/`MPSPP*` etc. as returned by YouTube.

Call families in `ytm.rs`: home + continuations; moods/genres; search (unfiltered lead +
filtered songs/albums/artists/playlists/community/videos/podcasts/episodes + scoped
library/uploads search + suggestions + forget search); album/playlist (paged/streamed,
continuations, sorting, suggestions, collaboration, cover upload); artist (releases,
subscribed artists); library lists (saved playlists/podcasts/albums, uploads, history,
server cross-device queue); account/channels; ratings (like/dislike/remove, read rating,
report play/watchtime); playlist create/edit/add/remove/move/delete; song/album/artist
resolution, paired song↔music video, recognized song; radio/mixes; comments; related;
YouTube Music lyrics tab; credits; song data; heatmap (`src/heatmap.rs` calls youtube.com
`next` as signed-in WEB client version `2.20251120.01.00`); charts/new releases.

Response parsing lives entirely in `ytm.rs` (no egui dependency except `model.rs`
thumbnail UV helpers and `Thumb`/`Track`/`Card`/`Shelf` data types; model types derive
serde).

### 2.3 Signed-in session and cookies (`src/webmusic.rs`, `src/login.rs`, `src/vault.rs`)

- Sign-in opens a separate webview process (wry) at
  `https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F`
  (`login.rs:33-41`). When the page load finishes and lands on `https://music.youtube.com/`,
  the child reads cookies for that URL, requires `SAPISID`, and prints all `name=value`
  pairs joined by `; ` on stdout (`login.rs:54-62, 355-380`).
- For Google, `proxy::webview(builder, is_google)` (see `proxy.rs:385-411`) sets the
  proxy on the webview and, on Windows only, launches WebView2 with
  `--disable-features=DeviceBoundSessions,EnableBoundSessionCredentials` so the copied
  cookies last (comment in `login.rs:341-346`). Other platforms rely on the webview's
  default behaviour.
- Session struct fields: `cookie` (header string), `session_index`, optional `page_id`
  (brand channel, sent as `X-Goog-PageId`), `cache_id` (UUID for private playlist metadata),
  `visitor_data` (from signed-in page), in-run `replaced` Set-Cookie queue and `login`
  generation id (`webmusic.rs:49-68`).
- Signing a request adds `Cookie`, `Authorization` (SAPISIDHASH built from
  `SAPISID`, `__Secure-1PAPISID`, `__Secure-3PAPISID` with
  `SHA1("{ts} {sid} {origin}")`, lines 184-204), `X-Goog-AuthUser`, optional
  `X-Goog-PageId` (lines 207-217).
- Cookie rotation: `POST https://accounts.youtube.com/RotateCookies` with body
  `[000,"-0000000000000000000"]`; 401 means `Revoked` (lines 264-282). Every response's
  `Set-Cookie` lines are collected and merged into the stored session (`updated()`, lines
  222-259): only `.youtube.com`-wide cookies, ignoring deletions/expired ones. The backend
  rotates every 10 minutes while signed in (`backend.rs:1431-1452`) and verifies a
  suspected revocation by calling `session_from_cookie` (GET
  `https://www.youtube.com/results?search_query=` with the cookies, expects
  `"USER_SESSION_ID":"`, reads `datasyncId`, `SESSION_INDEX`, `VISITOR_DATA`) twice a
  minute apart before signing out (`backend.rs:1454-1500`, `ytmapi.rs:625-654`).
- Session persistence: `vault::set("google session", ...)` in the OS credential store;
  older plain-text `account.json` / `rustypipe_cache.json` files are migrated and removed
  (`webmusic.rs:97-152`). Secrets are chunked for the Windows credential store; fallback is
  an owner-only file (`vault.rs`).
- Sign-in also supports multiple channels (`channels()` via
  `account/accounts_list`, switched with `switch_channel`, saved in the session;
  `ytm.rs:1996`, `ytmapi.rs:424-434`).
- Spotify sign-in for transfer uses the same webview mechanism with
  `https://accounts.spotify.com/en/login?continue=https%3A%2F%2Fopen.spotify.com%2F`,
  landing on `https://open.spotify.com/`, taking the `sp_dc` cookie value
  (`login.rs:14-62`). Stored under vault key `spotify sp_dc` (`transfer/mod.rs:43`).
- Premium check: signed-in `browse` `FEwhat_to_watch` on youtube.com as WEB client; checks
  topbar logo `YOUTUBE_PREMIUM_LOGO` or "premium" in tooltip (`webmusic.rs:432-441`).
  Result cached in backend per sign-in (`backend.rs` `premium` field).
- Playlist cover upload: `webmusic::upload_playlist_cover` posts a resumable JPEG upload to
  `https://music.youtube.com/playlist_image_upload/playlist_custom_thumbnail`.
- Uploads: `webmusic::Session::upload` starts a resumable upload at
  `https://upload.youtube.com/upload/usermusic/http?authuser={index}` and sends the file
  bytes in one go (`webmusic.rs:326-407`), max 300 MB. The function reads the whole file
  into memory with `tokio::task::spawn_blocking`; it sends no client-side tag processing.
- Vault keys seen: `google session` (`webmusic.rs:92`), `spotify sp_dc`
  (`transfer/mod.rs:38`), `lastfm` (`lastfm.rs:31`), `listenbrainz` (`listenbrainz.rs:19`),
  `sources` (`sources.rs:40`) and `proxy` (`proxy.rs:54`).

---

## 3. Stream URL resolution and the EJS solver

### 3.1 Source chain (`src/backend.rs:3793-4054`, `src/innertube.rs`, `src/webmusic.rs`, `src/jsc.rs`)

`Backend::resolve(video_id, want, cancel)` picks the source:

1. **High quality (Premium)**: if `hq` setting is on (or a download) and solver is ready
   and account has Premium and webmusic wasn't refused for this video, try
   `Source::WebMusic`: signed-in `WEB_REMIX` `POST https://music.youtube.com/youtubei/v1/player`
   with `playbackContext.contentPlaybackContext.signatureTimestamp = sts`
   (`webmusic.rs:350-400`, client version `1.20260707.12.00`, UA Chrome 140).
   Formats preferred Play: itag 774 (Opus ~256k), 141 (AAC ~256k), 251, 140, 139.
   Download Aac: 141/140/139. Download Opus: 774/251/141/140/139
   (`webmusic.rs:519-543`). Handles `url` or `signatureCipher` (`s`, `sp`, `url`) and
   solves `n` and `sig` via `jsc::Solver::solve` (`webmusic.rs:456-489`).
   If the response is an externally hosted RSS podcast episode
   (`videoDetails.isExternallyHostedPodcast == true`), returns the feed's own file URL from
   `streamingData.formats[0].url` (`webmusic.rs:490-517`).
2. **visionOS HLS**: if visionOS file URLs were refused past 1 MiB on this network
   (`visionos_hls` flag) and playing, use visionOS HLS itag 234 (AAC-LC) from
   `streamingData.hlsManifestUrl`; parse master to pick audio group 234 matching the
   format's audio track id, then media playlist segments (`innertube.rs:166-247`).
3. **visionOS** (primary anonymous): `POST https://www.youtube.com/youtubei/v1/player`
   as client `VISIONOS` id `101`, version `1.02`, UA Safari macOS, device `RealityDevice17,1`,
   `visionOS` `26.5.23O471`, with `visitorData`; headers `X-YouTube-Client-Name: 101`,
   `X-YouTube-Client-Version`, `X-Goog-Visitor-Id`, `Origin` (`innertube.rs:255-315`).
   Picks Opus itag 251 else AAC 140/139. Checks `playabilityStatus` and returns
   `Refused { status, reason }` for non-OK (`innertube.rs:318+`).
   If visionOS says unavailable/not playable, the backend distinguishes "needs account"
   (sign-in/age/Premium) from "not available" (gone/blocked/Made-for-kids/RSS episode)
   using reason text and status (`backend.rs:3849-3905`).
4. **Signed-in fallback** for refused/needs-account/not-available cases:
   - if Premium → `WebMusic` (or `YtDlp` where webmusic refused or not Premium)
   - if account exists but not Premium → yt-dlp path for age-restricted songs (requires
     Node/Deno or downloaded Node; see 3.3)
   - RSS podcast feed file when detected
   - **iOS Producer**: client `IOS_PRODUCER` id 92, version `0.147.945`, UA
     `com.google.ios.youtubeproducer/...`, device iPhone16,2 iOS 18.3.2, AAC only
     (`innertube.rs:69,253`), last resort for Made for Kids songs.
   - **Safari HLS** (backup stream setting): yt-dlp `Format::SafariHls`, segments in
     MPEG-TS parsed by `hls::safari_playlist` (`backend.rs:4016-4030`).
5. **Album queue**: `innertube::album_queue` calls
   `POST https://youtubei.googleapis.com/youtubei/v1/next?prettyPrint=false` as Android VR
   client `ANDROID_VR` version `1.73.21` (Pico A8110, Android 10, SDK 29) to list album
   songs rather than music videos (`innertube.rs:89-113`).
6. **Video streams**: same visionOS player response; best H.264 (`avc1`) in `video/mp4`
   at most `max_height` tall, lower fps tie-break; reads `initRange` and `indexRange`
   (`innertube.rs:218-252`). Played by `video.rs` with OpenH264 (desktop only).
7. **Refusal memory**: per-video refusal cache; on HTTP 403 past two URL refreshes, the
   source is skipped for a while and the song reopens from the next source
   (`backend.rs:3450-3490`). googlevideo URLs also get a "second host" rewrite from `mn`/`fvip`
   when a host fails (`stream.rs:625-660`).
8. **Source order** helpers: `sources_in_turn`, `signed_in_order` and `needs_account`,
   `not_available`, `bot_check` live in `backend.rs` near the resolve code. The
   `visionos_out()` closure disables visionOS when a download or refusal occurred.

All metadata used for playback comes from `/player` responses; catalog metadata (title,
artist, album, duration, thumbs) comes from InnerTube browse/search/next responses.

### 3.2 EJS solver in QuickJS (`src/jsc.rs`)

- Embedded JS files: `assets/ejs/yt.solver.lib.min.js` (yt-dlp/ejs 0.8.0, Unlicense —
  bundles meriyah ISC and astring MIT) and `assets/ejs/yt.solver.core.min.js` (core with
  commit 40b7a7d fix), compiled in via `include_str!`.
- Player preparation: GET `https://www.youtube.com/iframe_api`, extract 8-hex player id
  from `player\/<id>\/`, GET
  `https://www.youtube.com/s/player/{id}/player_ias.vflset/en_US/base.js`, parse
  `signatureTimestamp` / `sts` (5 digits), then preprocess with the EJS library in
  QuickJS to a standalone script. Cache `<data>/ejs/{id}.js`, `{id}.sts`, and compiled
  bytecode `{id}.qbc` (source and debug stripped). Old player files are removed.
- Player cache TTL 1 hour; failure backoff 10 minutes. Worker thread owns a QuickJS
  runtime/context, exits after 20 s idle (returns ~20 MB); JS watchdog interrupts after
  60 s; stack limit 64 MB.
- Solve API: given `n` and/or `sig` strings, evaluates `_r.n(input)` / `_r.sig(input)` in
  the loaded preprocessed player. Used only by `webmusic.rs` for signed-in streams
  (`n` throttling parameter and `signatureCipher` signature).
- Tests in `jsc.rs` cover player-id/sts parsing and error naming.

### 3.3 yt-dlp / Node fallback (desktop only)

`src/ytdlp.rs`: downloads yt-dlp binary from GitHub releases when needed (age-restricted
songs on non-Premium accounts, or webmusic failures), pinned to GitHub API SHA-256,
refreshed weekly; writes a temporary Netscape cookies file for the duration of the call,
passes the account cookies; `YTM_YTDLP` env override exists for tests. `src/node.rs`:
fetches Node LTS from nodejs.org (pinned SHA-256) when no Node/Deno is installed; QuickJS
is used while Node downloads. Formats: `File`, `Opus`, `SafariHls`. This whole path runs
external processes and cannot ship as-is on Android.

### 3.4 Buffer and playback decoder (`src/stream.rs`, `src/audio.rs`, `src/hls.rs`)

- `Shared` buffer: first block 64 KB then 256 KB blocks, 4 workers, up to 6 retries with
  growing wait, 20 s stall timeout (5 s for user sources), prioritize block at/after the
  reader's current position, optional windowed mode for files > 40 MB (`AHEAD 40`,
  `BEHIND 8` blocks), prefetch limited to 2 head blocks until playback opens it. Readers
  can share one buffer; dropping last reader cancels download. HLS streams are one block
  per segment; MPEG-TS segments unpack the AAC.
- `stream::Media` variants: `File`, `Feed`, `Source`, `Segments`, `TransportStream`.
- Audio engine: `rodio` `Player`/mixer with `cpal` device selection; custom DSP modules
  in `src/audio/` (10-band EQ, limiter, reverb, spectrum, stereo width/balance/mono,
  crossfeed, tempo/pitch via `rubato`, loudness normalization using YouTube's
  `loudnessDb` and per-track config); gapless staging of next track; crossfade styles;
  skip silence at song end/start; A-B loop; sleep timer; preview playback (15 s hook over
  ducked current song); output to AirPlay/Chromecast speakers via `destination.rs`; media
  session integration via `media.rs` with progress updates and shuffle/repeat mapping.
- Track end logic uses both length and crossfade; skips non-music parts from SponsorBlock
  when enabled (`ui/mod.rs` `segments`, `sponsorblock`).

---

## 4. Caching and on-disk data

| Data | Where | Notes (source) |
| --- | --- | --- |
| App settings | `<data>/app.ron` (eframe persistence) | All preferences; loaded in `ui/mod.rs:1370+`, saved in `save()`. Exported/imported via settings file keys (`ui/settings_file.rs:17-60`). |
| ytmapi web cache | `<data>/ytmapi.json` | client version + visitor data (`ytmapi.rs:38-40`) |
| Geometry/navigation cache | `<data>/ytmapi` only for web; search history lives on account | |
| EJS solver | `<data>/ejs/{player}.js`, `.sts`, `.qbc` | current player only (`jsc.rs:89-107`) |
| Thumbnails/art | `<data>/thumbs` (disk cache, trimmed; `images.rs`, `cache.rs:9-13`) | in-memory budget + small-file disk cache |
| Lyrics | `<data>/lyrics_cache` gzip LRU cap 50 MB, TTL 28 days (3 days for confirmed none), custom lyrics in `<data>/lyrics_custom` separate version | `lyrics_cache.rs:1-25`; cache key includes NetEase toggle; only complete answers cached |
| Translations/romanization | `<data>/translations` cap 25 MB, TTL 28 days | `translate.rs:35-40` |
| Kept played songs | `<data>/audio_cache/<id>.cache` | LRU by size setting; invalidated by epoch on clear (`audio_cache.rs`, `cache.rs:17-37`) |
| Downloads | user folder (default Music/ytm-rs), `downloads.json` index | .m4a/.opus/.mp3 with cover + lyrics tags; per-list/per-artist folders; `downloads.rs` |
| Account/session | vault (`google session`, `spotify sp_dc`, `lastfm`, `listenbrainz`, sources, proxy password) | `vault.rs`, `webmusic.rs` |
| Last.fm / ListenBrainz queues | `<data>/lastfm_queue.json`, `<data>/listenbrainz_queue.json` | retry after offline (`lastfm.rs`, `listenbrainz.rs`) |
| Jam data | in memory; room state kept on relay | `jam.rs`, `server/` |
| Download/keep lists | index + `KeptListed` handling in backend | per-list keep check (`ui/offline_playlists.rs`, `downloads.rs`) |
| Session queue | stored in `app.ron` under `session` (JSON: queue, index, unshuffled, list, source, position, playing_as, etc.) | restore on open (`ui/playback.rs:469-555`, `ui/mod.rs:3420,3533`; `ui/resume.rs` for long tracks) |
| Hotkeys | `<data>/hotkeys.json` | desktop only (`hotkeys.rs`) |
| Theme file | `theme.conf` or installed theme JSON | `preset.rs`, `theme.rs` |
| Spotify query hashes | `<data>/spotify_queries.json` | parsed from web-player JS (`transfer/spotify.rs:30`) |
| Lyrics JWT / Turnstile webview profile | `<data>/lyrics_jwt`, `<data>/webview-lyrics` | only for direct Better Lyrics API (`lyrics.rs`, `turnstile.rs`) |
| Cache clear | `cache::clear` removes thumbs, translations, lyrics_cache, webview-lyrics, updates, audio_cache | `cache.rs:9-62` |

`cache::write_atomic` writes via sibling temp file then rename; `cache::trim` removes
stale `.tmp` files older than 5 minutes, then LRU entries past cap.

---

## 5. Queue, shuffle, repeat, autoplay

Source: `src/ui/queue.rs`, `src/ui/shuffle.rs`, `src/ui/playback.rs`, `src/ui/mod.rs`.

- `Queue` holds `Vec<Entry>` (`track`, optional jam entry, optional playlist row), index,
  repeat (`Off`, `All`, `One`), `unshuffled: Option<Vec<String>>` (order to restore),
  optional `fill` (playlist still streaming), `hide_explicit`, smart-shuffle `mixed` set,
  selection state, pending plays, played set (`queue.rs:205-243`).
- Operations: `replace`, `replace_keeping_shuffle`, `replace_shuffled`, `adopt`,
  `drop_explicit`, `advance`, `back`, `advance_past`/`back_past` (skip hidden explicit),
  `repeats_one`, `gapless_next`, `upcoming`, `toggle_shuffle`,
  `toggle_shuffle_with_history(unplayed_only)`, `play_next`, `add_many`, `play_now`,
  `enqueue`, `remove`, `remove_many`, `clear`, `restore` (Undo), `fill_from`,
  `fill_saved`, `move_track`, `saved`/`saved_order`/`saved_mixed`.
- Shuffle algorithm (`shuffle.rs:1-4,15-80`): Spotify-style "dithered" shuffle spreads one
  artist's songs evenly with jitter, avoids two by the same artist in a row (and not the
  artist at the end of `before` when possible), merges groups by place. `shuffle_to_play`
  keeps hidden explicit songs last and puts the current song as `before`.
- Smart shuffle: `smart_shuffle` mixes one radio-derived song after every 3 (`MIX_EVERY = 3`,
  `queue.rs:245`; radio request in `backend.rs` with `smart: true`, `seed`, optional `mix`).
- Playlist streaming: `QueueFill` requests further pages as playback approaches the end
  (`ran_out`), appending to queue; shuffle mixes new pages in.
- Autoplay: when queue ends and autoplay is on, requests radio from the last song/seed
  (`Req::Radio`), `Resp::Radio`/`RadioFailed` (`backend.rs:609-758`).
- Gapless and crossfade: UI stages next track into the audio engine before the current
  ends (`staged`, `AudioEvent::Staged`; `backend.rs` `StagedSlot`; `ui/playback.rs`);
  crossfade style/duration settings; repeat one handled with same logic.
- Resume/session: `Session` in `ui/mod.rs:3533` (saved as `session` key in app.ron):
  queue (up to 50 before / 150 after current), index, unshuffled, list/source info,
  position ms, duration, `playing_as` (music video→song substitution), `listened_at`,
  `mixed`; restored paused or played on open per `resume_on_open`; long tracks
  (>20 min) remember position separately (`ui/resume.rs`).
- Cross-device queue: `Req::ServerQueue` calls `ytm::server_queue` (signed-in `next`
  without videoId? see `ytm.rs:1740`) when idle and `pick_up_queue` is on, adopts another
  device's queue if newer (`ui/playback.rs:514-555`).
- Song radio: `ytm::radio(api, seed, mix, auth, limit)` from `next`/`browse` responses.
- Hook preview: `Req::HookPreview` resolves a track and starts ~15 s preview from hook
  start (lyrics chorus/repeated block/heatmap peak/guess) ducking current audio.

---

## 6. Lyrics pipeline

Source: `src/lyrics.rs`, `src/lyrics_cache.rs`, `src/translate.rs`, `src/ytm.rs:1534`,
`src/turnstile.rs`, `lyrics-server/README.md`.

### 6.1 Providers and order

`Provider` enum (`lyrics.rs:49-77`), default priority order `Provider::ALL` (lines 85-103):

1. `BLyricsRich` (`bLyrics-richsynced`)
2. `UnisonRich` (`unison-richsynced`)
3. `BinimumRich` (`binimum-richsynced`)
4. `UnisonWord` (`unison-wordsynced`)
5. `PortatoRich` (`portato-richsynced`)
6. `NeteaseWord` (`netease-wordsynced`)
7. `BLyricsSynced`, `UnisonSynced`, `BinimumSynced`, `LrclibSynced`, `LegatoSynced`,
   `NeteaseSynced`
8. `OriginalRetimed` (LRCLib original for speed edits)
9. `UnisonPlain`, `LrclibPlain`, `NeteasePlain`, `YoutubePlain`
10. Saved-only providers: `MusixmatchSaved`, `LocalSynced`, `LocalPlain` (user `.lrc` /
    plain file loaded by UI; not in default `ALL`).

`Sync` kinds: syllable, word, line, unsynced. `LyricsSet { sources, incomplete }`;
`Provider` availability/ordering per user settings; pins per song; per-song timing offsets.

### 6.2 Fetch flow (`lyrics::Client::fetch`, lines 537-616)

For a song (`Query` has video id, song, artist, album, duration, bare song title, main
artist):

1. In-memory recent cache (8 entries, keyed by video id + NetEase setting).
2. Disk cache (`lyrics_cache::DiskCache`, gzip files; hit returns if TTL valid; custom
   lyrics checked separately by backend `lyrics_for`).
3. In parallel:
   - **Better Lyrics stream**: routes via proxy
     `https://ytm-rs-lyrics.grapedjuice.workers.dev/` (overridable with
     `YTM_LYRICS_SERVER`, empty/`off` skips) with direct API fallback only if
     `YTM_LYRICS_DIRECT=1`; POST form (`videoId`, `song`, `artist`, `duration`, `album`,
     `alwaysFetchMetadata=false`, plus `token` JWT for direct) to `/v2/lyrics`; response is
     `text/event-stream` carrying providers (Better Lyrics TTML, BiniLyrics TTML, LRCLib,
     Legato, Portato). Direct API requires a JWT obtained by solving Cloudflare Turnstile
     at `https://lyrics.api.dacubeking.com/challenge` in a webview child process and
     posting the token to `/verify-turnstile`; JWT cached in `<data>/lyrics_jwt` (24 h).
   - **Unison**: `GET https://unison.betterlyrics.org/lyrics?v=&song=&artist=&duration=&album=`
     (404 = none, otherwise JSON parsed by `from_unison`).
   - **YouTube Music lyrics**: `ytm::lyrics(api, video_id)` → anonymous `next` for
     `videoId`, find tab whose browseId starts `MPLY`, `browse` it, join
     `musicDescriptionShelfRenderer.description.runs[].text` as plain text.
   - **NetEase** (only if enabled via setting `set_netease_enabled`): search
     `GET https://music.163.com/api/cloudsearch/pc?s={title artist}&type=1&limit=10` with
     `Referer: https://music.163.com`, match title/artist/duration
     (`netease_matches`), then `GET https://music.163.com/api/song/lyric/v1?id=&lv=-1&tv=-1&rv=-1&yv=-1`
     for lyrics, translation, romanization, word timing (YRC). Up to two extra release
     hits are asked for word timing when the first has none.
4. Direct LRCLib fallback if no LRCLib source arrived:
   `GET https://lrclib.net/api/search?track_name=&artist_name=&album_name=` style params
   (`search_lrclib`), matched within 3 s of duration; also "original" LRCLib lookup for
   speed-edited titles/artists.
5. Sources sorted by `Provider::ALL` order, dedup per provider; cache stored only if no
   source failed and duration is known (`cacheable`); `incomplete` flag prevents caching.
6. Manual lyrics search (`search_manual`): same providers minus YouTube tab, by user
   supplied title/artist/album/duration without reading/writing auto cache; returns
   `Result<LyricsSet, String>`. Custom lyrics saved/cleared via
   `Req::SaveCustomLyrics` / `Req::ClearCustomLyrics` with `edit` ordering; saved under
   `lyrics_custom`, also embedded/updated in downloaded file tags.

### 6.3 Parsing

`lyrics.rs` contains parser implementations matching `@braccato/parsers`: LRC (line and
word inline timestamps, enhanced LRC), plain text, QRC (QQ music syllable format with
singer assignment/retiming), YRC (NetEase word timing), TTML (Apple-style with
translations, transliterations, songwriters, agents, background vocals), plus
instrumental line insertion, credits/songwriter extraction, `to_lrc`, plain/line copy,
duration input parsing, local lyrics file loading. `lyrics-server` is a Cloudflare Worker
proxy with memory/edge/R2 caching (keyed by video id + canonical song/artist/album/duration
SHA-256), SSE passthrough; the app only logs its `x-cache` header.

### 6.4 Translation and romanization

`translate.rs`: `Client::extras(cache_key, lines, lang, target, translate)` computes
romanization (non-Latin lines) and translation for distinct lines; tries Unison
`POST https://unison.betterlyrics.org/translate` first, then Google's keyless endpoints
`https://translate.googleapis.com/translate_a/single` (`client=gtx`) and
`https://clients5.google.com/translate_a/single` (`client=dict-chrome-ex`); batch
separator `\n\n;\n\n`; results cached per song/source/target in `translations/` with
lines hash; TTL 28 days, cap 25 MB. Lyrics with built-in translations (TTML) use those.
Offsets/scale/trim preferences applied at render time (`ui/karaoke.rs`, `ui/lyric_prefs.rs`),
not in the core data.

---

## 7. Listen together (Jam) protocol

Source: `src/jam.rs`, `server/README.md`, `server/src/lib.rs`. The task says reuse the
relay protocol unchanged; below is the exact protocol as implemented.

- Relay URL default `wss://ytm-rs-jam.grapedjuice.workers.dev`;
  `YTM_JAM_SERVER` overrides for local `wrangler dev`. Connect:
  `GET {base}/jam/{CODE}?create=1|0&name=<name>&v=1` WebSocket upgrade
  (`jam.rs:365-390`, `server/src/lib.rs:32-67`). Room code: 6 characters from
  `ABCDEFGHJKMNPQRSTUVWXYZ23456789`, case-insensitive; Morphe's `JM` prefix + hyphen form
  also accepted (`jam.rs:53-66`). Names trimmed/control chars stripped/32 chars max,
  empty → "Guest". Max 16 members.
- Server messages (`In` enum, `jam.rs:222-249`, README):
  - `welcome {you, host, control, queue, members, state?, tick?, now}` (also includes
    stored state/tick for late joiners; `now` server ms)
  - `members {host, members:[{id,name}]}`
  - `control {on, queue}`
  - `state {queue:[Track], index, by:{vid:name}, owner:{vid:member}, entries?, vid, pos,
    playing, play_now?, guest_waiting?, ts}` (`RoomState`, `jam.rs:77-124`)
  - `tick {vid, pos, playing, ts}` (host heartbeat every ~? configured by host UI; periodic)
  - `req {from, name, cmd}` sent only to host
  - `pong {c, s}` reply to clock sync
  - `error {code, msg}` (`not_found`, `taken`, `full`, `bad`, `rate`, `denied`)
  - `ended` (host ended room)
- Client messages:
  - `ping {c}` clock sync (client sends 5 pings at 200 ms intervals after welcome,
    best RTT sets server clock offset; `jam.rs:409-435,493-500`); literal text `ping` for
    keepalive answered `pong` by the runtime without waking the object (25 s interval,
    drop after 60 s silence).
  - `state`, `tick`, `control {on, queue}` and `end` — host only (else `denied`).
  - `req {cmd}` from guests, forwarded to host. `Cmd` (`jam.rs:146-175`) tagged by `k`:
    `add {track}`, `next {track, now?}`, `toggle`, `skip`, `prev`, `seek {pos}`,
    `jump {index}`. `add` and `next` always allowed unless host set `queue:false`;
    `toggle/skip/prev/seek/jump` need host `control:true`.
  - `bye` leaves.
- Host semantics: host is authority; UI sends full `RoomState` on changes, `Tick` on
  progress heartbeat; guests apply `State`/`Tick` and sync playback; guest-added songs are
  queued; `play_now` lets them play right away if host allows; per-guest waiting cap
  `guest_waiting` default 5 (`GuestCap`, serialize as number or null for unlimited);
  when host leaves earliest-joined member becomes host; empty room wiped after 5 min
  grace; server rate limit burst 20, refill 5/s; frames max 256 KB; bad songs/images
  sanitized (11-char video ids, YouTube image hosts only) on both client and server.
- Server Durable Object: one SQLite-backed room per code; `state`/`tick` stored and
  stamped with server `ts`; broadcasts to all but sender; Stats object tracks aggregate
  metrics; `/stats` endpoint; see `server/src/lib.rs`. The relay is not part of the
  Android app build; reuse the hosted relay (or self-host unchanged).
- Android plan: write the client in the Rust core (tokio-tungstenite with rustls),
  expose state/commands via UniFFI to Compose; reuse `QueueEntry`/`RoomState`/`Tick`/`Cmd`
  JSON shapes and validation (`is_video_id`, `youtube_image`, `peer_track`, `checked`)
  verbatim so mixed desktop/Android rooms work.

---

## 8. Other subsystems (summary, details in parity table)

- **Downloads**: `downloads.rs` index (`downloads.json`), formats AAC (.m4a remux from
  fragmented MP4 without re-encode in `m4a.rs`), Opus (.opus via Ogg tagging in `opus.rs`),
  MP3 (decode + pure-Rust encode at 256 kbps in `mp3.rs`), embedded cover art and lyrics
  tags (LRC/plain/off), per-list/per-artist folders, album/playlist batch download with
  retry/resume, "keep downloaded playlists" sync, playback prefers downloaded file, then
  user sources, then audio cache, then network.
- **Uploads**: library Uploads tab lists uploads (`FEmusic_library_privately_owned_*`),
  delete upload (`delete_upload`), upload files via `webmusic::Session::upload`
  (resumable, 300 MB max), playlist cover upload, duplicate detection (HTTP 409).
- **Spotify transfer**: `transfer/spotify.rs` uses Spotify web player mechanics: access
  token via `open.spotify.com/api/token` TOTP, server time, client token
  (`clienttoken.spotify.com`), persisted GraphQL queries (`fetchPlaylist`,
  `fetchLibraryTracks`, `libraryV3`, `profileAttributes`) with hashes scraped from
  `open.spotify.com` JS bundle (cached `spotify_queries.json`), secret list from
  `code.thetadev.de` with embedded fallback secret, anonymous or `sp_dc` signed-in; parses
  playlists/tracks; `transfer/mod.rs` searches YouTube Music, scores matches, asks user
  about doubtful matches, creates private playlist(s) up to 5000 songs (splits longer),
  or likes songs for Liked Songs, saves/resumes progress.
- **Last.fm**: desktop auth flow via browser (`ws.audioscrobbler.com/2.0/`), API
  key/secret must be provided at build time (`YTM_LASTFM_API_KEY`/`SECRET`, masked by
  build.rs); scrobble rule half length or 4 min (songs < 30 s skipped); queue file for
  offline; now-playing updates. **ListenBrainz**: user token + optional custom server root,
  same scrobble threshold, queue file, batch 100.
- **SponsorBlock**: `segment` API by SHA-256 prefix, categories
  `music_offtopic,sponsor,selfpromo,interaction`, action `skip`, duration fit ±3 s.
- **Comments/related/credits/heatmap**: `next`/`browse` parses; comment actions signed in;
  heatmap only youtube.com WEB signed-in.
- **User audio sources**: HTTP add-ons with `/manifest.json`, `/search?q=&title=&artist=`,
  `/stream/{id}`; SSRF restrictions (https anywhere; http only localhost/private/.local;
  block link-local; redirect/IP checks); asked before YouTube; downloads can also source
  from them; address stored in vault.
- **Recognize song**: Shazam signature from system/loopback capture (desktop only),
  request to Shazam unofficial endpoint, then signed-out YouTube Music search.
- **Sing**: vocals separation with MDX-Net ONNX model in worker child process, ONNX
  Runtime downloaded on demand, per-song wrapper source; desktop only.
- **Animated background**: `shader.rs` Kawarp port (64x64 texture, domain-warped blurred
  cover, simplex noise octaves, zoom, vignette, saturation, dither, crossfade, reactive to
  audio level); `art.rs` palette/blur processing; `backdrop.rs` Mica/MicaAlt/Acrylic
  window material on Windows; `canvas.rs` Apple Music animated covers; `video.rs` OpenH264
  music video playback with audio as clock.
- **Network speakers**: `airplay.rs` (RAOP + AirPlay 2 pairing/AP2) and `chromecast.rs`
  (Cast default receiver via local WAV stream) as output destinations; mDNS discovery;
  `destination.rs` list of devices; `cpal` output selection.
- **Desktop integration**: tray icon/menu, global hotkeys (`hotkeys.json`), song
  notifications, keep awake (D-Bus/SetThreadExecutionState), autostart per OS, Discord Rich
  Presence via local IPC, GitHub-release auto-updater, `ytm-rs://` deeplink protocol and
  single-instance forwarding, remote control WebSocket on 127.0.0.1 (for Stream Deck),
  settings import/export, mini player, custom titlebar, fullscreen, accessibility.

---

## 9. Desktop-only dependencies and Android replacements

| Desktop dependency / module | Use | Android replacement or decision |
| --- | --- | --- |
| `eframe`, `egui`, `egui_extras`, vendored `epaint`/`winit` | Whole UI, immediate-mode rendering, persistence, image loaders | Jetpack Compose + Material 3, touch-first navigation (bottom bar/nav rail, full-screen Now Playing, bottom sheets). Settings persisted in DataStore/JSON via core. |
| `wgpu`, `glow`, `raw-window-handle`, `shader.rs`, `renderer.rs` | Kawarp background, glass effects, renderer fallback | Implement animated background with Compose graphics: AGSL `RuntimeShader` on Android 13+ (API 33+) with a fallback blur/Canvas path on older devices; or GLES via a small effect layer. Port Kawarp shader math from `shader.rs` (GLSL) to AGSL; keep flat/gradient fallback. |
| `rodio`, `cpal`, `symphonia`, `rusty-opus`, `rubato`, `openh264`, custom `audio/*` DSP | Decoding, mixing, EQ, limit/normalize/reverb/tempo/stereo/crossfeed, gapless, crossfade, previews, device output | Media3 ExoPlayer + MediaSessionService. ExoPlayer handles Opus/AAC/FLAC/MP3, gapless, HLS, seeking, buffering. Use `PlaybackParameters` for speed/pitch, `SilenceSkippingAudioProcessor` (or own `AudioProcessor`) for skip-silence, `LoudnessEnhancer`/volume gain using `loudnessDb`, android.media.audiofx Equalizer/PresetReverb/BassBoost/Virtualizer for sound settings where available; custom `AudioProcessor` for normalization/crossfade-gain; crossfade handled by service timing; A-B loop service logic; 15 s hook preview via second ExoPlayer/volume duck. Output device selection via AudioManager (Bluetooth/USB/wired/speaker); no AirPlay/Chromecast initially. |
| `souvlaki` (vendor) | Media controls, MPRIS/Windows SMTC, shuffle/repeat/seek | Media3 `MediaSession` + `MediaSessionService` + `MediaStyle` notification: play/pause/next/prev/seek, shuffle/repeat, Bluetooth and lock-screen controls, audio focus. |
| `wry`, `tao`, `login.rs`, `turnstile.rs` | Google/Spotify sign-in webview windows, lyrics Turnstile challenge | Android `androidx.webkit.WebView` in a dedicated Activity with cookie access (or Chrome Custom Tabs for Spotify where cookies aren't needed; Custom Tabs cannot export cookies). Read `CookieManager` cookies after landing on `music.youtube.com`; require `SAPISID`; pass cookie header string to core. Turnstile optional: WebView fallback, or rely on the lyrics proxy which needs no token. See risks. |
| `keyring` + `vault.rs` | OS credential store for sessions/tokens/sources/proxy password | Android Keystore: AES-256-GCM key in Keystore, ciphertext in SharedPreferences/DataStore; expose a secret-store callback/trait to the Rust core via UniFFI (Kotlin implements get/set/delete) or keep all secrets Kotlin-side and pass session bytes to core at startup. Never log secrets. |
| `rfd` | File/folder pickers, dialogs | Storage Access Framework: `OpenMultipleDocuments(audio/*)` for uploads, `OpenDocument` for .lrc, `OpenDocumentTree`/`ACTION_CREATE_DOCUMENT` for downloads folder or use app-private storage + MediaStore/Share. |
| `tray-icon`, GTK/AppKit/Win32 tray | Tray menu, close-to-tray | No system tray on Android. Media notification is the ongoing control; no close-to-tray; background behaviour through foreground service. |
| `global-hotkey`, `hotkeys.rs` | System-wide media shortcuts, custom keybinds | MediaSession media buttons/Bluetooth; no custom global hotkeys (drop custom shortcuts, optional in-app remapping later). |
| `directories` | Data/config paths | Android `Context.filesDir` / `cacheDir` paths passed from Kotlin into core; user-visible downloads via MediaStore or SAF tree URI. |
| `discord-rich-presence`, `discord.rs` | Discord Rich Presence over local IPC | Drop: no Discord local IPC on Android; could revisit with a companion service, not planned. |
| `mdns-sd`, `airplay/*`, `chromecast.rs`, `destination.rs` | Network speaker discovery and playback | Drop for Android port (Cast/AirPlay not in scope; could add Google Cast SDK later). |
| `openh264`, `video.rs` | CPU music-video decode | Replace with ExoPlayer video playback for music videos (H.264 via MediaCodec). Keep audio service synchronized; video-only AudioTrack disabled. |
| `ort` (ONNX Runtime), `sing/*` | Vocal separation in child worker | Drop: large dynamic native runtime + model download + worker process pattern not suitable for first Android port. |
| `yt-dlp` binary, `ytdlp.rs`, `node.rs` | Fallback for age-restricted non-Premium songs / broken streams | No external process execution. Use native visionOS + webmusic (Premium) + iOS Producer + HLS + QuickJS solver in core; document that age-restricted streams without Premium may not play. |
| `global-hotkey`, `x11rb`, `dbus`, `gtk`, `objc2`, `windows`, `winresource`, `openssl` vendored, Linux `libc` mallopt, `rtss.rs`, `macos.rs`, `dock_icon.rs`, `appicon.rs`, `open.rs`, `trim.rs`, `fullscreen.rs`, `occluded.rs`, `backdrop.rs`, `mini` window, custom titlebar | OS-specific desktop integration | Drop; Android equivalents: immersive mode, FLAG_KEEP_SCREEN_ON, share intents, Android app links/intent filters. |
| `update.rs` | GitHub release self-updater | Drop in-app updater; distribute APK via releases/Obtainium or Play; optionally in-app "new version" check later. |
| `notify.rs`, `awake.rs`, `autostart.rs`, `remote.rs` | Desktop notifications, keep awake, sign-in autostart, Stream Deck remote WS | Media notification covers song info; keep-awake via `FLAG_KEEP_SCREEN_ON` + foreground playback; no autostart; drop remote WS initially. |
| `reqwest` default-tls (OpenSSL/native-tls), `native-tls` | HTTPS | Use `rustls` (or `rustls-platform-verifier` where needed) for Android NDK builds; remove OpenSSL/native-tls. `tokio-tungstenite` with rustls feature for Jam. |
| `rquickjs` | EJS solver | Keep in Rust core; builds on Android with NDK; ship `assets/ejs/*.js` inside core or APK assets extracted to filesDir. |
| `mp4ameta`, `lofty`, `ogg`, `md-5`, `rusty_mp3`, `flate2`, `sha1/sha2`, `hmac`, `zip`, `tar`, `liblzma` | Download tagging, MP3 encode, hashes, cache gzip | Keep in core (pure Rust); drop zip/tar/lzma/node downloader if yt-dlp/Node dropped. |
| `serde`, `serde_json`, `unicode-normalization`, `unicode-bidi`, `fluent-templates`, `sys-locale`, `localzone` | Serialization, i18n, locale, timezone | Keep in core / Android locale from Kotlin; bundle locales or Android resources. |

Android-side build tooling note: the current workspace SDK has `platforms android-35/36`
and build-tools but **no NDK installed**, **no `cargo-ndk`**, and `rustup` is not present
(system `rustc`/`cargo` 1.100.1 only, no Android targets listed). Phase 2 must install the
NDK (via `sdkmanager`) and `cargo-ndk` plus `aarch64-linux-android` and
`x86_64-linux-android` targets. Network access to Google Maven, crates.io and GitHub was
intermittent/slow in this environment, so this is a Phase 2 risk. No Android device/emulator
was attached at the end of this phase (`adb devices` was empty).

---

## 10. Target Android architecture

As required:

- **`ytm-core/` (Rust crate, cdylib + staticlib)**: port of portable modules from Section
  1.2: InnerTube API/transport (`ytmapi`, `ytm`), stream resolution (`innertube`,
  `webmusic`, `jsc`, `hls` pieces), `stream` download helper, lyrics + cache + translate,
  SponsorBlock, heatmap, sources, proxy, Jam client (protocol unchanged), Last.fm,
  ListenBrainz, Spotify transfer, downloads/tagging, queue/shuffle/repeat state (domain
  logic), theme preset parsing, link parsing, session models. Uses `reqwest` + `rustls`
  (not OpenSSL), `tokio`, `rquickjs`, `serde`. Exposes UniFFI objects/functions:
  API client, session/auth setter, player/resolver returning stream URLs/headers/HLS
  manifests, lyrics fetch, queue controller, jam connection, scrobble service, transfer
  job, download job with progress callbacks, search/browse page models. Callbacks for
  secret storage (Keystore) and filesystem paths. No desktop crates (`egui`, `rodio`,
  `wry`, `keyring`, `souvlaki`, `global-hotkey`, `ort`, `openh264`, AirPlay/Chromecast,
  updater, tray, etc.).
- **UniFFI bindings**: generate Kotlin bindings during Gradle build (or check in
  generated bindings), package `.so` for `arm64-v8a` and `x86_64` via `cargo-ndk` into
  `src/main/jniLibs/<abi>/libytm_core.so`. Build command example (to be turned into
  Gradle tasks): `cargo ndk -t arm64-v8a -t x86_64 -o app/src/main/jniLibs build --release`.
- **Kotlin app (`com.ytmrs.android` or similar)**: single-activity Compose app, Material 3
  dynamic/theme colors, dark/light, bottom navigation (Home, Explore, Library, Search),
  mini player + full Now Playing screen with synced word-by-word lyrics, queue sheet,
  settings, jam screen, downloads, sign-in WebView activity, transfer screen. Touch-first
  layout: no sidebar/titlebar/mouse drag assumptions; long-press menus, swipe gestures,
  reachable controls, edge-to-edge, predictive back.
- **Playback**: Media3 `MediaSessionService` (foreground) + ExoPlayer. Items carry
  metadata (title/artist/album/art Uri) and a `MediaSource` built from the core's resolved
  stream (progressive URL, HLS manifest or local file) with required headers (User-Agent,
  Cookie/Authorization headers only where necessary — signed stream URLs should not need
  cookies for googlevideo, but the resolver handles it). Service owns queue/gapless/
  crossfade; MediaSession exposes play/pause/skip/seek/shuffle/repeat; notifications,
  lock screen, Bluetooth, audio focus. MediaStore/SAF for downloads; Downloaded files can
  be played from app storage.
- **Secrets**: Android Keystore via Kotlin `SecretStore` implementing a UniFFI callback
  interface; Google session cookie, Spotify `sp_dc`, Last.fm/ListenBrainz tokens, source
  URLs, proxy password are stored encrypted; nothing logged or committed.
- **Jam relay**: reuse the existing relay at `wss://ytm-rs-jam.grapedjuice.workers.dev`
  unchanged; client protocol code in core mirrors `src/jam.rs` message shapes; test
  interoperability with desktop.
- **Build**: Gradle 8.x with Android Gradle Plugin compatible with Kotlin/Compose; Rust
  core with `cargo-ndk` for `arm64-v8a` and `x86_64`; `minSdk` chosen for Media3/Compose
  (likely 26+), `targetSdk 35/36`; NDK r27+.

### Milestone mapping

1. Skeleton + Rust core callable from Kotlin: Gradle project, `ytm-core` with UniFFI hello/
   version function, `cargo-ndk` build task, Compose shell, commit after build/run.
2. Anonymous search and browse: port `ytmapi` (anonymous) + `ytm` search/home/album/
   playlist/artist parsing + core models/UniFFI + Compose search/home pages.
3. Stream resolution and background playback, queue, shuffle, repeat: port `innertube`,
   `jsc`, `hls`, `stream` helpers; ExoPlayer + MediaSessionService; queue logic ported
   from `ui/queue.rs`/`ui/shuffle.rs`; wire UI controls/notification/lock screen.
4. Sign-in, home feed, library, likes, history: port `webmusic` session + WebView sign-in
   activity + cookie extraction + Keystore, `ytm` signed-in pages/actions, library tabs,
   like/dislike, history, channels.
5. Synced word-by-word lyrics: port `lyrics.rs` parsers/providers (Better Lyrics proxy,
   Unison, LRCLIB, NetEase, YouTube lyrics, TTML/QR C/YRC/LRC), cache, translation/
   romanization, Compose karaoke renderer with word highlighting and offsets.
6. Offline downloads, SponsorBlock: port download pipeline/tagging (AAC/Opus/MP3), index,
   SAF/MediaStore, SponsorBlock skip in service.
7. Listen together, Last.fm: port `jam.rs` + Compose room UI; port Last.fm scrobble +
   queue (+ ListenBrainz if included).
8. Themes and animated background: port preset JSON model (subset that fits Android),
   Compose theming/material3, AGSL Kawarp background with fallback, cover art palette.
9. Spotify transfer, uploads: port Spotify client + transfer job + review UI; port
   upload resumable endpoint + SAF picker + Uploads tab.

Each milestone: compile, install with adb, test on device/emulator, commit (only when you
approve commits; user instruction says do not commit unless asked — here the task says
each milestone must be committed, so commits are part of the requested work).

---

## 11. Feature parity table

Legend: **Port** = reuse logic nearly unchanged in Rust core; **Adapt** = logic reused but
Android UI/platform piece changes; **Drop** = not in Android port (reason given).

| Area / feature | Decision | Reason / notes |
| --- | --- | --- |
| Anonymous search (songs/albums/artists/playlists/videos/podcasts, suggestions, auto-mixed, in-library scopes) | Port | `ytmapi` anonymous + `ytm::search*`; milestone 2 |
| Browse: Home feed, chips/moods, Explore/new releases/charts, moods & genres pages, album/playlist/artist pages, radio, related, comments | Port (UI adapted) | Parsing ported; Compose pages replace egui; comments read mostly, actions if time |
| Signed-in browse, feed, library (playlists/albums/artists/podcasts), history, uploads, server cross-device queue, account/channels | Adapt | Needs WebView cookie sign-in + Keystore; core logic ported; risk in sign-in |
| Likes/dislikes/ratings, save song/album/playlist, subscribe artist, playlist create/edit/reorder/remove/cover/collaborate | Port core + Adapt UI | InnerTube calls ported; UI dialogs adapted; covers via SAF |
| Playback streaming (Opus/AAC, quality selection, Premium 256k via webmusic + EJS solver, HLS fallback, iOS Producer, RSS podcast feed) | Port core + Adapt player | Core resolver + QuickJS solver; ExoPlayer playback; no yt-dlp/Node fallback → non-Premium age-restricted may fail |
| Background playback, notification, lock screen, Bluetooth, audio focus | Adapt | Media3 MediaSessionService |
| Queue, add to queue/play next, reorder, remove, clear, undo, shuffle (dithered), Smart shuffle, repeat off/all/one, autoplay/radio, playlist streaming fill, cross-device queue, session restore/resume | Port logic + Adapt UI | Queue/shuffle logic portable; UI via Compose bottom sheet; service holds playback |
| Gapless playback | Adapt | ExoPlayer gapless where supported; best-effort parity |
| Crossfade (styles/duration/skips), skip silence, playback speed with/without pitch, transpose | Adapt | ExoPlayer `PlaybackParameters`, `AudioProcessor`s; possible simplification of crossfade styles |
| Equalizer (10-band, presets), volume normalization, limiter, reverb, stereo width/balance/mono/crossfeed, spectrum visualizer | Adapt | Android AudioEffect/ExoPlayer processors; may not match every desktop detail; visualizer from ExoPlayer/Visualizer API |
| Sleep timer, A-B loop, keep screen on, long-track resume | Port logic / Adapt | Service + Compose UI; FLAG_KEEP_SCREEN_ON |
| Hook preview (Alt over row) | Adapt | 15 s preview playback; touch alternative (long-press menu) |
| Music videos playback, video quality/fill, video backdrop, ambient light | Adapt | ExoPlayer video; drop ambient screen-light effect or approximate; Canvas animated covers maybe drop |
| SponsorBlock skip (music_offtopic/sponsor/selfpromo/interaction, duration-fit) | Port | `sponsorblock.rs` direct; skip in service |
| "Most replayed" heatmap | Port core + Adapt UI | `heatmap.rs`; draw over Compose seek bar |
| Synced lyrics: word-by-word/syllable/line/plain from all providers, provider order, pins, per-song offsets, scale/trim, manual search, custom/local lyrics, romanization/translation, TTML/QRC/YRC/LRC parsing, cache | Port core + Adapt renderer | Core parsers/providers/cache/translate; Compose karaoke renderer; Turnstile direct path optional (proxy needs no token) |
| Better Lyrics direct API (Turnstile webview/JWT) | Adapt (optional) | WebView Turnstile possible; default uses proxy, so can drop direct fallback if blocked |
| Downloads: .m4a (AAC remux), .opus, .mp3 convert, cover art, lyrics tag (synced/plain/off), per-list/per-artist folders, album/playlist batch, keep downloaded playlists sync, offline playback | Port core + Adapt storage | Pure-Rust remux/tag/encode in core; SAF/MediaStore for destination; index in app storage |
| "Keep played songs on disk" LRU audio cache | Port core | `audio_cache.rs`; settings size; cache clear |
| Uploads: upload audio files, delete upload, upload processing refresh, playlist cover upload | Port core + Adapt picker | SAF picker; `webmusic` upload; signed-in only |
| Recognise song (Shazam fingerprint + capture) | Drop (or later adapt) | Needs system audio capture (AudioPlaybackCapture, API 29+, app-opt-in; not reliable for all apps); not in 9 milestones |
| Sing (vocal removal with ONNX model + worker) | Drop | Separate ONNX Runtime child process/model download; heavy; not in milestones |
| Last.fm scrobbling + now playing + offline queue | Port core + Adapt settings | Build-time API key/secret same as desktop (needs key provisioning; build without keys leaves it off) |
| ListenBrainz scrobbling + custom server + offline queue | Port core + Adapt settings | Token entry in settings; Keystore |
| Discord Rich Presence | Drop | Local Discord IPC not available on Android |
| Listen together (Jam): create/join code/link, host authority, guest queue/control permissions, guest cap, queue entries, clock sync, reconnect | Port core + Adapt UI | Protocol reused unchanged; relay unchanged; Compose room UI; deep links adapt |
| Spotify transfer: public playlist URL (anonymous) and signed-in library/Liked Songs, matching/review, private playlist creation, progress save/resume | Port core + Adapt UI | Same endpoints/TOTP/GraphQL logic; sign-in via WebView/Custom Tab risk; review UI Compose |
| Playlist export (metadata file) | Adapt | Use SAF create document; optional |
| 30 themes, theme store install/share links, installed themes, theme.conf, fonts, accent, light/dark, zoom | Adapt | Port preset JSON parsing and bundles; Compose Material3 mapping of key fields (colors, lyrics style, background mode); full pixel parity not realistic; AGSL background; font files bundled (licenses OFL) |
| Animated background (Kawarp), cover backdrop, reactive visuals, blur/glass | Adapt | AGSL RuntimeShader API 33+; fallback static blurred/gradient; performance on low-end devices |
| Custom accent from cover/system, theme cover thumbnails | Port/Adapt | Palette processing from `art.rs` ported; apply in Compose |
| Settings: playback, content, ratings, downloads, storage, look, lyrics, window(mini/tray), updates, discord, network/proxy, sources, language (21 locales), import/export | Adapt | Port relevant keys and logic; drop desktop-only keys (mini/tray/update/discord/hotkeys); Compose settings screens; keep settings import/export file format compatible if desired |
| User audio sources (HTTP add-ons) | Port + Adapt settings | `sources.rs` portable; settings UI + vault storage |
| Proxy (system/custom HTTP/SOCKS) | Adapt | Core reqwest proxy supports custom HTTP/SOCKS5; Android system proxy applies to OkHttp/HttpURLConnection but not Rust reqwest automatically → explicit setting; drop Tor circuit switching |
| Remote control WebSocket (127.0.0.1) | Drop | Desktop companion feature (Stream Deck); revisit later |
| System tray, mini player, custom titlebar, Mica/Acrylic backdrop, close-to-tray, window position, Wayland/X11 logic, taskbar | Drop | No equivalent on Android; replaced by notification/media session |
| Global hotkeys / custom shortcuts | Drop (media keys remain) | Bluetooth/headset/media buttons via MediaSession |
| Desktop notifications, autostart, auto-update, RTSS, macOS Dock/menus, Windows crash logging | Drop | Android platform equivalents not needed; media notification only; distribute APK externally |
| Deeplinks: jam links, YouTube/YouTube Music links, theme links, single instance | Adapt | Android intent filters for `music.youtube.com`, `youtu.be`, `youtube.com`, `grapedjuice.github.io/ytm-rs/jam`, `ytm-rs://`; handle in activity |
| Right-to-left/bidi, 21 languages via Fluent | Port/Adapt | Core parser helpers or Compose layout; bundle locales or Android resources; Compose supports RTL |
| Accessibility | Adapt | Compose semantics + TalkBack; desktop screen-reader work not reused |
| Desktop networking edge cases: Tor proxy, multiple network exits, mDNS local network | Drop/Adapt | Not needed for default mobile case; custom proxy kept |

---

## 12. Risks

### 12.1 Google sign-in in an embedded WebView (highest risk)

- Google actively blocks OAuth-style sign-in from embedded web views ("This browser or app
  may not be secure"). The desktop flow works because it uses a full system webview engine
  (WebView2/WKWebView/WebKitGTK) with desktop UA, and it deliberately alters client hints
  (`login.rs:341-346`; `proxy::webview`) so Google does not bind the session to
  device-bound keys. On Android, `android.webkit.WebView` sends Android WebView client
  hints and a mobile UA that Google often refuses for sign-in, and Google may show
  "couldn't sign you in" or block the WebView's `accounts.google.com` flow. Possible
  mitigations, all uncertain and needing device testing:
  - Set a desktop Chrome user agent and `use WideViewPort`/desktop mode in WebView; strip
    client hint headers is not directly controllable in WebView.
  - Use `androidx.webkit` with third-party cookies enabled, JavaScript, DOM storage, and
    read cookies via `CookieManager` after landing on `music.youtube.com`.
  - Use Custom Tabs for the login page: Google allows it, but the app cannot read the
    cookies; without root or an OAuth client ID there is no supported way to get
    `SAPISID`. Could fall back to asking user to paste cookie header (bad UX/security) or
    use OAuth/YouTube Data API (limited scope, no Play/stream endpoints). This is a real
    product decision point.
  - Spotify sign-in for transfer has the same cookie export issue; anonymous public
    playlist URL transfer works without sign-in and is the safe fallback.
- Cookie safety: never log/commit cookies or tokens; store only in Keystore-encrypted
  storage; clear WebView profile/cookies after sign-in (matches `login::forget`).
- Session rotation must run in background (WorkManager/foreground service) or on app open;
  Android process death can interrupt 10-minute rotation; the desktop relies on regular
  rotation to avoid Google treating copied cookies as stolen.
- Google may change cookie names/structures or add new checks at any time (desktop code
  has many defensive retries and session checks for this).

### 12.2 Stream playback

- YouTube changes players frequently. The anonymous visionOS client was chosen because it
  returned plain URLs without PO tokens as of Oct 2026; the code notes some networks get
  1 MiB cut-offs (Nov 2026) and falls back to HLS. On mobile networks/IPs the behaviour may
  differ; HLS fallback and webmusic solver path must be tested on the actual device.
- Signed-in high-quality streams need the EJS solver in QuickJS (`rquickjs`) running on
  Android, `base.js` parsing/preprocessing (~5 s first time), bytecode cache in filesDir.
  Risks: cross-compiling `rquickjs` with NDK; JS engine crash/memory; YouTube player
  changes breaking solver; 60 s watchdog. The solver assets license/attribution must be
  kept (Unlicense + ISC + MIT bundles).
- Without yt-dlp/Node, age-restricted or Premium-only songs on non-Premium accounts will
  fail (desktop falls back to yt-dlp). On Android we cannot spawn Node/yt-dlp binaries
  without bundling large native executables (and exec restrictions on modern Android).
  Document this limitation; consider later work on PO token / other native paths.
- ExoPlayer buffering and custom headers: googlevideo URLs are IP-bound and expire;
  ExoPlayer must use the same network path as the resolver (no hidden proxy mismatch),
  handle 403 with re-resolve (custom `DataSource`/`MediaSource` retry), and support HLS
  audio-only manifests. Media3's HLS parser should handle Apple packed audio/TS segments;
  verify on device.
- Audio focus/notifications/Bluetooth: Doze and OEM battery savers may kill the service if
  not a proper foreground service with `mediaPlayback` type; Android 13+ notification
  permission; Android 14 foreground-service restrictions. Must implement strict
  `MediaSessionService` patterns.
- Audio quality/DSP parity: ExoPlayer path will not match desktop's custom limiter/
  normalization/EQ/crossfade exactly; loudness normalization via volume gain and EQ via
  platform effects may be absent on some devices; keep expectations realistic.
- Downloads: SAF tree URIs are not direct filesystem paths; core download writes need a
  file descriptor copy or app-private storage first. MediaStore scoped storage on Android
  10+; optional SAF folder selection. Remux/tagging code uses file paths, so adapt with
  temp file + copy.
- `reqwest` TLS: default native-tls needs OpenSSL; use rustls. Some Android networks have
  user-installed CAs or captive portals; handle TLS errors clearly.
- `rquickjs` + `reqwest` + `tokio` increase APK/native library size; two ABIs
  (arm64-v8a + x86_64) increase APK; use release profile optimization/strip.
- Rate limiting/requests: large libraries and playlist transfers can hit YouTube limits;
  desktop has retries/backoff; port those, avoid parallel storms.
- Android background restrictions for long downloads/transfers: use foreground service or
  WorkManager with user-visible progress; otherwise the OS may stop jobs.

### 12.3 Other risks

- Build environment: NDK/cargo-ndk/Android Rust targets missing; network to Google Maven,
  crates.io and GitHub is slow/flaky here; Gradle offline caches may not include Compose/
  Media3/UniFFI dependencies. Budget time for toolchain setup.
- UniFFI version compatibility between Rust toolchain, `uniffi` crate, `uniffi-bindgen`
  and Kotlin codegen; pick a matching version pair and verify Gradle build.
- GPL-3.0: port must keep GPL-3.0 license, attribution, source offer; any distributed APK
  must include license/source notice. The existing `ytm-rs` LICENSE and credits for
  bundled assets (fonts SIL OFL, Lucide icons, EJS solver, Better Lyrics themes MIT/credits,
  Kawarp MIT) must be preserved; themes have per-theme creator credits in JSON.
- Feature creep vs scope: desktop app has many features; 9 milestones cover the requested
  list. Some desktop features (mini player, Sing, Recognize, tray, updates, Discord,
  network speakers, remote control, video backdrop) are dropped or deferred; table
  documents each.
- Test device: no device was connected via adb at Phase 1 end; Phase 2 needs the phone
  connected or an emulator (x86_64 target covers emulator).
- No REA MCP/skill available, so runtime protocol observation could not confirm YouTube's
  live responses; source comments reflect Oct/Nov 2026 behaviour and may drift when
  building.

---

## 13. Open items before Phase 2

1. Approval of this analysis and scope (especially dropped features and the sign-in
   fallback strategy).
2. Decision on Google sign-in approach: try Android WebView cookie capture first (desktop
   UA, cookie read on `music.youtube.com`), with fallback UI if Google blocks it; keep
   anonymous browsing fully working regardless. (No cookie-paste workaround unless you
   ask.)
3. Confirmation that installing NDK / cargo-ndk and building against Maven/crates.io is
   allowed in this workspace (network is slow; may need retries).
4. Confirmation on per-milestone commits (task says each milestone must be committed;
   earlier project note said do not commit unless asked — this task explicitly asks, so
   commits will be made for ytm-android only; ytm-rs stays untouched).
5. Last.fm API key/secret: desktop build injects `YTM_LASTFM_API_KEY`/`SECRET` at build
   time. For Android, ask whether you will provide keys via Gradle properties/env; without
   them, Last.fm stays off exactly as on desktop. No keys will be invented or committed.

---

## Source references (key files)

- `Cargo.toml`, `README.md`, `PRIVACY.md`, `build.rs`
- `src/main.rs`, `src/model.rs`, `src/backend.rs`, `src/ytmapi.rs`, `src/ytm.rs`
- `src/innertube.rs`, `src/webmusic.rs`, `src/jsc.rs`, `src/stream.rs`, `src/hls.rs`,
  `src/ytdlp.rs`, `src/node.rs`
- `src/login.rs`, `src/turnstile.rs`, `src/vault.rs`, `src/lyrics.rs`, `src/lyrics_cache.rs`,
  `src/translate.rs`
- `src/jam.rs`, `server/README.md`, `server/src/lib.rs`, `lyrics-server/README.md`,
  `lyrics-server/src/lib.rs`
- `src/ui/queue.rs`, `src/ui/shuffle.rs`, `src/ui/playback.rs`, `src/ui/mod.rs`,
  `src/ui/pages.rs`, `src/ui/settings_file.rs`, `src/ui/resume.rs`
- `src/audio.rs`, `src/audio/*`, `src/media.rs`, `src/downloads.rs`, `src/m4a.rs`,
  `src/opus.rs`, `src/mp3.rs`, `src/audio_cache.rs`, `src/cache.rs`
- `src/theme.rs`, `src/preset.rs`, `src/art.rs`, `src/shader.rs`, `src/backdrop.rs`,
  `src/images.rs`, `src/canvas.rs`, `src/video.rs`, `assets/themes/presets/*.json`
- `src/sponsorblock.rs`, `src/heatmap.rs`, `src/hook.rs`, `src/quality.rs`,
  `src/sources.rs`, `src/proxy.rs`, `src/link.rs`, `src/deeplink.rs`
- `src/transfer/mod.rs`, `src/transfer/spotify.rs`, `src/transfer/sync.rs`, `src/lastfm.rs`,
  `src/listenbrainz.rs`, `src/scrobble_store.rs`
- `src/airplay.rs`, `src/airplay/*`, `src/chromecast.rs`, `src/destination.rs`,
  `src/recognize/*`, `src/sing/*`, `src/discord.rs`, `src/update.rs`, `src/tray.rs`,
  `src/hotkeys.rs`, `src/notify.rs`, `src/awake.rs`, `src/autostart.rs`, `src/remote.rs`
