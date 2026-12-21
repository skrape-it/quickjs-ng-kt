package tooling

import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import java.nio.file.Files
import java.time.Duration
import java.util.Base64
import java.util.UUID
import java.util.zip.ZipFile

private const val portal = "https://central.sonatype.com/api/v1/publisher"
private const val module = "quickjs-ng-kt"
private const val repo = "skrape-it/$module"

internal enum class Mode { USER_MANAGED, AUTOMATIC }

internal fun releaseMode(
    version: String,
    commit: String,
    env: Map<String, String>,
    event: () -> Map<*, *>,
    git: (String) -> Map<*, *>,
): Mode {
    require(env["GITHUB_REPOSITORY"] == repo && env["GITHUB_SHA"] == commit &&
        env["RELEASE_VERSION"] == version && version.matches(Regex("""\d+\.\d+\.\d+-\d+"""))) {
        "Expected $repo $version at $commit"
    }
    val ref = env["GITHUB_REF"]
    val mode = when (env["GITHUB_EVENT_NAME"]) {
        "workflow_dispatch" -> {
            require(ref == "refs/heads/main" && env["REVIEWED_SHA"] == commit) { "Expected reviewed main SHA" }
            Mode.USER_MANAGED
        }
        "push" -> {
            val push = event()
            require(env["GITHUB_RUN_ATTEMPT"] == "1" && ref == "refs/tags/$version" && push["ref"] == ref &&
                push["created"] == true && push["deleted"] == false && push["forced"] == false) {
                "Only a new tag may publish once"
            }
            val tag = git("ref/tags/$version")
            val target = if (tag["type"] == "tag") git("tags/${tag["sha"] as String}") else tag
            require(target["type"] == "commit" && target["sha"] == commit) { "Tag moved" }
            Mode.AUTOMATIC
        }
        else -> error("Expected a release tag or manual run")
    }
    require(git("ref/heads/main")["sha"] == commit) { "Release must point to current main" }
    return mode
}

private fun File.identity(version: String) = releaseMode(version,
    runTool("git", "rev-parse", "HEAD", capture = true), System.getenv(),
    event = { json(File(System.getenv("GITHUB_EVENT_PATH")).readText()) },
    git = { json(runTool("gh", "api", "repos/$repo/git/$it", "--jq", ".object", capture = true)) },
)

fun File.checkRelease(version: String) {
    println("Verified ${identity(version)} release $version")
}

internal fun deploymentComplete(mode: Mode, id: String, status: Map<*, *>): Boolean {
    check(status["deploymentId"] == id) { "Mismatched deployment id" }
    return when (val state = status["deploymentState"]) {
        "PENDING", "VALIDATING" -> false
        "VALIDATED" -> mode == Mode.USER_MANAGED
        "PUBLISHING" -> { check(mode == Mode.AUTOMATIC); false }
        "PUBLISHED" -> { check(mode == Mode.AUTOMATIC); true }
        else -> error("Unexpected deployment state $state. Inspect $id before retrying.")
    }
}

private fun summary(line: String) {
    println(line)
    System.getenv("GITHUB_STEP_SUMMARY")?.let { File(it).appendText("$line\n") }
}

fun secret(name: String): String = System.getenv(name).also {
    require(!it.isNullOrBlank() && !it.startsWith("__SET_SONATYPE_")) { "Missing $name" }
}

private fun File.bundle(version: String) = resolve("build/central/$module-$version-central.zip")

internal fun checkUnpublished(status: Int) = check(status == 404) {
    "Expected an unpublished version. Central returned HTTP $status"
}

fun File.deployCentral(version: String) {
    val mode = identity(version)
    val sha = System.getenv("GITHUB_SHA")
    val bundle = bundle(version)
    val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()
    if (mode == Mode.AUTOMATIC) {
        val pom = URI("https://repo.maven.apache.org/maven2/it/skrape/$module/$version/$module-$version.pom")
        val request = HttpRequest.newBuilder(pom).timeout(Duration.ofSeconds(30)).build()
        checkUnpublished(client.send(request, BodyHandlers.discarding()).statusCode())
    } else check(System.getenv("RELEASE_OPERATION") == "validate") { "Manual runs may only stage a validation" }

    val credentials = secret("CENTRAL_USERNAME") + ":" + secret("CENTRAL_PASSWORD")
    val token = Base64.getEncoder().encodeToString(credentials.toByteArray())
    fun post(endpoint: String, body: HttpRequest.BodyPublisher, type: String? = null): String {
        val request = HttpRequest.newBuilder(URI("$portal/$endpoint")).timeout(Duration.ofSeconds(150))
            .header("Authorization", "Bearer $token").apply { if (type != null) header("Content-Type", type) }
            .POST(body).build()
        val response = client.send(request, BodyHandlers.ofString())
        check(response.statusCode() in 200..299) { "Central HTTP ${response.statusCode()}. Inspect the portal before retrying." }
        return response.body().trim()
    }

    // Only poll status after this call. A lost upload response can still mean a deployment exists.
    val boundary = UUID.randomUUID().toString()
    val body = BodyPublishers.concat(
        BodyPublishers.ofString("--$boundary\r\nContent-Disposition: form-data; name=\"bundle\"; filename=\"${bundle.name}\"\r\n" +
            "Content-Type: application/octet-stream\r\n\r\n"),
        BodyPublishers.ofFile(bundle.toPath()),
        BodyPublishers.ofString("\r\n--$boundary--\r\n"),
    )
    val id = post("upload?publishingType=$mode&name=$module-$version-$sha", body, "multipart/form-data; boundary=$boundary")
    check(UUID.fromString(id).toString() == id)
    summary("Central deployment $id for $version at $sha")
    repeat(120) {
        val status = json(post("status?id=$id", BodyPublishers.noBody()))
        if (deploymentComplete(mode, id, status)) {
            summary("$module $version ${status["deploymentState"]}")
            return
        }
        Thread.sleep(10_000)
    }
    error("Deployment timed out. Check $id before retrying.")
}

fun File.verifySignatures(version: String) {
    val fingerprint = secret("SIGNER")
    require(fingerprint.matches(Regex("[a-fA-F0-9]{40}"))) { "Expected the primary signing fingerprint" }
    val home = Files.createTempDirectory("verify-signatures-").toFile()
    try {
        val key = home.resolve("signer.asc")
        try {
            download("https://keyserver.ubuntu.com/pks/lookup?op=get&search=0x$fingerprint", key)
        } catch (_: IllegalStateException) {
            download("https://keys.openpgp.org/vks/v1/by-fingerprint/$fingerprint", key)
        }
        fun gpg(vararg args: String) = runTool("gpg", "--homedir", home.path, "--batch", "--no-autostart", "--quiet", *args, capture = true)
        gpg("--import", key.path)
        val bundle = bundle(version)
        ZipFile(bundle).use { zip ->
            val entries = zip.entries().asSequence().filterNot { it.isDirectory }.toList()
            val files = entries.filter { it.name.substringAfterLast('.') !in setOf("asc", "md5", "sha1") }
            check(files.isNotEmpty() && entries.size == files.size * 4)
            for (file in files) {
                fun extract(suffix: String): String {
                    val out = home.resolve("payload$suffix")
                    zip.getInputStream(checkNotNull(zip.getEntry(file.name + suffix))).use { input ->
                        out.outputStream().use { input.copyTo(it) }
                    }
                    return out.path
                }
                gpg("--assert-signer", fingerprint, "--verify", extract(".asc"), extract(""))
            }
            summary("Verified ${files.size} signatures against $fingerprint")
        }
        summary("${bundle.readBytes().digest()}  ${bundle.name}")
    } finally {
        home.deleteRecursively()
    }
}

fun File.checkUpstream(version: String) {
    val latest = runTool("curl", "-fsS", "--retry", "2", "--max-time", "20",
        "https://api.github.com/repos/quickjs-ng/quickjs/releases/latest", capture = true)
    val tag = json(latest)["tag_name"] as String
    require(tag.matches(Regex("""v\d+\.\d+\.\d+""")))
    check(tag == "v$version") { "QuickJS-NG upstream is $tag. Review the pinned v$version and its checksum." }
    println("QuickJS-NG $tag matches the reviewed pin")
}
