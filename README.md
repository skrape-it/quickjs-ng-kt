# quickjs-ng-kt

**Run JavaScript from shared Kotlin code.** quickjs-ng-kt is a Kotlin Multiplatform
wrapper for [QuickJS-NG](https://github.com/quickjs-ng/quickjs). Reuse a JavaScript
rule from your web app on Android, iOS and the JVM, even offline. Gradle selects
the right library for each [supported target](#supported-targets).

[Gradle setup](#add-the-gradle-dependency) · [Kotlin examples](#run-javascript-in-commonmain) · [skrape{it} and domBrowser](#how-skrapeit-uses-quickjs-ng) · [API guide](API.md)

## Add the Gradle dependency

In your KMP module's `build.gradle.kts`, add
[quickjs-ng-kt from Maven Central](https://central.sonatype.com/artifact/it.skrape/quickjs-ng-kt)
to `commonMain` once.

```kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("it.skrape:quickjs-ng-kt:0.18.0-3")
        }
    }
}
```

If Maven Central is missing from your project's repositories, add it in
`settings.gradle.kts`.

```kotlin
dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}
```

The Android, JVM, Kotlin/Native, Kotlin/JS and Kotlin/WasmJS variants bundle
the engine. [Kotlin/WasmWASI](#run-with-wasi) loads a separate prebuilt module.
See the [sample KMP project](consumer/build.gradle.kts) for the full target
configuration.

## Run JavaScript in commonMain

### Share a checkout rule across apps

Your web shop charges €4.90 for shipping on orders under €50. Put the shop's
JavaScript rule in `src/commonMain/kotlin/Shipping.kt` and call it from shared
Kotlin code. Both amounts are in cents.

```kotlin
import it.skrape.quickjs.openQuickJs

fun shippingFeesInCents(subtotals: List<Int>): List<Int> = openQuickJs().use { js ->
    js.evaluate("function shipping(cents) { return cents >= 5000 ? 0 : 490 }")
    subtotals.map { cents -> js.evaluate("shipping($cents)").toInt() }
}

fun main() {
    println(shippingFeesInCents(listOf(4_999, 5_000))) // [490, 0]
}
```

`openQuickJs()` creates a fresh JavaScript environment. Define `shipping` once,
then call it for each cart in the same environment. `evaluate()` returns a
Kotlin `String`, so the example uses `toInt()` for the fee.

### Return available showtimes as JSON

A cinema app needs the times of screenings with seats left. To return an array
or object to Kotlin, use `JSON.stringify()` in the script. Add this second file
as `src/commonMain/kotlin/Showtimes.kt`.

```kotlin
import it.skrape.quickjs.openQuickJs

fun availableShowtimes(): String = openQuickJs().use { js ->
    js.evaluate(
        """
        const shows = [
            { time: "16:00", seats: 0 },
            { time: "18:30", seats: 4 },
            { time: "21:00", seats: 2 }
        ]
        JSON.stringify(shows.filter(show => show.seats > 0).map(show => show.time))
        """.trimIndent()
    )
}
```

Calling `availableShowtimes()` returns `["18:30","21:00"]` as JSON text.

### Running scripts safely

- **Run trusted scripts only.** The checkout example passes integers. Never
  interpolate arbitrary text into JavaScript source. The [API](API.md) runs
  classic scripts without a sandbox, module loader or promise event loop.
- Open, use and close each environment on the same thread. Evaluation is
  synchronous, so keep long scripts off the UI thread.
- `use` closes the environment even if a script throws. After a script error,
  open a fresh environment.

## How skrape{it} uses QuickJS-NG

[skrape{it}](https://github.com/skrapeit/skrape.it) is a Kotlin library for web
scraping. It fetches pages and lets you use CSS selectors to turn HTML into
Kotlin values.

quickjs-ng-kt supplies the native QuickJS-NG engine and matching bytecode
compiler behind [skrape{it} Browser (`domBrowser()`)](https://github.com/skrapeit/skrape.it/blob/master/browser/dom/README.md).
The headless browser adds a DOM and browser APIs and runs page scripts in an
isolated process on supported Linux and macOS JVM hosts.

For example, a cinema might load tomorrow's schedule only after a click.
The [showtimes example](https://github.com/skrapeit/skrape.it/blob/master/browser/dom/README.md#read-tomorrows-showtimes)
clicks the button, waits for the page to update and extracts the screenings
that still have seats, all without installing Chromium.

## Supported targets

| KMP target | Bundled code |
| --- | --- |
| `macosArm64`, `linuxX64`, `linuxArm64`, `mingwX64` | Native KLIB with static C libraries |
| `iosArm64`, `iosSimulatorArm64`, `iosX64` | Device and simulator KLIBs |
| `tvosArm64`, `tvosSimulatorArm64` | Device and simulator KLIBs |
| `watchosArm64`, `watchosDeviceArm64`, `watchosSimulatorArm64` | Device and simulator KLIBs |
| `jvm` | JDK 17+, JNI on macOS 14+ ARM64, glibc Linux x64 and ARM64, Windows x64 |
| `android` | API 26+, AAR with JNI for arm64-v8a, armeabi-v7a, x86 and x86_64 |
| `js`, `wasmJs` | The same QuickJS-NG engine compiled to WebAssembly, embedded in each web variant |
| `wasmWasi` | Kotlin bindings and a matching `wasmWasi@zip` with the QuickJS reactor for Wasmtime |

The JVM loader extracts the library to a temporary directory that must permit
execution. On recent JDKs enable native access for the classpath with
`--enable-native-access=ALL-UNNAMED`. Android loads the packaged library
through the system loader.
Linking is a build check. Validate the runtime on your specific device or OS
before relying on it, especially Windows, tvOS and watchOS.

These are all twelve [active Kotlin/Native targets](https://kotlinlang.org/docs/native-target-support.html)
for Kotlin 2.5. Android uses the AAR across all four ABIs. The deprecated
`androidNative*` targets are separate NDK targets.

### Running on the web

Both web targets instantiate QuickJS lazily, once per JS worker. Each call to
`openQuickJs()` gets its own runtime. Execution is synchronous, so move long
scripts off the UI thread. Use a modern JS host with WebAssembly, Web Crypto,
`TextEncoder`, `TextDecoder` and `String.isWellFormed` (tested in Node.js 24 and
a Chromium-based browser). Allow WebAssembly compilation in the site's CSP.
The WasmJS consumer also requires WasmGC. The host provides clocks and random
bytes. QuickJS sees no host environment, filesystem, DOM or Node.js globals.

The build downloads the pinned WASI SDK 35 for Apple Silicon and verifies its
SHA-256 before extraction. Set `WASI_SDK_PATH` to an existing matching SDK to
reuse it. The web variants carry [additional notices](native/web-NOTICES.txt)
in their `notices@txt` classifier. No engine download is needed at runtime.

### Run with WASI

The WASI variant runs the same API without Node.js, a browser or JNI. It needs a
WASI Preview 1 host with WasmGC and multi-module linking. The [consumer](consumer/build.gradle.kts)
uses Wasmtime 49.0.1. Resolve the common dependency as usual and the matching
`it.skrape:quickjs-ng-kt:0.18.0-3:wasmWasi@zip`. Check the digest in
[sdk.sha256](sdk.sha256), unpack the ZIP and keep `NOTICES.txt` with the engine.
Load `quickjs.wasm` under the import name `quickjs` before the application.

```sh
wasmtime run --preload quickjs=quickjs.wasm app.wasm
```

The two modules have separate linear memories. The wrapper transfers UTF-8 data
in eight-byte chunks. A host that can only run a single WASI module cannot run
this variant directly. Test the staged pair with
`./gradlew -p consumer -PlocalRelease=true wasmWasiWasmtimeProductionRun` after
the stable rehearsal. Run the common tests with `./gradlew wasmWasiWasmtimeTest`.

## QuickJS-NG 0.18.0

| Wrapper | Release path | Variants |
| --- | --- | --- |
| `0.18.0-1-SNAPSHOT` | Sonatype snapshots | macOS ARM64, Linux ARM64 and x64, with matching SDKs used in [PR #357](https://github.com/skrapeit/skrape.it/pull/357) |
| `0.18.0-2` | [Manual Central validation](https://github.com/skrape-it/quickjs-ng-kt/actions/runs/50771834310) | Twelve Kotlin/Native targets, JVM, Android and three browser SDKs |
| `0.18.0-3` | [Tag release](#publish-a-release-tag) | All of the above plus Kotlin/JS, Kotlin/WasmJS and Kotlin/WasmWASI |

## Build and verification

Gradle runs the Kotlin build logic in [buildSrc](buildSrc/src/main/kotlin/tooling).
Use `./gradlew -p buildSrc test` to run the release guard tests without credentials.
The generated Gradle launchers remain the only scripts in this checkout.
The optional integration check invokes the pinned skrape.it checkout's own build.

### Reproduce the local Maven test

The publisher runs on Apple Silicon with macOS 14+, full Xcode including iOS,
tvOS and watchOS SDKs, JDKs 25 and 17, Python 3 and Kotlin 2.5.0. Use JDK 25
to run Gradle. Set `ANDROID_HOME` to an Android SDK with platform 37.0,
build-tools 36.0.0 and NDK r30 (30.0.16248370). Use `ANDROID_NDK_HOME` for
a standalone NDK. Building only the Android AAR skips the desktop toolchains.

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

## Browser build tools

Resolve `it.skrape:quickjs-ng-kt:0.18.0-3:macosArm64@zip` on the build host.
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
browser commit in `buildSrc/src/main/kotlin/tooling/Verification.kt` and update the link above together.

## Release discipline

`upstream.properties` pins the upstream version and exact archive SHA-256.
The read-only weekly Actions workflow fails on release drift. Run
`./gradlew checkUpstream` for the same check locally. Review changes, license
headers and Unicode data, verify the archive, then rebuild the library, SDKs,
compiler, all browser bytecode and workers from that revision. Run consumer and
browser tests before adopting a new engine. The wrapper suffix versions our API
independently of the upstream tag.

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

The wrapper uses the [MIT license](LICENSE). Keep the upstream and Unicode
notices when redistributing the native code.
Snapshots are public, including source artifacts. They expire and may change.

Dispatch the manual `snapshot.yml` workflow only when ready to publish all
variants publicly from `main`. Pushing a commit never publishes a snapshot. It tests a
local Maven consumer before uploading to the Sonatype snapshot repository.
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
