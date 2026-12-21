# quickjs-ng-kt

quickjs-ng-kt brings QuickJS-NG to Kotlin Multiplatform. It packages the native
engine, its matching bytecode compiler and a small Kotlin API for trusted,
synchronous JavaScript. [domBrowser](https://github.com/skrapeit/skrape.it/pull/357)
uses the SDKs to run page scripts and supplies the DOM, browser APIs and isolation.

## Two revisions of QuickJS-NG 0.18.0

| Wrapper | Available from | Variants |
| --- | --- | --- |
| `0.18.0-1-SNAPSHOT` | Sonatype snapshots | macOS ARM64, Linux ARM64 and x64, with matching SDKs used in [PR #357](https://github.com/skrapeit/skrape.it/pull/357) |
| `0.18.0-2-SNAPSHOT`, `0.18.0-2-rc.1`, `0.18.0-2` | Local staging only | Twelve Kotlin/Native targets, JVM and Android, plus the same three browser SDKs |

## Reproduce the local Maven test

The publisher runs on Apple Silicon with macOS 14+, full Xcode including iOS,
tvOS and watchOS SDKs, JDKs 25 and 17, Python 3 and Kotlin 2.5.0. Use JDK 25
to run Gradle. Set `ANDROID_HOME` to an Android SDK with platform 37.0,
build-tools 36.0.0 and NDK r30 (30.0.16248370). Use `ANDROID_NDK_HOME` for
a standalone NDK. Building only the Android AAR skips the desktop toolchains.

Run `bash verify.sh` to provision the Kotlin/Native sysroots, build the
artifacts, run macOS and JVM tests and publish into `build/maven`. The
independent [consumer](consumer) links all twelve native executables, runs
macOS and JVM, builds the Android test APK, resolves all three SDK archives
and compiles a script with the distributed host tool. No credentials are needed.
To run additional tests with a matching Apple simulator or Android device, use
`./gradlew iosSimulatorArm64Test` or `./gradlew -p consumer connectedAndroidDeviceTest`.

| KMP target | Bundled code |
| --- | --- |
| `macosArm64`, `linuxX64`, `linuxArm64`, `mingwX64` | Native KLIB with static C libraries |
| `iosArm64`, `iosSimulatorArm64`, `iosX64` | Device and simulator KLIBs |
| `tvosArm64`, `tvosSimulatorArm64` | Device and simulator KLIBs |
| `watchosArm64`, `watchosDeviceArm64`, `watchosSimulatorArm64` | Device and simulator KLIBs |
| `jvm` | JDK 17+, JNI on macOS 14+ ARM64, glibc Linux x64 and ARM64, Windows x64 |
| `android` | API 26+, AAR with JNI for arm64-v8a, armeabi-v7a, x86 and x86_64 |

The JVM loader extracts the library to a temporary directory that must permit
execution. On recent JDKs enable native access for the classpath with
`--enable-native-access=ALL-UNNAMED`. Android loads the packaged library
through the system loader. JS and Wasm targets are outside this matrix.
Linking is a build check. Validate the runtime on your specific device or OS
before relying on it, especially Windows, tvOS and watchOS.

To try the local revision, point the consumer's filtered repository at
`build/maven` and add the dependency to your common source set.

```kotlin
commonMain.dependencies {
    implementation("it.skrape:quickjs-ng-kt:0.18.0-2-SNAPSHOT")
}
```

```kotlin
import it.skrape.quickjs.openQuickJs

fun example(): String = openQuickJs().use { js ->
    js.evaluate("let counter = 40")
    js.evaluate("counter += 2")
}
```

A realm must stay on the creating thread. Close it even on failure.
After an evaluation error, open a fresh realm. This API
converts the immediate completion value to a string. It has no module resolver,
promise pump or host bindings. It is no security boundary for untrusted scripts.
The browser's existing sandbox, module callbacks, action budgets and DOM stay in
the worker.

## Browser build tools

Resolve `it.skrape:quickjs-ng-kt:0.18.0-1-SNAPSHOT:macosArm64@zip` on the build host.
The `linuxX64` and `linuxArm64` classifiers carry the respective target builds.
Each ZIP includes `quickjs.h`, `libquickjs.a`, the MIT license and supplemental
notices including Unicode v3. The macOS ZIP includes `qjsc`. Give the unpacked
compiler execute permissions, as in the consumer. Only use matching trusted
build output for bytecode. The consumer must carry the supplied notices forward.
The supplemental `notices@txt` classifier is also published for KLIB consumers.

## Exercise the DOM browser

On the same Mac, install the browser build prerequisites (including Node and
npm). Use a local skrape.it Git checkout that contains the
[reviewed browser revision](https://github.com/skrapeit/skrape.it/commit/130189a802936a383c926a27ab07d82afac5a155).

```sh
bash verify-browser.sh ../skrape.it
```

This first tests the wrapper and stages the release candidate
`it.skrape:quickjs-ng-kt:0.18.0-2-rc.1` under `build/candidate`. The independent
consumer resolves only releases from this local repository. Both builds reject
combining `-PlocalCandidate=true` with `-PcentralSnapshot=true`.
It then exports the pinned browser revision into a new directory under `build/`.
The browser's own Gradle build resolves the three ZIPs from staging through
`ORG_GRADLE_PROJECT_quickJsRepository`. It checks their SHA-256 digests against
the committed pins before extracting the native code. Only the dependency
version and the snapshot filter in that temporary export change. The
original source checkout and its committed archive digests are untouched.

Before running the local consumer, the rehearsal checks all 15 publications
against their Gradle metadata. It requires the complete artifact list, all
four checksum sidecars per file and the matching SHA-256 digests. The three
SDKs must also match [the reviewed manifest](sdk.sha256) in Git. Cleaning
the build directory cannot reset this check. Review new SDK hashes together
with the worker pins under a new candidate version. For a repeat check on an
existing staging directory, run `python3 -B verify-candidate.py build/candidate 0.18.0-2-rc.1`.

The first local
rehearsal produced 100 payloads (14,596,209 bytes) and 500 files including
checksums (14,622,609 bytes). These counts exclude repository-level metadata
and signatures. Check the actual Central quota before an upload. This
rehearsal leaves the public snapshot and the browser dependency in place.

The check rebuilds the embedded scripts and all three workers, runs the host
worker and DOM JVM tests, then checks the bundle and its license notices.
It never runs Linux executables or publishes any browser binaries. If the
local build produces different archives, review the toolchain and the inputs
before updating the version and hashes in the browser. Pin the reviewed
browser commit in `verify-browser.sh` and update the link above together.

## Release discipline

`upstream.properties` pins the upstream version and exact archive SHA-256.
The read-only weekly Actions workflow fails on release drift. Run
`bash check-upstream.sh` for the same check locally. Review changes, license
headers and Unicode data, verify the archive, then rebuild the library, SDKs,
compiler, all browser bytecode and workers from that revision. Run consumer and
browser tests before adopting a new engine. The wrapper suffix versions our API
independently of the upstream tag.

### Rehearse a stable release locally

Run `ORG_GRADLE_PROJECT_localRelease=true bash verify.sh` to stage
`it.skrape:quickjs-ng-kt:0.18.0-2` in `build/stable`. This checks the same
SDK pins as the candidate, tests the consumer and leaves the staging tree
unsigned. Each publication carries sources and the same compact [API guide](API.md)
in its Javadoc JAR.
Candidate, stable and remote snapshot modes are mutually exclusive.
To include the pinned domBrowser build, run
`ORG_GRADLE_PROJECT_localRelease=true bash verify-browser.sh ../skrape.it`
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
writes a ZIP under `build/central`. The rehearsal counted 115 payloads
(14,618,514 bytes) in 15 publications. The ZIP contains 460 files including
MD5, SHA-1 and a detached signature for each payload. The staging tree also
keeps SHA-256 and SHA-512. Repository metadata stays outside the ZIP.

### Stage and verify a stable release

The [manual release workflow](.github/workflows/release.yml) accepts the exact
stable version from `upstream.properties` (currently `0.18.0-2`) and the full
reviewed SHA at the tip of `main`. Its default operation, `rehearse`, runs the
local release checks without signing or uploading. Keep test keys local.

1. Check the [Central requirements](https://central.sonatype.org/publish/requirements/)
   and [available quota](https://central.sonatype.com/publishing/usage?org=skrape).
   Publication makes all variants and sources public. The repository stays private.
2. Reuse the two Central token secrets listed below. Supply the ASCII-armored key
   and passphrase as Actions secrets `ORG_GRADLE_PROJECT_SIGNINGKEY` and
   `ORG_GRADLE_PROJECT_SIGNINGPASSWORD`. For a signing subkey, also supply
   `ORG_GRADLE_PROJECT_SIGNINGKEYID`. Set the Actions variable
   `SIGNING_KEY_FINGERPRINT` to the 40 hex digits of the primary public key
   [distributed through a Central keyserver](https://central.sonatype.org/publish/requirements/gpg/).
3. Run `validate` with the reviewed inputs. It repeats the rehearsal, signs the
   tested files offline, verifies each signature against the public key and uploads
   the ZIP as [USER_MANAGED](https://central.sonatype.org/publish/publish-portal-api/).
   The workflow stops at `VALIDATED`. If an upload times out, check existing
   deployments before retrying.
4. Compare the deployment ID, version, commit and contents with the run summary.
   Publishing requires a separate decision in the [Central Portal](https://central.sonatype.com/).
5. After propagation, run `verify-public` on the same revision. The independent
   consumer resolves the release anonymously from Maven Central and checks the
   three SDK digests before extraction. Switch domBrowser only after this passes.
   To repeat locally at that commit, run
   `bash verify-consumer.sh -PcentralRelease=true --refresh-dependencies`.

## Snapshots

The wrapper uses the [MIT license](LICENSE). Keep the upstream and Unicode
notices when redistributing the native code. This repository stays private.
Snapshots are public, including source artifacts. They expire and may change.

Dispatch the manual `snapshot.yml` workflow only when ready to publish all
variants publicly from `main`. Pushing a commit never publishes a snapshot. It tests a
local Maven consumer before uploading to the Sonatype snapshot repository.
The workflow records the three SDK digests before upload. After the anonymous
consumer has passed, use those pins for the public worker dependency.
The [first verified snapshot](https://github.com/skrape-it/quickjs-ng-kt/actions/runs/50467950351)
supplies the SDKs for [PR #357](https://github.com/skrapeit/skrape.it/pull/357).
A new snapshot can replace the files at the same coordinates. Keep the
published inputs available until the browser has moved to an immutable version.

Configure `ORG_GRADLE_PROJECT_SONATYPEUSERNAME` and
`ORG_GRADLE_PROJECT_SONATYPEPASSWORD` as Actions secrets with a Central Portal
token for `it.skrape`. When rotating the token, update both values in
[Actions secrets](https://github.com/skrape-it/quickjs-ng-kt/settings/secrets/actions). The publishing step rejects
missing values and placeholders before invoking Gradle. It maps both secrets
to Gradle credentials. No additional repository variables, environment or signing
key are needed for this snapshot workflow.
The release monitor has no publishing permissions.

To publish from an authorized workstation, set `mavenCentralUsername` and
`mavenCentralPassword` in the user's Gradle properties and run `bash verify.sh`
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
