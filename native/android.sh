#!/usr/bin/env bash
# Build the four Android JNI libraries with the NDK's own headers and sysroot.
set -euo pipefail
ndk=$1
src=$2
out=$3
tools="$ndk/toolchains/llvm/prebuilt/darwin-x86_64/bin"
test -x "$tools/clang" || { echo "Set ANDROID_NDK_HOME to the NDK r30 directory" >&2; exit 1; }
compile() {
    local abi="$1" triple="$2"
    mkdir -p "$out/$abi"
    "$tools/clang" --target="${triple}26" -O3 -std=gnu11 -fPIC -shared -fvisibility=hidden \
        -I"$src" "$src"/{quickjs,libregexp,libunicode,dtoa}.c native/{quickjs_kt,jni}.c \
        -Wl,-z,defs,-z,max-page-size=16384,-s -lm -latomic -o "$out/$abi/libquickjs_kt.so"
}
compile arm64-v8a aarch64-linux-android
compile armeabi-v7a armv7a-linux-androideabi
compile x86_64 x86_64-linux-android
compile x86 i686-linux-android
