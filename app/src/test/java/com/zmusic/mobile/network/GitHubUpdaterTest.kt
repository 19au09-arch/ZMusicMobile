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

    @Test
    fun parseAtomReleaseEntries_extractsTagTitleUrlAndNotes() {
        val hash = "8".repeat(64)
        val atom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <id>tag:github.com,2008:Repository/1473541022/v4.4.5</id>
                <updated>2026-12-31T15:00:08Z</updated>
                <link rel="alternate" type="text/html" href="https://github.com/19au09-arch/ZMusic/releases/tag/v4.4.5"/>
                <title>ZMusic &amp; Mobile v4.4.5</title>
                <content type="html">&lt;p&gt;Fixed updater&lt;/p&gt;&lt;p&gt;SHA-256: $hash&lt;/p&gt;</content>
              </entry>
              <entry>
                <id>tag:github.com,2008:Repository/1473541022/v4.4.4</id>
                <link rel="alternate" type="text/html" href="https://github.com/19au09-arch/ZMusic/releases/tag/v4.4.4"/>
                <title>ZMusic v4.4.4</title>
                <content>No content.</content>
              </entry>
            </feed>
        """.trimIndent()

        val entries = GitHubUpdater.parseAtomReleaseEntries(atom)
        assertEquals(2, entries.size)
        assertEquals("v4.4.5", entries[0].tag)
        assertEquals("ZMusic & Mobile v4.4.5", entries[0].title)
        assertEquals("https://github.com/19au09-arch/ZMusic/releases/tag/v4.4.5", entries[0].htmlUrl)
        assertEquals("Fixed updater\nSHA-256: $hash", entries[0].notes)
        assertEquals(hash, GitHubUpdater.extractSha256FromText(entries[0].notes))

        assertEquals("v4.4.4", entries[1].tag)
        assertEquals("", entries[1].notes)
    }

    @Test
    fun parseExpandedAssetsHtml_extractsPerAssetUrlSizeAndSha256WithoutMixing() {
        val zipSha = "1".repeat(64)
        val apkSha = "2".repeat(64)
        val html = """
            <ul>
              <li class="Box-row">
                <a href="/19au09-arch/ZMusic/releases/download/v4.4.4/ZMusic.v4.4.4.zip">
                  <span class="text-bold">ZMusic.v4.4.4.zip</span>
                </a>
                <span>sha256:$zipSha</span>
                <span>16.3 MB</span>
              </li>
              <li class="Box-row">
                <svg viewBox="0 0 16 16" width="16" height="16"><path d="M1 1"/></svg>
                <a href="/19au09-arch/ZMusic/releases/download/v4.4.4/ZMusicMobile-v4.4.4.apk">
                  <span class="text-bold">ZMusicMobile-v4.4.4.apk</span>
                </a>
                <span>sha256:$apkSha</span>
                <span>4.05 MB</span>
              </li>
              <li class="Box-row">
                <a href="https://evil.example.com/19au09-arch/ZMusic/releases/download/v4.4.4/fake.apk">fake.apk</a>
                <span>1.0 MB</span>
              </li>
            </ul>
        """.trimIndent()

        val assets = GitHubUpdater.parseExpandedAssetsHtml(html)
        assertEquals(2, assets.size)

        assertEquals("ZMusic.v4.4.4.zip", assets[0].fileName)
        assertEquals("https://github.com/19au09-arch/ZMusic/releases/download/v4.4.4/ZMusic.v4.4.4.zip", assets[0].downloadUrl)
        assertEquals(zipSha, assets[0].sha256)
        assertEquals((16.3 * 1024 * 1024).toLong(), assets[0].sizeBytes)

        assertEquals("ZMusicMobile-v4.4.4.apk", assets[1].fileName)
        assertEquals("https://github.com/19au09-arch/ZMusic/releases/download/v4.4.4/ZMusicMobile-v4.4.4.apk", assets[1].downloadUrl)
        assertEquals(apkSha, assets[1].sha256)
        assertEquals((4.05 * 1024 * 1024).toLong(), assets[1].sizeBytes)
    }

    @Test
    fun parseHumanSizeToBytes_parsesUnits() {
        assertEquals((14.4 * 1024 * 1024).toLong(), GitHubUpdater.parseHumanSizeToBytes("14.4 MB"))
        assertEquals((4.05 * 1024 * 1024).toLong(), GitHubUpdater.parseHumanSizeToBytes("Size: 4.05 MB"))
        assertEquals(512L * 1024L, GitHubUpdater.parseHumanSizeToBytes("512 KB"))
        assertEquals((1.5 * 1024 * 1024 * 1024).toLong(), GitHubUpdater.parseHumanSizeToBytes("1,5 GB"))
        assertEquals(1024L, GitHubUpdater.parseHumanSizeToBytes("1024 Bytes"))
        assertEquals(0L, GitHubUpdater.parseHumanSizeToBytes("sha256:000012b"))
    }

    @Test
    fun selectBestApkIndex_prefersMatchingBuildVariantAndFallsBack() {
        val mixed = listOf(
            "ZMusic.v4.4.4.zip",
            "ZMusicMobile-v4.4.4-debug.apk",
            "ZMusicMobile-v4.4.4.apk"
        )
        assertEquals(2, GitHubUpdater.selectBestApkIndex(mixed, preferDebug = false))
        assertEquals(1, GitHubUpdater.selectBestApkIndex(mixed, preferDebug = true))

        val singleDebug = listOf("ZMusic.v4.4.4.zip", "ZMusicMobile-v4.4.4-debug.apk")
        assertEquals(1, GitHubUpdater.selectBestApkIndex(singleDebug, preferDebug = false))

        assertEquals(-1, GitHubUpdater.selectBestApkIndex(listOf("ZMusic.v4.4.4.zip"), preferDebug = false))
    }

    @Test
    fun cleanReleaseNotesForDisplay_stripsSha256Lines() {
        val hash = "a".repeat(64)
        val raw = """
            ## Что нового
            - Нативная установка без браузера
            - Живой прогресс загрузки

            SHA-256: $hash
            $hash  ZMusicMobile-v4.4.4.apk
            $hash
        """.trimIndent()
        val expected = """
            ## Что нового
            - Нативная установка без браузера
            - Живой прогресс загрузки
        """.trimIndent()
        assertEquals(expected, GitHubUpdater.cleanReleaseNotesForDisplay(raw))
        assertEquals("", GitHubUpdater.cleanReleaseNotesForDisplay("SHA-256: $hash"))
    }
}
