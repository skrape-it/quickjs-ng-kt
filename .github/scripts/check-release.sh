#!/usr/bin/env bash
set -euo pipefail

version=$(sed -n 's/^version=//p' upstream.properties)
revision=$(sed -n 's/^revision=//p' upstream.properties)
if [[ ! "$RELEASE_VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+-[0-9]+$ || "$RELEASE_VERSION" != "$version-$revision" ||
      "$GITHUB_REF" != refs/heads/main || "$REVIEWED_SHA" != "$GITHUB_SHA" ||
      "$GITHUB_SHA" != "$(git rev-parse HEAD)" ]]; then
    echo "Expected quickjs-ng-kt $version-$revision and the full SHA checked out on main." >&2
    exit 1
fi
head=$(gh api "repos/$GITHUB_REPOSITORY/git/ref/heads/main" --jq .object.sha)
if [[ "$head" != "$GITHUB_SHA" ]]; then
    echo "The branch advanced. Review the new main commit before dispatching." >&2
    exit 1
fi
