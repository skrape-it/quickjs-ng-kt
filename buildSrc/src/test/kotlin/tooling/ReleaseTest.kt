package tooling

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReleaseTest {
    private val version = "0.18.0-3"
    private val sha = "a".repeat(40)
    private val ref = "refs/tags/$version"
    private val env = mapOf(
        "GITHUB_REPOSITORY" to "skrape-it/quickjs-ng-kt", "GITHUB_EVENT_NAME" to "push",
        "GITHUB_REF" to ref, "GITHUB_SHA" to sha, "GITHUB_RUN_ATTEMPT" to "1", "RELEASE_VERSION" to version,
    )
    private val event = mapOf("created" to true, "deleted" to false, "forced" to false, "ref" to ref)
    private val commit = mapOf("type" to "commit", "sha" to sha)

    private fun mode(
        variables: Map<String, String> = env,
        push: Map<String, Any> = event,
        tag: Map<String, String> = commit,
        main: String = sha,
    ) = releaseMode(version, sha, variables, { push }) {
        when (it) {
            "ref/tags/$version" -> tag
            "tags/annotation" -> commit
            "ref/heads/main" -> mapOf("sha" to main)
            else -> error("Unexpected git call $it")
        }
    }

    @Test
    fun acceptsNewAnnotatedAndLightweightTagsOnMain() {
        assertEquals(Mode.AUTOMATIC, mode())
        assertEquals(Mode.AUTOMATIC, mode(tag = mapOf("type" to "tag", "sha" to "annotation")))
    }

    @Test
    fun rejectsMovedOrRepeatedTagsAndMismatchedCommits() {
        for (change in listOf(
            "GITHUB_REF" to "refs/heads/main", "GITHUB_REPOSITORY" to "fork/quickjs-ng-kt",
            "GITHUB_RUN_ATTEMPT" to "2", "RELEASE_VERSION" to "1.2.3-999",
            "GITHUB_REF" to "refs/tags/1.2.3-999", "GITHUB_SHA" to "other",
        )) assertFailsWith<IllegalArgumentException> { mode(env + change) }
        for (change in listOf("created" to false, "forced" to true, "deleted" to true, "ref" to "other")) {
            assertFailsWith<IllegalArgumentException> { mode(push = event + change) }
        }
        assertFailsWith<IllegalArgumentException> { mode(main = "moved") }
        assertFailsWith<IllegalArgumentException> { mode(tag = commit + ("sha" to "moved")) }
    }

    @Test
    fun manualRunsOnlyValidateReviewedMain() {
        val manual = env + mapOf("GITHUB_REF" to "refs/heads/main", "GITHUB_EVENT_NAME" to "workflow_dispatch", "REVIEWED_SHA" to sha)
        assertEquals(Mode.USER_MANAGED, mode(manual))
        assertFailsWith<IllegalArgumentException> { mode(manual + ("REVIEWED_SHA" to "other")) }
        assertFailsWith<IllegalArgumentException> { mode(manual + ("GITHUB_REF" to ref)) }
    }

    @Test
    fun onlyAConfirmedMissingPomAllowsAnUpload() {
        checkUnpublished(404)
        for (code in listOf(200, 301, 401, 429, 503)) assertFailsWith<IllegalStateException> { checkUnpublished(code) }
    }

    @Test
    fun validationIsOnlyTerminalForManualRuns() {
        fun done(mode: Mode, state: String, id: String = "current") =
            deploymentComplete(mode, "current", mapOf("deploymentId" to id, "deploymentState" to state))
        for (mode in Mode.entries) {
            assertFalse(done(mode, "VALIDATING"))
            assertFailsWith<IllegalStateException> { done(mode, "FAILED") }
            assertFailsWith<IllegalStateException> { done(mode, "VALIDATED", "other") }
        }
        assertTrue(done(Mode.USER_MANAGED, "VALIDATED"))
        assertFailsWith<IllegalStateException> { done(Mode.USER_MANAGED, "PUBLISHED") }
        assertFalse(done(Mode.AUTOMATIC, "VALIDATED"))
        assertFalse(done(Mode.AUTOMATIC, "PUBLISHING"))
        assertTrue(done(Mode.AUTOMATIC, "PUBLISHED"))
    }
}
