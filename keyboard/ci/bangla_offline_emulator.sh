#!/usr/bin/env bash
# Only for a disposable, rootable AOSP emulator. Never changes a phone or the host network.
set -euo pipefail

archive=${1:?usage: bangla_offline_emulator.sh archive.tar.bz2 output-folder}
out=${2:?usage: bangla_offline_emulator.sh archive.tar.bz2 output-folder}

if [[ ! "${ANDROID_SERIAL:-}" =~ ^emulator-[0-9]+$ ]] ||
   [[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" != 1 ]] ||
   [[ "$(adb shell getprop ro.debuggable | tr -d '\r')" != 1 ]]; then
  echo 'Select a disposable, debuggable AOSP emulator with ANDROID_SERIAL.' >&2
  exit 1
fi

mkdir -p "$out"
exec > >(tee "$out/runner.txt") 2>&1
pkg=com.humming.keyboard.debug
shopt -s nullglob
app_apks=(keyboard/app/build/outputs/apk/debug/*.apk)
test_apks=(keyboard/app/build/outputs/apk/androidTest/debug/*.apk)
(( ${#app_apks[@]} == 1 && ${#test_apks[@]} == 1 )) || {
  echo 'Expected exactly one debug APK and one matching debug instrumentation APK.' >&2
  exit 1
}
adb shell getprop ro.build.fingerprint | tr -d '\r' > "$out/android-image.txt"
adb install -r "${app_apks[0]}"
adb install -r "${test_apks[0]}"

# AOSP debug images allow root. Fail closed rather than falling back to an unisolated run.
adb root
timeout 60 adb wait-for-device
[[ "$(adb shell id -u | tr -d '\r')" == 0 ]] || {
  echo 'Root on the disposable emulator is required to enforce the offline boundary.' >&2
  exit 1
}
package_uid() {
  local package=$1
  local uid
  uid=$(adb shell cmd package list packages -U --user 0 "$package" | tr -d '\r' |
    awk -v name="package:$package" '$1 == name && $2 ~ /^uid:[0-9]+$/ { sub(/^uid:/, "", $2); print $2 }')
  [[ "$uid" =~ ^[0-9]{5,}$ && "$uid" -ge 10000 ]] || {
    echo "Could not identify the app UID for $package" >&2
    return 1
  }
  printf '%s\n' "$uid"
}
app_uid=$(package_uid "$pkg")
test_uid=$(package_uid "$pkg.test")
verify_block() {
  local uid table
  for uid in "$app_uid" "$test_uid"; do
    for table in iptables ip6tables; do
      adb shell "$table" -w -C OUTPUT -m owner --uid-owner "$uid" -j REJECT
    done
  done
}

# Cover the two instrumentation UIDs for the entire staging and decode window, including IPv6.
# Leave the loopback ADB control path and every non-test UID untouched.
for uid in "$app_uid" "$test_uid"; do
  for table in iptables ip6tables; do
    adb shell "$table" -w -I OUTPUT 1 -m owner --uid-owner "$uid" -j REJECT
  done
done
verify_block
adb shell cmd connectivity airplane-mode enable
adb shell svc wifi disable
adb shell svc data disable
echo 'Verified emulator IPv4 and IPv6 egress rules for the app and test UIDs before inference.'

# The harness itself requires airplane mode and absence of Internet-capable Android networks
# before and after decode; it also rejects empty, skipped or failed instrumentation.
bash keyboard/ci/bangla_offline_prototype.sh "$archive" | tee "$out/instrumentation.txt"
verify_block
echo 'Verified emulator egress rules still present after inference.'
adb logcat -d -s HUMMING:I | grep -F 'BANGLA_OFFLINE_PROTOTYPE loadMs=' > "$out/native-metrics.txt"
