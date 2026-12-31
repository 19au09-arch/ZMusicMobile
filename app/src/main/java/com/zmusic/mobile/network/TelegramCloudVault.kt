package com.zmusic.mobile.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class TgBotInfo(
    val id: Long,
    val username: String,
    val firstName: String
)

data class TgResolvedChat(
    val chatId: String,
    val title: String
)

sealed class TgResult<out T> {
    data class Ok<T>(val data: T) : TgResult<T>()
    data class Err(val message: String, val retryAfterSec: Int? = null) : TgResult<Nothing>()
}

private val BOT_TOKEN_FORMAT_REGEX = Regex("^\\d{6,15}:[A-Za-z0-9_-]{20,80}$")
private val REDACT_URL_TOKEN_REGEX = Regex("bot\\d+:[A-Za-z0-9_-]+")
private val UNSAFE_FILENAME_REGEX = Regex("[/\\\\:*?\"<>|\\r\\n]+")
private val MULTI_SPACE_REGEX = Regex("\\s+")

internal fun isValidBotTokenFormat(raw: String): Boolean {
    val clean = raw.trim().removeSurrounding("\"").removeSurrounding("'")
    return BOT_TOKEN_FORMAT_REGEX.matches(clean)
}

internal fun redactBotToken(text: String, token: String): String {
    var out = text
    val cleanToken = token.trim()
    if (cleanToken.isNotEmpty()) {
        out = out.replace(cleanToken, "[REDACTED]")
    }
    return out.replace(REDACT_URL_TOKEN_REGEX, "bot[REDACTED]")
}

internal fun sanitizeAudioFileName(artist: String, title: String): String {
    val rawArtist = artist.trim()
    val rawTitle = title.trim()
    val combined = when {
        rawArtist.isNotBlank() && rawTitle.isNotBlank() -> "$rawArtist - $rawTitle"
        rawTitle.isNotBlank() -> rawTitle
        rawArtist.isNotBlank() -> rawArtist
        else -> "track"
    }
    var clean = combined
        .replace(UNSAFE_FILENAME_REGEX, " ")
        .replace(MULTI_SPACE_REGEX, " ")
        .trim()
        .trimEnd('.')
    if (clean.isBlank()) clean = "track"
    if (clean.endsWith(".mp3", ignoreCase = true)) {
        clean = clean.dropLast(4).trim().trimEnd('.')
        if (clean.isBlank()) clean = "track"
    }
    val maxBase = 92
    if (clean.length > maxBase) {
        clean = clean.take(maxBase).trim().trimEnd('.')
    }
    return "$clean.mp3"
}

internal fun classifyTelegramHttpError(
    code: Int,
    description: String,
    retryAfterSec: Int? = null
): String {
    return when (code) {
        401 -> "Неверный токен бота (проверьте токен из @BotFather)"
        400 -> when {
            description.contains("chat not found", ignoreCase = true) ->
                "Чат не найден — напишите /start вашему боту в Telegram"
            description.contains("file is too big", ignoreCase = true) ->
                "Файл превышает лимит Telegram Bot API (20 MB на скачивание)"
            description.contains("not enough rights", ignoreCase = true) ->
                "У бота нет прав на отправку/закрепление сообщений в этом чате"
            else -> description.takeIf { it.isNotBlank() }?.let { "Ошибка Telegram: $it" }
                ?: "Некорректный запрос к Telegram (код 400)"
        }
        403 -> "Бот заблокирован пользователем или нет доступа к чату"
        413 -> "Файл превышает лимит загрузки Telegram Bot API (50 MB)"
        429 -> if (retryAfterSec != null && retryAfterSec > 0) {
            "Лимит Telegram — подождите $retryAfterSec сек"
        } else {
            "Лимит запросов Telegram — попробуйте позже"
        }
        else -> description.takeIf { it.isNotBlank() }?.let { "Telegram HTTP $code: $it" }
            ?: "Ошибка сети Telegram (HTTP $code)"
    }
}

/**
 * BYOB (Bring Your Own Bot) Telegram Cloud Vault client.
 * Uses only the user's personal @BotFather token to persist Vault v3 JSON and offline MP3 audio
 * in their own Telegram chat/channel with zero external servers.
 */
object TelegramCloudVault {
    const val MAX_UPLOAD_AUDIO_BYTES: Long = 49L * 1024L * 1024L
    const val MAX_BOT_API_DOWNLOAD_BYTES: Long = 20L * 1024L * 1024L
    private const val MIN_AUDIO_BYTES: Long = 16L * 1024L
    private const val VAULT_FILE_NAME = "ZMusic_backup.json"

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val AUDIO_MEDIA = "audio/mpeg".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private fun apiUrl(token: String, method: String): String =
        "https://api.telegram.org/bot${token.trim()}/$method"

    private fun fileUrl(token: String, filePath: String): String =
        "https://api.telegram.org/file/bot${token.trim()}/${filePath.trimStart('/')}"

    private fun parseErrorFromResponse(code: Int, rawBody: String, token: String): TgResult.Err {
        var desc = ""
        var retryAfter: Int? = null
        try {
            if (rawBody.trimStart().startsWith("{")) {
                val obj = JSONObject(rawBody)
                desc = obj.optString("description", "")
                retryAfter = obj.optJSONObject("parameters")
                    ?.optInt("retry_after", 0)
                    ?.takeIf { it > 0 }
            }
        } catch (_: Exception) {}
        val safeDesc = redactBotToken(desc, token)
        return TgResult.Err(classifyTelegramHttpError(code, safeDesc, retryAfter), retryAfter)
    }

    private fun extractChatTitle(chatObj: JSONObject): String {
        val title = chatObj.optString("title", "").trim()
        if (title.isNotBlank()) return title
        val first = chatObj.optString("first_name", "").trim()
        val last = chatObj.optString("last_name", "").trim()
        val full = listOf(first, last).filter { it.isNotBlank() }.joinToString(" ")
        if (full.isNotBlank()) return full
        val username = chatObj.optString("username", "").trim()
        return if (username.isNotBlank()) "@$username" else "Личный чат"
    }

    suspend fun getMe(token: String): TgResult<TgBotInfo> = withContext(Dispatchers.IO) {
        val clean = token.trim()
        if (!isValidBotTokenFormat(clean)) {
            return@withContext TgResult.Err("Неверный формат токена (нужен вид 123456789:AAH...)")
        }
        try {
            val req = Request.Builder().url(apiUrl(clean, "getMe")).get().build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withContext parseErrorFromResponse(resp.code, body, clean)
                val root = JSONObject(body)
                if (!root.optBoolean("ok", false)) {
                    return@withContext parseErrorFromResponse(resp.code, body, clean)
                }
                val res = root.optJSONObject("result")
                    ?: return@withContext TgResult.Err("Пустой ответ от Telegram getMe")
                val id = res.optLong("id", 0L)
                val username = res.optString("username", "").trim()
                val firstName = res.optString("first_name", "").trim()
                if (id <= 0L || username.isBlank()) {
                    return@withContext TgResult.Err("Не удалось определить имя бота")
                }
                TgResult.Ok(TgBotInfo(id = id, username = username, firstName = firstName))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            TgResult.Err(redactBotToken(e.message ?: "Ошибка соединения с Telegram", clean))
        }
    }

    suspend fun discoverLatestChat(token: String): TgResult<TgResolvedChat> = withContext(Dispatchers.IO) {
        val clean = token.trim()
        try {
            val url = apiUrl(clean, "getUpdates?limit=25&allowed_updates=%5B%22message%22%2C%22channel_post%22%5D")
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withContext parseErrorFromResponse(resp.code, body, clean)
                val root = JSONObject(body)
                if (!root.optBoolean("ok", false)) {
                    return@withContext parseErrorFromResponse(resp.code, body, clean)
                }
                val updates = root.optJSONArray("result")
                    ?: return@withContext TgResult.Err("Напишите /start вашему боту в Telegram")
                var latestChat: TgResolvedChat? = null
                for (i in updates.length() - 1 downTo 0) {
                    val upd = updates.optJSONObject(i) ?: continue
                    val msg = upd.optJSONObject("message") ?: upd.optJSONObject("channel_post") ?: continue
                    val chat = msg.optJSONObject("chat") ?: continue
                    val chatId = chat.optLong("id", 0L)
                    if (chatId != 0L) {
                        latestChat = TgResolvedChat(chatId = chatId.toString(), title = extractChatTitle(chat))
                        break
                    }
                }
                latestChat?.let { TgResult.Ok(it) }
                    ?: TgResult.Err("Чат ещё не найден — напишите /start боту в Telegram")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            TgResult.Err(redactBotToken(e.message ?: "Ошибка получения чата Telegram", clean))
        }
    }

    suspend fun uploadAndPinVaultJson(
        token: String,
        chatId: String,
        jsonContent: String,
        caption: String
    ): TgResult<Long> = withContext(Dispatchers.IO) {
        val clean = token.trim()
        val cid = chatId.trim()
        if (clean.isBlank() || cid.isBlank()) {
            return@withContext TgResult.Err("Telegram-бот не привязан")
        }
        try {
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("chat_id", cid)
                .addFormDataPart("disable_notification", "true")
                .addFormDataPart("caption", caption.take(900))
                .addFormDataPart("document", VAULT_FILE_NAME, jsonContent.toRequestBody(JSON_MEDIA))
                .build()
            val req = Request.Builder()
                .url(apiUrl(clean, "sendDocument"))
                .post(multipart)
                .build()
            val messageId = client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withContext parseErrorFromResponse(resp.code, body, clean)
                val root = JSONObject(body)
                if (!root.optBoolean("ok", false)) {
                    return@withContext parseErrorFromResponse(resp.code, body, clean)
                }
                val mid = root.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L
                if (mid <= 0L) return@withContext TgResult.Err("Telegram не вернул message_id")
                mid
            }

            // Best-effort pin so fresh installs can immediately locate the latest vault via getChat.
            try {
                val pinBody = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("chat_id", cid)
                    .addFormDataPart("message_id", messageId.toString())
                    .addFormDataPart("disable_notification", "true")
                    .build()
                val pinReq = Request.Builder()
                    .url(apiUrl(clean, "pinChatMessage"))
                    .post(pinBody)
                    .build()
                client.newCall(pinReq).execute().close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {}

            TgResult.Ok(messageId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            TgResult.Err(redactBotToken(e.message ?: "Ошибка отправки бэкапа в Telegram", clean))
        }
    }

    private fun resolveFilePath(token: String, fileId: String): TgResult<Pair<String, Long>> {
        val encoded = URLEncoder.encode(fileId, "UTF-8")
        val req = Request.Builder().url(apiUrl(token, "getFile?file_id=$encoded")).get().build()
        return client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return parseErrorFromResponse(resp.code, body, token)
            val root = JSONObject(body)
            if (!root.optBoolean("ok", false)) return parseErrorFromResponse(resp.code, body, token)
            val res = root.optJSONObject("result")
                ?: return TgResult.Err("Telegram не вернул метаданные файла")
            val filePath = res.optString("file_path", "").trim()
            val fileSize = res.optLong("file_size", -1L)
            if (filePath.isBlank()) return TgResult.Err("Пустой file_path в ответе Telegram")
            if (fileSize > MAX_BOT_API_DOWNLOAD_BYTES) {
                return TgResult.Err("Файл превышает лимит скачивания Telegram Bot API (20 MB)")
            }
            TgResult.Ok(filePath to fileSize)
        }
    }

    suspend fun fetchLatestVaultJson(token: String, chatId: String): TgResult<String> = withContext(Dispatchers.IO) {
        val clean = token.trim()
        val cid = chatId.trim()
        if (clean.isBlank() || cid.isBlank()) {
            return@withContext TgResult.Err("Telegram-бот не привязан")
        }
        try {
            var fileId: String? = null

            // 1) Preferred: pinned message document in the linked chat.
            val encChat = URLEncoder.encode(cid, "UTF-8")
            val chatReq = Request.Builder().url(apiUrl(clean, "getChat?chat_id=$encChat")).get().build()
            client.newCall(chatReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val root = JSONObject(body)
                    val doc = root.optJSONObject("result")
                        ?.optJSONObject("pinned_message")
                        ?.optJSONObject("document")
                    val docName = doc?.optString("file_name", "").orEmpty()
                    if (doc != null && (docName.isBlank() || docName.endsWith(".json", ignoreCase = true))) {
                        fileId = doc.optString("file_id", "").takeIf { it.isNotBlank() }
                    }
                }
            }

            // 2) Fallback: newest JSON document in recent updates for matching chat_id.
            if (fileId.isNullOrBlank()) {
                val updUrl = apiUrl(clean, "getUpdates?limit=30&allowed_updates=%5B%22message%22%2C%22channel_post%22%5D")
                val updReq = Request.Builder().url(updUrl).get().build()
                client.newCall(updReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        val updates = JSONObject(body).optJSONArray("result")
                        if (updates != null) {
                            for (i in updates.length() - 1 downTo 0) {
                                val upd = updates.optJSONObject(i) ?: continue
                                val msg = upd.optJSONObject("message") ?: upd.optJSONObject("channel_post") ?: continue
                                val mChatId = msg.optJSONObject("chat")?.optLong("id", 0L)?.toString().orEmpty()
                                if (mChatId != cid) continue
                                val doc = msg.optJSONObject("document") ?: continue
                                val docName = doc.optString("file_name", "")
                                if (docName.contains(".json", ignoreCase = true)) {
                                    fileId = doc.optString("file_id", "").takeIf { it.isNotBlank() }
                                    if (!fileId.isNullOrBlank()) break
                                }
                            }
                        }
                    }
                }
            }

            val resolvedId = fileId
                ?: return@withContext TgResult.Err("Закреплённый ZMusic_backup.json в чате не найден")

            val filePathRes = resolveFilePath(clean, resolvedId)
            val filePath = when (filePathRes) {
                is TgResult.Ok -> filePathRes.data.first
                is TgResult.Err -> return@withContext filePathRes
            }

            val dlReq = Request.Builder().url(fileUrl(clean, filePath)).get().build()
            client.newCall(dlReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext TgResult.Err("Не удалось скачать бэкап из Telegram (HTTP ${resp.code})")
                }
                val text = resp.body?.string().orEmpty()
                if (text.isBlank()) {
                    TgResult.Err("Файл бэкапа в Telegram пуст")
                } else {
                    TgResult.Ok(text)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            TgResult.Err(redactBotToken(e.message ?: "Ошибка чтения бэкапа из Telegram", clean))
        }
    }

    suspend fun uploadAudioTrack(
        token: String,
        chatId: String,
        file: File,
        artist: String,
        title: String,
        durationSec: Int
    ): TgResult<String> = withContext(Dispatchers.IO) {
        val clean = token.trim()
        val cid = chatId.trim()
        if (clean.isBlank() || cid.isBlank()) {
            return@withContext TgResult.Err("Telegram-бот не привязан")
        }
        if (!file.exists() || file.length() <= MIN_AUDIO_BYTES) {
            return@withContext TgResult.Err("Аудиофайл не найден или повреждён")
        }
        if (file.length() > MAX_UPLOAD_AUDIO_BYTES) {
            return@withContext TgResult.Err("Файл больше 49 MB — лимит загрузки Telegram Bot API")
        }
        try {
            val safeName = sanitizeAudioFileName(artist, title)
            val builder = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("chat_id", cid)
                .addFormDataPart("disable_notification", "true")
                .addFormDataPart("performer", artist.trim().ifBlank { "ZMusic" }.take(120))
                .addFormDataPart("title", title.trim().ifBlank { "Track" }.take(120))
                .addFormDataPart("audio", safeName, file.asRequestBody(AUDIO_MEDIA))
            if (durationSec > 0) {
                builder.addFormDataPart("duration", durationSec.toString())
            }
            val req = Request.Builder()
                .url(apiUrl(clean, "sendAudio"))
                .post(builder.build())
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withContext parseErrorFromResponse(resp.code, body, clean)
                val root = JSONObject(body)
                if (!root.optBoolean("ok", false)) {
                    return@withContext parseErrorFromResponse(resp.code, body, clean)
                }
                val result = root.optJSONObject("result")
                val fileId = result?.optJSONObject("audio")?.optString("file_id", "")?.takeIf { it.isNotBlank() }
                    ?: result?.optJSONObject("document")?.optString("file_id", "")?.takeIf { it.isNotBlank() }
                if (fileId.isNullOrBlank()) {
                    TgResult.Err("Telegram не вернул file_id загруженного аудио")
                } else {
                    TgResult.Ok(fileId)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            TgResult.Err(redactBotToken(e.message ?: "Ошибка загрузки аудио в Telegram", clean))
        }
    }

    suspend fun downloadFileById(
        token: String,
        fileId: String,
        destFile: File
    ): Boolean = withContext(Dispatchers.IO) {
        val clean = token.trim()
        val fid = fileId.trim()
        if (clean.isBlank() || fid.isBlank()) return@withContext false
        val parent = destFile.parentFile ?: return@withContext false
        val tmp = File(parent, "${destFile.name}.${System.nanoTime()}.tg.tmp")
        try {
            val filePathRes = resolveFilePath(clean, fid)
            val filePath = when (filePathRes) {
                is TgResult.Ok -> filePathRes.data.first
                is TgResult.Err -> return@withContext false
            }
            if (!parent.exists()) parent.mkdirs()
            val req = Request.Builder().url(fileUrl(clean, filePath)).get().build()
            val ok = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val body = resp.body ?: return@use false
                val buf = ByteArray(32 * 1024)
                var total = 0L
                FileOutputStream(tmp).use { out ->
                    body.byteStream().use { input ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            total += read
                            if (total > MAX_BOT_API_DOWNLOAD_BYTES + 1024L * 1024L) {
                                return@use false
                            }
                            out.write(buf, 0, read)
                        }
                        out.flush()
                    }
                }
                total > MIN_AUDIO_BYTES
            }
            if (!ok) {
                try { tmp.delete() } catch (_: Exception) {}
                return@withContext false
            }
            if (!tmp.renameTo(destFile)) {
                if (destFile.exists()) destFile.delete()
                if (!tmp.renameTo(destFile)) {
                    tmp.copyTo(destFile, overwrite = true)
                    tmp.delete()
                }
            }
            destFile.exists() && destFile.length() > MIN_AUDIO_BYTES
        } catch (e: CancellationException) {
            try { tmp.delete() } catch (_: Exception) {}
            throw e
        } catch (_: Throwable) {
            try { tmp.delete() } catch (_: Exception) {}
            false
        }
    }
}
