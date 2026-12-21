import it.skrape.quickjs.openQuickJs
import it.skrape.quickjs.quickJsVersion
import kotlin.test.*

class QuickJsTest {
    @Test
    fun isolatesRealmsAndPreservesValues() {
        assertTrue(quickJsVersion.isNotBlank())
        openQuickJs().use { js ->
            js.evaluate("let n = 40")
            assertEquals("42", js.evaluate("n += 2"))
            assertEquals("🍐\u0000ü", js.evaluate("'🍐\\0ü'"))
            openQuickJs().use { assertEquals("undefined", it.evaluate("typeof n")) }
        }
    }

    @Test
    fun executesInQuickJsWithoutExposingTheHost() {
        openQuickJs().use { js ->
            val globals = js.evaluate("[typeof process, typeof window, typeof require].join()")
            assertEquals("undefined,undefined,undefined", globals)
            assertEquals("\uFEFF42", js.evaluate("'\\uFEFF42'"))
            assertEquals("true", js.evaluate("Date.now() > 0 && Math.random() < 1"))
        }
    }

    @Test
    fun roundTripsPartialWordsAndLargeUtf8Values() {
        openQuickJs().use { js ->
            for (size in 0..16) {
                val value = "a".repeat(size)
                assertEquals(value, js.evaluate("'$value'"))
            }
            val value = "🍐é中".repeat(8192)
            assertEquals(value, js.evaluate("'$value'"))
        }
    }

    @Test
    fun reportsErrorsAndClosesIdempotently() {
        val js = openQuickJs()
        js.use {
            val failure = assertFailsWith<IllegalStateException> { it.evaluate("throw Error('ouch')") }
            assertContains(failure.message.orEmpty(), "ouch")
            assertFailsWith<IllegalStateException> { it.evaluate("42") }
        }
        js.close()
        assertFailsWith<IllegalStateException> { js.evaluate("42") }
    }

    @Test
    fun rejectsInvalidInputsWithoutInvalidatingTheRealm() {
        openQuickJs().use { js ->
            assertFailsWith<IllegalArgumentException> { js.evaluate("x".repeat(1_048_577)) }
            assertFails { js.evaluate("\uD800") }
            assertEquals("42", js.evaluate("6 * 7"))
        }
    }

    @Test
    fun boundsConvertedStringsAndStopsAfterAConversionFailure() {
        for (source in listOf("'a'.repeat(4194305)", "({toString(){throw Error('invalid')}})")) {
            openQuickJs().use { js ->
                assertFailsWith<IllegalStateException> { js.evaluate(source) }
                assertFailsWith<IllegalStateException> { js.evaluate("42") }
            }
        }
    }

    @Test
    fun interruptsBusyLoops() {
        openQuickJs().use { js ->
            val failure = assertFailsWith<IllegalStateException> { js.evaluate("for (;;) {}") }
            assertContains(failure.message.orEmpty(), "interrupted")
        }
    }
}
