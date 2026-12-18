#!/usr/bin/env bash
# Explicit beta research gate; not a release workflow and not an in-app download.
set -euo pipefail

usage() {
  echo 'Usage: bash keyboard/ci/bangla_offline_prototype.sh archive.tar.bz2 [--verify-only]' >&2
  exit 2
}

(( $# == 1 || $# == 2 )) || usage
archive=$1
mode=${2:-}
[[ -z "$mode" || "$mode" == --verify-only ]] || usage
[[ -f "$archive" ]] || { echo 'A local copy of the pinned Bangla model archive is required.' >&2; exit 1; }
expected=1bc89d81ee33ba7ddef8454736aeeb55e3cc1593274272485c6da342202b4b18
actual=$(sha256sum < "$archive")
[[ "${actual%% *}" == "$expected" ]] || { echo 'Bangla model archive SHA-256 mismatch.' >&2; exit 1; }

tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
model=sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09
files=(encoder.onnx decoder.onnx joiner.onnx tokens.txt)
members=()
for file in "${files[@]}"; do members+=("$model/$file"); done
tar -xjf "$archive" -C "$tmp" "${members[@]}" "$model/test_wavs/0.wav"
mv -- "$tmp/$model/test_wavs/0.wav" "$tmp/$model/bangla.wav"
files+=(bangla.wav)

(
  cd "$tmp/$model"
  sha256sum -c --quiet <<'CHECKSUMS'
779f2412d6fa56f76be9fe71349cdf3edd10434ae9b1fc5e49834fb904320516  encoder.onnx
fc03e8ca154593b95748198a56de115d4e6048d97c41692f93dfefb05f3693b4  decoder.onnx
1df7319f4f9c36d7130cacaf629e1d52e904070e7a14bca9d4f209edeb162da6  joiner.onnx
6f3a4d64d7da07e7dd7f3fd679e07607be3ec149d1b807726dbb8bbcc80a9fe1  tokens.txt
db02c9e036f842a7125d953870022846963d95a7ed03f98b629f336e5b18c666  bangla.wav
CHECKSUMS
)
echo 'Pinned Bangla archive, four runtime files and speech fixture verified.'
[[ "$mode" != --verify-only ]] || exit 0

pkg=com.humming.keyboard.debug
# Opt-in on an emulator or a USB-connected test device. Never change network settings for the operator.
adb get-state | grep -qx device
airplane=$(adb shell settings get global airplane_mode_on | tr -d '\r')
[[ "$airplane" == 1 ]] || { echo 'Enable airplane mode and disable Wi-Fi on the test device first.' >&2; exit 1; }
adb shell "run-as $pkg mkdir -p files/ci/bangla-prototype"
for file in "${files[@]}"; do
  adb shell -T "run-as $pkg sh -c 'cat > files/ci/bangla-prototype/$file'" < "$tmp/$model/$file"
done
adb shell am instrument -w -r -e humming.banglaOffline true \
  -e class com.humming.keyboard.BanglaOfflinePrototypeTest \
  "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee "$tmp/instrumentation.log"
grep -Eq '^OK \(2 tests\)[[:space:]]*$' "$tmp/instrumentation.log" &&
  ! grep -q 'FAILURES!!!' "$tmp/instrumentation.log"
