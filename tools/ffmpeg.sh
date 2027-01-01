#!/usr/bin/env bash
# Builds a small ffmpeg and ffprobe for one ABI: enough to join, remux and repair downloads, nothing that encodes.
# usage: ANDROID_NDK=... tools/ffmpeg.sh arm64-v8a|x86_64
set -euo pipefail
version=8.1.2 sum=464beb5e7bf0c311e68b45ae2f04e9cc2af88851abb4082231742a74d97b524c
abi=$1; root=$(cd "$(dirname "$0")/.." && pwd); work=$root/build/ffmpeg-$abi; out=$root/app/src/$abi/jniLibs/$abi
case $abi in arm64-v8a) arch=aarch64;; x86_64) arch=x86_64;; *) echo "unknown ABI $abi" >&2; exit 1;; esac
bin=${ANDROID_NDK:?set ANDROID_NDK}/toolchains/llvm/prebuilt/linux-x86_64/bin
mkdir -p "$work" "$out"
tar=$root/build/ffmpeg-$version.tar.xz
[ -f "$tar" ] || curl -sSfL -o "$tar" "https://ffmpeg.org/releases/ffmpeg-$version.tar.xz"
echo "$sum  $tar" | sha256sum --check --quiet -
tar -xf "$tar" -C "$work" --strip-components=1
cd "$work"
asm=(); [ $arch = x86_64 ] && asm=(--disable-x86asm)
./configure --prefix=/usr --target-os=android --arch=$arch --enable-cross-compile \
  --cc="$bin/$arch-linux-android29-clang" --ar="$bin/llvm-ar" --nm="$bin/llvm-nm" --ranlib="$bin/llvm-ranlib" --strip="$bin/llvm-strip" \
  --enable-pic --enable-small --disable-debug --disable-doc --disable-ffplay --disable-network --disable-autodetect --enable-zlib \
  --disable-everything --disable-avdevice --disable-vulkan --disable-mediacodec --disable-jni "${asm[@]}" \
  --enable-protocol=file,pipe,data,crypto,concat --enable-demuxers --enable-parsers --enable-bsfs \
  --enable-muxer=mp4,mov,ipod,matroska,matroska_audio,webm,mpegts,adts,mp3,ogg,opus,flac,wav,null,ffmetadata,image2,mjpeg \
  --enable-decoder=h264,hevc,vp8,vp9,av1,mpeg4,aac,aac_latm,mp3,opus,vorbis,flac,ac3,eac3,pcm_s16le,mov_text,webvtt \
  --enable-encoder=pcm_s16le --enable-filter=aresample,anull,null,scale,format,aformat \
  --extra-ldflags="-Wl,-z,max-page-size=16384" > configure.log || { tail -20 configure.log ffbuild/config.log; exit 1; }
make -j"$(nproc)" ffmpeg ffprobe > make.log 2>&1 || { tail -30 make.log; exit 1; }
for p in ffmpeg ffprobe; do "$bin/llvm-strip" -o "$out/lib$p.so" $p; done
ls -l "$out"
