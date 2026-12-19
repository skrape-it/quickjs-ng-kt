#!/usr/bin/env bash
# Exercise the published SDKs against a pinned, disposable copy of the real DOM worker.
set -euo pipefail
root=$(cd "$(dirname "$0")" && pwd)
source_dir=${1:?Pass a local skrape.it Git checkout containing the pinned revision}
revision=f7fd7793cdd47e58aa9793ec45bf862899225104
git -C "$source_dir" cat-file -e "$revision^{commit}"
bash "$root/verify.sh"
export QUICKJS_SDK="$root/consumer/build/sdk"
work=$(mktemp -d "$root/build/browser.XXXXXXXX")
git -C "$source_dir" archive "$revision" | tar -xf - -C "$work"
cd "$work"
patch -p1 -F 0 < "$root/verification/worker.patch"
bash browser/dom/worker/build.sh
./gradlew :browser:dom:verifyWorkers :browser:dom:jvmTest -PdomTests=true --rerun
worker=browser/dom/worker/build
test ! -e "$worker/ng"
notices="$worker/bundle/it/skrape/dom/NATIVE-NOTICES.txt"
grep -q 'UNICODE LICENSE V3' "$notices"
grep -q 'Kotlin/Native · LICENSE.txt' "$notices"
echo "Verified browser worker and JVM consumer in $work"
