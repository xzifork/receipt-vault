package com.receiptvault.app

import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * docs/CONSTRAINTS.md, rule 16: `versionCode` only grows, because a lower one cannot update the app. Runs the release
 * scripts (scripts/check-release.sh, which release.yml runs before building, and scripts/prepare-release.sh) in a
 * throwaway git repository with release tags: the next release's versionCode is exactly 1 more than the highest
 * versionCode of every release tag, whatever their version numbers, and 1 for the first release.
 *
 * The signing half of the rule is checked on the built APK by release.yml (certificate SHA-256).
 */
class ReleaseScriptsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var repo: File

    private class Run(val exitCode: Int, val output: String)

    /** The repository's scripts/ directory (unit tests run in app/). */
    private val scriptsDir: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "scripts") }
        .first { File(it, "check-release.sh").isFile }

    @Before
    fun setUp() {
        repo = tmp.newFolder("repo")
        listOf("check-release.sh", "prepare-release.sh").forEach {
            File(scriptsDir, it).copyTo(File(repo, "scripts/$it"))
        }
        git("init", "-q", "-b", "main")
    }

    private fun run(vararg command: String): Run {
        val process = ProcessBuilder(*command)
            .directory(repo)
            .redirectErrorStream(true)
            .apply {
                val env = environment()
                // Nothing from the calling environment (CI's GITHUB_OUTPUT, a user's git config) reaches the scripts.
                env.keys.filter { it.startsWith("GIT_") || it.startsWith("GITHUB_") || it.startsWith("RELEASE_") }
                    .forEach { env.remove(it) }
                env["GIT_CONFIG_GLOBAL"] = "/dev/null"
                env["GIT_CONFIG_NOSYSTEM"] = "1"
                env["GIT_AUTHOR_NAME"] = "Test"
                env["GIT_AUTHOR_EMAIL"] = "test@example.invalid"
                env["GIT_COMMITTER_NAME"] = "Test"
                env["GIT_COMMITTER_EMAIL"] = "test@example.invalid"
                // The commit to release is the checked-out one (no origin/main here).
                env["RELEASE_MAIN_REF"] = "HEAD"
            }
            .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor(60, TimeUnit.SECONDS)) { "Timed out: ${command.joinToString(" ")}" }
        return Run(process.exitValue(), output)
    }

    private fun git(vararg args: String) {
        val result = run("git", "-c", "commit.gpgsign=false", "-c", "tag.gpgsign=false", *args)
        check(result.exitCode == 0) { "git ${args.joinToString(" ")} failed: ${result.output}" }
    }

    private val properties get() = File(repo, "app/release.properties")

    private fun setVersionCode(code: Int) {
        properties.parentFile!!.mkdirs()
        properties.writeText("versionCode=$code\n")
    }

    private fun writeNotes(version: String) {
        File(repo, "docs/release-notes/$version.md").apply { parentFile!!.mkdirs() }.writeText("# $version\n\nNotes.\n")
    }

    /** Commits [code] and the notes of [version], and tags the commit as a release, as release.yml does. */
    private fun released(version: String, code: Int) {
        setVersionCode(code)
        writeNotes(version)
        git("add", "-A")
        git("commit", "-q", "-m", "Release $version")
        git("tag", "v$version")
    }

    /** The state of a release PR for [version] with [code], committed on main. */
    private fun releasePr(version: String, code: Int) {
        setVersionCode(code)
        writeNotes(version)
        git("add", "-A")
        git("commit", "-q", "-m", "Prepare $version")
    }

    private fun checkRelease(version: String) = run("bash", "scripts/check-release.sh", "v$version")

    private fun prepareRelease(version: String) = run("bash", "scripts/prepare-release.sh", version)

    private fun assertPasses(run: Run) = assertEquals(run.output, 0, run.exitCode)

    private fun assertFails(run: Run) = assertEquals(run.output, 1, run.exitCode)

    /** Three releases; the fix release on the older line carries the highest versionCode (3). */
    private fun threeReleases() {
        released("0.1.0", 1)
        released("0.2.0", 2)
        released("0.1.1", 3)
    }

    @Test
    fun check_theFirstRelease_needsVersionCode1() {
        releasePr("0.1.0", 1)
        val run = checkRelease("0.1.0")
        assertPasses(run)
        assertTrue(run.output, run.output.contains("version-code=1\n"))

        releasePr("0.1.0", 2)
        assertFails(checkRelease("0.1.0"))
    }

    @Test
    fun check_theNextRelease_isExactlyOneMoreThanTheHighestReleaseTag_whateverTheVersionNumbers() {
        threeReleases()
        for (code in listOf(2, 3, 5)) {
            releasePr("0.3.0", code)
            assertFails(checkRelease("0.3.0"))
        }
        releasePr("0.3.0", 4)
        val run = checkRelease("0.3.0")
        assertPasses(run)
        assertTrue(run.output, run.output.contains("version-code=4\n"))
    }

    @Test
    fun check_aReleaseTagWithoutAVersionCode_fails() {
        released("0.1.0", 1)
        properties.writeText("# no versionCode\n")
        git("commit", "-q", "-am", "Broken")
        git("tag", "v0.2.0")
        releasePr("0.3.0", 2)
        assertFails(checkRelease("0.3.0"))
    }

    @Test
    fun prepare_theFirstRelease_keepsVersionCode1_andRefusesAnyOther() {
        releasePr("0.1.0", 1)
        assertPasses(prepareRelease("0.1.0"))
        assertEquals("versionCode=1\n", properties.readText())

        releasePr("0.1.0", 2)
        assertFails(prepareRelease("0.1.0"))
        assertEquals("versionCode=2\n", properties.readText())
    }

    @Test
    fun prepare_raisesToOneMoreThanTheHighestReleaseTag_once_andCheckAgrees() {
        threeReleases()
        writeNotes("0.3.0")

        assertPasses(prepareRelease("0.3.0"))
        assertEquals("versionCode=4\n", properties.readText())
        // Running it again does not raise it again.
        assertPasses(prepareRelease("0.3.0"))
        assertEquals("versionCode=4\n", properties.readText())

        git("add", "-A")
        git("commit", "-q", "-m", "Prepare 0.3.0")
        assertPasses(checkRelease("0.3.0"))
    }

    @Test
    fun prepare_refusesAVersionCodeAboveTheNextOne_andLeavesItAsItIs() {
        threeReleases()
        releasePr("0.3.0", 6)
        assertFails(prepareRelease("0.3.0"))
        assertEquals("versionCode=6\n", properties.readText())
    }
}
