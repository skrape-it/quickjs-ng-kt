#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
./gradlew -p consumer "$@" runJvmConsumer jsNodeProductionRun wasmJsNodeProductionRun wasmWasiWasmtimeProductionRun \
    assembleAndroidDeviceTest runDebugExecutableMacosArm64 linkConsumers \
    sdkMacosArm64 sdkLinuxX64 sdkLinuxArm64
sdk=consumer/build/sdk/macosArm64
echo "globalThis.answer = 42" > consumer/build/answer.js
"$sdk/qjsc" -C -s -N answer_js -o consumer/build/answer.h consumer/build/answer.js
grep -q 'answer_js_size' consumer/build/answer.h
