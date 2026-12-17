#!/usr/bin/env bash
set -euo pipefail

RUST_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(dirname "$RUST_DIR")"
JNILIBS_DIR="$ROOT_DIR/app/src/main/jniLibs"

SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK_DIR" ] && [ -f "$ROOT_DIR/local.properties" ]; then
  SDK_DIR="$(grep '^sdk.dir=' "$ROOT_DIR/local.properties" | cut -d= -f2- | tr -d '\r')"
fi

NDK_DIR="${ANDROID_NDK_HOME:-}"
if [ -z "$NDK_DIR" ] && [ -n "$SDK_DIR" ] && [ -d "$SDK_DIR/ndk" ]; then
  NDK_DIR="$(ls -d "$SDK_DIR"/ndk/* 2>/dev/null | sort -V | tail -n 1 || true)"
fi

if [ -z "$NDK_DIR" ] || [ ! -d "$NDK_DIR" ]; then
  echo "Android NDK not found. Install NDK (Side by side) in Android Studio SDK Manager." >&2
  exit 1
fi

HOST_OS="$(uname -s | tr '[:upper:]' '[:lower:]')"
PREBUILT="$NDK_DIR/toolchains/llvm/prebuilt/${HOST_OS}-x86_64/bin"
[ -d "$PREBUILT" ] || PREBUILT="$(ls -d "$NDK_DIR/toolchains/llvm/prebuilt"/*/bin | head -n 1)"

export CARGO_TARGET_AARCH64_LINUX_ANDROID_AR="$PREBUILT/llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$PREBUILT/aarch64-linux-android26-clang"
export CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_AR="$PREBUILT/llvm-ar"
export CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER="$PREBUILT/armv7a-linux-androideabi26-clang"

CARGO_TC=""
if command -v rustup >/dev/null 2>&1; then
  if rustup toolchain list 2>/dev/null | grep -q "^stable"; then
    CARGO_TC="+stable"
    rustup target add --toolchain stable aarch64-linux-android armv7-linux-androideabi >/dev/null 2>&1 || true
  else
    rustup target add aarch64-linux-android armv7-linux-androideabi >/dev/null 2>&1 || true
  fi
fi

cd "$RUST_DIR"
cargo $CARGO_TC build --release --target aarch64-linux-android
cargo $CARGO_TC build --release --target armv7-linux-androideabi

mkdir -p "$JNILIBS_DIR/arm64-v8a" "$JNILIBS_DIR/armeabi-v7a"
cp -f "target/aarch64-linux-android/release/libsanfile_core.so" "$JNILIBS_DIR/arm64-v8a/libsanfile_core.so"
cp -f "target/armv7-linux-androideabi/release/libsanfile_core.so" "$JNILIBS_DIR/armeabi-v7a/libsanfile_core.so"
echo "Built and copied libsanfile_core.so cleanly."
