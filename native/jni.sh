#!/usr/bin/env bash
# Build the JVM adapter with the same headers and static libraries as Kotlin/Native.
set -euo pipefail
deps="${KONAN_DATA_DIR:-$HOME/.konan}/dependencies"
tools="$deps/llvm-21-aarch64-macos-essentials-97/bin"
jdk="${1:-${JAVA_HOME:?Set JAVA_HOME to JDK 25}}/include"
out="build/jni/it/skrape/quickjs"
mkdir -p "$out"
cp build/NOTICES.txt "$out/"
link() {
    local target=$1 filename=$2
    shift 2
    mkdir -p "$out/$target"
    "$@" -O2 -I"$jdk" -I"$jdk/darwin" native/jni.c "build/sdk/$target/libquickjs_kt.a" \
        "build/sdk/$target/libquickjs.a" -o "$out/$target/$filename"
}

link macosArm64 libquickjs_kt.dylib xcrun clang -isysroot "$(xcrun --sdk macosx --show-sdk-path)" \
    -dynamiclib -mmacosx-version-min=14.0 -Wl,-exported_symbol,'_Java_it_skrape_quickjs_Jni_*'
linux() {
    local triple="$2-unknown-linux-gnu"
    local gcc="$deps/$triple-gcc-8.3.0-glibc-$3-kernel-4.9-2"
    link "$1" libquickjs_kt.so "$tools/clang" -fuse-ld=lld --target="$triple" \
        --gcc-toolchain="$gcc" --sysroot="$gcc/$triple/sysroot" -shared -fPIC -pthread -lm \
        -Wl,-z,defs,--exclude-libs,ALL,-s
}
linux linuxX64 x86_64 2.19
linux linuxArm64 aarch64 2.25
mingw="$deps/msys2-mingw-w64-x86_64-2"
link mingwX64 quickjs_kt.dll "$tools/clang" -fuse-ld=lld --target=x86_64-w64-windows-gnu \
    --sysroot="$mingw/x86_64-w64-mingw32" -L"$mingw/lib/gcc/x86_64-w64-mingw32/9.2.0" \
    -shared -static -s -DJNIEXPORT='__declspec(dllexport)'
