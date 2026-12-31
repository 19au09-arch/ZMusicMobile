package com.zmusic.mobile.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GitHubUpdaterTest {

    @Test
    fun parseVersionTuple_and_isRemoteVersionNewer() {
        assertEquals(listOf(4, 4, 3), GitHubUpdater.parseVersionTuple("v4.4.3"))
        assertEquals(listOf(4, 10, 0), GitHubUpdater.parseVersionTuple("release-4.10.0"))
        assertEquals(listOf(0), GitHubUpdater.parseVersionTuple("invalid"))

        assertTrue(GitHubUpdater.isRemoteVersionNewer("v4.4.4", "4.4.3"))
        assertFalse(GitHubUpdater.isRemoteVersionNewer("v4.4.3", "4.4.3"))
        assertTrue(GitHubUpdater.isRemoteVersionNewer("4.10.0", "4.9.9"))
        assertFalse(GitHubUpdater.isRemoteVersionNewer("4.4.2", "4.4.3"))
    }

    @Test
    fun isTrustedGitHubReleaseUrl_validatesHostAndScheme() {
        assertTrue(GitHubUpdater.isTrustedGitHubReleaseUrl("https://github.com/19au09-arch/ZMusic/releases/download/v4.4.4/app.apk"))
        assertTrue(GitHubUpdater.isTrustedGitHubReleaseUrl("https://objects.githubusercontent.com/bucket/app.apk"))
        assertTrue(GitHubUpdater.isTrustedGitHubReleaseUrl("https://release-assets.githubusercontent.com/bucket/app.apk"))
        assertTrue(GitHubUpdater.isTrustedGitHubReleaseUrl("https://github-releases.githubusercontent.com/bucket/app.apk"))

        assertFalse(GitHubUpdater.isTrustedGitHubReleaseUrl("http://github.com/19au09-arch/ZMusic/releases/download/v4.4.4/app.apk"))
        assertFalse(GitHubUpdater.isTrustedGitHubReleaseUrl("https://github.com@evil.com/x.apk"))
        assertFalse(GitHubUpdater.isTrustedGitHubReleaseUrl("https://evil-github.com/x.apk"))
        assertFalse(GitHubUpdater.isTrustedGitHubReleaseUrl("https://evil.com/github.com/x.apk"))
        assertFalse(GitHubUpdater.isTrustedGitHubReleaseUrl(""))
    }

    @Test
    fun extractSha256FromText_handlesCommonFormats() {
        val hashOther = "a".repeat(64)
        val hashTarget = "B".repeat(64)
        val multiLine = """
            $hashOther  other-file.apk
            $hashTarget  ZMusicMobile-v4.4.4.apk
        """.trimIndent()
        assertEquals(
            hashTarget.lowercase(),
            GitHubUpdater.extractSha256FromText(multiLine, "ZMusicMobile-v4.4.4.apk")
        )

        val releaseNotes = """
            ## Changes
            - Fixed audio glitch
            SHA-256: $hashTarget
        """.trimIndent()
        assertEquals(
            hashTarget.lowercase(),
            GitHubUpdater.extractSha256FromText(releaseNotes, "ZMusicMobile-v4.4.4.apk")
        )

        val bareHash = "c".repeat(64)
        assertEquals(bareHash, GitHubUpdater.extractSha256FromText("  $bareHash  "))

        assertNull(GitHubUpdater.extractSha256FromText("SHA-256: 1234abcd"))
        assertNull(GitHubUpdater.extractSha256FromText("g".repeat(64)))
        assertNull(GitHubUpdater.extractSha256FromText(""))
    }

    @Test
    fun computeFileSha256_matchesKnownDigest() {
        val tmp = File.createTempFile("zmusic_sha_test", ".bin")
        try {
            tmp.writeText("zmusic-test", Charsets.UTF_8)
            assertEquals(
                "5c2f95f4c2ad86a2874a9bfb04cac268285d2897c5cc5019078f094a04f6f920",
                GitHubUpdater.computeFileSha256(tmp)
            )
        } finally {
            tmp.delete()
        }
    }
}
