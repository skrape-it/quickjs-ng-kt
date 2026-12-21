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
./gradlew jvmTest macosArm64Test jsNodeTest wasmJsNodeTest wasmWasiWasmtimeTest publishAllPublicationsToStagingRepository
version=$(sed -n 's/^version=//p' upstream.properties)
revision=$(sed -n 's/^revision=//p' upstream.properties)
repository=build/maven
release="$version-$revision-SNAPSHOT"
if [[ "${ORG_GRADLE_PROJECT_localRelease:-}" == true ]]; then
    repository=build/stable
    release="$version-$revision"
elif [[ "${ORG_GRADLE_PROJECT_localCandidate:-}" == true ]]; then
    repository=build/candidate
    release="$version-$revision-rc.1"
fi
if [[ "$repository" != build/maven ]]; then
    python3 -B verify-candidate.py "$repository" "$release"
fi
# Check the actual Maven payloads, even when other versions remain in build/libs.
python3 - "$repository" "$release" <<'CHECK_PATHS'
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from zipfile import ZipFile
from io import BytesIO

root = str(Path.cwd()).encode()

def check_paths(archive):
    with ZipFile(archive) as package:
        if any(root in package.read(name) for name in package.namelist()):
            raise SystemExit(f"Build path in {archive.name}")

repository, version = sys.argv[1:]
archives = []
for directory in Path(repository).glob(f"it/skrape/quickjs-ng-kt*/{version}"):
    resolved = version
    if version.endswith("-SNAPSHOT"):
        metadata = ET.parse(directory / "maven-metadata.xml")
        resolved = metadata.findtext("versioning/snapshotVersions/snapshotVersion/value")
    archives.extend(directory.glob(f"{directory.parent.name}-{resolved}*"))
for archive in archives:
    if archive.suffix in {".jar", ".klib", ".aar", ".zip"}:
        check_paths(archive)

aar_file, = (archive for archive in archives if archive.suffix == ".aar")
with ZipFile(aar_file) as aar:
    abis = {name.split("/")[1] for name in aar.namelist() if name.endswith("/libquickjs_kt.so")}
    assert abis == {"arm64-v8a", "armeabi-v7a", "x86", "x86_64"}, abis
    with ZipFile(BytesIO(aar.read("classes.jar"))) as classes:
        assert classes.read("META-INF/quickjs-ng-kt/NOTICES.txt") == Path("build/NOTICES.txt").read_bytes()
    assert b"it.skrape.quickjs.Jni" in aar.read("proguard.txt")
CHECK_PATHS
bash verify-consumer.sh
