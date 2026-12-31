package com.zmusic.mobile.player

import org.json.JSONObject
import java.io.File

/**
 * Modular helper for Telegram Cloud Vault audio-map persistence and safe key normalization.
 * Extracted from ZAudioController.kt to keep the core audio engine focused and maintainable.
 */
object TelegramVaultCoordinator {

    fun parseAudioMapFile(file: File): Map<String, String> {
        if (!file.exists()) return emptyMap()
        return try {
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            val out = HashMap<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next().trim()
                val v = obj.optString(k, "").trim()
                if (k.isNotBlank() && v.isNotBlank()) out[k] = v
            }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun serializeAudioMap(map: Map<String, String>): String {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) obj.put(k, v)
        }
        return obj.toString()
    }
}
