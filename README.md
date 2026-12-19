# quickjs-ng-kt

Private Kotlin/Native experiment with two consumers. A small Kotlin API evaluates
trusted synchronous JavaScript. An application with its own C bridge can consume
the exact same native QuickJS-NG build and the matching `qjsc` compiler.

## Reproduce the local Maven test

The publisher currently runs on Apple Silicon with macOS 14+, Xcode, JDK 25,
Kotlin 2.5.0, Python 3 and the Kotlin/Native LLVM and glibc cross-toolchains.
Run `bash verify.sh` to compile, test, publish into `build/maven` and build a
separate [consumer](consumer). It runs a macOS executable, cross-links Linux
ARM64 and x64 programs, resolves all three SDK archives through Gradle and
compiles a script using the distributed host tool. No credentials are needed.

```kotlin
commonMain.dependencies {
    implementation("it.skrape:quickjs-ng-kt:0.18.0-dev.1")
}
```

```kotlin
import it.skrape.quickjs.openQuickJs

fun example(): String = openQuickJs().use { js ->
    js.evaluate("let counter = 40")
    js.evaluate("counter += 2")
}
```

Use only the three supported Native targets. Consumers obtain a KLIB with
a statically linked C engine via Gradle metadata. A JVM application can instead
launch its own isolated native worker. There is no JNI, Android, JS or iOS target.
A realm must stay on the creating thread. Close it even on failure. This API
converts the immediate completion value to a string. It has no module resolver,
promise pump or host bindings. It is no security boundary for untrusted scripts.
The browser's existing sandbox, module callbacks, action budgets and DOM stay in
the worker.

## Browser build tools

Resolve `it.skrape:quickjs-ng-kt:0.18.0-dev.1:macosArm64@zip` on the build host.
The `linuxX64` and `linuxArm64` classifiers carry the respective target builds.
Each ZIP includes `quickjs.h`, `libquickjs.a`, the MIT license and supplemental
notices including Unicode v3. The macOS ZIP includes `qjsc`. Give the unpacked
compiler execute permissions, as in the consumer. Only use matching trusted
build output for bytecode. The consumer must carry the supplied notices forward.
The supplemental `notices@txt` classifier is also published for KLIB consumers.

## Exercise the DOM browser

On the same Mac, install the browser build prerequisites (including Node and
npm). Use a local skrape.it Git checkout that contains the
[reviewed browser revision](https://github.com/skrapeit/skrape.it/commit/f7fd7793cdd47e58aa9793ec45bf862899225104).

```sh
bash verify-browser.sh ../skrape.it
```

This runs the local publication and consumer checks above. It exports the
pinned Git tree into a new directory under `build/`, leaving the input checkout
untouched. The [test patch](verification/worker.patch) uses the resolved
compiler for both scripts, links all three workers against the SDK libraries and
passes the SDK notices through to the worker bundle. It preserves skrape{it}'s C
bridge, sandbox, TypeScript build and Kotlin runtime notices. The test runs the
worker tests on the host plus the DOM JVM suite and the packaging check. It
does not run Linux executables or publish any browser binaries.

Keep the reference revision and the patch in sync. The public browser still
builds independently until its SDK dependency can be resolved publicly.

## Release discipline

`upstream.properties` pins the upstream version and exact archive SHA-256.
The read-only weekly Actions workflow fails on release drift. Run
`bash check-upstream.sh` for the same check locally. Review changes, license
headers and Unicode data, verify the archive, then rebuild the library, SDKs,
compiler, all browser bytecode and workers from that revision. Run consumer and
browser tests before adopting a new engine. The wrapper suffix versions our API
independently of the upstream tag.

Only a local Maven repository is configured. A public release requires an agreed
wrapper license, a verified group and publishing authority, complete POM and
source metadata, signing and a reviewed Central deployment. The group is
provisional. No release or update job can publish packages.
