#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
./gradlew downloadKotlinNativeDistribution
konan=$(cat build/konan.txt)
deps="${KONAN_DATA_DIR:-$HOME/.konan}/dependencies"
echo "fun main() {}" > build/probe.kt
for target in linux_x64 linux_arm64 mingw_x64 macos_arm64; do
    case "$target" in
        linux_arm64) sysroot=aarch64-unknown-linux-gnu-gcc-8.3.0-glibc-2.25-kernel-4.9-2 ;;
        linux_x64) sysroot=x86_64-unknown-linux-gnu-gcc-8.3.0-glibc-2.19-kernel-4.9-2 ;;
        mingw_x64) sysroot=msys2-mingw-w64-x86_64-2 ;;
        macos_arm64) sysroot=llvm-21-aarch64-macos-essentials-97 ;;
    esac
    if [[ ! -d "$deps/$sysroot" ]]; then
        "$konan/bin/konanc" build/probe.kt -target "$target" -o build/probe
    fi
done
./gradlew jvmTest macosArm64Test publishAllPublicationsToStagingRepository
if [[ "${ORG_GRADLE_PROJECT_localCandidate:-}" == true || "${ORG_GRADLE_PROJECT_localRelease:-}" == true ]]; then
    version=$(sed -n 's/^version=//p' upstream.properties)
    revision=$(sed -n 's/^revision=//p' upstream.properties)
    if [[ "${ORG_GRADLE_PROJECT_localRelease:-}" == true ]]; then
        python3 -B verify-candidate.py build/stable "$version-$revision"
    else
        python3 -B verify-candidate.py build/candidate "$version-$revision-rc.1"
    fi
fi
# Reject local checkout paths in the JVM, Android and native artifacts.
python3 - <<'CHECK_PATHS'
from pathlib import Path
from zipfile import ZipFile
from io import BytesIO

root = str(Path.cwd()).encode()

def check_paths(archive):
    with ZipFile(archive) as package:
        if any(root in package.read(name) for name in package.namelist()):
            raise SystemExit(f"Build path in {archive.name}")

aar_file = Path("build/outputs/aar/quickjs-ng-kt.aar")
check_paths(aar_file)
with ZipFile(aar_file) as aar:
    abis = {name.split("/")[1] for name in aar.namelist() if name.endswith("/libquickjs_kt.so")}
    assert abis == {"arm64-v8a", "armeabi-v7a", "x86", "x86_64"}, abis
    with ZipFile(BytesIO(aar.read("classes.jar"))) as classes:
        assert classes.read("META-INF/quickjs-ng-kt/NOTICES.txt") == Path("build/NOTICES.txt").read_bytes()
    assert b"it.skrape.quickjs.Jni" in aar.read("proguard.txt")

for archive in Path("build/libs").glob("*"):
    if archive.suffix in {".jar", ".klib"}:
        check_paths(archive)
for archive in Path("build/distributions").glob("*.zip"):
    check_paths(archive)
CHECK_PATHS
./gradlew -p consumer runJvmConsumer assembleAndroidDeviceTest runDebugExecutableMacosArm64 linkConsumers sdkMacosArm64 sdkLinuxX64 sdkLinuxArm64
sdk=consumer/build/sdk/macosArm64
echo "globalThis.answer = 42" > consumer/build/answer.js
"$sdk/qjsc" -C -s -N answer_js -o consumer/build/answer.h consumer/build/answer.js
grep -q 'answer_js_size' consumer/build/answer.h
