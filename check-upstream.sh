#!/usr/bin/env bash
# Report drift. Never update a checksum, fetch executable code or publish a release.
set -euo pipefail
cd "$(dirname "$0")"
pinned="$(sed -n 's/^version=//p' upstream.properties)"
latest="${1:-$(curl -fsSL --retry 2 --max-time 20 https://api.github.com/repos/quickjs-ng/quickjs/releases/latest |
    python3 -c 'import json,sys; print(json.load(sys.stdin)["tag_name"])')}"
[[ "$latest" =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "Invalid release tag" >&2; exit 2; }
if [[ "$latest" != "v$pinned" ]]; then
    echo "::error::QuickJS-NG upstream is $latest. Review the pinned v$pinned and its checksum."
    exit 1
fi
echo "QuickJS-NG $latest matches the reviewed pin."
