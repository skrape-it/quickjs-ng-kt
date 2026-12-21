#!/usr/bin/env bash
set -euo pipefail

# A manual run can only stage a release. A new matching tag authorizes publication.
bash .github/scripts/check-release.sh
case "$GITHUB_EVENT_NAME" in
    push)
        mode=AUTOMATIC
        pom="https://repo.maven.apache.org/maven2/it/skrape/quickjs-ng-kt/$RELEASE_VERSION/quickjs-ng-kt-$RELEASE_VERSION.pom"
        status=$(curl -sS --max-time 30 --output /dev/null --write-out '%{http_code}' "$pom")
        if [[ "$status" != 404 ]]; then
            echo "Expected an unpublished version, Central returned HTTP $status. Check the release before retrying." >&2
            exit 1
        fi
        ;;
    workflow_dispatch) mode=USER_MANAGED ;;
    *) exit 1 ;;
esac
for value in "$CENTRAL_USERNAME" "$CENTRAL_PASSWORD"; do
    if [[ -z "$value" || "$value" == __SET_SONATYPE_*__ ]]; then
        echo "Set both Central Portal token secrets before staging." >&2
        exit 1
    fi
done

api=https://central.sonatype.com/api/v1/publisher
token=$(printf '%s:%s' "$CENTRAL_USERNAME" "$CENTRAL_PASSWORD" | base64 | tr -d '\r\n')
echo "::add-mask::$token"
central() {
    printf 'Authorization: Bearer %s\n' "$token" |
        curl -fsS --connect-timeout 15 --max-time 150 --header @- "$@"
}

# Never retry an upload automatically. A lost response can still mean Central has a deployment.
bundle="build/central/quickjs-ng-kt-$RELEASE_VERSION-central.zip"
id=$(central --form "bundle=@$bundle;type=application/octet-stream" \
    "$api/upload?publishingType=$mode&name=quickjs-ng-kt-$RELEASE_VERSION-$GITHUB_SHA")
[[ "$id" =~ ^[[:xdigit:]-]{36}$ ]]
echo "Central deployment $id for $RELEASE_VERSION at $GITHUB_SHA." | tee -a "$GITHUB_STEP_SUMMARY"

for _ in {1..120}; do
    status=$(central --request POST "$api/status?id=$id")
    state=$(jq -er --arg id "$id" 'select(.deploymentId == $id) | .deploymentState' <<< "$status")
    case "$mode:$state" in
        USER_MANAGED:VALIDATED)
            echo "Validation passed. Review and publish manually in the Central Portal." >> "$GITHUB_STEP_SUMMARY"
            exit 0 ;;
        AUTOMATIC:PUBLISHED)
            echo "Published quickjs-ng-kt $RELEASE_VERSION to Central." >> "$GITHUB_STEP_SUMMARY"
            exit 0 ;;
        *:PENDING|*:VALIDATING|AUTOMATIC:VALIDATED|AUTOMATIC:PUBLISHING) sleep 10 ;;
        *) echo "Unexpected deployment state $state. Inspect $id in the Central Portal." >&2; exit 1 ;;
    esac
done
echo "Deployment timed out. Check deployment $id before retrying." >&2
exit 1
