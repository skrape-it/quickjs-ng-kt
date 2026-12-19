import it.skrape.quickjs.openQuickJs
import it.skrape.quickjs.quickJsVersion

fun main() {
    openQuickJs().use { realm ->
        realm.evaluate("let counter = 40")
        check(realm.evaluate("counter += 2") == "42")
        println("QuickJS-NG $quickJsVersion executed two scripts in one realm.")
    }
}
