#!/usr/bin/env bash
set -euo pipefail

fail() { echo "$*" >&2; exit 1; }

version=$(sed -n 's/^version=//p' upstream.properties)
revision=$(sed -n 's/^revision=//p' upstream.properties)
[[ "$GITHUB_REPOSITORY" == skrape-it/quickjs-ng-kt &&
   "$RELEASE_VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+-[0-9]+$ &&
   "$RELEASE_VERSION" == "$version-$revision" &&
   "$GITHUB_SHA" == "$(git rev-parse HEAD)" ]] || fail "Expected quickjs-ng-kt $version-$revision at the checked out commit."

repo="repos/$GITHUB_REPOSITORY/git"
case "$GITHUB_EVENT_NAME:$GITHUB_REF" in
    workflow_dispatch:refs/heads/main)
        [[ "$REVIEWED_SHA" == "$GITHUB_SHA" ]] || fail "Expected the full reviewed main SHA."
        ;;
    "push:refs/tags/$RELEASE_VERSION")
        [[ "$GITHUB_RUN_ATTEMPT" == 1 ]] || fail "Do not repeat a release upload. Inspect Central and use the manual workflow."
        jq -e --arg ref "$GITHUB_REF" '.ref == $ref and .created == true and .deleted == false and .forced == false' \
            "$GITHUB_EVENT_PATH" >/dev/null || fail "Only a new tag can publish."
        object=$(gh api "$repo/ref/tags/$RELEASE_VERSION" --jq .object)
        if [[ $(jq -r .type <<< "$object") == tag ]]; then
            object=$(gh api "$repo/tags/$(jq -er .sha <<< "$object")" --jq .object)
        fi
        jq -e --arg sha "$GITHUB_SHA" '.type == "commit" and .sha == $sha' <<< "$object" >/dev/null ||
            fail "Tag no longer points at the reviewed commit."
        ;;
    *) fail "Expected a new release tag or a manual run on main." ;;
esac
head=$(gh api "$repo/ref/heads/main" --jq .object.sha)
[[ "$head" == "$GITHUB_SHA" ]] || fail "The release must point at the current main commit."
