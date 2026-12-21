package it.skrape.quickjs

public actual val quickJsVersion: String get() = Jni.version()
public actual fun openQuickJs(): QuickJs = JvmQuickJs()

private class JvmQuickJs : Utf8Realm() {
    private val owner = Thread.currentThread()
    private val handle = Jni.open().also { check(it != 0L) { "Could not create QuickJS realm" } }

    override fun checkThread() = check(owner === Thread.currentThread()) { "Wrong QuickJS thread" }

    override fun execute(input: ByteArray): String {
        val status = Jni.eval(handle, input)
        return result(status, Jni.result(handle))
    }

    override fun release() = Jni.close(handle)
}

private object Jni {
    init {
        loadQuickJs(javaClass)
    }

    external fun version(): String
    external fun open(): Long
    external fun close(handle: Long)
    external fun eval(handle: Long, input: ByteArray): Int
    external fun result(handle: Long): ByteArray
}
