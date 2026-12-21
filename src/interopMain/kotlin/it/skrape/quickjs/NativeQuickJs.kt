@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.quickjs

import it.skrape.quickjs.internal.*
import kotlinx.cinterop.*

public actual val quickJsVersion: String get() = checkNotNull(qkt_version()).toKString()
public actual fun openQuickJs(): QuickJs = NativeQuickJs()

private class NativeQuickJs : Utf8Realm() {
    private val thread = qkt_thread()
    private val handle = checkNotNull(qkt_open()) { "Could not create QuickJS realm" }

    override fun checkThread() = check(thread == qkt_thread()) { "Wrong QuickJS thread" }

    override fun execute(input: ByteArray): String {
        val status = input.usePinned { qkt_eval(handle, it.addressOf(0), input.size - 1) }
        return result(status, qkt_result(handle)?.readBytes(qkt_size(handle)) ?: byteArrayOf())
    }

    override fun release() = qkt_close(handle)
}
