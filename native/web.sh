#!/usr/bin/env bash
# Build one QuickJS reactor for Kotlin/JS, Kotlin/WasmJS and Kotlin/WasmWASI.
set -euo pipefail
src=$1
out=build/web
mkdir -p "$out/generated"
sdk=${WASI_SDK_PATH:-build/wasi-sdk-35}
if [[ -z "${WASI_SDK_PATH:-}" && ! -x "$sdk/bin/clang" ]]; then
    url=https://github.com/WebAssembly/wasi-sdk/releases/download/wasi-sdk-35/wasi-sdk-35.0-arm64-macos.tar.gz
    curl -fsSL --retry 3 "$url" -o "$out/wasi.tar.gz"
    echo "257b6c4cf1fa06006418c59e7c53a5ccf7d7020a8f18698ddef5550c17db3109  $out/wasi.tar.gz" | shasum -a 256 -c -
    mkdir -p "$sdk"
    tar -xzf "$out/wasi.tar.gz" --strip-components=1 -C "$sdk"
fi
grep -qx 'wasi-libc: 1b72a152edb3' "$sdk/VERSION"
grep -qx 'llvm: 5b10d2d74929' "$sdk/VERSION"
"$sdk/bin/clang" -Os -flto -DNDEBUG -std=gnu11 -I"$src" \
    -D_WASI_EMULATED_PROCESS_CLOCKS -D_WASI_EMULATED_SIGNAL -mexec-model=reactor \
    -Wl,-z,stack-size=2097152 -Wl,--strip-all \
    -Wl,--export={malloc,free,qkt_open,qkt_close,qkt_eval,qkt_result,qkt_size,qkt_version,strlen,qkt_read,qkt_write} \
    "$src"/{quickjs,libregexp,libunicode,dtoa}.c native/quickjs_kt.c native/wasi.c \
    -lwasi-emulated-process-clocks -lwasi-emulated-signal -o "$out/quickjs.wasm"
{
    printf 'package it.skrape.quickjs\n\ninternal fun quickJsBinary(): String = "'
    base64 < "$out/quickjs.wasm" | tr -d '\r\n'
    printf '"\n'
} > "$out/generated/QuickJsBinary.kt"
