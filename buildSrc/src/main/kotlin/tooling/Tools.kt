package tooling

import java.io.File
import java.security.MessageDigest
import java.util.HexFormat

internal fun ByteArray.digest(algorithm: String = "SHA-256"): String =
    HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(this))

internal fun File.runTool(vararg args: String, capture: Boolean = false, env: Map<String, String> = emptyMap()): String {
    val builder = ProcessBuilder(*args).directory(this).redirectError(ProcessBuilder.Redirect.INHERIT)
    val environment = builder.environment()
    environment.keys.removeIf { it.startsWith("CENTRAL_") || it.startsWith("ORG_GRADLE_PROJECT_signing") }
    environment.putAll(env)
    if (!capture) builder.redirectErrorStream(true)
    val process = builder.start()
    process.outputStream.close()
    val result = process.inputStream.use { stream ->
        if (capture) stream.bufferedReader().readText().trim() else {
            stream.transferTo(System.out)
            ""
        }
    }
    check(process.waitFor() == 0) { "Failed to run ${args.first()} in $this" }
    return result
}

internal fun File.download(url: String, destination: File) {
    destination.parentFile.mkdirs()
    runTool("curl", "-fsSL", "--proto", "=https", "--proto-redir", "=https", "--retry", "3",
        "--connect-timeout", "20", "--max-time", "300", url, "-o", destination.absolutePath)
}
