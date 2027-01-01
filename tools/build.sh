#!/usr/bin/env bash
# Builds and signs one APK from scratch. Needs the Android SDK and NDK, a JDK, Gradle and Python 3.12.
# usage: ANDROID_HOME=... ANDROID_NDK=... KEYSTORE=release.p12 KEYSTORE_PASSWORD_FILE=password tools/build.sh [arm64-v8a|x86_64]
set -euo pipefail
cd "$(dirname "$0")/.."
abi=${1:-arm64-v8a}
[ -f "app/src/$abi/jniLibs/$abi/libffmpeg.so" ] || tools/ffmpeg.sh "$abi"
[ -f "app/src/$abi/assets/engine.zip" ] || python3.12 tools/runtime.py "$abi"
gradle -q :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease "-Pabi=$abi"
bt=$(ls -d "${ANDROID_HOME:?}"/build-tools/* | sort -V | tail -1)
version=$(sed -n 's/.*versionName "\(.*\)"/\1/p' app/build.gradle)
mkdir -p dist; out=dist/afd-$version-$abi.apk
"$bt/zipalign" -P 16 -f 4 app/build/outputs/apk/release/app-release-unsigned.apk "$out"
"$bt/apksigner" sign --ks "${KEYSTORE:?}" --ks-type PKCS12 --ks-key-alias afd --ks-pass "file:${KEYSTORE_PASSWORD_FILE:?}" --v4-signing-enabled false "$out"
"$bt/apksigner" verify --print-certs "$out" | head -2
(cd dist && sha256sum "${out#dist/}" | tee "${out#dist/}.sha256"); ls -l "$out"
