#!/usr/bin/env bash
# Exercise the published SDKs against a pinned, disposable copy of the real DOM worker.
set -euo pipefail
root=$(cd "$(dirname "$0")" && pwd)
source_dir=${1:?Pass a local skrape.it Git checkout containing the pinned revision}
revision=b97a8a7d0be155568b63216d8e57a5a499ac2d71
git -C "$source_dir" cat-file -e "$revision^{commit}"
bash "$root/verify.sh"
export ORG_GRADLE_PROJECT_quickJsRepository="$root/build/maven"
work=$(mktemp -d "$root/build/browser.XXXXXXXX")
git -C "$source_dir" archive "$revision" | tar -xf - -C "$work"
cd "$work"
python3 "$root/verification/worker-patch.py" > "$root/build/worker.patch"
patch -p1 -F 0 < "$root/build/worker.patch"
bash browser/dom/worker/build.sh
./gradlew :browser:dom:verifyWorkers :browser:dom:jvmTest -PdomTests=true --rerun
worker=browser/dom/worker/build
test ! -e "$worker/ng"
notices="$worker/bundle/it/skrape/dom/NATIVE-NOTICES.txt"
grep -q 'UNICODE LICENSE V3' "$notices"
grep -q 'Kotlin/Native · LICENSE.txt' "$notices"
echo "Verified browser worker and JVM consumer in $work"
