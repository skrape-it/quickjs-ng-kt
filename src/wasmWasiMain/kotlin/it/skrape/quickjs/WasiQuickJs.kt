@file:OptIn(kotlin.wasm.ExperimentalWasmInterop::class)

package it.skrape.quickjs

import kotlin.wasm.WasmImport

public actual val quickJsVersion: String by lazy {
    val pointer = version()
    readBytes(pointer, length(pointer)).decodeToString()
}

public actual fun openQuickJs(): QuickJs = WasiQuickJs()

private class WasiQuickJs : Utf8Realm() {
    private val handle = openRealm().also { check(it != 0) { "Could not create QuickJS realm" } }

    // One Wasmtime store executes a single synchronous call at a time.
    override fun checkThread() = Unit

    override fun execute(input: ByteArray): String {
        val pointer = allocate(input.size)
        check(pointer != 0) { "QuickJS input allocation failed" }
        val status = try {
            input.writeTo(pointer)
            evaluate(handle, pointer, input.size - 1)
        } finally {
            free(pointer)
        }
        return result(status, readBytes(resultPointer(handle), resultSize(handle)))
    }

    override fun release() = closeRealm(handle)
}

private fun ByteArray.writeTo(pointer: Int) {
    for (offset in indices step Long.SIZE_BYTES) {
        val count = minOf(Long.SIZE_BYTES, size - offset)
        var word = 0L
        for (i in 0 until count) {
            word = word or ((this[offset + i].toLong() and 0xff) shl (8 * i))
        }
        writeWord(pointer + offset, word, count)
    }
}

private fun readBytes(pointer: Int, size: Int): ByteArray = ByteArray(size).apply {
    for (offset in indices step Long.SIZE_BYTES) {
        val count = minOf(Long.SIZE_BYTES, size - offset)
        val word = readWord(pointer + offset, count)
        for (i in 0 until count) this[offset + i] = (word ushr (8 * i)).toByte()
    }
}

@WasmImport("quickjs", "qkt_version")
private external fun version(): Int

@WasmImport("quickjs", "strlen")
private external fun length(pointer: Int): Int

@WasmImport("quickjs", "qkt_open")
private external fun openRealm(): Int

@WasmImport("quickjs", "qkt_close")
private external fun closeRealm(handle: Int)

@WasmImport("quickjs", "malloc")
private external fun allocate(size: Int): Int

@WasmImport("quickjs", "free")
private external fun free(pointer: Int)

@WasmImport("quickjs", "qkt_write")
private external fun writeWord(pointer: Int, word: Long, count: Int)

@WasmImport("quickjs", "qkt_read")
private external fun readWord(pointer: Int, count: Int): Long

@WasmImport("quickjs", "qkt_eval")
private external fun evaluate(handle: Int, pointer: Int, length: Int): Int

@WasmImport("quickjs", "qkt_result")
private external fun resultPointer(handle: Int): Int

@WasmImport("quickjs", "qkt_size")
private external fun resultSize(handle: Int): Int
