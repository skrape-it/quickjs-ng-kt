# QuickJS-NG for Kotlin Multiplatform

The public API is in `it.skrape.quickjs`. Each call to `openQuickJs()` creates
an independent realm. Use it synchronously on the thread that opened it.

```kotlin
import it.skrape.quickjs.openQuickJs
import it.skrape.quickjs.quickJsVersion

fun answer(): String = openQuickJs().use { realm ->
    realm.evaluate("globalThis.value = 6")
    realm.evaluate("value * 7")
}
```

`QuickJs.evaluate(source: String): String` evaluates a classic JavaScript
script and converts its completion value to a string. The example returns
`"42"`. Globals persist within one realm. Close the realm after a script or
conversion error. `QuickJs.close()` releases the native resources and is
idempotent on the owner thread. `quickJsVersion` reports the engine version.

Run trusted scripts only. This wrapper provides no browser APIs, worker
isolation, deadline or untrusted-code sandbox.
