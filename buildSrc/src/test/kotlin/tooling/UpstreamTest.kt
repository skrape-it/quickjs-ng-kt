package tooling

import java.io.File
import java.util.Properties
import org.junit.jupiter.api.io.TempDir
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class UpstreamTest {
    private val hash = "a".repeat(64)
    private val pin = Properties().apply {
        setProperty("version", "0.9.9")
        setProperty("revision", "3")
        setProperty("sha256", hash)
    }

    @Test
    fun acceptsOnlyStableReleaseTags() {
        val release = mapOf("tag_name" to "v0.10.0", "draft" to false, "prerelease" to false)
        assertEquals("0.10.0", releaseVersion(release))
        for (invalid in listOf("0.10.0", "v0.10.0-beta", "v0.10.0\nrevision=4", "v0.010.0", "v../main")) {
            assertFailsWith<IllegalArgumentException> { releaseVersion(release + ("tag_name" to invalid)) }
        }
        for (flag in listOf("draft", "prerelease")) {
            assertFailsWith<IllegalArgumentException> { releaseVersion(release + (flag to true)) }
        }
    }

    @Test
    fun identicalAndOlderVersionsNeverDownloadSource() {
        assertNull(planUpdate(pin, "0.9.9", false) { error("unexpected download") })
        assertFailsWith<IllegalStateException> {
            planUpdate(pin, "0.8.11", false) { throw AssertionError("unexpected download") }
        }
    }

    @Test
    fun comparesVersionsNumericallyAndStartsAtRevisionOne() {
        for (version in listOf("0.9.10", "0.10.0", "1.0.0")) {
            val plan = planUpdate(pin, version, false) {
                assertEquals(version, it)
                "b".repeat(64)
            }
            assertEquals("version=$version\nrevision=1\nsha=${"b".repeat(64)}\n", plan)
        }
    }

    @Test
    fun rehearsalKeepsThePinnedRevisionAndRejectsChangedSource() {
        val plan = planUpdate(pin, "0.10.0", true) {
            assertEquals("0.9.9", it)
            hash
        }
        assertEquals("version=0.9.9\nrevision=3\nsha=$hash\n", plan)
        assertFailsWith<IllegalStateException> { planUpdate(pin, "0.9.9", true) { "b".repeat(64) } }
    }

    @Test
    fun onlyReplacesManifestWhenAllFourCandidateArchivesExist(@TempDir root: File) {
        val version = "0.10.0-1-rc.1"
        val manifest = root.resolve("sdk.sha256").apply { writeText("original") }
        val bundles = root.resolve("build/distributions").apply { mkdirs() }
        val names = listOf("linuxArm64", "linuxX64", "macosArm64", "wasmWasi").map { "quickjs-ng-kt-$version-$it.zip" }
        names.take(3).forEach { bundles.resolve(it).writeText(it) }
        bundles.resolve("quickjs-ng-kt-0.9.9-3-rc.1-wasmWasi.zip").writeText("stale")
        assertFailsWith<IllegalStateException> { root.writeCandidateChecksums(version) }
        assertEquals("original", manifest.readText())
        bundles.resolve(names.last()).writeText(names.last())
        root.writeCandidateChecksums(version)
        assertEquals(names.map { "${it.toByteArray().digest()}  it/skrape/quickjs-ng-kt/$version/$it" }, manifest.readLines())
        assertFailsWith<IllegalArgumentException> { root.writeCandidateChecksums("0.10.0-1") }
    }
}
