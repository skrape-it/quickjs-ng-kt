#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
./gradlew downloadKotlinNativeDistribution
konan=$(cat build/konan.txt)
deps="${KONAN_DATA_DIR:-$HOME/.konan}/dependencies"
echo "fun main() {}" > build/probe.kt
for target in linux_x64 linux_arm64 macos_arm64; do
    case "$target" in
        linux_arm64) sysroot=aarch64-unknown-linux-gnu-gcc-8.3.0-glibc-2.25-kernel-4.9-2 ;;
        linux_x64) sysroot=x86_64-unknown-linux-gnu-gcc-8.3.0-glibc-2.19-kernel-4.9-2 ;;
        macos_arm64) sysroot=llvm-21-aarch64-macos-essentials-97 ;;
    esac
    if [[ ! -d "$deps/$sysroot" ]]; then
        "$konan/bin/konanc" build/probe.kt -target "$target" -o build/probe
    fi
done
./gradlew macosArm64Test publishAllPublicationsToStagingRepository
# Do not publish absolute paths from the workstation or CI checkout in Kotlin IR.
python3 - <<'CHECK_PATHS'
from pathlib import Path
from zipfile import ZipFile

root = str(Path.cwd()).encode()
for archive in Path("build/libs").glob("*-SNAPSHOT.klib"):
    with ZipFile(archive) as klib:
        if any(root in klib.read(name) for name in klib.namelist()):
            raise SystemExit(f"Build path in {archive.name}")
CHECK_PATHS
./gradlew -p consumer runDebugExecutableMacosArm64 linkDebugExecutableLinuxX64 \
    linkDebugExecutableLinuxArm64 sdkMacosArm64 sdkLinuxX64 sdkLinuxArm64
sdk=consumer/build/sdk/macosArm64
echo "globalThis.answer = 42" > consumer/build/answer.js
"$sdk/qjsc" -C -s -N answer_js -o consumer/build/answer.h consumer/build/answer.js
grep -q 'answer_js_size' consumer/build/answer.h
