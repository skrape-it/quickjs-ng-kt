package it.skrape.quickjs

import java.nio.file.Files

internal fun loadQuickJs(owner: Class<*>) {
    val os = System.getProperty("os.name").lowercase()
    val arch = System.getProperty("os.arch").lowercase()
    val arm = arch == "aarch64" || arch == "arm64"
    val x64 = arch == "amd64" || arch == "x86_64"
    val target = when {
        os.startsWith("mac") && arm -> "macosArm64"
        os == "linux" && arm -> "linuxArm64"
        os == "linux" && x64 -> "linuxX64"
        os.startsWith("windows") && x64 -> "mingwX64"
        else -> throw UnsupportedOperationException("No QuickJS binary for $os ($arch)")
    }
    val name = System.mapLibraryName("quickjs_kt")
    val dir = Files.createTempDirectory("quickjs-ng-kt-").also { it.toFile().deleteOnExit() }
    val file = dir.resolve(name).also { it.toFile().deleteOnExit() }
    checkNotNull(owner.getResourceAsStream("$target/$name")) { "Missing QuickJS binary for $target" }
        .use { Files.copy(it, file) }
    System.load(file.toAbsolutePath().toString())
}
