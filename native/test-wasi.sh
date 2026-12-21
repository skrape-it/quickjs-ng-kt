#!/usr/bin/env bash
set -euo pipefail
exec "$WASMTIME" --preload "quickjs=$QUICKJS_REACTOR" "$@"
