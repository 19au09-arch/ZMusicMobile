package com.zmusic.mobile.network

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.zmusic.mobile.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class GitHubReleaseInfo(
    val versionTag: String,
    val cleanVersion: String,
    val releaseName: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val htmlUrl: String,
    val isNewerThanCurrent: Boolean,
    val expectedSha256: String? = null,
    val sha256AssetUrl: String? = null
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val release: GitHubReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String, val latestTag: String, val note: String = "") : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

sealed class ApkVerificationResult {
    data class Valid(val sha256Hex: String, val signingCertSha256: String) : ApkVerificationResult()
    data class Invalid(val reason: String) : ApkVerificationResult()
}

sealed class ApkDownloadResult {
    data class Ready(val apkFile: File, val sha256Hex: String) : ApkDownloadResult()
    data class Failed(val reason: String, val isSignatureMismatch: Boolean = false) : ApkDownloadResult()
}

/**
 * Автообновление ZMusic Mobile через GitHub Releases (`19au09-arch/ZMusicMobile`).
 * Ищет последний релиз с прикреплённым `.apk`, сравнивает semver с BuildConfig.VERSION_NAME,
 * скачивает APK с прогрессом, проверяет SHA-256 и подпись сертификата, и запускает установку через FileProvider.
 */
object GitHubUpdater {
    const val DEFAULT_REPO = "19au09-arch/ZMusicMobile"
    val FALLBACK_REPOS: List<String> = listOf("19au09-arch/ZMusic")

    private const val MIN_APK_BYTES = 256 * 1024L
    private const val MAX_CHECKSUM_BYTES = 64 * 1024
    private const val MAX_ATOM_ENTRIES_TO_CHECK = 6

    internal data class AtomReleaseEntry(
        val tag: String,
        val title: String,
        val htmlUrl: String,
        val notes: String
    )

    internal data class ParsedWebAsset(
        val fileName: String,
        val downloadUrl: String,
        val sizeBytes: Long,
        val sha256: String?
    )

    private data class CachedApiResponse(
        val etag: String,
        val body: String
    )

    private val apiEtagCache = ConcurrentHashMap<String, CachedApiResponse>()

    private val PURE_HEX64_REGEX = Regex("""^[0-9a-fA-F]{64}$""")
    private val LABELED_SHA256_REGEX = Regex("""(?i)\bsha-?256[:=\s]+([0-9a-f]{64})\b""")
    private val INLINE_SHA256_DIGEST_REGEX = Regex("""(?i)\bsha256:([0-9a-f]{64})\b""")

    private val XML_ENTITY_REGEX = Regex("""&(#[xX][0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos);""")
    private val ATOM_ENTRY_REGEX = Regex("""<entry\b[^>]*>([\s\S]*?)</entry>""", RegexOption.IGNORE_CASE)
    private val ATOM_LINK_HREF_REGEX = Regex("""<link\b[^>]*\bhref="([^"]+)"[^>]*>""", RegexOption.IGNORE_CASE)
    private val ATOM_TITLE_REGEX = Regex("""<title\b[^>]*>([\s\S]*?)</title>""", RegexOption.IGNORE_CASE)
    private val ATOM_CONTENT_REGEX = Regex("""<content\b[^>]*>([\s\S]*?)</content>""", RegexOption.IGNORE_CASE)
    private val ATOM_ID_REGEX = Regex("""<id\b[^>]*>([\s\S]*?)</id>""", RegexOption.IGNORE_CASE)

    private val HTML_LI_REGEX = Regex("""<li\b[^>]*>([\s\S]*?)</li>""", RegexOption.IGNORE_CASE)
    private val ASSET_DOWNLOAD_HREF_REGEX = Regex("""href="([^"]*/releases/download/[^"]+)"""", RegexOption.IGNORE_CASE)
    private val HTML_SVG_REGEX = Regex("""<svg\b[^>]*>[\s\S]*?</svg>""", RegexOption.IGNORE_CASE)
    private val HTML_BREAK_TAG_REGEX = Regex("""<(?:br\s*/?|/p|/li|/div|/h[1-6])>""", RegexOption.IGNORE_CASE)
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val HUMAN_SIZE_REGEX = Regex("""(?i)(?<![a-z0-9.])(\d+(?:[.,]\d+)?)\s*(bytes?|kib|kb|mib|mb|gib|gb)\b""")
    private val HUMAN_SIZE_BYTES_SHORT_REGEX = Regex("""(?<![a-z0-9.])(\d+)\s+B\b""")

    private val TRUSTED_RELEASE_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com"
    )

    internal fun unescapeXmlEntities(raw: String): String {
        if (!raw.contains('&')) return raw
        return XML_ENTITY_REGEX.replace(raw) { m ->
            when (val token = m.groupValues[1]) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                else -> {
                    val code = if (token.startsWith("#x", ignoreCase = true)) {
                        token.substring(2).toIntOrNull(16)
                    } else if (token.startsWith("#")) {
                        token.substring(1).toIntOrNull(10)
                    } else null
                    if (code != null && code in 1..0x10FFFF) {
                        String(Character.toChars(code))
                    } else {
                        m.value
                    }
                }
            }
        }
    }

    internal fun parseHumanSizeToBytes(text: String): Long {
        if (text.isBlank()) return 0L
        val cleaned = INLINE_SHA256_DIGEST_REGEX.replace(text, " ")
        val match = HUMAN_SIZE_REGEX.find(cleaned)
        if (match != null) {
            val number = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return 0L
            val multiplier = when (match.groupValues[2].lowercase()) {
                "b", "byte", "bytes" -> 1.0
                "kb", "kib" -> 1024.0
                "mb", "mib" -> 1024.0 * 1024.0
                "gb", "gib" -> 1024.0 * 1024.0 * 1024.0
                else -> return 0L
            }
            return (number * multiplier).toLong().coerceAtLeast(0L)
        }
        val shortMatch = HUMAN_SIZE_BYTES_SHORT_REGEX.find(cleaned) ?: return 0L
        return shortMatch.groupValues[1].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
    }

    private fun safeUrlDecode(raw: String): String {
        return try {
            URLDecoder.decode(raw, "UTF-8")
        } catch (_: Exception) {
            raw
        }
    }

    internal fun parseAtomReleaseEntries(atomXml: String): List<AtomReleaseEntry> {
        if (atomXml.isBlank()) return emptyList()
        val result = mutableListOf<AtomReleaseEntry>()
        for (entryMatch in ATOM_ENTRY_REGEX.findAll(atomXml)) {
            val block = entryMatch.groupValues[1]
            val links = ATOM_LINK_HREF_REGEX.findAll(block).map { unescapeXmlEntities(it.groupValues[1].trim()) }.toList()
            val htmlUrl = links.firstOrNull { it.contains("/releases/tag/") } ?: links.firstOrNull().orEmpty()
            val tagFromLink = htmlUrl
                .substringAfter("/releases/tag/", "")
                .substringBefore('?')
                .substringBefore('#')
                .trim('/')
                .let { if (it.isNotEmpty()) safeUrlDecode(it) else "" }
            val tagFromId = ATOM_ID_REGEX.find(block)?.groupValues?.get(1)
                ?.let { unescapeXmlEntities(it).trim().substringAfterLast('/').trim() }
                .orEmpty()
            val tag = tagFromLink.ifBlank { tagFromId }
            if (tag.isBlank()) continue

            val title = ATOM_TITLE_REGEX.find(block)?.groupValues?.get(1)
                ?.let { unescapeXmlEntities(it).trim() }
                .orEmpty()
            val rawNotes = ATOM_CONTENT_REGEX.find(block)?.groupValues?.get(1)
                ?.let { unescapeXmlEntities(it) }
                .orEmpty()
            val cleanedNotes = HTML_TAG_REGEX.replace(
                HTML_BREAK_TAG_REGEX.replace(rawNotes, "\n"),
                ""
            )
                .lines()
                .map { it.trim().replace(Regex("""[ \t]{2,}"""), " ") }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
                .trim()
            val notes = if (cleanedNotes.equals("No content.", ignoreCase = true)) "" else cleanedNotes

            result.add(
                AtomReleaseEntry(
                    tag = tag,
                    title = title,
                    htmlUrl = htmlUrl,
                    notes = notes
                )
            )
        }
        return result
    }

    internal fun parseExpandedAssetsHtml(html: String): List<ParsedWebAsset> {
        if (html.isBlank()) return emptyList()
        val result = mutableListOf<ParsedWebAsset>()
        for (liMatch in HTML_LI_REGEX.findAll(html)) {
            val block = liMatch.groupValues[1]
            val rawHref = ASSET_DOWNLOAD_HREF_REGEX.find(block)?.groupValues?.get(1)
                ?.let { unescapeXmlEntities(it).trim() }
                ?: continue
            val fullUrl = when {
                rawHref.startsWith("/") -> "https://github.com$rawHref"
                else -> rawHref
            }
            if (!isTrustedGitHubReleaseUrl(fullUrl)) continue

            val fileNamePart = fullUrl
                .substringBefore('?')
                .substringBefore('#')
                .substringAfterLast('/')
            val fileName = safeUrlDecode(fileNamePart).trim()
            if (fileName.isEmpty()) continue

            val sha256 = INLINE_SHA256_DIGEST_REGEX.find(block)?.groupValues?.get(1)?.lowercase()
            val textOnly = unescapeXmlEntities(
                HTML_TAG_REGEX.replace(HTML_SVG_REGEX.replace(block, " "), " ")
            )
            val sizeBytes = parseHumanSizeToBytes(textOnly)

            result.add(
                ParsedWebAsset(
                    fileName = fileName,
                    downloadUrl = fullUrl,
                    sizeBytes = sizeBytes,
                    sha256 = sha256
                )
            )
        }
        return result
    }

    internal fun selectBestApkIndex(
        fileNames: List<String>,
        preferDebug: Boolean = BuildConfig.DEBUG
    ): Int {
        var bestIndex = -1
        var bestScore = Int.MIN_VALUE
        for (i in fileNames.indices) {
            val lower = fileNames[i].trim().lowercase()
            if (!lower.endsWith(".apk")) continue
            val isDebugApk = lower.contains("debug")
            var score = 0
            if (isDebugApk == preferDebug) score += 4
            if (lower.contains("zmusic")) score += 2
            if (lower.contains("release")) score += 1
            if (score > bestScore) {
                bestScore = score
                bestIndex = i
            }
        }
        return bestIndex
    }

    private fun findChecksumAssetUrl(
        apkFileName: String,
        candidates: List<Pair<String, String>>
    ): String? {
        val exactName = "${apkFileName.lowercase()}.sha256"
        val exactSumName = "${apkFileName.lowercase()}.sha256sum"
        var fallbackAssetUrl: String? = null
        for ((rawName, rawUrl) in candidates) {
            val aName = rawName.trim().lowercase()
            val aUrl = rawUrl.trim()
            if (!isTrustedGitHubReleaseUrl(aUrl)) continue
            if (aName == exactName || aName == exactSumName) {
                return aUrl
            }
            if (fallbackAssetUrl == null && (
                    aName.endsWith(".sha256") ||
                        aName.endsWith(".sha256sum") ||
                        aName == "checksums.txt" ||
                        aName == "sha256sums.txt"
                    )
            ) {
                fallbackAssetUrl = aUrl
            }
        }
        return fallbackAssetUrl
    }

    private fun encodeTagForPath(tag: String): String {
        return URLEncoder.encode(tag, "UTF-8")
            .replace("+", "%20")
            .replace("%2F", "/")
    }

    internal fun isTrustedGitHubReleaseUrl(url: String): Boolean {
        return try {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) return false
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase() ?: return false
            if (uri.userInfo != null) return false
            val host = uri.host?.lowercase() ?: return false
            scheme == "https" && host in TRUSTED_RELEASE_HOSTS
        } catch (_: Exception) {
            false
        }
    }

    internal fun extractSha256FromText(text: String, targetFileName: String? = null): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null

        val cleanTarget = targetFileName?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanTarget != null) {
            val escaped = Regex.escape(cleanTarget)
            val sumLineRegex = Regex("""(?i)^\s*([0-9a-f]{64})\s+\*?(?:.*/)?$escaped\s*$""")
            val colonLineRegex = Regex("""(?i)^\s*(?:.*/)?$escaped\s*[:=]\s*(?:sha-?256\s*[:=]\s*)?([0-9a-f]{64})\b""")
            for (line in trimmed.lineSequence()) {
                sumLineRegex.find(line)?.let { return it.groupValues[1].lowercase() }
                colonLineRegex.find(line)?.let { return it.groupValues[1].lowercase() }
            }
        }

        if (PURE_HEX64_REGEX.matches(trimmed)) {
            return trimmed.lowercase()
        }

        return LABELED_SHA256_REGEX.find(trimmed)?.groupValues?.get(1)?.lowercase()
    }

    private fun bytesToHexLower(bytes: ByteArray): String {
        val hexChars = "0123456789abcdef"
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = hexChars[v ushr 4]
            out[i * 2 + 1] = hexChars[v and 0x0F]
        }
        return String(out)
    }

    internal fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(32 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return bytesToHexLower(digest.digest())
    }

    private fun extractSigningCertSha256Set(pkgInfo: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures
        } ?: return emptySet()

        val result = mutableSetOf<String>()
        for (sig in sigs) {
            val bytes = sig?.toByteArray() ?: continue
            val sha = MessageDigest.getInstance("SHA-256").digest(bytes)
            result.add(bytesToHexLower(sha))
        }
        return result
    }

    private fun getInstalledPackageInfo(context: Context): PackageInfo? {
        return try {
            val pm = context.packageManager
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                    pm.getPackageInfo(
                        context.packageName,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                    )
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                    pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                }
                else -> {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun getArchivePackageInfo(context: Context, apkFile: File): PackageInfo? {
        return try {
            val pm = context.packageManager
            val path = apkFile.absolutePath
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                    pm.getPackageArchiveInfo(
                        path,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                    )
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                    pm.getPackageArchiveInfo(path, PackageManager.GET_SIGNING_CERTIFICATES)
                }
                else -> {
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(path, PackageManager.GET_SIGNATURES)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun getVersionCodeCompat(pkgInfo: PackageInfo): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
    }

    fun verifyDownloadedApk(
        context: Context,
        apkFile: File,
        expectedSha256: String? = null
    ): ApkVerificationResult {
        if (!apkFile.exists() || apkFile.length() < MIN_APK_BYTES) {
            return ApkVerificationResult.Invalid("Файл APK отсутствует или слишком мал")
        }

        val actualSha256 = try {
            computeFileSha256(apkFile)
        } catch (e: Exception) {
            return ApkVerificationResult.Invalid("Не удалось вычислить SHA-256: ${e.message ?: e.javaClass.simpleName}")
        }

        if (expectedSha256 != null) {
            val expectedNorm = expectedSha256.trim().lowercase()
            if (!PURE_HEX64_REGEX.matches(expectedNorm)) {
                return ApkVerificationResult.Invalid("Некорректный формат ожидаемого SHA-256")
            }
            val matches = MessageDigest.isEqual(
                actualSha256.toByteArray(Charsets.US_ASCII),
                expectedNorm.toByteArray(Charsets.US_ASCII)
            )
            if (!matches) {
                return ApkVerificationResult.Invalid("Несовпадение SHA-256 контрольной суммы APK")
            }
        }

        val archiveInfo = getArchivePackageInfo(context, apkFile)
            ?: return ApkVerificationResult.Invalid("Файл APK повреждён или нечитаем")

        if (archiveInfo.packageName != context.packageName) {
            return ApkVerificationResult.Invalid("Неверный packageName в APK")
        }

        val installedInfo = getInstalledPackageInfo(context)
            ?: return ApkVerificationResult.Invalid("Не удалось получить подпись текущего приложения")

        if (getVersionCodeCompat(archiveInfo) < getVersionCodeCompat(installedInfo)) {
            return ApkVerificationResult.Invalid("Запрещён откат на более старую версию APK")
        }

        val apkCerts = extractSigningCertSha256Set(archiveInfo)
        val installedCerts = extractSigningCertSha256Set(installedInfo)
        if (apkCerts.isEmpty() || installedCerts.isEmpty() || apkCerts != installedCerts) {
            return ApkVerificationResult.Invalid("Подпись APK не совпадает с установленным приложением")
        }

        return ApkVerificationResult.Valid(
            sha256Hex = actualSha256,
            signingCertSha256 = apkCerts.sorted().joinToString(",")
        )
    }

    private fun fetchChecksumFromAsset(assetUrl: String, targetFileName: String): String? {
        if (!isTrustedGitHubReleaseUrl(assetUrl)) return null
        return try {
            val req = Request.Builder()
                .url(assetUrl)
                .header("User-Agent", "ZMusicMobile/${currentVersionName()}")
                .get()
                .build()
            updaterHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                if (!isTrustedGitHubReleaseUrl(resp.request.url.toString())) return null
                val body = resp.body ?: return null
                val len = body.contentLength()
                if (len > MAX_CHECKSUM_BYTES) return null
                val bytes = body.byteStream().use { inp ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    var total = 0
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_CHECKSUM_BYTES) return null
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
                extractSha256FromText(bytes.toString(Charsets.UTF_8), targetFileName)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private val updaterHttpClient by lazy {
        YandexMusicApi.okHttpClient.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun currentVersionName(): String = BuildConfig.VERSION_NAME

    fun parseVersionTuple(raw: String): List<Int> {
        val nums = Regex("""\d+""").findAll(raw).mapNotNull { it.value.toIntOrNull() }.toList()
        return if (nums.isEmpty()) listOf(0) else nums
    }

    fun isRemoteVersionNewer(remoteTag: String, currentVer: String = currentVersionName()): Boolean {
        val r = parseVersionTuple(remoteTag)
        val c = parseVersionTuple(currentVer)
        val maxLen = maxOf(r.size, c.size)
        for (i in 0 until maxLen) {
            val rv = r.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    private fun checkRepoViaWebFeed(cleanRepo: String): UpdateCheckResult? {
        return try {
            val atomReq = Request.Builder()
                .url("https://github.com/$cleanRepo/releases.atom")
                .header("Accept", "application/atom+xml, application/xml;q=0.9, */*;q=0.8")
                .header("User-Agent", "ZMusicMobile/${currentVersionName()}")
                .get()
                .build()

            val entries = updaterHttpClient.newCall(atomReq).execute().use { resp ->
                if (resp.code == 404) {
                    return UpdateCheckResult.UpToDate(
                        currentVersionName(),
                        "",
                        "Релизы ещё не опубликованы в $cleanRepo"
                    )
                }
                if (!resp.isSuccessful) {
                    return null
                }
                val xml = resp.body?.string().orEmpty()
                if (!xml.contains("<feed", ignoreCase = true)) {
                    return null
                }
                parseAtomReleaseEntries(xml)
            }

            if (entries.isEmpty()) {
                return UpdateCheckResult.UpToDate(
                    currentVersionName(),
                    "",
                    "В репозитории пока нет релизов"
                )
            }

            var latestAnyTag = ""
            var anyExpandedFetchOk = false
            val limit = minOf(entries.size, MAX_ATOM_ENTRIES_TO_CHECK)
            for (i in 0 until limit) {
                val entry = entries[i]
                if (latestAnyTag.isBlank() && entry.tag.isNotBlank()) latestAnyTag = entry.tag

                val assetsUrl = "https://github.com/$cleanRepo/releases/expanded_assets/${encodeTagForPath(entry.tag)}"
                val assetsReq = Request.Builder()
                    .url(assetsUrl)
                    .header("Accept", "text/html, */*;q=0.8")
                    .header("User-Agent", "ZMusicMobile/${currentVersionName()}")
                    .get()
                    .build()

                val assets = try {
                    updaterHttpClient.newCall(assetsReq).execute().use { resp ->
                        if (!resp.isSuccessful) null
                        else parseExpandedAssetsHtml(resp.body?.string().orEmpty())
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                } ?: continue

                anyExpandedFetchOk = true
                val chosenIndex = selectBestApkIndex(assets.map { it.fileName })
                if (chosenIndex < 0) continue

                val chosen = assets[chosenIndex]
                val cleanVer = parseVersionTuple(entry.tag).joinToString(".")
                val newer = isRemoteVersionNewer(entry.tag, currentVersionName())
                val safeHtml = if (isTrustedGitHubReleaseUrl(entry.htmlUrl)) {
                    entry.htmlUrl
                } else {
                    "https://github.com/$cleanRepo/releases"
                }
                val sha256AssetUrl = if (chosen.sha256 == null) {
                    findChecksumAssetUrl(chosen.fileName, assets.map { it.fileName to it.downloadUrl })
                } else null
                val expectedSha256 = chosen.sha256 ?: extractSha256FromText(entry.notes, chosen.fileName)
                val info = GitHubReleaseInfo(
                    versionTag = entry.tag,
                    cleanVersion = cleanVer,
                    releaseName = entry.title.ifBlank { "ZMusic ${entry.tag}" },
                    releaseNotes = entry.notes,
                    apkDownloadUrl = chosen.downloadUrl,
                    apkFileName = chosen.fileName,
                    apkSizeBytes = chosen.sizeBytes,
                    htmlUrl = safeHtml,
                    isNewerThanCurrent = newer,
                    expectedSha256 = expectedSha256,
                    sha256AssetUrl = sha256AssetUrl
                )
                return if (newer) {
                    UpdateCheckResult.UpdateAvailable(info)
                } else {
                    UpdateCheckResult.UpToDate(
                        currentVersion = currentVersionName(),
                        latestTag = info.versionTag,
                        note = "У вас установлена последняя версия"
                    )
                }
            }

            if (!anyExpandedFetchOk) {
                return null
            }

            UpdateCheckResult.UpToDate(
                currentVersion = currentVersionName(),
                latestTag = latestAnyTag,
                note = if (latestAnyTag.isNotBlank()) {
                    "На GitHub ($latestAnyTag) пока только ПК-сборка без APK"
                } else {
                    "APK-релизов на GitHub пока нет"
                }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun checkRepoViaRestApi(cleanRepo: String): UpdateCheckResult {
        return try {
            val cached = apiEtagCache[cleanRepo]
            val reqBuilder = Request.Builder()
                .url("https://api.github.com/repos/$cleanRepo/releases?per_page=10")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "ZMusicMobile/${currentVersionName()}")
            if (cached != null) {
                reqBuilder.header("If-None-Match", cached.etag)
            }

            updaterHttpClient.newCall(reqBuilder.get().build()).execute().use { resp ->
                val body = when {
                    resp.code == 304 && cached != null -> cached.body
                    resp.code == 403 || resp.code == 429 -> {
                        return UpdateCheckResult.Error("Лимит GitHub API — попробуйте через пару минут")
                    }
                    resp.code == 404 -> {
                        return UpdateCheckResult.UpToDate(
                            currentVersionName(),
                            "",
                            "Релизы ещё не опубликованы в $cleanRepo"
                        )
                    }
                    !resp.isSuccessful -> {
                        return UpdateCheckResult.Error("GitHub API вернул HTTP ${resp.code}")
                    }
                    else -> {
                        val fresh = resp.body?.string().orEmpty().trim()
                        val etag = resp.header("ETag")?.trim().orEmpty()
                        if (etag.isNotEmpty() && fresh.startsWith("[")) {
                            apiEtagCache[cleanRepo] = CachedApiResponse(etag = etag, body = fresh)
                        }
                        fresh
                    }
                }

                if (!body.startsWith("[")) {
                    return UpdateCheckResult.Error("Пустой ответ GitHub API")
                }
                val arr = JSONArray(body)
                if (arr.length() == 0) {
                    return UpdateCheckResult.UpToDate(
                        currentVersionName(),
                        "",
                        "В репозитории пока нет релизов"
                    )
                }

                var latestAnyTag = ""
                var bestApkRelease: GitHubReleaseInfo? = null

                for (i in 0 until arr.length()) {
                    val rel = arr.optJSONObject(i) ?: continue
                    if (rel.optBoolean("draft", false)) continue
                    val tag = rel.optString("tag_name").trim()
                    if (latestAnyTag.isBlank() && tag.isNotBlank()) latestAnyTag = tag

                    val assets = rel.optJSONArray("assets") ?: continue
                    val assetObjects = mutableListOf<JSONObject>()
                    val assetNames = mutableListOf<String>()
                    val assetPairs = mutableListOf<Pair<String, String>>()
                    for (j in 0 until assets.length()) {
                        val a = assets.optJSONObject(j) ?: continue
                        assetObjects.add(a)
                        val name = a.optString("name")
                        assetNames.add(name)
                        assetPairs.add(name to a.optString("browser_download_url"))
                    }
                    val chosenIndex = selectBestApkIndex(assetNames)
                    if (chosenIndex >= 0) {
                        val chosenApk = assetObjects[chosenIndex]
                        val dlUrl = chosenApk.optString("browser_download_url").trim()
                        if (isTrustedGitHubReleaseUrl(dlUrl)) {
                            val cleanVer = parseVersionTuple(tag).joinToString(".")
                            val newer = isRemoteVersionNewer(tag, currentVersionName())
                            val rawHtml = rel.optString("html_url").trim()
                            val safeHtml = if (isTrustedGitHubReleaseUrl(rawHtml)) rawHtml else "https://github.com/$cleanRepo/releases"
                            val apkFileName = chosenApk.optString("name").ifBlank { "ZMusicMobile-$tag.apk" }
                            val releaseNotes = rel.optString("body").trim()

                            val rawDigest = chosenApk.optString("digest").trim()
                            val digestSha256 = if (rawDigest.lowercase().startsWith("sha256:")) {
                                rawDigest.substringAfter(":").trim().takeIf { PURE_HEX64_REGEX.matches(it) }?.lowercase()
                            } else null

                            val sha256AssetUrl = if (digestSha256 == null) {
                                findChecksumAssetUrl(apkFileName, assetPairs)
                            } else null

                            val expectedSha256 = digestSha256 ?: extractSha256FromText(releaseNotes, apkFileName)

                            bestApkRelease = GitHubReleaseInfo(
                                versionTag = tag,
                                cleanVersion = cleanVer,
                                releaseName = rel.optString("name").ifBlank { "ZMusic $tag" },
                                releaseNotes = releaseNotes,
                                apkDownloadUrl = dlUrl,
                                apkFileName = apkFileName,
                                apkSizeBytes = chosenApk.optLong("size", 0L),
                                htmlUrl = safeHtml,
                                isNewerThanCurrent = newer,
                                expectedSha256 = expectedSha256,
                                sha256AssetUrl = sha256AssetUrl
                            )
                            break
                        }
                    }
                }

                if (bestApkRelease == null) {
                    return UpdateCheckResult.UpToDate(
                        currentVersion = currentVersionName(),
                        latestTag = latestAnyTag,
                        note = if (latestAnyTag.isNotBlank()) {
                            "На GitHub ($latestAnyTag) пока только ПК-сборка без APK"
                        } else {
                            "APK-релизов на GitHub пока нет"
                        }
                    )
                }

                if (bestApkRelease.isNewerThanCurrent) {
                    UpdateCheckResult.UpdateAvailable(bestApkRelease)
                } else {
                    UpdateCheckResult.UpToDate(
                        currentVersion = currentVersionName(),
                        latestTag = bestApkRelease.versionTag,
                        note = "У вас установлена последняя версия"
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            UpdateCheckResult.Error("Ошибка сети: ${e.message?.take(70) ?: e.javaClass.simpleName}")
        }
    }

    suspend fun checkLatestRelease(repo: String = DEFAULT_REPO): UpdateCheckResult = withContext(Dispatchers.IO) {
        val cleanRepo = repo.trim().trim('/')
        if (!cleanRepo.contains('/')) {
            return@withContext UpdateCheckResult.Error("Некорректный GitHub-репозиторий: $cleanRepo")
        }
        val reposToCheck = if (cleanRepo.equals(DEFAULT_REPO, ignoreCase = true)) {
            listOf(cleanRepo) + FALLBACK_REPOS
        } else {
            listOf(cleanRepo)
        }

        var bestUpToDate: UpdateCheckResult.UpToDate? = null
        var firstError: UpdateCheckResult.Error? = null

        for (candidateRepo in reposToCheck) {
            val res = checkRepoViaWebFeed(candidateRepo) ?: checkRepoViaRestApi(candidateRepo)
            when (res) {
                is UpdateCheckResult.UpdateAvailable -> return@withContext res
                is UpdateCheckResult.UpToDate -> {
                    if (bestUpToDate == null || (bestUpToDate.latestTag.isBlank() && res.latestTag.isNotBlank())) {
                        bestUpToDate = res
                    }
                }
                is UpdateCheckResult.Error -> {
                    if (firstError == null) firstError = res
                }
            }
        }

        bestUpToDate ?: firstError ?: UpdateCheckResult.Error("Не удалось проверить обновления на GitHub")
    }

    fun canInstallPackages(context: Context): Boolean {
        return try {
            context.packageManager.canRequestPackageInstalls()
        } catch (_: Exception) {
            true
        }
    }

    fun openUnknownSourcesSettings(context: Context): Boolean {
        return try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    internal fun cleanReleaseNotesForDisplay(rawNotes: String): String {
        if (rawNotes.isBlank()) return ""
        val shaSumLine = Regex("""(?i)^\s*[0-9a-f]{64}\s+\*?\S+\s*$""")
        val shaLabeledLine = Regex("""(?i)^\s*(?:apk\s+)?sha-?256\s*[:=\s]+\s*[0-9a-f]{64}\b.*$""")
        val shaBareLine = Regex("""(?i)^\s*[0-9a-f]{64}\s*$""")
        return rawNotes
            .lines()
            .filterNot { line ->
                shaSumLine.matches(line) || shaLabeledLine.matches(line) || shaBareLine.matches(line)
            }
            .joinToString("\n")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
    }

    suspend fun downloadAndVerifyApk(
        context: Context,
        release: GitHubReleaseInfo,
        onProgress: (progress: Float, stage: String, downloadedBytes: Long, totalBytes: Long, bytesPerSec: Long) -> Unit
    ): ApkDownloadResult = withContext(Dispatchers.IO) {
        if (!isTrustedGitHubReleaseUrl(release.apkDownloadUrl)) {
            return@withContext ApkDownloadResult.Failed("Отклонена недоверенная ссылка загрузки")
        }
        val outDir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Чистим старые скачанные APK и незавершённые загрузки
        outDir.listFiles()?.forEach { old ->
            if (old.name.endsWith(".apk") || old.name.endsWith(".part")) old.delete()
        }
        val safeName = release.apkFileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val tmpFile = File(outDir, "$safeName.part")
        val finalFile = File(outDir, safeName)

        try {
            val resolvedExpectedSha256 = release.expectedSha256
                ?: release.sha256AssetUrl?.let { fetchChecksumFromAsset(it, release.apkFileName) }

            val req = Request.Builder()
                .url(release.apkDownloadUrl)
                .header("User-Agent", "ZMusicMobile/${currentVersionName()}")
                .get()
                .build()

            updaterHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext ApkDownloadResult.Failed("Не удалось скачать APK (HTTP ${resp.code})")
                }
                if (!isTrustedGitHubReleaseUrl(resp.request.url.toString())) {
                    return@withContext ApkDownloadResult.Failed("Отклонён небезопасный редирект при загрузке APK")
                }
                val body = resp.body ?: return@withContext ApkDownloadResult.Failed("Пустой ответ при загрузке APK")
                val total = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
                var downloaded = 0L
                val buf = ByteArray(32 * 1024)
                val startNs = System.nanoTime()
                var lastUiUpdate = 0L

                body.byteStream().use { inp ->
                    FileOutputStream(tmpFile).use { fos ->
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastUiUpdate >= 90L) {
                                lastUiUpdate = now
                                val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                                val bps = (downloaded / elapsedSec).toLong()
                                val pct = if (total > 0L) {
                                    (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 0.95f)
                                } else {
                                    0.45f
                                }
                                onProgress(pct, "Скачивание обновления", downloaded, total, bps)
                            }
                        }
                    }
                }
                if (downloaded < MIN_APK_BYTES) {
                    tmpFile.delete()
                    return@withContext ApkDownloadResult.Failed("Файл APK скачался не полностью")
                }

                onProgress(0.97f, "Проверяем SHA-256 и подпись...", downloaded, total, 0L)
                when (val verification = verifyDownloadedApk(context, tmpFile, resolvedExpectedSha256)) {
                    is ApkVerificationResult.Invalid -> {
                        tmpFile.delete()
                        val isSigMismatch = verification.reason.contains("Подпись APK не совпадает")
                        val userReason = if (isSigMismatch) {
                            "Подпись APK не совпадает с установленной сборкой (debug и release несовместимы). Сделайте бэкап, один раз удалите старую версию и поставьте новую."
                        } else {
                            verification.reason
                        }
                        return@withContext ApkDownloadResult.Failed(userReason, isSignatureMismatch = isSigMismatch)
                    }
                    is ApkVerificationResult.Valid -> {
                        if (finalFile.exists()) finalFile.delete()
                        if (!tmpFile.renameTo(finalFile)) {
                            tmpFile.copyTo(finalFile, overwrite = true)
                            tmpFile.delete()
                        }
                        onProgress(1f, "Готово к установке ✓", downloaded, total, 0L)
                        return@withContext ApkDownloadResult.Ready(finalFile, verification.sha256Hex)
                    }
                }
            }
        } catch (e: CancellationException) {
            tmpFile.delete()
            throw e
        } catch (e: Exception) {
            tmpFile.delete()
            ApkDownloadResult.Failed("Ошибка загрузки: ${e.message?.take(70) ?: e.javaClass.simpleName}")
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: GitHubReleaseInfo,
        onProgress: (Float, String) -> Unit
    ): File? {
        val result = downloadAndVerifyApk(context, release) { pct, stage, downloaded, total, _ ->
            val label = if (stage == "Скачивание обновления") {
                val dlMb = downloaded / (1024f * 1024f)
                val totMb = if (total > 0L) total / (1024f * 1024f) else 0f
                if (totMb > 0f) {
                    String.format(java.util.Locale.US, "Скачивание: %.1f / %.1f МБ", dlMb, totMb)
                } else {
                    String.format(java.util.Locale.US, "Скачивание: %.1f МБ", dlMb)
                }
            } else {
                stage
            }
            onProgress(pct, label)
        }
        return when (result) {
            is ApkDownloadResult.Ready -> result.apkFile
            is ApkDownloadResult.Failed -> {
                onProgress(0f, "Ошибка проверки APK: ${result.reason}")
                null
            }
        }
    }

    /**
     * Открывает прямую загрузку APK через системный браузер/менеджер загрузок,
     * чтобы приложению не требовалось опасное разрешение REQUEST_INSTALL_PACKAGES
     * (которое вызывает ложные срабатывания Google Play Protect).
     */
    fun openReleaseDownloadInBrowser(context: Context, release: GitHubReleaseInfo): Boolean {
        val targetUrl = when {
            isTrustedGitHubReleaseUrl(release.apkDownloadUrl) -> release.apkDownloadUrl
            isTrustedGitHubReleaseUrl(release.htmlUrl) -> release.htmlUrl
            else -> return false
        }
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Совместимость: оставляем метод без REQUEST_INSTALL_PACKAGES, с обязательной проверкой APK.
     */
    fun launchApkInstaller(context: Context, apkFile: File, expectedSha256: String? = null): Boolean {
        if (verifyDownloadedApk(context, apkFile, expectedSha256) !is ApkVerificationResult.Valid) {
            return false
        }
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(installIntent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
