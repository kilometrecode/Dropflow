#!/usr/bin/env bash
# Build local file tools only. Cyberdrop-DL handles all network requests.
set -euo pipefail
out=$(cd "$(dirname "$0")" && pwd)/media
mkdir -p "$out"/{jni/arm64-v8a,assets/licenses}
ndk=${ANDROID_NDK_HOME:-${ANDROID_HOME:?Set ANDROID_HOME}/ndk/28.2.13676358}
export PATH="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
src=ffmpeg-8.1.4.tar.xz
cd "$out"
if [[ ! -f "$src" ]]; then
    curl --retry 3 -fsSL "https://ffmpeg.org/releases/$src" -o "$src.tmp"
    mv "$src.tmp" "$src"
fi
echo "8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac  $src" | sha256sum -c
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# Check the archive against FFmpeg's release signature as well as the checksum above.
# Fingerprint of the "FFmpeg release signing key", as published on https://ffmpeg.org/download.html
ffmpeg_key=FCF986EA15E6E293A5644F10B4322F04D67658D8
export GNUPGHOME="$work/gnupg"
mkdir -m 700 "$GNUPGHOME"
curl --retry 3 -fsSL "https://ffmpeg.org/releases/$src.asc" -o "$GNUPGHOME/release.asc"
curl --retry 3 -fsSL "https://ffmpeg.org/ffmpeg-devel.asc" -o "$GNUPGHOME/key.asc"
gpg --batch --quiet --import "$GNUPGHOME/key.asc"
status=$(gpg --batch --status-fd 1 --verify "$GNUPGHOME/release.asc" "$src" 2>/dev/null) \
    || { echo "FFmpeg signature check failed" >&2; exit 1; }
grep '^\[GNUPG:\] VALIDSIG ' <<<"$status" | grep -qw "$ffmpeg_key" \
    || { echo "FFmpeg signature is not from the release key $ffmpeg_key" >&2; exit 1; }
echo "FFmpeg signature verified ($ffmpeg_key)"
unset GNUPGHOME
tar -xf "$src" --strip-components=1 -C "$work"
cd "$work"
./configure --target-os=android --arch=aarch64 --enable-cross-compile \
    --cc=aarch64-linux-android29-clang --cxx=aarch64-linux-android29-clang++ \
    --ar=llvm-ar --ranlib=llvm-ranlib --strip=llvm-strip --nm=llvm-nm \
    --enable-pic --enable-small --disable-debug --disable-doc --disable-autodetect \
    --disable-network --disable-everything --disable-avdevice --disable-ffplay \
    --enable-ffmpeg --enable-ffprobe --enable-protocol=file,pipe \
    --enable-demuxer=mov,mpegts,matroska,concat,aac,mp3,h264,hevc,ac3,eac3 \
    --enable-muxer=mp4,mov,matroska,mpegts,webm,adts,mp3,ipod \
    --enable-parser=aac,h264,hevc,mpegaudio,ac3,opus,vp9,av1 \
    --enable-bsf=aac_adtstoasc,h264_mp4toannexb,hevc_mp4toannexb,extract_extradata \
    --enable-decoder=h264,hevc,aac,mp3,ac3,eac3,opus \
    --extra-cflags='-ffunction-sections -fdata-sections' \
    --extra-ldflags='-Wl,--gc-sections,-z,max-page-size=16384'
for flag in GPL NONFREE VERSION3; do grep -qx "#define CONFIG_$flag 0" config.h; done
make -j"${JOBS:-6}" ffmpeg ffprobe
for tool in ffmpeg ffprobe; do
    # Android extracts lib*.so into the package's executable nativeLibraryDir.
    llvm-strip -o "$out/jni/arm64-v8a/lib$tool.so" "$tool"
done
cp COPYING.LGPLv2.1 "$out/assets/licenses/LGPL-2.1.txt"
cp LICENSE.md "$out/assets/licenses/FFmpeg.txt"
cp "$out/../ffmpeg.sh" "$out/assets/licenses/ffmpeg.sh"
cp "$out/../../LICENSE" "$out/assets/licenses/GPL-3.0.txt"
