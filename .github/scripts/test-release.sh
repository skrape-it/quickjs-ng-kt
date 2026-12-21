#!/usr/bin/env bash
# Exercise the real guards and upload state machine without credentials or network access.
set -euo pipefail

mkdir -p build
work=$(mktemp -d "$PWD/build/release-test.XXXXXXXX")
export GITHUB_STEP_SUMMARY="$work/summary" GITHUB_EVENT_PATH="$work/event.json"
export GITHUB_REPOSITORY=skrape-it/quickjs-ng-kt GITHUB_RUN_ATTEMPT=1
GITHUB_SHA=$(git rev-parse HEAD)
RELEASE_VERSION=$(sed -n 's/^version=//p' upstream.properties)-$(sed -n 's/^revision=//p' upstream.properties)
export GITHUB_SHA RELEASE_VERSION REVIEWED_SHA="$GITHUB_SHA"
export CENTRAL_USERNAME=test CENTRAL_PASSWORD=test

cat > "$work/gh" <<'STUB'
#!/usr/bin/env bash
case "$2" in
    */ref/heads/main) echo "${MAIN_SHA:-$GITHUB_SHA}" ;;
    */ref/tags/*) echo "{\"type\":\"${TAG_KIND:-commit}\",\"sha\":\"${TAG_SHA:-$GITHUB_SHA}\"}" ;;
    */tags/*) echo "{\"type\":\"commit\",\"sha\":\"$GITHUB_SHA\"}" ;;
    *) exit 1 ;;
esac
STUB
cat > "$work/curl" <<'STUB'
#!/usr/bin/env bash
id=00000000-0000-0000-0000-000000000001
case "$*" in
    *" https://repo.maven.apache.org/"*) echo "${POM_STATUS:-404}" ;;
    */upload\?publishingType="$EXPECTED_MODE"\&*) echo "$id" ;;
    */status\?id="$id") echo "{\"deploymentId\":\"$id\",\"deploymentState\":\"$STATE\"}" ;;
    *) exit 1 ;;
esac
STUB
chmod +x "$work/gh" "$work/curl"
export PATH="$work:$PATH"

reject() {
    if env "$@" bash .github/scripts/check-release.sh 2>/dev/null; then
        echo "Unexpected release permission for $*" >&2
        exit 1
    fi
}

export GITHUB_EVENT_NAME=workflow_dispatch GITHUB_REF=refs/heads/main
EXPECTED_MODE=USER_MANAGED STATE=VALIDATED bash .github/scripts/deploy-central.sh >/dev/null
grep -q 'publish manually' "$GITHUB_STEP_SUMMARY"
reject REVIEWED_SHA=stale
reject GITHUB_REF=refs/heads/feature
export GITHUB_EVENT_NAME=push GITHUB_REF="refs/tags/$RELEASE_VERSION"
echo "{\"ref\":\"$GITHUB_REF\",\"created\":true,\"deleted\":false,\"forced\":false}" > "$GITHUB_EVENT_PATH"
export EXPECTED_MODE=AUTOMATIC STATE=PUBLISHED
bash .github/scripts/deploy-central.sh >/dev/null
grep -q 'Published quickjs-ng-kt' "$GITHUB_STEP_SUMMARY"
for failure in POM_STATUS=200 POM_STATUS=503 STATE=FAILED; do
    if env "$failure" bash .github/scripts/deploy-central.sh >/dev/null 2>&1; then
        echo "Unexpected deployment success for $failure" >&2
        exit 1
    fi
done
TAG_KIND=tag bash .github/scripts/check-release.sh
reject GITHUB_REPOSITORY=fork/quickjs-ng-kt
reject GITHUB_REF=refs/heads/main
reject GITHUB_REF=refs/tags/1.2.3-999
reject RELEASE_VERSION=1.2.3-999
reject GITHUB_RUN_ATTEMPT=2
reject TAG_SHA=moved
reject MAIN_SHA=moved
echo "{\"ref\":\"$GITHUB_REF\",\"created\":false,\"deleted\":false,\"forced\":true}" > "$GITHUB_EVENT_PATH"
reject GITHUB_EVENT_NAME=push
