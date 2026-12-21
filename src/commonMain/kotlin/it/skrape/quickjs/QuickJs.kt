package it.skrape.quickjs

/** Thread-confined JavaScript realm for trusted, synchronous source. This type provides no isolation. */
public interface QuickJs : AutoCloseable {
    /** Evaluates a classic script and returns its completion value converted to a string. */
    public fun evaluate(source: String): String
    public override fun close()
}

public expect fun openQuickJs(): QuickJs
public expect val quickJsVersion: String

/** Shared lifetime and input contract across all hosts. */
internal abstract class Realm<Input> : QuickJs {
    private var closed = false
    private var failed = false

    protected abstract fun checkThread()
    protected abstract fun prepare(source: String): Input
    protected abstract fun execute(input: Input): String
    protected abstract fun release()

    final override fun evaluate(source: String): String {
        checkThread()
        check(!closed) { "Closed QuickJS realm" }
        check(!failed) { "Close the failed QuickJS realm before continuing" }
        require(source.length <= 1_048_576)
        val input = prepare(source)
        failed = true
        return execute(input).also { failed = false }
    }

    protected fun result(status: Int, value: String): String {
        check(status == 0) { value.ifEmpty { "QuickJS evaluation or result conversion failed" } }
        return value
    }

    final override fun close() {
        checkThread()
        if (closed) return
        closed = true
        release()
    }
}

internal abstract class Utf8Realm : Realm<ByteArray>() {
    final override fun prepare(source: String): ByteArray =
        (source + '\u0000').encodeToByteArray(throwOnInvalidSequence = true)

    protected fun result(status: Int, bytes: ByteArray): String = result(status, bytes.decodeToString())
}
