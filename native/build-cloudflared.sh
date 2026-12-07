#!/usr/bin/env bash
# Build executable Android PIEs (not Linux binaries) for the app's native library directory.
set -euo pipefail
version=2026.9.3
commit=96d39adbc812dc7363834bda908970c1a2560a72
root="$(cd "$(dirname "$0")/.." && pwd)"
ndk="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [[ -z "$ndk" ]]; then
    ndk="$(find "${ANDROID_HOME:?Set ANDROID_HOME or ANDROID_NDK_HOME}/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)"
fi
toolchain="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
[[ -x "$toolchain/llvm-readelf" ]] || { echo "Android NDK missing"; exit 1; }
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
git clone --quiet --depth 1 --branch "$version" https://github.com/cloudflare/cloudflared.git "$work/source"
cd "$work/source"
[[ "$(git rev-parse HEAD)" == "$commit" ]] || { echo "Unexpected cloudflared source commit"; exit 1; }
# Dependency security updates also used by the reference Android build.
go get golang.org/x/crypto@v0.59.0 github.com/klauspost/compress@v1.20.5 \
    go.opentelemetry.io/otel@v1.47.0 go.opentelemetry.io/otel/sdk@v1.47.0 \
    go.opentelemetry.io/otel/trace@v1.47.0 github.com/gobwas/ws@v1.5.0 \
    github.com/gorilla/websocket@v1.5.4-0.20240701034025-d67f41855da4
if (($# == 0)); then set -- arm64-v8a armeabi-v7a x86 x86_64; fi
for abi in "$@"; do
    goarm=""
    case "$abi" in
        arm64-v8a) arch=arm64; triple=aarch64-linux-android ;;
        armeabi-v7a) arch=arm; goarm=7; triple=armv7a-linux-androideabi ;;
        x86) arch=386; triple=i686-linux-android ;;
        x86_64) arch=amd64; triple=x86_64-linux-android ;;
        *) echo "Unsupported ABI: $abi"; exit 1 ;;
    esac
    dest="$root/android/src/main/jniLibs/$abi"
    mkdir -p "$dest"
    # cgo uses Android's bionic DNS resolver. Extracted executable PIE supports modern Android W^X.
    GOOS=android GOARCH="$arch" GOARM="$goarm" CGO_ENABLED=1 CC="$toolchain/${triple}26-clang" \
        go build -mod=mod -trimpath -buildvcs=false -buildmode=pie \
        -ldflags="-s -w -X main.Version=$version -linkmode=external -extldflags=-Wl,-z,max-page-size=16384" \
        -o "$dest/libcloudflared.so" ./cmd/cloudflared
    "$toolchain/llvm-readelf" -h "$dest/libcloudflared.so"
    "$toolchain/llvm-readelf" -lW "$dest/libcloudflared.so"
done
mkdir -p "$root/android/src/main/assets/licenses"
cp LICENSE "$root/android/src/main/assets/licenses/cloudflared-LICENSE.txt"
