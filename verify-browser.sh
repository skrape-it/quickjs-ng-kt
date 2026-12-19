#!/usr/bin/env bash
# Exercise the published SDKs against a pinned, disposable copy of the real DOM worker.
set -euo pipefail
root=$(cd "$(dirname "$0")" && pwd)
source_dir=${1:?Pass a local skrape.it Git checkout containing the pinned revision}
revision=5ce2a4940aae9c1b2c0ddd6e1a3522ab564df680
git -C "$source_dir" cat-file -e "$revision^{commit}"
bash "$root/verify.sh"
export ORG_GRADLE_PROJECT_quickJsRepository="$root/build/maven"
work=$(mktemp -d "$root/build/browser.XXXXXXXX")
git -C "$source_dir" archive "$revision" | tar -xf - -C "$work"
cd "$work"
# Only redirect the disposable checkout to the local wrapper revision. Leave every SDK digest intact.
python3 - "$root/upstream.properties" <<'PYTHON'
from pathlib import Path
import sys

pin = dict(line.split("=", 1) for line in Path(sys.argv[1]).read_text().splitlines() if "=" in line)
build = Path("browser/dom/worker/build.gradle.kts")
source = build.read_text()
old = "it.skrape:quickjs-ng-kt:0.18.0-1-SNAPSHOT"
if source.count(old) != 1:
    raise SystemExit("Review the pinned browser dependency")
build.write_text(source.replace(old, f"it.skrape:quickjs-ng-kt:{pin['version']}-{pin['revision']}-SNAPSHOT"))
PYTHON
bash browser/dom/worker/build.sh
./gradlew :browser:dom:verifyWorkers :browser:dom:jvmTest -PdomTests=true --rerun
worker=browser/dom/worker/build
test ! -e "$worker/ng"
notices="$worker/bundle/it/skrape/dom/NATIVE-NOTICES.txt"
grep -q 'UNICODE LICENSE V3' "$notices"
grep -q 'Kotlin/Native · LICENSE.txt' "$notices"
echo "Verified browser worker and JVM consumer in $work"
