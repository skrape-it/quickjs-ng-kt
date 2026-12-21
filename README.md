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

The JVM extracts the native library to a temporary directory that must allow
execution. On recent JDKs, use `--enable-native-access=ALL-UNNAMED` for classpath apps.

### Running on the web

Kotlin/JS and Kotlin/WasmJS embed the engine. The host needs WebAssembly,
Web Crypto, `TextEncoder`, `TextDecoder` and `String.prototype.isWellFormed`.
Kotlin/WasmJS also needs WasmGC. Allow WebAssembly compilation in your site's
content security policy. QuickJS scripts have no access to the DOM or Node.js globals.

### Run with WASI

Use a WASI Preview 1 host with WasmGC and multi-module linking. Resolve
`it.skrape:quickjs-ng-kt:0.18.0-3:wasmWasi@zip` alongside the common dependency.
Verify the [checksum](sdk.sha256), unpack the ZIP and keep `NOTICES.txt` with
the engine. The [sample project](consumer/build.gradle.kts) loads it in Wasmtime.

```sh
wasmtime run --preload quickjs=quickjs.wasm app.wasm
```

## Contributing

See the [contributor guide](CONTRIBUTING.md) for local builds, tests,
domBrowser integration and releases.

## License

[MIT](LICENSE). When redistributing the engine, keep the [QuickJS license](QUICKJS-LICENSE)
and the supplied notices, including the [web notices](native/web-NOTICES.txt) for web builds.
