package it.skrape.quickjs

/** Thread-confined JavaScript realm for trusted, synchronous source. This type provides no isolation. */
public interface QuickJs : AutoCloseable {
    /** Evaluates a classic script and returns its completion value converted to a string. */
    public fun evaluate(source: String): String
    public override fun close()
}

public expect fun openQuickJs(): QuickJs
public expect val quickJsVersion: String
