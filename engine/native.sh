#!/usr/bin/env bash
# Build missing Android wheels in a temporary directory on x86_64 Linux.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
ndk=${ANDROID_NDK_HOME:-${ANDROID_HOME:?Set ANDROID_HOME}/ndk/28.2.13676358}
export PATH="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"

fetch() {
    curl --retry 3 -fsSL "$1" -o "$2"
    echo "$3  $2" | sha256sum --check
}
source_package() {
    fetch "https://files.pythonhosted.org/packages/source/${1:0:1}/$1/$2.tar.gz" "$2.tar.gz" "$3"
    tar xzf "$2.tar.gz"
}

fetch https://repo.maven.apache.org/maven2/com/chaquo/python/target/3.14.8-0/target-3.14.8-0-arm64-v8a.zip target.zip 13e1b17b2bd52983e13bf830a47317109f51a00ed23ecd91e8bc7d007c3f9033
unzip -q target.zip
fetch https://github.com/libffi/libffi/releases/download/v3.4.8/libffi-3.4.8.tar.gz ffi.tar.gz bc9842a18898bfacb0ed1252c4febcc7e78fa139fd27fdc7a3e30d9d9356119b
tar xzf ffi.tar.gz
source_package pydantic-core pydantic_core-2.50.5 1e740886083ff95530d694e6a3f09ed914bcf92a496d16acd307c6c3484fc36d
source_package pycryptodome pycryptodome-4.8.0 5b3f2e89b0c2850ece98c8df35aac1b7b5fece17a48bf09b2cab04c64662c562
source_package pyyaml pyyaml-6.0.5 0a4ff1cc504d5eb9d6b29df2b701379809d9a98a6d30c09a0ae135feb9b3b5f4
source_package brotli brotli-1.2.1 02b2f7b5a83485efe448a44ddf7983def05c3bb1dcf917d4f7154070260e13de
source_package cffi cffi-2.1.1 dd31f52ea1086513bb9df30f8fcee9b8918323ae067a3d5b78bc826a000712be

mkdir -p libs/pydantic_core
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=aarch64-linux-android24-clang
export PYO3_CROSS_PYTHON_VERSION=3.14 PYO3_CROSS=1 PYO3_BUILD_EXTENSION_MODULE=1
export RUSTUP_TOOLCHAIN=stable CC_aarch64_linux_android=aarch64-linux-android24-clang
export CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="--remap-path-prefix=$HOME=/build --remap-path-prefix=$work=/src -L native=$PWD/jniLibs/arm64-v8a -l python3.14 -C link-arg=-Wl,-z,max-page-size=16384"
(cd pydantic_core-2.50.5; cargo build --release --locked --target aarch64-linux-android -j4) &
rust=$!

(cd libffi-3.4.8
 CC=aarch64-linux-android24-clang AR=llvm-ar RANLIB=llvm-ranlib ./configure --host=aarch64-linux-android --disable-shared --with-pic --disable-docs
 make -j4)
export CC="$here/android-cc"
export LDSHARED="$CC -shared -Wl,-z,max-page-size=16384"
export CFLAGS="-O2 -fPIC -I$PWD/include/python3.14"
(cd pycryptodome-4.8.0; python3.14 setup.py build_ext -j4 --build-lib ../libs)
ffi=$PWD/libffi-3.4.8/aarch64-unknown-linux-android
$LDSHARED $CFLAGS -DFFI_BUILDING=1 -DUSE__THREAD -DHAVE_SYNC_SYNCHRONIZE -I"$ffi/include" cffi-*/src/c/_cffi_backend.c "$ffi/.libs/libffi.a" -LjniLibs/arm64-v8a -lpython3.14 -o libs/_cffi_backend.so
$LDSHARED $CFLAGS -Ibrotli-1.2.1/c/include brotli-*/python/_brotli.c brotli-*/c/{common,dec,enc}/*.c -LjniLibs/arm64-v8a -lpython3.14 -lm -o libs/_brotli.so
wait "$rust"
llvm-strip -o libs/pydantic_core/_pydantic_core.so pydantic_core-*/target/aarch64-linux-android/release/lib_pydantic_core.so
python3.14 "$here/wheels.py"
