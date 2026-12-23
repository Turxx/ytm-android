#!/usr/bin/env bash
# Build the Rust core for Android and regenerate the Kotlin bindings.
# Requires: rustup with the aarch64-linux-android, armv7-linux-androideabi,
# i686-linux-android and x86_64-linux-android targets, cargo-ndk, and Android NDK r27+.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CORE="$ROOT/core"
APP_JAVA="$ROOT/app/src/main/java"
JNI_LIBS="$ROOT/app/src/main/jniLibs"

export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$HOME/Android/Sdk/ndk/27.2.12479018}"
export PATH="$HOME/.cargo/bin:$PATH"

# 1. Host build, used only to generate the Kotlin bindings from metadata.
(cd "$CORE" && cargo build --lib)
(cd "$CORE" && cargo run --quiet --bin uniffi-bindgen -- generate \
    --library target/debug/libytm_core.so \
    --language kotlin \
    --out-dir "$APP_JAVA")

# 2. Cross-compile the core for all four Android ABIs (universal APK).
(cd "$CORE" && cargo ndk -t arm64-v8a -t armeabi-v7a -t x86 -t x86_64 -o "$JNI_LIBS" build --release --lib)

echo "Core built. Bindings: $APP_JAVA/com/ytmrs/core"
ls -la "$JNI_LIBS"/arm64-v8a/libytm_core.so "$JNI_LIBS"/armeabi-v7a/libytm_core.so \
    "$JNI_LIBS"/x86/libytm_core.so "$JNI_LIBS"/x86_64/libytm_core.so
