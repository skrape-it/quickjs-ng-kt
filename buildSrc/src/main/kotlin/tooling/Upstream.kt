package tooling

import java.io.File
import java.util.Properties

internal val sdkTargets = listOf("linuxArm64", "linuxX64", "macosArm64", "wasmWasi")
private val versionPattern = Regex("""(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)""")

internal fun releaseVersion(release: Map<*, *>): String {
    val tag = release["tag_name"] as String
    require(release["draft"] == false && release["prerelease"] == false &&
        tag.startsWith("v") && versionPattern.matches(tag.drop(1))) { "Expected a stable QuickJS-NG vX.Y.Z release" }
    return tag.drop(1)
}

private fun File.latestVersion(): String {
    val path = "repos/quickjs-ng/quickjs/releases/latest"
    val latest = if (System.getenv("GH_TOKEN").isNullOrEmpty()) {
        runTool("curl", "-fsS", "--retry", "2", "--max-time", "20", "https://api.github.com/$path", capture = true)
    } else {
        runTool("gh", "api", path, capture = true)
    }
    return releaseVersion(json(latest))
}

fun File.checkUpstream(version: String) {
    val latest = latestVersion()
    check(latest == version) { "QuickJS-NG upstream is v$latest. Review the pinned v$version and its checksum." }
    println("QuickJS-NG v$latest matches the reviewed pin")
}

internal fun needsUpdate(current: String, latest: String): Boolean {
    require(versionPattern.matches(current) && versionPattern.matches(latest))
    val old = current.split('.').map(String::toInt)
    val next = latest.split('.').map(String::toInt)
    val changed = old.indices.firstOrNull { old[it] != next[it] } ?: return false
    check(next[changed] > old[changed]) { "Refusing to downgrade QuickJS-NG from $current to $latest" }
    return true
}

// The Linux job hashes the source independently of the macOS build that consumes it.
fun File.planUpstreamUpdate(pin: Properties, rehearse: Boolean, output: File) {
    val plan = planUpdate(pin, latestVersion(), rehearse) { version ->
        val archive = resolve("build/upstream/plan-$version.tar.gz")
        download(engineUrl(version), archive)
        archive.readBytes().digest()
    }
    if (plan == null) {
        println("QuickJS-NG v${pin.getProperty("version")} is up to date")
        return
    }
    output.appendText(plan)
    print(plan)
}

internal fun planUpdate(pin: Properties, latest: String, rehearse: Boolean, checksum: (String) -> String): String? {
    val current = pin.getProperty("version")
    if (!needsUpdate(current, latest) && !rehearse) return null
    val version = if (rehearse) current else latest
    val revision = if (rehearse) pin.getProperty("revision") else "1"
    require(revision.matches(Regex("[1-9][0-9]*")))
    val sha = checksum(version)
    require(sha.matches(Regex("[a-f0-9]{64}")))
    if (rehearse) check(sha == pin.getProperty("sha256")) { "Source checksum changed for v$current" }
    return "version=$version\nrevision=$revision\nsha=$sha\n"
}

internal fun sdkManifest(directory: File, version: String): String {
    require(version.endsWith("-rc.1"))
    return sdkTargets.joinToString("") { target ->
        val name = "quickjs-ng-kt-$version-$target.zip"
        val archive = directory.resolve(name)
        check(archive.isFile && archive.length() > 0) { "Missing SDK $name" }
        "${archive.readBytes().digest()}  it/skrape/quickjs-ng-kt/$version/$name\n"
    }
}

fun File.writeCandidateChecksums(version: String) {
    val manifest = sdkManifest(resolve("build/distributions"), version)
    resolve("sdk.sha256").writeText(manifest)
    print(manifest)
}
