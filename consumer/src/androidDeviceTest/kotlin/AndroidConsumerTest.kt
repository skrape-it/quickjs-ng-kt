package it.skrape.quickjs.consumer

import it.skrape.quickjs.openQuickJs
import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidConsumerTest {
    @Test
    fun loadsPackagedEngineAndKeepsRealmState() {
        openQuickJs().use { js ->
            js.evaluate("const value = '🍐' + (21 * 2)")
            assertEquals("🍐42", js.evaluate("value"))
        }
    }
}
