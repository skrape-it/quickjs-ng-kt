@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.quickjs

import it.skrape.quickjs.internal.*
import kotlinx.cinterop.*
import platform.posix.pthread_equal
import platform.posix.pthread_self

public actual val quickJsVersion: String get() = checkNotNull(qkt_version()).toKString()
public actual fun openQuickJs(): QuickJs = NativeQuickJs()

private class NativeQuickJs : QuickJs {
    private val thread = pthread_self()
    private var realm: CPointer<cnames.structs.QktRealm>? = checkNotNull(qkt_open()) { "Could not create QuickJS realm" }
    private var failed = false

    private fun checkThread() = check(pthread_equal(thread, pthread_self()) != 0) { "Wrong QuickJS thread" }

    override fun evaluate(source: String): String {
        checkThread()
        val handle = checkNotNull(realm) { "Closed QuickJS realm" }
        check(!failed) { "Close the failed QuickJS realm before continuing" }
        require(source.length <= 1_048_576)
        val input = (source + '\u0000').encodeToByteArray(throwOnInvalidSequence = true)
        val status = input.usePinned { qkt_eval(handle, it.addressOf(0), input.size - 1) }
        val value = qkt_result(handle)?.readBytes(qkt_size(handle))?.decodeToString().orEmpty()
        if (status != 0) {
            failed = true
            error(value.ifEmpty { "QuickJS evaluation or result conversion failed" })
        }
        return value
    }

    override fun close() {
        checkThread()
        val handle = realm ?: return
        realm = null
        qkt_close(handle)
    }
}
