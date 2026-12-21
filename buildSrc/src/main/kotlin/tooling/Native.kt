package tooling

import java.io.File

private const val llvm = "llvm-21-aarch64-macos-essentials-97"
private const val mingw = "msys2-mingw-w64-x86_64-2"
private val dependencies get() = File(System.getenv("KONAN_DATA_DIR") ?: "${System.getProperty("user.home")}/.konan", "dependencies")

private data class Linux(val name: String, val arch: String, val glibc: String) {
    val triple = "$arch-unknown-linux-gnu"
    val gcc get() = dependencies.resolve("$triple-gcc-8.3.0-glibc-$glibc-kernel-4.9-2")
}

private val linux = listOf(Linux("linuxX64", "x86_64", "2.19"), Linux("linuxArm64", "aarch64", "2.25"))

fun File.provisionSysroots() {
    val compiler = File(resolve("build/konan.txt").readText().trim(), "bin/konanc")
    val roots = mapOf("linux_x64" to linux.first().gcc, "linux_arm64" to linux.last().gcc,
        "mingw_x64" to dependencies.resolve(mingw), "macos_arm64" to dependencies.resolve(llvm))
    for ((target, root) in roots) if (!root.isDirectory) {
        resolve("build/probe.kt").writeText("fun main() {}\n")
        runTool(compiler.path, "build/probe.kt", "-target", target, "-o", "build/probe")
        check(root.isDirectory) { "Missing Kotlin/Native sysroot $root" }
    }
}

private fun File.compiler(target: String, shared: Boolean = false): List<String> {
    val tools = dependencies.resolve("$llvm/bin")
    fun sdk(name: String) = runTool("xcrun", "--sdk", name, "--show-sdk-path", capture = true)
    fun apple(name: String, triple: String) =
        listOf("xcrun", "--sdk", name, "clang", "-isysroot", sdk(name), "-target", triple)
    val clang = listOf("$tools/clang") + if (shared) listOf("-fuse-ld=lld") else emptyList()
    linux.find { it.name == target }?.let {
        val gcc = if (shared) listOf("--gcc-toolchain=${it.gcc}") else emptyList()
        return clang + "--target=${it.triple}" + gcc + "--sysroot=${it.gcc}/${it.triple}/sysroot"
    }
    return when (target) {
        "macosArm64" -> listOf("xcrun", "clang", "-isysroot", sdk("macosx"), "-mmacosx-version-min=14.0")
        "mingwX64" -> clang + listOf("--target=x86_64-w64-windows-gnu", "--sysroot=$dependencies/$mingw/x86_64-w64-mingw32") +
            if (shared) listOf("-L$dependencies/$mingw/lib/gcc/x86_64-w64-mingw32/9.2.0")
            else listOf("-D_WIN32_WINNT=0x0601", "-DWIN32_LEAN_AND_MEAN")
        "iosArm64" -> apple("iphoneos", "arm64-apple-ios15.0")
        "iosSimulatorArm64" -> apple("iphonesimulator", "arm64-apple-ios15.0-simulator")
        "iosX64" -> apple("iphonesimulator", "x86_64-apple-ios15.0-simulator")
        "tvosArm64" -> apple("appletvos", "arm64-apple-tvos15.0")
        "tvosSimulatorArm64" -> apple("appletvsimulator", "arm64-apple-tvos15.0-simulator")
        "watchosArm64" -> apple("watchos", "arm64_32-apple-watchos8.0")
        "watchosDeviceArm64" -> apple("watchos", "arm64-apple-watchos8.0")
        "watchosSimulatorArm64" -> apple("watchsimulator", "arm64-apple-watchos8.0-simulator")
        else -> error("Unknown target $target")
    }
}

fun File.compileSdk(source: String, target: String) {
    val out = "build/sdk/$target"
    val directory = resolve(out).apply { mkdirs() }
    for (name in listOf("$source/quickjs.h", "build/NOTICES.txt", "QUICKJS-LICENSE")) {
        val file = resolve(name)
        file.copyTo(directory.resolve(file.name), overwrite = true)
    }
    val cc = compiler(target).toTypedArray()
    val ar = dependencies.resolve("$llvm/bin/llvm-ar").path
    for (module in modules) {
        runTool(*cc, "-O3", "-std=gnu11", "-fPIC", "-c", "$source/$module.c", "-o", "$out/$module.o")
    }
    runTool(ar, "rcs", "$out/libquickjs.a", *modules.map { "$out/$it.o" }.toTypedArray())
    runTool(*cc, "-O2", "-std=gnu11", "-fPIC", "-I$source", "-c", "native/quickjs_kt.c", "-o", "$out/quickjs_kt.o")
    runTool(ar, "rcs", "$out/libquickjs_kt.a", "$out/quickjs_kt.o")
    if (target == "macosArm64") {
        runTool(*cc, "-O2", "-std=gnu11", "$source/qjsc.c", "$source/quickjs-libc.c", "$out/libquickjs.a", "-o", "$out/qjsc")
    }
}

fun File.buildDesktopJni() {
    val out = resolve("build/jni/it/skrape/quickjs").apply { mkdirs() }
    resolve("build/NOTICES.txt").copyTo(out.resolve("NOTICES.txt"), overwrite = true)
    val include = "${System.getProperty("java.home")}/include"
    fun link(target: String, name: String, vararg flags: String) {
        val lib = "build/sdk/$target"
        val dir = out.resolve(target).apply { mkdirs() }
        runTool(*compiler(target, shared = true).toTypedArray(), *flags, "-O2", "-I$include", "-I$include/darwin",
            "native/jni.c", "$lib/libquickjs_kt.a", "$lib/libquickjs.a", "-o", dir.resolve(name).relativeTo(this).path)
    }
    link("macosArm64", "libquickjs_kt.dylib", "-dynamiclib", "-Wl,-exported_symbol,_Java_it_skrape_quickjs_Jni_*")
    for (target in linux) link(target.name, "libquickjs_kt.so", "-shared", "-fPIC", "-pthread", "-lm",
        "-Wl,-z,defs,--exclude-libs,ALL,-s")
    link("mingwX64", "quickjs_kt.dll", "-shared", "-static", "-s", "-DJNIEXPORT=__declspec(dllexport)")
}

internal val androidAbis = mapOf("arm64-v8a" to "aarch64-linux-android", "armeabi-v7a" to "armv7a-linux-androideabi",
    "x86_64" to "x86_64-linux-android", "x86" to "i686-linux-android")

fun File.buildAndroidJni(ndk: String, source: String, destination: File) {
    val clang = File(ndk, "toolchains/llvm/prebuilt/darwin-x86_64/bin/clang")
    check(clang.canExecute()) { "Set ANDROID_NDK_HOME to the NDK r30 directory" }
    for ((abi, triple) in androidAbis) {
        val dir = destination.resolve(abi).apply { mkdirs() }
        runTool(clang.path, "--target=${triple}26", "-O3", "-std=gnu11", "-fPIC", "-shared", "-fvisibility=hidden",
            "-I$source", *modules.map { "$source/$it.c" }.toTypedArray(), "native/quickjs_kt.c", "native/jni.c",
            "-Wl,-z,defs,-z,max-page-size=16384,-s", "-lm", "-latomic", "-o", "$dir/libquickjs_kt.so")
    }
}
