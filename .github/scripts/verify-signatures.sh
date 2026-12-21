#!/usr/bin/env bash
set -euo pipefail

if [[ ! "${SIGNER:-}" =~ ^[[:xdigit:]]{40}$ ]]; then
    echo "Set SIGNING_KEY_FINGERPRINT to the primary public key fingerprint." >&2
    exit 1
fi

work=$(mktemp -d "$RUNNER_TEMP/verify.XXXXXXXX")
export GNUPGHOME="$work"
key="$work/signer.asc"
curl -fsS --max-time 30 "https://keyserver.ubuntu.com/pks/lookup?op=get&search=0x$SIGNER" -o "$key" ||
    curl -fsS --max-time 30 "https://keys.openpgp.org/vks/v1/by-fingerprint/$SIGNER" -o "$key"
gpg --batch --quiet --import "$key"

bundle="build/central/quickjs-ng-kt-$RELEASE_VERSION-central.zip"
unzip -q "$bundle" -d "$work"
for file in "$work"/it/skrape/*/"$RELEASE_VERSION"/*; do
    case "$file" in *.asc|*.md5|*.sha1) continue ;; esac
    if ! gpg --batch --quiet --assert-signer "$SIGNER" --verify "$file.asc" "$file" 2> "$work/verify.log"; then
        cat "$work/verify.log" >&2
        exit 1
    fi
done
echo "Verified release signatures against $SIGNER." >> "$GITHUB_STEP_SUMMARY"
shasum -a 256 "$bundle" >> "$GITHUB_STEP_SUMMARY"
