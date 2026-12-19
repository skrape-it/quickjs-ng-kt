#!/usr/bin/env bash
set -euo pipefail
source_dir=$1
deps="${KONAN_DATA_DIR:-$HOME/.konan}/dependencies"
tools="$deps/llvm-21-aarch64-macos-essentials-97/bin"
compile() {
    local target=$1 dir="build/sdk/$1"
    shift
    mkdir -p "$dir"
    cp "$source_dir/quickjs.h" build/NOTICES.txt QUICKJS-LICENSE "$dir/"
    local objects=()
    for module in quickjs libregexp libunicode dtoa; do
        "$@" -O3 -std=gnu11 -fPIC -c "$source_dir/$module.c" -o "$dir/$module.o"
        objects+=("$dir/$module.o")
    done
    "$tools/llvm-ar" rcs "$dir/libquickjs.a" "${objects[@]}"
    "$@" -O2 -std=gnu11 -fPIC -I"$source_dir" -c native/quickjs_kt.c -o "$dir/quickjs_kt.o"
    "$tools/llvm-ar" rcs "$dir/libquickjs_kt.a" "$dir/quickjs_kt.o"
    if [[ "$target" == macosArm64 ]]; then
        "$@" -O2 -std=gnu11 "$source_dir"/{qjsc,quickjs-libc}.c "$dir/libquickjs.a" -o "$dir/qjsc"
    fi
}
linux() {
    local triple="$2-unknown-linux-gnu"
    local sysroot="$deps/$triple-gcc-8.3.0-glibc-$3-kernel-4.9-2/$triple/sysroot"
    test -d "$sysroot" || { echo "Missing Kotlin/Native sysroot $sysroot" >&2; exit 1; }
    compile "$1" "$tools/clang" --target="$triple" --sysroot="$sysroot"
}
apple() {
    compile "$1" xcrun --sdk "$2" clang -isysroot "$(xcrun --sdk "$2" --show-sdk-path)" -target "$3"
}
windows() {
    local sysroot="$deps/msys2-mingw-w64-x86_64-2/x86_64-w64-mingw32"
    compile mingwX64 "$tools/clang" --target=x86_64-w64-windows-gnu --sysroot="$sysroot" -D_WIN32_WINNT=0x0601 -DWIN32_LEAN_AND_MEAN
}
# Limit peak compiler memory on the macOS publishing runner.
batch() {
    local pid failed=0
    for pid in "$@"; do wait "$pid" || failed=1; done
    return "$failed"
}

compile macosArm64 xcrun clang -isysroot "$(xcrun --sdk macosx --show-sdk-path)" -mmacosx-version-min=14.0 &
mac=$!
linux linuxX64 x86_64 2.19 &
x64=$!
linux linuxArm64 aarch64 2.25 &
batch "$mac" "$x64" "$!"

apple iosArm64 iphoneos arm64-apple-ios15.0 &
device=$!
apple iosSimulatorArm64 iphonesimulator arm64-apple-ios15.0-simulator &
simulator=$!
apple iosX64 iphonesimulator x86_64-apple-ios15.0-simulator &
batch "$device" "$simulator" "$!"

apple tvosArm64 appletvos arm64-apple-tvos15.0 &
device=$!
apple tvosSimulatorArm64 appletvsimulator arm64-apple-tvos15.0-simulator &
simulator=$!
windows &
batch "$device" "$simulator" "$!"

apple watchosArm64 watchos arm64_32-apple-watchos8.0 &
device=$!
apple watchosDeviceArm64 watchos arm64-apple-watchos8.0 &
device64=$!
apple watchosSimulatorArm64 watchsimulator arm64-apple-watchos8.0-simulator &
batch "$device" "$device64" "$!"
