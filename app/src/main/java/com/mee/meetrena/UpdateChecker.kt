package com.mee.meetrena

import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Atualização pelo GitHub: lê as releases do repositório, acha a APK mais recente
 * e baixa com progresso. Só roda quando o usuário toca em "Verificar atualização".
 */
object UpdateChecker {

    const val RELEASES_URL = "https://api.github.com/repos/eumiguelcampos/meeTrena/releases?per_page=5"

    data class Release(
        val tag: String,
        val version: String,
        val apkName: String,
        val apkUrl: String,
        val apkSize: Long
    )

    /** Primeira release (não rascunho) que tenha uma APK anexada. */
    fun parseLatest(json: String): Release? {
        val list = JSONArray(json)
        for (i in 0 until list.length()) {
            val r = list.getJSONObject(i)
            if (r.optBoolean("draft", false)) continue
            val assets = r.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val a = assets.getJSONObject(j)
                val name = a.optString("name")
                if (!name.endsWith(".apk", ignoreCase = true)) continue
                val tag = r.optString("tag_name")
                return Release(
                    tag = tag,
                    version = tag.removePrefix("v"),
                    apkName = name,
                    apkUrl = a.optString("browser_download_url"),
                    apkSize = a.optLong("size")
                )
            }
        }
        return null
    }

    /** "0.2.0-teste" → [0, 2, 0]. Sufixos de pré-release são ignorados na comparação. */
    fun numericParts(version: String): List<Int> =
        version.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

    /** true se [remote] é estritamente maior que [local]. */
    fun isNewer(remote: String, local: String): Boolean {
        val r = numericParts(remote)
        val l = numericParts(local)
        val n = maxOf(r.size, l.size)
        for (i in 0 until n) {
            val a = r.getOrElse(i) { 0 }
            val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    fun fetchLatest(): Release? {
        val conn = URL(RELEASES_URL).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "meeTrena-app")
            if (conn.responseCode != 200) return null
            parseLatest(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    /** Baixa para [dest] e informa (lidos, total) a cada bloco. */
    fun download(url: String, dest: File, onProgress: (read: Long, total: Long) -> Unit) {
        dest.parentFile?.mkdirs()
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("User-Agent", "meeTrena-app")
            conn.instanceFollowRedirects = true
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong
            var read = 0L
            conn.inputStream.use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        read += n
                        onProgress(read, total)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }
}
