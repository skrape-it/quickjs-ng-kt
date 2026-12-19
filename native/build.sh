#!/usr/bin/env bash
# The publisher builds all three targets on Apple Silicon using Kotlin/Native's sysroots.
set -euo pipefail
version=$1
sha256=$2
archive="build/upstream/quickjs-$version.tar.gz"
source_dir="build/source/$sha256"
mkdir -p build/upstream "$source_dir"
if [[ ! -s "$archive" ]]; then
    curl -fsSL --retry 3 --proto '=https' --proto-redir '=https' \
        "https://codeload.github.com/quickjs-ng/quickjs/tar.gz/refs/tags/v$version" -o "$archive.part"
    echo "$sha256  $archive.part" | shasum -a 256 -c -
    mv "$archive.part" "$archive"
fi
echo "$sha256  $archive" | shasum -a 256 -c -
tar -xf "$archive" -C "$source_dir" --strip-components=1
diff -b QUICKJS-LICENSE "$source_dir/LICENSE"
cat LICENSE > build/NOTICES.txt
printf '\nQuickJS-NG %s\n\n' "$version" >> build/NOTICES.txt
python3 native/notices.py "$source_dir" >> build/NOTICES.txt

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
compile macosArm64 xcrun clang -isysroot "$(xcrun --sdk macosx --show-sdk-path)" -mmacosx-version-min=14.0 &
mac=$!
linux linuxX64 x86_64 2.19 &
x64=$!
linux linuxArm64 aarch64 2.25
wait "$mac"
wait "$x64"
