package de.firetvstick2k2.rockybrowser.tv

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import java.util.Locale
import java.util.UUID

data class Channel(val name: String, val url: String, val group: String = "Allgemein",
    val id: String = "", val type: String = "", val alternatives: List<String> = emptyList()) {
    fun urls(): List<String> = (listOf(url) + alternatives).distinct().take(4)
}
data class Playlist(val id: String, val name: String, val channels: List<Channel>)

object PlaylistCore {
    const val MAX_BYTES = 8 * 1024 * 1024
    const val MAX_CHANNELS = 20_000
    const val MAX_PLAYLISTS = 32
    const val MAX_TOTAL_CHANNELS = 50_000
    private val attrs = Regex("""([A-Za-z0-9_-]+)\s*=\s*"([^"]*)"""")
    val sources = listOf(
        "Broadcast Atlas" to "https://broadcastatlas.com/data/playlists/DE.m3u",
        "M3U Player Pro" to "https://m3uplayerpro.com/free-streams/de/playlist.m3u"
    )

    fun uri(value: String, base: String? = null, stream: Boolean = true): String? = runCatching {
        if (value.length > 4096 || value.any { it.code < 32 }) return null
        val parsed = URI(value.trim())
        val resolved = if (parsed.isAbsolute) parsed else if (base != null) URI(base).resolve(parsed) else return null
        val scheme = resolved.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme !in (if (stream) setOf("http", "https", "rtsp") else setOf("http", "https"))) return null
        if (resolved.host.isNullOrBlank()) return null
        resolved.toString().takeIf { it.length <= 4096 }
    }.getOrNull()

    fun webAddress(input: String): String? {
        val raw = input.trim()
        if (raw.isEmpty() || raw.any { it.isWhitespace() }) return null
        val candidate = if (raw.contains("://")) raw else "https://$raw"
        return uri(candidate, stream = false)
    }

    fun readBounded(input: InputStream, limit: Int = MAX_BYTES): ByteArray {
        val buffer = ByteArray(8192)
        val output = ByteArrayOutputStream()
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val n = input.read(buffer)
            if (n < 0) break
            if (n == 0) continue
            require(n <= limit - output.size()) { "Datei oder Playlist ist zu groß." }
            output.write(buffer, 0, n)
        }
        return output.toByteArray()
    }

    private fun separator(line: String): Int {
        var quoted = false
        for (i in line.indices) {
            val c = line[i]
            if (c == '"') quoted = !quoted
            else if (c == ',' && !quoted) return i
        }
        return -1
    }

    fun parse(text: String, base: String? = null): List<Channel> {
        require(text.length <= MAX_BYTES) { "Playlist ist zu groß." }
        // HLS segment/variant manifests are streams, not thousands of TV stations.
        if (text.lineSequence().any { it.trimStart().startsWith("#EXT-X-TARGETDURATION", true) ||
                it.trimStart().startsWith("#EXT-X-STREAM-INF", true) }) {
            val direct = base?.let { uri(it) }
            require(direct != null) { "Diese M3U8-Datei ist ein HLS-Stream. Bitte die Stream-URL importieren." }
            return listOf(Channel("HLS-Stream", direct))
        }
        val channels = ArrayList<Channel>()
        var name = ""
        var group = "Allgemein"
        var id = ""
        var type = ""
        fun reset() { name = ""; group = "Allgemein"; id = ""; type = "" }
        for (lineRaw in text.removePrefix("\uFEFF").lineSequence()) {
            val line = lineRaw.trim().removePrefix("\uFEFF").trim()
            if (line.isEmpty() || line.length > 8192) continue
            if (line.startsWith("#EXTINF", true)) {
                reset()
                val comma = separator(line)
                val head = if (comma >= 0) line.substring(0, comma) else line
                val values = attrs.findAll(head).associate { it.groupValues[1].lowercase(Locale.ROOT) to it.groupValues[2] }
                name = if (comma >= 0) line.substring(comma + 1).trim().take(180) else ""
                group = values["group-title"]?.trim()?.take(100)?.ifBlank { "Allgemein" } ?: "Allgemein"
                id = values["tvg-id"]?.trim()?.take(160).orEmpty()
                type = values["tvg-type"]?.trim()?.take(40).orEmpty()
            } else if (line.startsWith("#EXTGRP:", true)) {
                group = line.substringAfter(':').trim().take(100).ifBlank { "Allgemein" }
            } else if (!line.startsWith("#")) {
                if (!line.contains("://") && (base == null || (name.isBlank() && !line.startsWith("/") && !line.startsWith("./") && !line.startsWith("../")))) continue
                val url = uri(line, base) ?: continue
                require(channels.size < MAX_CHANNELS) { "Maximal $MAX_CHANNELS Sender pro Liste." }
                val title = name.ifBlank {
                    runCatching { URI(url).path.orEmpty().substringAfterLast('/').trim().ifBlank { URI(url).host ?: "Sender" } }.getOrDefault("Sender")
                }.take(180)
                channels += Channel(title, url, group, id, type)
                reset()
            }
        }
        require(channels.isNotEmpty()) { "Keine lesbaren Sender in der M3U-Liste gefunden." }
        return channels
    }

    private fun radio(c: Channel): Boolean {
        val type = c.type.lowercase(Locale.ROOT)
        if (type in setOf("radio", "audio", "webradio")) return true
        if (type in setOf("tv", "television", "video")) return false
        val desc = "${c.name} ${c.group} ${c.id}".lowercase(Locale.ROOT)
        if (listOf("radio", "webradio", "web radio", "deutschlandfunk", "deutschlandradio").any(desc::contains)) return true
        val path = c.url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        return listOf(".mp3", ".aac", ".m4a", ".ogg", ".opus", ".flac", ".wav", ".pls").any(path::endsWith)
    }
    private fun language(c: Channel): String {
        val value = "${c.name} ${c.group} ${c.id}".lowercase(Locale.ROOT)
        val compact = value.replace(Regex("[^a-z0-9]+"), " ")
        val langs = listOf(
            "Deutsch" to listOf("de", "deu", "ger", "german", "deutsch", "germany", "deutschland"),
            "Englisch" to listOf("en", "eng", "english", "uk", "us"),
            "Französisch" to listOf("fr", "fra", "fre", "french", "france"),
            "Türkisch" to listOf("tr", "tur", "turkish", "turkey"),
            "Russisch" to listOf("ru", "rus", "russian", "russia"),
            "Italienisch" to listOf("it", "ita", "italian", "italy"),
            "Spanisch" to listOf("es", "spa", "spanish", "spain"),
            "Portugiesisch" to listOf("pt", "por", "portuguese", "portugal", "br", "brazil"),
            "Arabisch" to listOf("ar", "ara", "arabic", "arab"))
        val words = compact.split(' ').toSet()
        return langs.firstOrNull { (_, terms) -> terms.any { it in words } }?.first ?: "Weitere Sprachen"
    }
    fun mergeCatalog(channels: List<Channel>): List<Channel> {
        val groups = linkedMapOf<String, Channel>()
        for (c in channels) {
            if (!c.url.startsWith("https://", true)) continue
            val v = "${c.name} ${c.url}".lowercase(Locale.ROOT)
            if (listOf("youtube.com", "googlevideo.com", "dazn", "drm", "visit-x", "adult").any(v::contains)) continue
            val identity = c.id.trim().lowercase(Locale.ROOT).ifBlank {
                c.name.lowercase(Locale.ROOT).replace(Regex("""[^\p{L}\p{N}]"""), "")
            }
            if (identity.isEmpty()) continue
            val key = (if (radio(c)) "radio:" else "tv:") + identity
            val prev = groups[key]
            if (prev != null) {
                val variants = (prev.urls() + c.url).distinct().take(4)
                groups[key] = prev.copy(alternatives = variants.drop(1))
            } else if (groups.size < MAX_CHANNELS) {
                groups[key] = c.copy(group = if (radio(c)) "Radio" else language(c))
            }
        }
        return groups.values.toList()
    }

    fun newPlaylist(name: String, channels: List<Channel>, existing: List<Playlist>): Playlist {
        require(existing.size < MAX_PLAYLISTS && channels.isNotEmpty() &&
            channels.size <= MAX_CHANNELS && existing.sumOf { it.channels.size } + channels.size <= MAX_TOTAL_CHANNELS) {
            "Playlist-Bibliothek ist voll."
        }
        val clean = name.trim().take(80).ifBlank { "Neue Playlist" }
        require(existing.none { it.name.equals(clean, true) }) { "Dieser Listenname ist bereits vergeben." }
        return Playlist(UUID.randomUUID().toString(), clean, channels.toList())
    }
}
