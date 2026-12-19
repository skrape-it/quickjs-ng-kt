#!/usr/bin/env bash
# Exercise the published SDKs against a pinned, disposable copy of the real DOM worker.
set -euo pipefail
root=$(cd "$(dirname "$0")" && pwd)
source_dir=${1:?Pass a local skrape.it Git checkout containing the pinned revision}
revision=11c5795c84d4ec9343434d09c567104fe46eb61b
git -C "$source_dir" cat-file -e "$revision^{commit}"
bash "$root/verify.sh"
export ORG_GRADLE_PROJECT_quickJsRepository="$root/build/maven"
work=$(mktemp -d "$root/build/browser.XXXXXXXX")
git -C "$source_dir" archive "$revision" | tar -xf - -C "$work"
cd "$work"
bash browser/dom/worker/build.sh
./gradlew :browser:dom:verifyWorkers :browser:dom:jvmTest -PdomTests=true --rerun
worker=browser/dom/worker/build
test ! -e "$worker/ng"
notices="$worker/bundle/it/skrape/dom/NATIVE-NOTICES.txt"
grep -q 'UNICODE LICENSE V3' "$notices"
grep -q 'Kotlin/Native · LICENSE.txt' "$notices"
echo "Verified browser worker and JVM consumer in $work"
