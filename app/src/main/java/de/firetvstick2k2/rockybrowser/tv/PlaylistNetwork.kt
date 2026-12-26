package de.firetvstick2k2.rockybrowser.tv

import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

object PlaylistNetwork {
    data class Fresh(val channels: List<Channel>, val sourcesOk: Int, val totalSources: Int)

    fun importUrl(address: String): List<Channel> {
        var url = PlaylistCore.uri(address, stream = false) ?: error("Bitte eine HTTP-/HTTPS-Adresse eingeben.")
        repeat(5) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 12_000
            connection.readTimeout = 18_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "RockyBrowser-TV/0.1")
            try {
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location") ?: error("Ungültige Weiterleitung.")
                    val next = PlaylistCore.uri(location, url, stream = false) ?: error("Ungültige Weiterleitung.")
                    require(!url.startsWith("https://", true) || next.startsWith("https://", true)) { "Unsichere Weiterleitung." }
                    url = next
                } else {
                    require(code in 200..299) { "Serverantwort HTTP $code" }
                    require(connection.contentLengthLong <= PlaylistCore.MAX_BYTES) { "Playlist ist zu groß." }
                    val bytes = connection.inputStream.use { PlaylistCore.readBounded(it) }
                    return PlaylistCore.parse(bytes.toString(Charsets.UTF_8), url)
                }
            } finally { connection.disconnect() }
        }
        error("Zu viele Weiterleitungen.")
    }

    fun loadCatalog(): Fresh {
        val all = ArrayList<Channel>()
        var ok = 0
        for ((_, url) in PlaylistCore.sources) {
            try {
                all.addAll(importUrl(url)); ok++
            } catch (e: InterruptedException) { throw e }
            catch (_: Exception) { /* A failing source does not erase the other one. */ }
        }
        val result = PlaylistCore.mergeCatalog(all)
        require(result.isNotEmpty()) { "Senderquellen derzeit nicht verfügbar." }
        return Fresh(result, ok, PlaylistCore.sources.size)
    }
}
