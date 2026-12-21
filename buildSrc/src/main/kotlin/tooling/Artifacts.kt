package tooling

import groovy.json.JsonSlurper
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

private const val module = "quickjs-ng-kt"
private val web = setOf("$module-js", "$module-wasm-js", "$module-wasm-wasi")
private val checksums = setOf("md5", "sha1", "sha256", "sha512")
internal fun json(text: String): Map<*, *> = JsonSlurper().parseText(text) as Map<*, *>
private fun Map<*, *>.objects(key: String) = (get(key) as? List<*>).orEmpty().map { it as Map<*, *> }

private val ZipFile.paths get() = entries().asSequence().map { it.name }.toSet()
private fun ZipFile.bytes(path: String) = getInputStream(checkNotNull(getEntry(path)) { "Missing $path in $name" })
    .use { it.readBytes() }

private fun File.checkSources(target: String) = ZipFile(this).use { jar ->
    val files = jar.paths
    check(files.none { it.endsWith("QuickJsBinary.kt") || it.endsWith(".wasm") }) { "Generated engine in $name" }
    if (target in web || target == module) {
        val inputs = listOf("tooling/Tools.kt", "tooling/WebEngine.kt", "native/wasi.c", "native/quickjs_kt.c",
            "native/quickjs_kt.h", "upstream.properties", "LICENSE", "QUICKJS-LICENSE")
        check(files.containsAll(inputs)) { "Missing engine build inputs in $name" }
    }
}

private fun File.checkDocs(target: String, version: String, guide: ByteArray) = ZipFile(this).use { jar ->
    if (target == module) {
        check(jar.bytes("API.md").contentEquals(guide)) { "Incomplete API guide" }
    } else {
        val link = "https://repo.maven.apache.org/maven2/it/skrape/$module/$version/$module-$version-javadoc.jar"
        check(jar.paths == setOf("README.md") && link in jar.bytes("README.md").decodeToString()) {
            "Expected a reference to the shared API guide in $name"
        }
    }
}

private fun File.checkArchive(root: File) = ZipFile(this).use { zip ->
    for (entry in zip.entries()) {
        val bytes = zip.getInputStream(entry).use { it.readBytes() }
        check(!bytes.toString(Charsets.ISO_8859_1).contains(root.absolutePath)) { "Build path in $name" }
    }
    if (extension == "aar") {
        val abis = zip.paths.filter { it.endsWith("/libquickjs_kt.so") }.map { it.split('/')[1] }.toSet()
        check(abis == androidAbis.keys) { "Unexpected Android ABIs $abis" }
        ZipInputStream(zip.bytes("classes.jar").inputStream()).use { classes ->
            check(generateSequence { classes.nextEntry }.any {
                it.name == "META-INF/$module/NOTICES.txt" && classes.readBytes().contentEquals(root.resolve("build/NOTICES.txt").readBytes())
            }) { "Missing Android notices" }
        }
        check("it.skrape.quickjs.Jni" in zip.bytes("proguard.txt").decodeToString())
    }
}

private fun File.snapshotVersion(): String {
    val factory = DocumentBuilderFactory.newInstance().apply {
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    }
    return factory.newDocumentBuilder().parse(resolve("maven-metadata.xml")).getElementsByTagName("value").item(0).textContent
}

private fun File.checkMetadata(targets: Set<String>, version: String): Set<File> = buildSet {
    val metadata = json(readText())
    val component = metadata["component"] as Map<*, *>
    check(component["group"] == "it.skrape" && component["module"] == module && component["version"] == version)
    val variants = metadata.objects("variants")
    if (parentFile.parentFile.name == module) {
        val links = variants.mapNotNull { it["available-at"] as? Map<*, *> }
        check(links.map { it["module"] }.toSet() == targets - module &&
            links.all { it["group"] == "it.skrape" && it["version"] == version }) { "Incomplete target metadata" }
        add(resolveSibling("$nameWithoutExtension-kotlin-tooling-metadata.json"))
    }
    for (variant in variants) for (item in variant.objects("files")) {
        val url = item["url"] as String
        check(File(url).name == url && url.startsWith(nameWithoutExtension)) { "Unexpected artifact URL" }
        val file = resolveSibling(url)
        check(file.readBytes().digest() == item["sha256"]) { "Inconsistent metadata for $url" }
        add(file)
    }
}

private fun File.checkSdks(repository: File, version: String): List<File> {
    val pins = resolve("sdk.sha256").readLines()
    val targets = setOf("macosArm64.zip", "linuxX64.zip", "linuxArm64.zip", "wasmWasi.zip")
    check(pins.size == targets.size && pins.map { it.substringAfterLast('-') }.toSet() == targets)
    return pins.map { line ->
        val (digest, path) = line.split("  ")
        val pinned = File(path).parentFile.name
        check(version == pinned || version == pinned.removeSuffix("-rc.1"))
        val file = repository.resolve(path.replace(pinned, version))
        check(file.parentFile == repository.resolve("it/skrape/$module/$version") && file.readBytes().digest() == digest) {
            "Unreviewed SDK $file"
        }
        if (file.name.endsWith("-wasmWasi.zip")) {
            ZipFile(file).use { check(it.paths == setOf("quickjs.wasm", "NOTICES.txt")) }
        }
        file
    }
}

fun File.audit(repository: File, version: String) {
    val base = repository.resolve("it/skrape")
    val targets = base.listFiles().orEmpty().filter { it.name.startsWith(module) && it.resolve(version).isDirectory }
        .map { it.name }.toSet()
    check(targets.size == 18 && targets.containsAll(web + module)) { "Expected 18 publications, got $targets" }
    val expected = mutableSetOf<File>()
    val files = mutableSetOf<File>()
    val snapshot = version.endsWith("-SNAPSHOT")
    for (target in targets) {
        val folder = base.resolve("$target/$version")
        val prefix = "$target-${if (snapshot) folder.snapshotVersion() else version}"
        val payload = folder.listFiles().orEmpty().filter { !snapshot || it.name.startsWith(prefix) }
        files.addAll(payload)
        fun artifact(suffix: String) = folder.resolve(prefix + suffix).also { expected.add(it) }
        artifact("-sources.jar").checkSources(target)
        val notices = artifact("-notices.txt")
        if (target in web) check(notices.readText().endsWith(resolve("native/web-NOTICES.txt").readText()))
        if (snapshot) continue
        if (!version.endsWith("-rc.1")) artifact("-javadoc.jar").checkDocs(target, version, resolve("API.md").readBytes())
        artifact(".pom")
        expected += artifact(".module").checkMetadata(targets, version)
    }
    check(files.count { it.extension == "aar" } == 1)
    files.filter { it.extension in setOf("jar", "klib", "aar", "zip") }.forEach { it.checkArchive(this) }
    if (snapshot) return
    expected += checkSdks(repository, version)
    val all = expected.toMutableSet()
    for (file in expected) {
        val bytes = file.readBytes()
        for (extension in checksums) {
            val checksum = file.resolveSibling("${file.name}.$extension")
            check(checksum.readText().trim() == bytes.digest(extension)) { "Bad $extension for $file" }
            all.add(checksum)
        }
    }
    check(files == all) { "Publication mismatch. Missing ${all - files}, unexpected ${files - all}" }
    println("${expected.size} files, ${expected.sumOf(File::length)} bytes")
}
