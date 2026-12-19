import it.skrape.quickjs.openQuickJs
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ThreadTest {
    @Test
    fun rejectsCallsFromAnotherThreadWithoutClosingTheRealm() {
        val pool = Executors.newSingleThreadExecutor()
        try {
            openQuickJs().use { js ->
                pool.submit {
                    assertFailsWith<IllegalStateException> { js.evaluate("throw Error()") }
                    assertFailsWith<IllegalStateException> { js.close() }
                }.get()
                assertEquals("42", js.evaluate("6 * 7"))
            }
        } finally {
            pool.shutdownNow()
        }
    }
}
