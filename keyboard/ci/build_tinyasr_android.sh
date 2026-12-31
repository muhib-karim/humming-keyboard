#!/usr/bin/env bash
# Builds libhumming_core.so (the TinyASR engine + JNI bridge from core/) for Android ABIs and stages it where Gradle
# packages native libraries (keyboard/app/src/main/jniLibs/<abi>/).
#
# Usage: keyboard/ci/build_tinyasr_android.sh [arm64-v8a|x86_64 ...]   (default arm64-v8a)
# Needs: rustup/cargo with the Android targets, an installed NDK (ANDROID_NDK_HOME, else $ANDROID_HOME/ndk/*).
set -euo pipefail

if [ "$#" -eq 0 ]; then set -- arm64-v8a; fi
root=$(cd "$(dirname "$0")/../.." && pwd)

if [ -z "${ANDROID_NDK_HOME:-}" ]; then
  ndk=$(ls -d "${ANDROID_HOME:-/usr/local/lib/android/sdk}"/ndk/* 2>/dev/null | sort -V | tail -1 || true)
  if [ -n "$ndk" ]; then export ANDROID_NDK_HOME="$ndk"; fi
fi
if [ -z "${ANDROID_NDK_HOME:-}" ] || [ ! -d "$ANDROID_NDK_HOME" ]; then
  echo "::error::no Android NDK: set ANDROID_NDK_HOME or install one with sdkmanager" >&2
  exit 1
fi
toolchain="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
api=24

build_one() {
  local abi=$1 target cc cargo_env
  case "$abi" in
    arm64-v8a) target=aarch64-linux-android; cc="$toolchain/aarch64-linux-android$api-clang"; cargo_env=CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER;;
    x86_64) target=x86_64-linux-android; cc="$toolchain/x86_64-linux-android$api-clang"; cargo_env=CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER;;
    *) echo "::error::unsupported ABI $abi" >&2; exit 1;;
  esac
  rustup target add "$target" > /dev/null 2>&1 || true
  echo "building libhumming_core.so for $abi ($target)"
  env "$cargo_env=$cc" "CC_$target=$cc" "AR_$target=$toolchain/llvm-ar" \
    cargo build --manifest-path "$root/core/Cargo.toml" --release \
      --no-default-features --features tinyasr,jni --target "$target"
  mkdir -p "$root/keyboard/app/src/main/jniLibs/$abi"
  cp "$root/core/target/$target/release/libhumming_core.so" "$root/keyboard/app/src/main/jniLibs/$abi/"
}

for abi in "$@"; do build_one "$abi"; done
ls -l "$root"/keyboard/app/src/main/jniLibs/*/libhumming_core.so
