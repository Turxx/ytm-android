# ytm-android

Android port of [ytm-rs](https://github.com/grapedjuice/ytm-rs), a YouTube Music
desktop client written in Rust. The UI is Kotlin + Jetpack Compose (Material 3).
A shared Rust core does the network, auth, stream, lyrics and cache work, and
the app calls it over UniFFI.

See [PORTING.md](PORTING.md) for the full analysis and the milestone plan.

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

Instrumented smoke test (needs a device or emulator):

```bash
./gradlew connectedDebugAndroidTest
```

## Milestones

- [x] 1. Project skeleton + Rust core callable from Kotlin.
- [x] 2. Anonymous search and browse.
- [x] 3. Stream playback, queue, shuffle and repeat.
- [x] 4. Sign-in, feed, library, likes and history.
- [ ] 5. Synced word-by-word lyrics.
- [ ] 6. Offline downloads and SponsorBlock.
- [ ] 7. Listen together and Last.fm.
- [ ] 8. Themes and animated background.
- [ ] 9. Spotify transfer and uploads.

## License

GPL-3.0-only. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
