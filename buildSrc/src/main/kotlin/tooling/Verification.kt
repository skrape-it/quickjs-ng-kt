package tooling

import java.io.File
import java.nio.file.Files
import java.time.Duration

fun File.verifyConsumer(mode: String?, offline: Boolean = false) {
    val flags = buildList {
        if (mode != null) add("-P$mode=true")
        if (offline) add("--offline")
        if (mode?.startsWith("central") == true) add("--refresh-dependencies")
    }
    val delays = when (mode) {
        "centralRelease" -> listOf(0L, 15, 45, 90, 180)
        "centralSnapshot" -> listOf(10L, 30, 60, 120)
        else -> listOf(0L)
    }
    for ((attempt, delay) in delays.withIndex()) {
        Thread.sleep(Duration.ofSeconds(delay))
        try {
            runTool("./gradlew", "-p", "consumer", "verifyConsumer", *flags.toTypedArray())
            return
        } catch (failure: IllegalStateException) {
            if (attempt == delays.lastIndex) throw failure
            println("Waiting for Maven Central propagation. Only the consumer will be retried.")
        }
    }
}

private const val browserRevision = "130189a802936a383c926a27ab07d82afac5a155"

fun File.verifyBrowser(checkout: File, staging: File, version: String) {
    require(!version.endsWith("-SNAPSHOT")) { "Use -PlocalCandidate=true or -PlocalRelease=true" }
    val work = Files.createTempDirectory(resolve("build").toPath(), "browser-").toFile()
    val archive = work.resolve("source.tar")
    checkout.runTool("git", "archive", "-o", archive.path, browserRevision)
    work.runTool("tar", "-xf", archive.path)
    val build = work.resolve("browser/dom/worker/build.gradle.kts")
    val source = build.readText()
    val old = "it.skrape:quickjs-ng-kt:0.18.0-1-SNAPSHOT"
    val filter = "mavenContent { snapshotsOnly() }"
    check(source.split(old).size == 2 && source.split(filter).size == 2) { "Review pinned browser dependency" }
    build.writeText(source.replace(old, "it.skrape:quickjs-ng-kt:$version").replace(filter, "mavenContent { releasesOnly() }"))
    val env = mapOf("ORG_GRADLE_PROJECT_quickJsRepository" to staging.absolutePath)
    work.runTool("bash", "browser/dom/worker/build.sh", env = env)
    work.runTool("./gradlew", ":browser:dom:verifyWorkers", ":browser:dom:jvmTest", "-PdomTests=true", "--rerun", env = env)
    val worker = work.resolve("browser/dom/worker/build")
    check(!worker.resolve("ng").exists())
    val notices = worker.resolve("bundle/it/skrape/dom/NATIVE-NOTICES.txt").readText()
    check("UNICODE LICENSE V3" in notices && "Kotlin/Native · LICENSE.txt" in notices)
    println("Verified browser worker and JVM consumer in $work")
}
