package tooling

import java.io.File
import java.util.Base64
import java.util.Properties

// Rebuild the omitted generated Kotlin file from an extracted sources JAR.
fun main() {
    val root = File(".")
    val pin = Properties().apply { root.resolve("upstream.properties").inputStream().use(::load) }
    val sha = pin.getProperty("sha256")
    root.prepareEngine(pin.getProperty("version"), sha, offline = false)
    root.buildReactor("build/source/$sha", System.getenv("WASI_SDK_PATH"), offline = false)
}

private const val wasiSha = "257b6c4cf1fa06006418c59e7c53a5ccf7d7020a8f18698ddef5550c17db3109"
internal val modules = listOf("quickjs", "libregexp", "libunicode", "dtoa")

private fun File.extract(url: String, archive: String, sha: String, target: File, offline: Boolean) {
    val tar = resolve("build/upstream/$archive")
    if (!tar.exists()) {
        check(!offline) { "Missing $archive in offline mode" }
        val tmp = tar.resolveSibling("$archive.part")
        download(url, tmp)
        check(tmp.readBytes().digest() == sha) { "Unexpected digest for $archive" }
        check(tmp.renameTo(tar))
    } else check(tar.readBytes().digest() == sha) { "Unexpected digest for $archive" }
    target.mkdirs()
    runTool("tar", "-xf", tar.absolutePath, "--strip-components=1", "-C", target.absolutePath)
}

internal fun engineUrl(version: String) = "https://codeload.github.com/quickjs-ng/quickjs/tar.gz/refs/tags/v$version"

fun File.prepareEngine(version: String, sha: String, offline: Boolean) {
    require(sha.matches(Regex("[a-f0-9]{64}")))
    val source = resolve("build/source/$sha")
    extract(engineUrl(version), "quickjs-$version.tar.gz", sha, source, offline)
    val license = source.resolve("LICENSE").readText()
    check(license.lines().map(String::trimEnd) == resolve("QUICKJS-LICENSE").readText().lines().map(String::trimEnd)) { "Review the upstream license" }
    val headers = listOf("quickjs.c", "quickjs.h", "quickjs-c-atomics.h", "libunicode.c",
        "libregexp.c", "dtoa.c", "list.h", "qjsc.c", "quickjs-libc.c")
    val holders = headers.flatMap { source.resolve(it).readText().substringBefore("*/").lines() }
        .filter { it.startsWith(" * Copyright") }.map { it.removePrefix(" * ") }.toSortedSet()
    val tables = source.resolve("libunicode-table.h").readText()
    val start = tables.indexOf("UNICODE LICENSE V3")
    val unicode = tables.substring(start, tables.indexOf("*/", start)).trim()
    resolve("build/NOTICES.txt").writeText(buildString {
        append(resolve("LICENSE").readText())
        appendLine("\nQuickJS-NG $version\n")
        appendLine(license)
        holders.forEach { appendLine(it) }
        appendLine(unicode)
    })
}

fun File.buildReactor(source: String, wasiHome: String?, offline: Boolean) {
    val sdk = wasiHome?.let(::File) ?: resolve("build/wasi-sdk-35").also {
        if (!it.resolve("bin/clang").canExecute()) {
            val archive = "wasi-sdk-35.0-arm64-macos.tar.gz"
            extract("https://github.com/WebAssembly/wasi-sdk/releases/download/wasi-sdk-35/$archive",
                archive, wasiSha, it, offline)
        }
    }
    val versions = sdk.resolve("VERSION").readLines()
    check("wasi-libc: 1b72a152edb3" in versions && "llvm: 5b10d2d74929" in versions)
    val exports = "malloc,free,qkt_open,qkt_close,qkt_eval,qkt_result,qkt_size,qkt_version,strlen,qkt_read,qkt_write"
    val generated = resolve("build/web/generated").apply { mkdirs() }
    val output = "build/web/quickjs.wasm"
    runTool(sdk.resolve("bin/clang").absolutePath, "-Os", "-flto", "-DNDEBUG", "-std=gnu11", "-I$source",
        "-D_WASI_EMULATED_PROCESS_CLOCKS", "-D_WASI_EMULATED_SIGNAL", "-mexec-model=reactor",
        "-Wl,-z,stack-size=2097152", "-Wl,--strip-all",
        *exports.split(',').map { "-Wl,--export=$it" }.toTypedArray(),
        *modules.map { "$source/$it.c" }.toTypedArray(), "native/quickjs_kt.c", "native/wasi.c",
        "-lwasi-emulated-process-clocks", "-lwasi-emulated-signal", "-o", output)
    val binary = Base64.getEncoder().encodeToString(resolve(output).readBytes())
    generated.resolve("QuickJsBinary.kt").writeText(
        "package it.skrape.quickjs\n\ninternal fun quickJsBinary(): String = \"$binary\"\n",
    )
}
