#!/usr/bin/env bash
set -euo pipefail
version=$1
sha256=$2
archive="build/upstream/quickjs-$version.tar.gz"
source_dir="build/source/$sha256"
mkdir -p build/upstream "$source_dir"
if [[ ! -s "$archive" ]]; then
    curl -fsSL --retry 3 --proto '=https' --proto-redir '=https' \
        "https://codeload.github.com/quickjs-ng/quickjs/tar.gz/refs/tags/v$version" -o "$archive.part"
    echo "$sha256  $archive.part" | shasum -a 256 -c -
    mv "$archive.part" "$archive"
fi
echo "$sha256  $archive" | shasum -a 256 -c -
tar -xf "$archive" -C "$source_dir" --strip-components=1
diff -b QUICKJS-LICENSE "$source_dir/LICENSE"
cat LICENSE > build/NOTICES.txt
printf '\nQuickJS-NG %s\n\n' "$version" >> build/NOTICES.txt
python3 native/notices.py "$source_dir" >> build/NOTICES.txt
