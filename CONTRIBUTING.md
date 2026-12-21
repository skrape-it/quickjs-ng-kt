# Contributing to quickjs-ng-kt

To use the published library in an app, follow the [Gradle setup](README.md#add-the-gradle-dependency).
For changes to the wrapper, start with the [shared API](src/commonMain/kotlin/it/skrape/quickjs/QuickJs.kt)
and its [cross-platform tests](src/commonTest/kotlin/QuickJsTest.kt).

[Build and test](#build-and-verification) · [QuickJS-NG updates](#updating-quickjs-ng) · [Browser SDKs](#browser-build-tools) · [domBrowser integration](#exercise-the-dom-browser) · [Releases](#releases) · [Snapshots](#snapshots)

## Build and verification

Run Gradle with JDK 25 from the repository root. The build logic lives in
[buildSrc](buildSrc/src/main/kotlin/tooling). To test the release guards without
publishing credentials, run `./gradlew -p buildSrc test`.

### Reproduce the local Maven test

The full build uses the following toolchain.

- Apple Silicon with macOS 14+ and full Xcode including the iOS, tvOS and watchOS SDKs.
- JDKs 25 and 17, Python 3 and Kotlin 2.5.0.
- Android SDK with platform 37.0, build-tools 36.0.0 and NDK r30 (30.0.16248370).
  Set `ANDROID_HOME` to the SDK and `ANDROID_NDK_HOME` if you use a standalone NDK.

Building only the Android AAR skips the desktop toolchains.

Run `./gradlew verify` to provision the Kotlin/Native sysroots, build the
artifacts, run macOS, JVM, Node.js and Wasmtime tests and stage into `build/maven`. The
independent [consumer](consumer) links all twelve native executables, runs
macOS, JVM, JS, WasmJS and WASI, builds the Android test APK, resolves the
four SDK archives and compiles a script with the distributed host tool. No credentials are needed.
To run additional tests with a matching Apple simulator or Android device, use
`./gradlew iosSimulatorArm64Test` or `./gradlew -p consumer connectedAndroidDeviceTest`.

### Try a local snapshot

The [consumer](consumer/build.gradle.kts) resolves the local snapshot from
`build/maven` by default. After `./gradlew verify`, run
`./gradlew -p consumer runJvmConsumer` to try the [sample](consumer/src/commonMain/kotlin/Main.kt).
Use `-PcentralRelease=true` to try the stable release from Maven Central instead.

### Check platform builds

The [supported targets](README.md#supported-targets) include all twelve
[active Kotlin/Native targets](https://kotlinlang.org/docs/native-target-support.html)
for Kotlin 2.5. Linking verifies the build. Test the runtime on the target
device or OS, especially Windows, tvOS and watchOS. Android uses an AAR across
four ABIs. The deprecated `androidNative*` targets are separate NDK targets.

**Web.** The build downloads the pinned WASI SDK 35 for Apple Silicon and verifies its
SHA-256 before extraction. Set `WASI_SDK_PATH` to an existing matching SDK to
reuse it. The web variants carry [additional notices](native/web-NOTICES.txt)
in their `notices@txt` classifier.
Test with Node.js 24 and a Chromium-based browser. Both web targets instantiate
QuickJS lazily, once per JS worker. Each call to `openQuickJs()` gets its own
runtime. The host provides clocks and random bytes.

**WASI.** The [consumer](consumer/build.gradle.kts) uses Wasmtime 49.0.1.
The application and the [QuickJS module](README.md#run-with-wasi) have separate
linear memories. The wrapper transfers UTF-8 data in eight-byte chunks. The
host must support both modules. Run the common tests with
`./gradlew wasmWasiWasmtimeTest`. After the
[stable rehearsal](#rehearse-a-stable-release-locally), test the staged pair
with `./gradlew -p consumer -PlocalRelease=true wasmWasiWasmtimeProductionRun`.

## Updating QuickJS-NG

The [upstream workflow](https://github.com/skrape-it/quickjs-ng-kt/actions/workflows/upstream.yml)
checks the [latest stable release](https://github.com/quickjs-ng/quickjs/releases/latest)
daily at 06:17 UTC. Use **Run workflow** on `main` to check now. Select
**rehearse** to rebuild the current version, compare all five checksums and
run the same tests without creating a branch or PR. For a local comparison
only, run `./gradlew checkUpstream`. It fails if the versions differ.

1. A Linux job compares the release tag with [upstream.properties](upstream.properties).
   It stops when the version matches and rejects downgrades and malformed tags.
   For a new release it computes the source archive's SHA-256 and starts the
   wrapper at revision `1`. A PR already opened for this version, including a
   closed one, skips the macOS build. Reopen a closed PR to resume review.
2. A read-only macOS job downloads the source independently, checks the digest
   and license, and builds the three native SDKs and the WASI module. It
   regenerates [sdk.sha256](sdk.sha256) from the candidate ZIPs, then tests
   the stable build and independent KMP consumer against those checksums.
3. Only after the checks pass, a separate job creates a draft PR from
   `feat/quickjs-ng-X.Y.Z` with the release notes, checksums and test run.
   The job starts from a fresh checkout, validates the manifest and commits
   only `upstream.properties` and `sdk.sha256`. It never force-pushes.

**Review and release are separate.** Review the upstream diff, source archive,
license headers and Unicode notices. A generated checksum records the downloaded
bytes and does not establish their provenance. Check the linked test run, mark
the draft ready and merge after review. Merging updates the source pins only.
When ready, [publish a release tag](#publish-a-release-tag) manually. The update
workflow has no publishing credentials and never creates tags or merges PRs.

### Reproducing an update

If a build fails before a PR is created, open the failed job's log. Check
the source tag and archive digest from the comparison job and set `version`,
`revision` and `sha256` in `upstream.properties` on a working branch. Resolve
any license or build changes before regenerating the SDK pins.

```sh
./gradlew -p buildSrc test
./gradlew -PlocalCandidate=true refreshSdkChecksums
./gradlew -PlocalRelease=true verify
```

Inspect the diff before committing. Normal verification only reads the pins.
The [domBrowser integration](#exercise-the-dom-browser) is a separate check
against a reviewed skrape.it revision. Coordinate its three SDK digests,
rebuild the worker and bytecode, and test the browser before adopting the
published wrapper in skrape.it.

The [workflow](.github/workflows/upstream.yml) uses the repository's
`GITHUB_TOKEN` to open PRs. Keep PR creation enabled in the repository's
Actions settings and set the repository variable `UPSTREAM_COMMIT_EMAIL` to
the maintainer's Git email. Only the PR job requests write access.

## Browser build tools

Resolve `it.skrape:quickjs-ng-kt:0.18.0-3:macosArm64@zip` on the build host.
The `linuxX64` and `linuxArm64` classifiers carry the respective target builds.
Each ZIP includes `quickjs.h`, `libquickjs.a`, the MIT license and supplemental
notices including Unicode v3. The macOS ZIP includes `qjsc`. Give the unpacked
compiler execute permissions, as in the consumer. Only use matching trusted
build output for bytecode. The consumer must carry the supplied notices forward.
The supplemental `notices@txt` classifier is also published for KLIB consumers.

## Exercise the DOM browser

On the [build host](#reproduce-the-local-maven-test), install the browser build
prerequisites, including Node and npm. Use a local skrape.it Git checkout that contains the
[reviewed browser revision](https://github.com/skrapeit/skrape.it/commit/130189a802936a383c926a27ab07d82afac5a155).

```sh
./gradlew -PlocalCandidate=true verifyBrowser -PbrowserCheckout=../skrape.it
```

This first tests the wrapper and stages the release candidate
`it.skrape:quickjs-ng-kt:0.18.0-3-rc.1` under `build/candidate`. The independent
consumer resolves only releases from this local repository. Both builds reject
combining `-PlocalCandidate=true` with `-PcentralSnapshot=true`.
It then exports the pinned browser revision into a new directory under `build/`.
The browser's own Gradle build resolves the three ZIPs from staging through
`ORG_GRADLE_PROJECT_quickJsRepository`. It checks their SHA-256 digests against
the committed pins before extracting the native code. Only the dependency
version and the snapshot filter in that temporary export change. The
original source checkout and its committed archive digests are untouched.

Before running the local consumer, the rehearsal checks all 18 publications
against their Gradle metadata. It requires the complete artifact list, all
four checksum sidecars per file and the matching SHA-256 digests. The four
SDKs must also match [the reviewed manifest](sdk.sha256) in Git. Cleaning
the build directory cannot reset this check. Review new SDK hashes together
with the worker pins under a new candidate version. For a repeat check on an
existing staging directory, run `./gradlew -PlocalCandidate=true auditRelease`.

The check rebuilds the embedded scripts and all three workers, runs the host
worker and DOM JVM tests, then checks the bundle and its license notices.
It never runs Linux executables or publishes any browser binaries. If the
local build produces different archives, review the toolchain and the inputs
before updating the version and hashes in the browser. Pin the reviewed
browser commit in [Verification.kt](buildSrc/src/main/kotlin/tooling/Verification.kt)
and update the link above in the same change.

## Releases

The wrapper version combines the [upstream version](#updating-quickjs-ng) and
a wrapper revision. For wrapper-only releases, increment the revision while
keeping the engine version and source digest unchanged.

### QuickJS-NG 0.18.0 release history

| Wrapper | Release path | Variants |
| --- | --- | --- |
| `0.18.0-1-SNAPSHOT` | Sonatype snapshots | macOS ARM64, Linux ARM64 and x64, with matching SDKs used in [PR #357](https://github.com/skrapeit/skrape.it/pull/357) |
| `0.18.0-2` | [Manual Central validation](https://github.com/skrape-it/quickjs-ng-kt/actions/runs/50771834310) | Twelve Kotlin/Native targets, JVM, Android and three browser SDKs |
| `0.18.0-3` | [Tag release](#publish-a-release-tag) | All of the above plus Kotlin/JS, Kotlin/WasmJS and Kotlin/WasmWASI |

### Rehearse a stable release locally

Run `./gradlew -PlocalRelease=true verify` to stage
`it.skrape:quickjs-ng-kt:0.18.0-3` in `build/stable`. This checks the same
SDK pins as the candidate, tests the consumer and leaves the staging tree
unsigned. The root Javadoc JAR carries the [API guide](API.md) once. Each target's
[required Javadoc JAR](https://central.sonatype.org/publish/requirements/) points
to that version of the guide. Source archives for the root and Wasm-based targets
carry the generator and pinned C build inputs. In an extracted sources JAR, compile the generator with
`kotlinc tooling/*.kt -d generator.jar` and run `kotlin -classpath generator.jar tooling.WebEngineKt`
to regenerate `build/web/generated/QuickJsBinary.kt`. The audit rejects embedded engine
binaries in source archives and repeated copies of the guide.
Candidate, stable and remote snapshot modes are mutually exclusive.
To include the pinned domBrowser build, run
`./gradlew -PlocalRelease=true verifyBrowser -PbrowserCheckout=../skrape.it`
instead.

To produce an offline [Central bundle](https://central.sonatype.org/publish/publish-portal-upload/),
supply an ASCII-armored private key and its passphrase through the environment
variables `ORG_GRADLE_PROJECT_signingInMemoryKey` and
`ORG_GRADLE_PROJECT_signingInMemoryKeyPassword`. Set
`ORG_GRADLE_PROJECT_signingInMemoryKeyId` when selecting a signing subkey.

```sh
./gradlew --offline --no-daemon -PlocalRelease=true centralBundle
```

This audits the staged artifacts again, signs a copy in `build/signed` and
writes a ZIP under `build/central`. Revision 3 has 134 payloads (about 15.85 MB)
in 18 publications. The ZIP contains 536 files including
MD5, SHA-1 and a detached signature for each payload. The staging tree also
keeps SHA-256 and SHA-512. Repository metadata stays outside the ZIP.

### Publish a release tag

**Pushing a new tag such as `0.18.0-3` publishes all variants and sources to
Maven Central automatically.** Use the exact
`<upstream version>-<wrapper revision>` from `upstream.properties` with
no `v` prefix. Only tag a reviewed commit at the tip of `main`.

1. Review the [Central requirements](https://central.sonatype.org/publish/requirements/),
   [quota](https://central.sonatype.com/publishing/usage?org=skrape) and the
   [PR checks](.github/workflows/check.yml). Restrict who can create release tags.
2. Run the optional manual `rehearse` operation on `main` for the exact version
   and full commit SHA. This builds and tests without secrets or uploads.
3. When ready to publish, push that single tag. Both lightweight and annotated
   tags work. The [release workflow](.github/workflows/release.yml) checks the
   live tag, checkout and main SHA, tests the staged release, signs it offline
   and verifies the signatures against the published key before uploading.
4. The workflow waits for Central to report `PUBLISHED`, then resolves the
   public modules and verifies the four SDK digests through an independent
   consumer. Switch domBrowser only after this check passes.

Tag updates, deletions and repeated runs cannot trigger another upload.
If an upload times out, check the deployment ID in the [Central Portal](https://central.sonatype.com/publishing/deployments)
before taking further action. For propagation delays, repeat only `verify-public`
or run `./gradlew verifyPublishedRelease`
from the released checkout.

### Manual approval and signing

Use `validate` **instead of a release tag** for manual approval. It performs
the same tests and signature checks with the exact version and SHA on `main`.
It uploads in [USER_MANAGED mode](https://central.sonatype.org/publish/publish-portal-api/)
and stops at `VALIDATED`. Review the deployment and publish it separately in
the portal. Never tag a version already submitted through this route.

Both routes use the two Central token secrets listed below. Supply the armored
private key and passphrase as `ORG_GRADLE_PROJECT_SIGNINGKEY` and
`ORG_GRADLE_PROJECT_SIGNINGPASSWORD`. Set `ORG_GRADLE_PROJECT_SIGNINGKEYID`
to the last eight hex digits of a signing-capable key. Set the Actions variable
`SIGNING_KEY_FINGERPRINT` to the 40 hex digits of the primary public key
[distributed through a Central keyserver](https://central.sonatype.org/publish/requirements/gpg/).
Test the release guards and both deployment modes offline with
`./gradlew -p buildSrc test`.

## Snapshots

Snapshots are public, including source artifacts. They expire and may change.

Dispatch the [snapshot workflow](.github/workflows/snapshot.yml) manually when
ready to publish all variants from `main`. The workflow tests a local Maven
consumer before uploading to the Sonatype snapshot repository. Pushing a commit
never publishes a snapshot.
The workflow records the four SDK digests before upload. After the anonymous
consumer has passed, use those pins for the public worker dependency.
The [first verified snapshot](https://github.com/skrape-it/quickjs-ng-kt/actions/runs/50467950351)
supplied the SDKs for [PR #357](https://github.com/skrapeit/skrape.it/pull/357).
A new snapshot can replace the files at the same coordinates. Keep the
published inputs available until the browser has moved to an immutable version.

Configure `ORG_GRADLE_PROJECT_SONATYPEUSERNAME` and
`ORG_GRADLE_PROJECT_SONATYPEPASSWORD` as Actions secrets with a Central Portal
token for `it.skrape`. When rotating the token, update both values in
[Actions secrets](https://github.com/skrape-it/quickjs-ng-kt/settings/secrets/actions). The publishing step rejects
missing values and placeholders in Gradle before upload. It maps both secrets
to Gradle credentials. No additional repository variables, environment or signing
key are needed for this snapshot workflow.
The release monitor has no publishing permissions.

To publish from an authorized workstation, set `mavenCentralUsername` and
`mavenCentralPassword` in the user's Gradle properties and run `./gradlew verify`
first. Keep secrets out of the repository.

```sh
./gradlew --no-daemon -PcentralSnapshot=true publishAllPublicationsToMavenCentralRepository
./gradlew -p consumer -PcentralSnapshot=true --refresh-dependencies runDebugExecutableMacosArm64
```

Add only the wrapper modules to the snapshot repository in consumer builds.

```kotlin
maven {
    url = uri("https://central.sonatype.com/repository/maven-snapshots/")
    mavenContent { snapshotsOnly() }
    content { includeModuleByRegex("it[.]skrape", "quickjs-ng-kt(-.*)?") }
}
```
