package com.zmusic.mobile.network

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
import java.security.MessageDigest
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

/**
 * Автообновление ZMusic Mobile через GitHub Releases (`19au09-arch/ZMusicMobile`).
 * Ищет последний релиз с прикреплённым `.apk`, сравнивает semver с BuildConfig.VERSION_NAME,
 * скачивает APK с прогрессом, проверяет SHA-256 и подпись сертификата, и запускает установку через FileProvider.
 */
object GitHubUpdater {
    const val DEFAULT_REPO = "19au09-arch/ZMusicMobile"

    private const val MIN_APK_BYTES = 256 * 1024L
    private const val MAX_CHECKSUM_BYTES = 64 * 1024

    private val PURE_HEX64_REGEX = Regex("""^[0-9a-fA-F]{64}$""")
    private val LABELED_SHA256_REGEX = Regex("""(?i)\bsha-?256[:=\s]+([0-9a-f]{64})\b""")

    private val TRUSTED_RELEASE_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com"
    )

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

    suspend fun checkLatestRelease(repo: String = DEFAULT_REPO): UpdateCheckResult = withContext(Dispatchers.IO) {
        val cleanRepo = repo.trim().trim('/')
        if (!cleanRepo.contains('/')) {
            return@withContext UpdateCheckResult.Error("Некорректный GitHub-репозиторий: $cleanRepo")
        }
        try {
            val req = Request.Builder()
                .url("https://api.github.com/repos/$cleanRepo/releases?per_page=10")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "ZMusicMobile/${currentVersionName()}")
                .get()
                .build()

            updaterHttpClient.newCall(req).execute().use { resp ->
                if (resp.code == 403 || resp.code == 429) {
                    return@withContext UpdateCheckResult.Error("Лимит GitHub API — попробуйте через пару минут")
                }
                if (resp.code == 404) {
                    return@withContext UpdateCheckResult.UpToDate(
                        currentVersionName(),
                        "",
                        "Релизы ещё не опубликованы в $cleanRepo"
                    )
                }
                if (!resp.isSuccessful) {
                    return@withContext UpdateCheckResult.Error("GitHub API вернул HTTP ${resp.code}")
                }
                val body = resp.body?.string().orEmpty().trim()
                if (!body.startsWith("[")) {
                    return@withContext UpdateCheckResult.Error("Пустой ответ GitHub API")
                }
                val arr = JSONArray(body)
                if (arr.length() == 0) {
                    return@withContext UpdateCheckResult.UpToDate(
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
                    var chosenApk: JSONObject? = null
                    for (j in 0 until assets.length()) {
                        val a = assets.optJSONObject(j) ?: continue
                        val name = a.optString("name").lowercase()
                        if (!name.endsWith(".apk")) continue
                        if (chosenApk == null || name.contains("release") || name.contains("zmusic")) {
                            chosenApk = a
                        }
                    }
                    if (chosenApk != null) {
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

                            var sha256AssetUrl: String? = null
                            if (digestSha256 == null) {
                                val exactName = "${apkFileName.lowercase()}.sha256"
                                val exactSumName = "${apkFileName.lowercase()}.sha256sum"
                                var fallbackAssetUrl: String? = null
                                for (j in 0 until assets.length()) {
                                    val a = assets.optJSONObject(j) ?: continue
                                    val aName = a.optString("name").trim().lowercase()
                                    val aUrl = a.optString("browser_download_url").trim()
                                    if (!isTrustedGitHubReleaseUrl(aUrl)) continue
                                    if (aName == exactName || aName == exactSumName) {
                                        sha256AssetUrl = aUrl
                                        break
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
                                if (sha256AssetUrl == null) {
                                    sha256AssetUrl = fallbackAssetUrl
                                }
                            }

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
                    return@withContext UpdateCheckResult.UpToDate(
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

    suspend fun downloadApk(
        context: Context,
        release: GitHubReleaseInfo,
        onProgress: (Float, String) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        if (!isTrustedGitHubReleaseUrl(release.apkDownloadUrl)) {
            onProgress(0f, "Отклонена недоверенная ссылка загрузки")
            return@withContext null
        }
        try {
            val outDir = File(context.cacheDir, "updates").apply { mkdirs() }
            // Чистим старые скачанные APK
            outDir.listFiles()?.forEach { old ->
                if (old.name.endsWith(".apk")) old.delete()
            }
            val safeName = release.apkFileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val tmpFile = File(outDir, "$safeName.part")
            val finalFile = File(outDir, safeName)

            val resolvedExpectedSha256 = release.expectedSha256
                ?: release.sha256AssetUrl?.let { fetchChecksumFromAsset(it, release.apkFileName) }

            val req = Request.Builder()
                .url(release.apkDownloadUrl)
                .header("User-Agent", "ZMusicMobile/${currentVersionName()}")
                .get()
                .build()

            updaterHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                if (!isTrustedGitHubReleaseUrl(resp.request.url.toString())) {
                    onProgress(0f, "Отклонён небезопасный редирект при загрузке APK")
                    return@withContext null
                }
                val body = resp.body ?: return@withContext null
                val total = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
                var downloaded = 0L
                val buf = ByteArray(32 * 1024)
                var lastUiUpdate = 0L

                body.byteStream().use { inp ->
                    FileOutputStream(tmpFile).use { fos ->
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastUiUpdate >= 120L) {
                                lastUiUpdate = now
                                val pct = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.5f
                                val dlMb = downloaded / (1024f * 1024f)
                                val totMb = if (total > 0L) total / (1024f * 1024f) else 0f
                                val label = if (totMb > 0f) {
                                    String.format(java.util.Locale.US, "Скачивание: %.1f / %.1f МБ", dlMb, totMb)
                                } else {
                                    String.format(java.util.Locale.US, "Скачивание: %.1f МБ", dlMb)
                                }
                                onProgress(pct, label)
                            }
                        }
                    }
                }
                if (downloaded < MIN_APK_BYTES) {
                    tmpFile.delete()
                    return@withContext null
                }

                when (val verification = verifyDownloadedApk(context, tmpFile, resolvedExpectedSha256)) {
                    is ApkVerificationResult.Invalid -> {
                        tmpFile.delete()
                        onProgress(0f, "Ошибка проверки APK: ${verification.reason}")
                        return@withContext null
                    }
                    is ApkVerificationResult.Valid -> Unit
                }

                if (finalFile.exists()) finalFile.delete()
                if (!tmpFile.renameTo(finalFile)) {
                    tmpFile.copyTo(finalFile, overwrite = true)
                    tmpFile.delete()
                }
                onProgress(1f, "APK проверен и загружен, запускаем установку...")
                finalFile
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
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
