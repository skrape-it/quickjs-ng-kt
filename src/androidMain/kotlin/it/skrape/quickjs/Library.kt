package it.skrape.quickjs

internal fun loadQuickJs(@Suppress("UNUSED_PARAMETER") owner: Class<*>) {
    System.loadLibrary("quickjs_kt")
}
