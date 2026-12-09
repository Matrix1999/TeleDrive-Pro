#!/usr/bin/env bash
set -euo pipefail
umask 077
tmp=$(mktemp -d)
fixture_pid=
ports=()
device_apk=/data/local/tmp/teledrive-ci-sftp.apk
device_probe=/data/local/tmp/teledrive-ci-sftp.dex
cleanup() {
    for port in "${ports[@]}"; do adb reverse --remove "tcp:$port" >/dev/null 2>&1 || true; done
    adb shell rm -f "$device_apk" "$device_probe" >/dev/null 2>&1 || true
    if [[ -n "$fixture_pid" ]]; then kill "$fixture_pid" 2>/dev/null || true; wait "$fixture_pid" 2>/dev/null || true; fi
    rm -rf "$tmp"
}
trap cleanup EXIT

shopt -s nullglob
apks=(release-assets/*-arm64-v8a-release.apk)
test "${#apks[@]}" -eq 1
d8=$(find "$ANDROID_HOME/build-tools" -type f -name d8 | sort -V | tail -1)
test -x "$d8"
mkdir "$tmp/classes" "$tmp/dex"
javac --release 11 -d "$tmp/classes" .github/scripts/SftpAndroidSmoke.java
"$d8" --min-api 26 --output "$tmp/dex" "$tmp/classes/SftpAndroidSmoke.class"

python3 -m venv "$tmp/venv"
"$tmp/venv/bin/pip" -q install 'paramiko==5.1.0'
"$tmp/venv/bin/python" .github/scripts/sftp-android-fixture.py "$tmp/fixture.txt" >"$tmp/fixture.log" 2>&1 &
fixture_pid=$!
for _ in $(seq 1 60); do
    [[ -s "$tmp/fixture.txt" ]] && break
    if ! kill -0 "$fixture_pid" 2>/dev/null; then cat "$tmp/fixture.log"; exit 1; fi
    sleep 1
done
test -s "$tmp/fixture.txt"

adb wait-for-device
adb push "${apks[0]}" "$device_apk" >/dev/null
adb push "$tmp/dex/classes.dex" "$device_probe" >/dev/null
adb shell chmod 444 "$device_apk" "$device_probe"
passed=0
# Keep the fixture input separate from adb's stdin; normalize terminal CRLF.
while read -r port pin password <&3; do
    ports+=("$port")
    echo "Running SFTP runtime fixture $((passed+1))/3"
    adb reverse "tcp:$port" "tcp:$port" </dev/null >/dev/null
    timeout 180 adb shell -T -n "CLASSPATH=$device_probe:$device_apk app_process /system/bin SftpAndroidSmoke $port $pin $password" </dev/null | tr -d '\r' | tee "$tmp/result.txt"
    grep -qx SFTP_ANDROID_SMOKE_PASS "$tmp/result.txt"
    passed=$((passed+1))
done 3< "$tmp/fixture.txt"
test "$passed" -eq 3
echo 'Android release DEX: RSA, ECDSA and ED25519 SFTP tests passed.'
