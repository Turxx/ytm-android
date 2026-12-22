# ytm-android

Android port of [ytm-rs](https://github.com/grapedjuice/ytm-rs), a YouTube Music
desktop client written in Rust. The UI is Kotlin + Jetpack Compose (Material 3).
A shared Rust core does the network, auth, stream, lyrics and cache work, and
the app calls it over UniFFI.

See [PORTING.md](PORTING.md) for the full analysis and the milestone plan.

## Features

- Search and browse YouTube Music as a guest or with your Google account.
- Play songs, albums, playlists and the Home feed with a queue, shuffle and
  repeat.
- Synced lyrics, including a lock-screen lyrics view, romanization and
  translation.
- Offline downloads (audio, cover art and lyrics).
- Music videos: Now Playing shows a "Video available" chip when the song has a
  video. Tap it to play the video in a full-screen movie-style player.
- Local library scanning, Jellyfin library support and playlist transfer from
  Spotify, CSV or text.
- Dynamic cover-art background and Material You themes.
- **Prax**, the panda companion: a floating panda that moves around the app and
  dances with the music. Tap it to get three songs from the same artist, each
  with Play now, Add to queue, Add to playlist and Download. It also takes song
  requests by voice or text.
- Built-in updater: checks GitHub releases, downloads the new APK and installs
  it in place, keeping your data.

## Layout

- `app/` - Android app (Compose UI, Media3, platform glue).
- `core/` - Rust core crate `ytm-core`, built with UniFFI bindings.
- `scripts/build-core.sh` - builds the core for Android and regenerates the
  Kotlin bindings.

## Requirements

- JDK 17 or newer.
- Android SDK with platform 35 and build-tools 35.
- Android NDK r27+ (`27.2.12479018` is the default path in the script).
- Rust (rustup) with targets `aarch64-linux-android` and `x86_64-linux-android`.
- `cargo-ndk` (`cargo install cargo-ndk --locked`).

Set `sdk.dir` in `local.properties`, for example:

```
sdk.dir=/home/you/Android/Sdk
```

## Build

```bash
# 1. Build the Rust core and refresh the Kotlin bindings.
./scripts/build-core.sh

# 2. Build the debug APK.
./gradlew assembleDebug

# 3. Install on a connected device or running emulator.
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.ytmrs.android/.MainActivity
```

Release build:

```bash
./gradlew assembleRelease
```

Instrumented smoke test (needs a device or emulator):

```bash
./gradlew connectedDebugAndroidTest
```

## Download

APKs are published on the
[Releases](https://github.com/Turxx/ytm-android/releases) page as
`ytm-android.apk`. Install a release APK over an older version to keep your
data. After that, the app can update itself from Settings or with the update
popup on app open.

## Milestones

- [x] 1. Project skeleton + Rust core callable from Kotlin.
- [x] 2. Anonymous search and browse.
- [x] 3. Stream playback, queue, shuffle and repeat.
- [x] 4. Sign-in, feed, library, likes and history.
- [x] 5. Synced word-by-word lyrics.
- [x] 6. Offline downloads.
- [x] 7. Listen together rooms and Last.fm.
- [x] 8. Themes and animated background.
- [x] 9. Spotify transfer and uploads.
- [x] 10. Jellyfin library, music videos and the companion.

## Credits and open source

ytm-android is built on a lot of great open source work. Thank you to every
project and person below.

### Upstream project

- **[ytm-rs](https://github.com/grapedjuice/ytm-rs)** by grapedjuice and
  contributors - the desktop YouTube Music client that this app is a port of.
  License: GPL-3.0-only. The app icon comes from ytm-rs (`assets/icon/icon.png`).
  The Listen Together (Jam) relay is the upstream ytm-rs service.

### Android libraries

| Library | What it does | License | Link |
| --- | --- | --- | --- |
| [Kotlin](https://kotlinlang.org/) | App language | Apache-2.0 | https://github.com/JetBrains/kotlin |
| [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) | Async work | Apache-2.0 | https://github.com/Kotlin/kotlinx.coroutines |
| [Jetpack Compose](https://developer.android.com/jetpack/androidx/releases/compose) (BOM 2024.09.03: UI, Foundation, Material 3, Material Icons Extended) | App UI | Apache-2.0 | https://github.com/androidx/androidx |
| [Activity Compose](https://developer.android.com/jetpack/androidx/releases/activity) | Compose entry point | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/activity |
| [Core KTX](https://developer.android.com/jetpack/androidx/releases/core) | Android helpers | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/core |
| [Lifecycle](https://developer.android.com/jetpack/androidx/releases/lifecycle) (runtime-ktx, viewmodel-compose) | View models and lifecycle | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/lifecycle |
| [Navigation Compose](https://developer.android.com/jetpack/androidx/releases/navigation) | Screen navigation | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/navigation |
| [Coil](https://coil-kt.github.io/coil/) 2.7.0 | Image loading | Apache-2.0 | https://github.com/coil-kt/coil |
| [Palette](https://developer.android.com/jetpack/androidx/releases/palette) 1.0.0 | Cover-art colors | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/palette |
| [DataStore Preferences](https://developer.android.com/jetpack/androidx/releases/datastore) 1.1.1 | Settings storage | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/datastore |
| [JNA](https://github.com/java-native-access/jna) 5.14.0 | Loads the Rust library for UniFFI | LGPL-2.1-or-later / Apache-2.0 | https://github.com/java-native-access/jna |
| [OkHttp](https://square.github.io/okhttp/) 4.12.0 | HTTP and WebSocket (Listen Together) | Apache-2.0 | https://github.com/square/okhttp |
| [AndroidX Media](https://developer.android.com/jetpack/androidx/releases/media) 1.7.0 | Media sessions | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/media |
| [Media3 / ExoPlayer](https://github.com/androidx/media) 1.4.1 (exoplayer, exoplayer-hls, session, ui) | Audio and video playback | Apache-2.0 | https://github.com/androidx/media |
| [Room](https://developer.android.com/jetpack/androidx/releases/room) 2.6.1 | Local library database | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/room |
| [WorkManager](https://developer.android.com/jetpack/androidx/releases/work) 2.9.1 | Background library work | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/work |
| [DocumentFile](https://developer.android.com/jetpack/androidx/releases/documentfile) 1.0.1 | Folder picker access | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/documentfile |
| [UniFFI](https://mozilla.github.io/uniffi-rs/) 0.28.3 | Rust to Kotlin bindings | MPL-2.0 | https://github.com/mozilla/uniffi-rs |
| [JUnit 4](https://junit.org/junit4/) 4.13.2 | Unit tests | EPL-1.0 | https://github.com/junit-team/junit4 |
| [org.json](https://github.com/stleary/JSON-java) 20231013 | JSON in tests | JSON License / Public Domain | https://github.com/stleary/JSON-java |
| [AndroidX Test](https://developer.android.com/jetpack/androidx/releases/test) (ext-junit 1.2.1, runner 1.6.2) | Device tests | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/test |

### Build tools

| Tool | What it does | License | Link |
| --- | --- | --- | --- |
| [Gradle](https://gradle.org/) 8.7 | Build system | Apache-2.0 | https://github.com/gradle/gradle |
| [Android Gradle Plugin](https://developer.android.com/build/releases/gradle-plugin) 8.5.2 | Android builds | Apache-2.0 | https://developer.android.com/build/releases/gradle-plugin |
| [Kotlin Symbol Processing (KSP)](https://github.com/google/ksp) 1.9.25-1.0.20 | Room code generation | Apache-2.0 | https://github.com/google/ksp |
| [Android NDK](https://developer.android.com/ndk) r27 | Native builds for Android | Apache-2.0 | https://developer.android.com/ndk |
| [Rust](https://www.rust-lang.org/) and [rustup](https://rustup.rs/) | Builds the core | MIT / Apache-2.0 | https://github.com/rust-lang/rust |
| [cargo-ndk](https://github.com/bbqsrc/cargo-ndk) | Builds Rust for Android | MIT / Apache-2.0 | https://github.com/bbqsrc/cargo-ndk |

### Rust core: direct crates

| Crate | What it does | License | Link |
| --- | --- | --- | --- |
| [anyhow](https://github.com/dtolnay/anyhow) | Error handling | MIT / Apache-2.0 | https://github.com/dtolnay/anyhow |
| [base64](https://github.com/marshallpierce/rust-base64) | Base64 encoding | MIT / Apache-2.0 | https://github.com/marshallpierce/rust-base64 |
| [reqwest](https://github.com/seanmonstar/reqwest) | HTTP client with rustls | MIT / Apache-2.0 | https://github.com/seanmonstar/reqwest |
| [serde](https://github.com/serde-rs/serde) / [serde_json](https://github.com/serde-rs/json) | JSON parsing and data types | MIT / Apache-2.0 | https://github.com/serde-rs/serde |
| [sha1](https://github.com/RustCrypto/hashes) | Hashing | MIT / Apache-2.0 | https://github.com/RustCrypto/hashes |
| [thiserror](https://github.com/dtolnay/thiserror) | Error types | MIT / Apache-2.0 | https://github.com/dtolnay/thiserror |
| [tokio](https://github.com/tokio-rs/tokio) | Async runtime | MIT | https://github.com/tokio-rs/tokio |
| [uniffi](https://github.com/mozilla/uniffi-rs) | Kotlin bindings | MPL-2.0 | https://github.com/mozilla/uniffi-rs |

### Rust core: all crates

Every crate in the core build, with its license and link. Thank you to all
their authors and maintainers.

<details>
<summary>Open the full list (202 crates)</summary>

| Crate | Version | License | Link |
| --- | --- | --- | --- |
| `adler2` | 2.0.1 | 0BSD / MIT / Apache-2.0 | [github.com/oyvindln/adler2](https://github.com/oyvindln/adler2) |
| `anstream` | 1.0.1 | MIT / Apache-2.0 | [github.com/rust-cli/anstyle.git](https://github.com/rust-cli/anstyle.git) |
| `anstyle` | 1.0.15 | MIT / Apache-2.0 | [github.com/rust-cli/anstyle.git](https://github.com/rust-cli/anstyle.git) |
| `anstyle-parse` | 1.0.1 | MIT / Apache-2.0 | [github.com/rust-cli/anstyle.git](https://github.com/rust-cli/anstyle.git) |
| `anstyle-query` | 1.1.6 | MIT / Apache-2.0 | [github.com/rust-cli/anstyle.git](https://github.com/rust-cli/anstyle.git) |
| `anstyle-wincon` | 3.0.12 | MIT / Apache-2.0 | [github.com/rust-cli/anstyle.git](https://github.com/rust-cli/anstyle.git) |
| `anyhow` | 1.0.105 | MIT / Apache-2.0 | [github.com/dtolnay/anyhow](https://github.com/dtolnay/anyhow) |
| `askama` | 0.12.1 | MIT / Apache-2.0 | [github.com/djc/askama](https://github.com/djc/askama) |
| `askama_derive` | 0.12.5 | MIT/Apache-2.0 | [github.com/djc/askama](https://github.com/djc/askama) |
| `askama_escape` | 0.10.3 | MIT / Apache-2.0 | [github.com/djc/askama](https://github.com/djc/askama) |
| `askama_parser` | 0.2.1 | MIT / Apache-2.0 | [github.com/djc/askama](https://github.com/djc/askama) |
| `async-compat` | 0.2.7 | Apache-2.0 / MIT | [github.com/smol-rs/async-compat](https://github.com/smol-rs/async-compat) |
| `async-compression` | 0.4.54 | MIT / Apache-2.0 | [github.com/Nullus157/async-compression](https://github.com/Nullus157/async-compression) |
| `atomic-waker` | 1.1.2 | Apache-2.0 / MIT | [github.com/smol-rs/atomic-waker](https://github.com/smol-rs/atomic-waker) |
| `autocfg` | 1.5.2 | Apache-2.0 / MIT | [github.com/cuviper/autocfg](https://github.com/cuviper/autocfg) |
| `base64` | 0.23.1 | MIT / Apache-2.0 | [github.com/marshallpierce/rust-base64](https://github.com/marshallpierce/rust-base64) |
| `basic-toml` | 0.1.10 | MIT / Apache-2.0 | [github.com/dtolnay/basic-toml](https://github.com/dtolnay/basic-toml) |
| `bincode` | 1.3.3 | MIT | [github.com/servo/bincode](https://github.com/servo/bincode) |
| `bitflags` | 2.13.2 | MIT / Apache-2.0 | [github.com/bitflags/bitflags](https://github.com/bitflags/bitflags) |
| `block-buffer` | 0.10.4 | MIT / Apache-2.0 | [github.com/RustCrypto/utils](https://github.com/RustCrypto/utils) |
| `bumpalo` | 3.20.4 | MIT / Apache-2.0 | [github.com/fitzgen/bumpalo](https://github.com/fitzgen/bumpalo) |
| `bytes` | 1.12.2 | MIT | [github.com/tokio-rs/bytes](https://github.com/tokio-rs/bytes) |
| `camino` | 1.2.6 | MIT / Apache-2.0 | [github.com/camino-rs/camino](https://github.com/camino-rs/camino) |
| `cargo-platform` | 0.1.9 | MIT / Apache-2.0 | [github.com/rust-lang/cargo](https://github.com/rust-lang/cargo) |
| `cargo_metadata` | 0.15.4 | MIT | [github.com/oli-obk/cargo_metadata](https://github.com/oli-obk/cargo_metadata) |
| `cc` | 1.14.0 | MIT / Apache-2.0 | [github.com/rust-lang/cc-rs](https://github.com/rust-lang/cc-rs) |
| `cfg-if` | 1.0.5 | MIT / Apache-2.0 | [github.com/rust-lang/cfg-if](https://github.com/rust-lang/cfg-if) |
| `cfg_aliases` | 0.2.2 | MIT | [github.com/katharostech/cfg_aliases](https://github.com/katharostech/cfg_aliases) |
| `chacha20` | 0.10.2 | MIT / Apache-2.0 | [github.com/RustCrypto/stream-ciphers](https://github.com/RustCrypto/stream-ciphers) |
| `clap` | 4.6.10 | MIT / Apache-2.0 | [github.com/clap-rs/clap](https://github.com/clap-rs/clap) |
| `clap_builder` | 4.6.10 | MIT / Apache-2.0 | [github.com/clap-rs/clap](https://github.com/clap-rs/clap) |
| `clap_derive` | 4.6.9 | MIT / Apache-2.0 | [github.com/clap-rs/clap](https://github.com/clap-rs/clap) |
| `clap_lex` | 1.1.2 | MIT / Apache-2.0 | [github.com/clap-rs/clap](https://github.com/clap-rs/clap) |
| `colorchoice` | 1.0.6 | MIT / Apache-2.0 | [github.com/rust-cli/anstyle.git](https://github.com/rust-cli/anstyle.git) |
| `compression-codecs` | 0.4.49 | MIT / Apache-2.0 | [github.com/Nullus157/async-compression](https://github.com/Nullus157/async-compression) |
| `compression-core` | 0.4.34 | MIT / Apache-2.0 | [github.com/Nullus157/async-compression](https://github.com/Nullus157/async-compression) |
| `cpufeatures` | 0.3.2 | MIT / Apache-2.0 | [github.com/RustCrypto/utils](https://github.com/RustCrypto/utils) |
| `crc32fast` | 1.5.6 | MIT / Apache-2.0 | [github.com/srijs/rust-crc32fast](https://github.com/srijs/rust-crc32fast) |
| `crypto-common` | 0.1.7 | MIT / Apache-2.0 | [github.com/RustCrypto/traits](https://github.com/RustCrypto/traits) |
| `digest` | 0.10.7 | MIT / Apache-2.0 | [github.com/RustCrypto/traits](https://github.com/RustCrypto/traits) |
| `displaydoc` | 0.2.7 | MIT / Apache-2.0 | [github.com/yaahc/displaydoc](https://github.com/yaahc/displaydoc) |
| `find-msvc-tools` | 0.1.18 | MIT / Apache-2.0 | [github.com/rust-lang/cc-rs](https://github.com/rust-lang/cc-rs) |
| `flate2` | 1.1.11 | MIT / Apache-2.0 | [github.com/rust-lang/flate2-rs](https://github.com/rust-lang/flate2-rs) |
| `form_urlencoded` | 1.2.3 | MIT / Apache-2.0 | [github.com/servo/rust-url](https://github.com/servo/rust-url) |
| `fs-err` | 2.11.0 | MIT/Apache-2.0 | [github.com/andrewhickman/fs-err](https://github.com/andrewhickman/fs-err) |
| `futures-channel` | 0.3.34 | MIT / Apache-2.0 | [github.com/rust-lang/futures-rs](https://github.com/rust-lang/futures-rs) |
| `futures-core` | 0.3.34 | MIT / Apache-2.0 | [github.com/rust-lang/futures-rs](https://github.com/rust-lang/futures-rs) |
| `futures-io` | 0.3.34 | MIT / Apache-2.0 | [github.com/rust-lang/futures-rs](https://github.com/rust-lang/futures-rs) |
| `futures-sink` | 0.3.34 | MIT / Apache-2.0 | [github.com/rust-lang/futures-rs](https://github.com/rust-lang/futures-rs) |
| `futures-task` | 0.3.34 | MIT / Apache-2.0 | [github.com/rust-lang/futures-rs](https://github.com/rust-lang/futures-rs) |
| `futures-util` | 0.3.34 | MIT / Apache-2.0 | [github.com/rust-lang/futures-rs](https://github.com/rust-lang/futures-rs) |
| `generic-array` | 0.14.7 | MIT | [github.com/fizyk20/generic-array.git](https://github.com/fizyk20/generic-array.git) |
| `getrandom` | 0.4.4 | MIT / Apache-2.0 | [github.com/rust-random/getrandom](https://github.com/rust-random/getrandom) |
| `glob` | 0.3.4 | MIT / Apache-2.0 | [github.com/rust-lang/glob](https://github.com/rust-lang/glob) |
| `goblin` | 0.8.2 | MIT | [github.com/m4b/goblin](https://github.com/m4b/goblin) |
| `heck` | 0.5.0 | MIT / Apache-2.0 | [github.com/withoutboats/heck](https://github.com/withoutboats/heck) |
| `http` | 1.6.0 | MIT / Apache-2.0 | [github.com/hyperium/http](https://github.com/hyperium/http) |
| `http-body` | 1.1.0 | MIT | [github.com/hyperium/http-body](https://github.com/hyperium/http-body) |
| `http-body-util` | 0.1.5 | MIT | [github.com/hyperium/http-body](https://github.com/hyperium/http-body) |
| `httparse` | 1.10.1 | MIT / Apache-2.0 | [github.com/seanmonstar/httparse](https://github.com/seanmonstar/httparse) |
| `hyper` | 1.13.1 | MIT | [github.com/hyperium/hyper](https://github.com/hyperium/hyper) |
| `hyper-rustls` | 0.27.11 | Apache-2.0 / ISC / MIT | [github.com/rustls/hyper-rustls](https://github.com/rustls/hyper-rustls) |
| `hyper-util` | 0.1.22 | MIT | [github.com/hyperium/hyper-util](https://github.com/hyperium/hyper-util) |
| `icu_collections` | 2.4.0 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `icu_locale_core` | 2.4.0 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `icu_normalizer` | 2.4.0 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `icu_normalizer_data` | 2.4.0 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `icu_properties` | 2.4.0 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `icu_properties_data` | 2.4.0 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `icu_provider` | 2.4.0 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `idna` | 1.1.0 | MIT / Apache-2.0 | [github.com/servo/rust-url/](https://github.com/servo/rust-url/) |
| `idna_adapter` | 1.2.2 | Apache-2.0 / MIT | [github.com/hsivonen/idna_adapter](https://github.com/hsivonen/idna_adapter) |
| `ipnet` | 2.12.3 | MIT / Apache-2.0 | [github.com/krisprice/ipnet](https://github.com/krisprice/ipnet) |
| `is_terminal_polyfill` | 1.70.2 | MIT / Apache-2.0 | [github.com/polyfill-rs/is_terminal_polyfill](https://github.com/polyfill-rs/is_terminal_polyfill) |
| `itoa` | 1.0.19 | MIT / Apache-2.0 | [github.com/dtolnay/itoa](https://github.com/dtolnay/itoa) |
| `js-sys` | 0.3.107 | MIT / Apache-2.0 | [github.com/wasm-bindgen/wasm-bindgen/tree/master/crates/js-sys](https://github.com/wasm-bindgen/wasm-bindgen/tree/master/crates/js-sys) |
| `libc` | 0.2.191 | MIT / Apache-2.0 | [github.com/rust-lang/libc](https://github.com/rust-lang/libc) |
| `litemap` | 0.8.3 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `log` | 0.4.35 | MIT / Apache-2.0 | [github.com/rust-lang/log](https://github.com/rust-lang/log) |
| `lru-slab` | 0.1.3 | MIT / Apache-2.0 / Zlib | [github.com/Ralith/lru-slab](https://github.com/Ralith/lru-slab) |
| `memchr` | 2.8.4 | Unlicense / MIT | [github.com/BurntSushi/memchr](https://github.com/BurntSushi/memchr) |
| `mime` | 0.3.18 | MIT / Apache-2.0 | [github.com/hyperium/mime](https://github.com/hyperium/mime) |
| `mime_guess` | 2.0.5 | MIT | [github.com/abonander/mime_guess](https://github.com/abonander/mime_guess) |
| `minimal-lexical` | 0.2.1 | MIT/Apache-2.0 | [github.com/Alexhuszagh/minimal-lexical](https://github.com/Alexhuszagh/minimal-lexical) |
| `miniz_oxide` | 0.9.1 | MIT / Zlib / Apache-2.0 | [github.com/Frommi/miniz_oxide/tree/master/miniz_oxide](https://github.com/Frommi/miniz_oxide/tree/master/miniz_oxide) |
| `mio` | 1.2.6 | MIT | [github.com/tokio-rs/mio](https://github.com/tokio-rs/mio) |
| `nom` | 7.1.3 | MIT | [github.com/Geal/nom](https://github.com/Geal/nom) |
| `once_cell` | 1.21.4 | MIT / Apache-2.0 | [github.com/matklad/once_cell](https://github.com/matklad/once_cell) |
| `once_cell_polyfill` | 1.70.2 | MIT / Apache-2.0 | [github.com/polyfill-rs/once_cell_polyfill](https://github.com/polyfill-rs/once_cell_polyfill) |
| `paste` | 1.0.15 | MIT / Apache-2.0 | [github.com/dtolnay/paste](https://github.com/dtolnay/paste) |
| `percent-encoding` | 2.3.2 | MIT / Apache-2.0 | [github.com/servo/rust-url/](https://github.com/servo/rust-url/) |
| `pin-project-lite` | 0.2.19 | Apache-2.0 / MIT | [github.com/taiki-e/pin-project-lite](https://github.com/taiki-e/pin-project-lite) |
| `plain` | 0.2.3 | MIT/Apache-2.0 | [github.com/randomites/plain](https://github.com/randomites/plain) |
| `potential_utf` | 0.1.6 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `proc-macro2` | 1.0.107 | MIT / Apache-2.0 | [github.com/dtolnay/proc-macro2](https://github.com/dtolnay/proc-macro2) |
| `quinn` | 0.11.12 | MIT / Apache-2.0 | [github.com/quinn-rs/quinn](https://github.com/quinn-rs/quinn) |
| `quinn-proto` | 0.11.19 | MIT / Apache-2.0 | [github.com/quinn-rs/quinn](https://github.com/quinn-rs/quinn) |
| `quinn-udp` | 0.5.16 | MIT / Apache-2.0 | [github.com/quinn-rs/quinn](https://github.com/quinn-rs/quinn) |
| `quote` | 1.0.47 | MIT / Apache-2.0 | [github.com/dtolnay/quote](https://github.com/dtolnay/quote) |
| `r-efi` | 7.2.0 | MIT / Apache-2.0 / LGPL-2.1-or-later | [github.com/r-efi/r-efi](https://github.com/r-efi/r-efi) |
| `rand` | 0.10.5 | MIT / Apache-2.0 | [github.com/rust-random/rand](https://github.com/rust-random/rand) |
| `rand_core` | 0.10.1 | MIT / Apache-2.0 | [github.com/rust-random/rand_core](https://github.com/rust-random/rand_core) |
| `rand_pcg` | 0.10.3 | MIT / Apache-2.0 | [github.com/rust-random/rngs](https://github.com/rust-random/rngs) |
| `reqwest` | 0.12.28 | MIT / Apache-2.0 | [github.com/seanmonstar/reqwest](https://github.com/seanmonstar/reqwest) |
| `ring` | 0.17.14 | Apache-2.0 + ISC | [github.com/briansmith/ring](https://github.com/briansmith/ring) |
| `rustc-hash` | 2.1.5 | Apache-2.0 / MIT | [github.com/rust-lang/rustc-hash](https://github.com/rust-lang/rustc-hash) |
| `rustls` | 0.23.49 | Apache-2.0 / ISC / MIT | [github.com/rustls/rustls](https://github.com/rustls/rustls) |
| `rustls-pki-types` | 1.16.0 | MIT / Apache-2.0 | [github.com/rustls/pki-types](https://github.com/rustls/pki-types) |
| `rustls-webpki` | 0.103.17 | ISC | [github.com/rustls/webpki](https://github.com/rustls/webpki) |
| `rustversion` | 1.0.23 | MIT / Apache-2.0 | [github.com/dtolnay/rustversion](https://github.com/dtolnay/rustversion) |
| `ryu` | 1.0.23 | Apache-2.0 / BSL-1.0 | [github.com/dtolnay/ryu](https://github.com/dtolnay/ryu) |
| `scroll` | 0.12.0 | MIT | [github.com/m4b/scroll](https://github.com/m4b/scroll) |
| `scroll_derive` | 0.12.1 | MIT | [github.com/m4b/scroll](https://github.com/m4b/scroll) |
| `semver` | 1.0.28 | MIT / Apache-2.0 | [github.com/dtolnay/semver](https://github.com/dtolnay/semver) |
| `serde` | 1.0.230 | MIT / Apache-2.0 | [github.com/serde-rs/serde](https://github.com/serde-rs/serde) |
| `serde_core` | 1.0.230 | MIT / Apache-2.0 | [github.com/serde-rs/serde](https://github.com/serde-rs/serde) |
| `serde_derive` | 1.0.230 | MIT / Apache-2.0 | [github.com/serde-rs/serde](https://github.com/serde-rs/serde) |
| `serde_json` | 1.0.157 | MIT / Apache-2.0 | [github.com/serde-rs/json](https://github.com/serde-rs/json) |
| `serde_urlencoded` | 0.7.1 | MIT/Apache-2.0 | [github.com/nox/serde_urlencoded](https://github.com/nox/serde_urlencoded) |
| `sha1` | 0.10.7 | MIT / Apache-2.0 | [github.com/RustCrypto/hashes](https://github.com/RustCrypto/hashes) |
| `shlex` | 2.0.1 | MIT / Apache-2.0 | [github.com/comex/rust-shlex](https://github.com/comex/rust-shlex) |
| `simd-adler32` | 0.3.10 | MIT | [github.com/mcountryman/simd-adler32](https://github.com/mcountryman/simd-adler32) |
| `siphasher` | 0.3.11 | MIT/Apache-2.0 | [github.com/jedisct1/rust-siphash](https://github.com/jedisct1/rust-siphash) |
| `slab` | 0.4.12 | MIT | [github.com/tokio-rs/slab](https://github.com/tokio-rs/slab) |
| `smallvec` | 1.16.6 | MIT / Apache-2.0 | [github.com/smallvec/smallvec](https://github.com/smallvec/smallvec) |
| `smawk` | 0.3.3 | MIT | [github.com/mgeisler/smawk](https://github.com/mgeisler/smawk) |
| `socket2` | 0.6.7 | MIT / Apache-2.0 | [github.com/rust-lang/socket2](https://github.com/rust-lang/socket2) |
| `stable_deref_trait` | 1.2.1 | MIT / Apache-2.0 | [github.com/storyyeller/stable_deref_trait](https://github.com/storyyeller/stable_deref_trait) |
| `static_assertions` | 1.1.0 | MIT / Apache-2.0 | [github.com/nvzqz/static-assertions-rs](https://github.com/nvzqz/static-assertions-rs) |
| `strsim` | 0.11.1 | MIT | [github.com/rapidfuzz/strsim-rs](https://github.com/rapidfuzz/strsim-rs) |
| `subtle` | 2.6.1 | BSD-3-Clause | [github.com/dalek-cryptography/subtle](https://github.com/dalek-cryptography/subtle) |
| `syn` | 3.0.10 | MIT / Apache-2.0 | [github.com/dtolnay/syn](https://github.com/dtolnay/syn) |
| `sync_wrapper` | 1.0.3 | Apache-2.0 | [github.com/Actyx/sync_wrapper](https://github.com/Actyx/sync_wrapper) |
| `synstructure` | 0.14.0 | MIT | [github.com/mystor/synstructure](https://github.com/mystor/synstructure) |
| `textwrap` | 0.16.4 | MIT | [github.com/mgeisler/textwrap](https://github.com/mgeisler/textwrap) |
| `thiserror` | 2.0.21 | MIT / Apache-2.0 | [github.com/dtolnay/thiserror](https://github.com/dtolnay/thiserror) |
| `thiserror-impl` | 2.0.21 | MIT / Apache-2.0 | [github.com/dtolnay/thiserror](https://github.com/dtolnay/thiserror) |
| `tinystr` | 0.8.5 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `tinyvec` | 1.13.3 | Zlib / Apache-2.0 / MIT | [github.com/Lokathor/tinyvec](https://github.com/Lokathor/tinyvec) |
| `tokio` | 1.54.2 | MIT | [github.com/tokio-rs/tokio](https://github.com/tokio-rs/tokio) |
| `tokio-macros` | 2.7.2 | MIT | [github.com/tokio-rs/tokio](https://github.com/tokio-rs/tokio) |
| `tokio-rustls` | 0.26.6 | MIT / Apache-2.0 | [github.com/rustls/tokio-rustls](https://github.com/rustls/tokio-rustls) |
| `tokio-util` | 0.7.20 | MIT | [github.com/tokio-rs/tokio](https://github.com/tokio-rs/tokio) |
| `toml` | 0.5.11 | MIT/Apache-2.0 | [github.com/toml-rs/toml](https://github.com/toml-rs/toml) |
| `tower` | 0.5.3 | MIT | [github.com/tower-rs/tower](https://github.com/tower-rs/tower) |
| `tower-http` | 0.6.11 | MIT | [github.com/tower-rs/tower-http](https://github.com/tower-rs/tower-http) |
| `tower-layer` | 0.3.3 | MIT | [github.com/tower-rs/tower](https://github.com/tower-rs/tower) |
| `tower-service` | 0.3.3 | MIT | [github.com/tower-rs/tower](https://github.com/tower-rs/tower) |
| `tracing` | 0.1.45 | MIT | [github.com/tokio-rs/tracing](https://github.com/tokio-rs/tracing) |
| `tracing-core` | 0.1.37 | MIT | [github.com/tokio-rs/tracing](https://github.com/tokio-rs/tracing) |
| `try-lock` | 0.2.5 | MIT | [github.com/seanmonstar/try-lock](https://github.com/seanmonstar/try-lock) |
| `typenum` | 1.20.1 | MIT / Apache-2.0 | [github.com/paholg/typenum](https://github.com/paholg/typenum) |
| `unicase` | 2.10.0 | MIT / Apache-2.0 | [github.com/seanmonstar/unicase](https://github.com/seanmonstar/unicase) |
| `unicode-ident` | 1.0.27 | (MIT / Apache-2.0) + Unicode-3.0 | [github.com/dtolnay/unicode-ident](https://github.com/dtolnay/unicode-ident) |
| `unicode-width` | 0.2.3 | MIT / Apache-2.0 | [github.com/unicode-rs/unicode-width](https://github.com/unicode-rs/unicode-width) |
| `uniffi` | 0.28.3 | MPL-2.0 | [github.com/mozilla/uniffi-rs](https://github.com/mozilla/uniffi-rs) |
| `uniffi_bindgen` | 0.28.3 | MPL-2.0 | [github.com/mozilla/uniffi-rs](https://github.com/mozilla/uniffi-rs) |
| `uniffi_checksum_derive` | 0.28.3 | MPL-2.0 | [github.com/mozilla/uniffi-rs](https://github.com/mozilla/uniffi-rs) |
| `uniffi_core` | 0.28.3 | MPL-2.0 | [github.com/mozilla/uniffi-rs](https://github.com/mozilla/uniffi-rs) |
| `uniffi_macros` | 0.28.3 | MPL-2.0 | [github.com/mozilla/uniffi-rs](https://github.com/mozilla/uniffi-rs) |
| `uniffi_meta` | 0.28.3 | MPL-2.0 | [github.com/mozilla/uniffi-rs](https://github.com/mozilla/uniffi-rs) |
| `uniffi_testing` | 0.28.3 | MPL-2.0 | [github.com/mozilla/uniffi-rs](https://github.com/mozilla/uniffi-rs) |
| `uniffi_udl` | 0.28.3 | MPL-2.0 | [github.com/mozilla/uniffi-rs](https://github.com/mozilla/uniffi-rs) |
| `untrusted` | 0.9.0 | ISC | [github.com/briansmith/untrusted](https://github.com/briansmith/untrusted) |
| `url` | 2.5.9 | MIT / Apache-2.0 | [github.com/servo/rust-url](https://github.com/servo/rust-url) |
| `utf8_iter` | 1.1.0 | Apache-2.0 / MIT | [github.com/hsivonen/utf8_iter](https://github.com/hsivonen/utf8_iter) |
| `utf8parse` | 0.2.2 | Apache-2.0 / MIT | [github.com/alacritty/vte](https://github.com/alacritty/vte) |
| `utf_types` | 1.0.0 | Apache-2.0 / MIT | [github.com/hsivonen/utf_types](https://github.com/hsivonen/utf_types) |
| `version_check` | 0.9.5 | MIT/Apache-2.0 | [github.com/SergioBenitez/version_check](https://github.com/SergioBenitez/version_check) |
| `want` | 0.3.2 | MIT | [github.com/seanmonstar/want](https://github.com/seanmonstar/want) |
| `wasi` | 0.11.1+wasi-snapshot-preview1 | Apache-2.0 with LLVM-exception / Apache-2.0 / MIT | [github.com/bytecodealliance/wasi](https://github.com/bytecodealliance/wasi) |
| `wasm-bindgen` | 0.2.130 | MIT / Apache-2.0 | [github.com/wasm-bindgen/wasm-bindgen](https://github.com/wasm-bindgen/wasm-bindgen) |
| `wasm-bindgen-futures` | 0.4.80 | MIT / Apache-2.0 | [github.com/wasm-bindgen/wasm-bindgen/tree/master/crates/futures](https://github.com/wasm-bindgen/wasm-bindgen/tree/master/crates/futures) |
| `wasm-bindgen-macro` | 0.2.130 | MIT / Apache-2.0 | [github.com/wasm-bindgen/wasm-bindgen/tree/master/crates/macro](https://github.com/wasm-bindgen/wasm-bindgen/tree/master/crates/macro) |
| `wasm-bindgen-macro-support` | 0.2.130 | MIT / Apache-2.0 | [github.com/wasm-bindgen/wasm-bindgen/tree/main/crates/macro-support](https://github.com/wasm-bindgen/wasm-bindgen/tree/main/crates/macro-support) |
| `wasm-bindgen-shared` | 0.2.130 | MIT / Apache-2.0 | [github.com/wasm-bindgen/wasm-bindgen/tree/master/crates/shared](https://github.com/wasm-bindgen/wasm-bindgen/tree/master/crates/shared) |
| `web-sys` | 0.3.107 | MIT / Apache-2.0 | [github.com/wasm-bindgen/wasm-bindgen/tree/master/crates/web-sys](https://github.com/wasm-bindgen/wasm-bindgen/tree/master/crates/web-sys) |
| `web-time` | 1.1.0 | MIT / Apache-2.0 | [github.com/daxpedda/web-time](https://github.com/daxpedda/web-time) |
| `webpki-roots` | 1.0.12 | CDLA-Permissive-2.0 | [github.com/rustls/webpki-roots](https://github.com/rustls/webpki-roots) |
| `weedle2` | 5.0.0 | MIT | [github.com/mozilla/uniffi-rs](https://github.com/mozilla/uniffi-rs) |
| `windows-link` | 0.101.0 | MIT / Apache-2.0 | [github.com/microsoft/windows-rs](https://github.com/microsoft/windows-rs) |
| `windows-sys` | 0.101.0 | MIT / Apache-2.0 | [github.com/microsoft/windows-rs](https://github.com/microsoft/windows-rs) |
| `windows-targets` | 0.52.6 | MIT / Apache-2.0 | [github.com/microsoft/windows-rs](https://github.com/microsoft/windows-rs) |
| `windows_aarch64_gnullvm` | 0.52.6 | MIT / Apache-2.0 | [github.com/microsoft/windows-rs](https://github.com/microsoft/windows-rs) |
| `windows_aarch64_msvc` | 0.52.6 | MIT / Apache-2.0 | [github.com/microsoft/windows-rs](https://github.com/microsoft/windows-rs) |
| `windows_i686_gnu` | 0.52.6 | MIT / Apache-2.0 | [github.com/microsoft/windows-rs](https://github.com/microsoft/windows-rs) |
| `windows_i686_gnullvm` | 0.52.6 | MIT / Apache-2.0 | [github.com/microsoft/windows-rs](https://github.com/microsoft/windows-rs) |
| `windows_i686_msvc` | 0.52.6 | MIT / Apache-2.0 | [github.com/microsoft/windows-rs](https://github.com/microsoft/windows-rs) |
| `windows_x86_64_gnu` | 0.52.6 | MIT / Apache-2.0 | [github.com/microsoft/windows-rs](https://github.com/microsoft/windows-rs) |
| `windows_x86_64_gnullvm` | 0.52.6 | MIT / Apache-2.0 | [github.com/microsoft/windows-rs](https://github.com/microsoft/windows-rs) |
| `windows_x86_64_msvc` | 0.52.6 | MIT / Apache-2.0 | [github.com/microsoft/windows-rs](https://github.com/microsoft/windows-rs) |
| `writeable` | 0.6.4 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `yoke` | 0.8.4 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `yoke-derive` | 0.8.4 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `zerofrom` | 0.1.8 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `zerofrom-derive` | 0.1.8 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `zeroize` | 1.9.2 | Apache-2.0 / MIT | [github.com/RustCrypto/utils](https://github.com/RustCrypto/utils) |
| `zerotrie` | 0.2.5 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `zerovec` | 0.11.9 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `zerovec-derive` | 0.11.7 | Unicode-3.0 | [github.com/unicode-org/icu4x](https://github.com/unicode-org/icu4x) |
| `zlib-rs` | 0.6.10 | Zlib | [github.com/trifectatechfoundation/zlib-rs](https://github.com/trifectatechfoundation/zlib-rs) |
| `zmij` | 1.0.23 | MIT | [github.com/dtolnay/zmij](https://github.com/dtolnay/zmij) |

</details>

### Lyrics, translations and metadata

ytm-android thanks these projects and services for lyrics, translations and
song data:

- **[Better Lyrics](https://betterlyrics.org/)** - rich synced lyrics
  (syllable, word and line timing), through the ytm-rs lyrics proxy
  (`ytm-rs-lyrics.grapedjuice.workers.dev`).
- **[Unison](https://unison.betterlyrics.org/)** - synced lyrics, translation
  and romanization.
- **[LRCLIB](https://lrclib.net/)** - free synced and plain lyrics database.
  Source: https://github.com/tranxuanthang/lrclib.
- **[lrc.red](https://lrc.red/)** - synced and plain lyrics.
- **[NetEase Cloud Music](https://music.163.com/)** - word-timed and synced
  lyrics (public lyrics endpoints).
- **BiniLyrics**, **Portato (QQ Music)** and **Legato (KuGou)** - extra timed
  lyrics sources that Better Lyrics gathers.
- **[lyrics.ovh](https://lyrics.ovh/)** - plain lyrics fallback.
- **YouTube Music lyrics tab** - plain lyrics from the signed-in or guest
  YouTube Music catalog.
- **[Google Translate](https://translate.google.com/)** - line translation
  through the public translate endpoints.
- **[Last.fm](https://www.last.fm/)** - similar tracks for the
  "up next" providers. API: https://www.last.fm/api.

### Services and integrations

- **[YouTube Music](https://music.youtube.com/)** - catalog, streams, lyrics
  and account data. This app uses undocumented (InnerTube) endpoints. It is not
  affiliated with, endorsed by, or supported by Google or YouTube.
- **[Spotify](https://www.spotify.com/)** - playlist import through the Spotify
  Web API and sign-in. API: https://developer.spotify.com/documentation/web-api.
- **[Jellyfin](https://jellyfin.org/)** - open source media server, used as an
  optional music library.
- **Listen Together (Jam)** - rooms and relay from the upstream
  [ytm-rs](https://github.com/grapedjuice/ytm-rs) project; room page:
  https://grapedjuice.github.io/ytm-rs/jam/.
- **[GitHub Releases](https://docs.github.com/en/rest/releases)** - the built-in
  updater reads releases from this repository.
- **[Material Symbols / Material Icons](https://fonts.google.com/icons)** -
  icons in the UI (Apache-2.0),
  https://github.com/google/material-design-icons.

### Art and mascots

- The app icon is from ytm-rs (GPL-3.0-only).
- The Prax panda and the dancing companion are original drawings made with
  Jetpack Compose Canvas in this project.

### License

ytm-android is licensed under GPL-3.0-only. See [LICENSE](LICENSE) and
[NOTICE](NOTICE). Each library above keeps its own license. The full license
texts are in the linked projects.
