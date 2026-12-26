package de.firetvstick2k2.rockybrowser.tv

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

/** App-local data only; streaming URLs can include private access tokens, so
 * never log them, share them, or put them in automatic Android backups. */
class PlaylistStore(context: Context) {
    private val catalog = AtomicFile(File(context.filesDir, "catalog.json"))
    private val playlists = AtomicFile(File(context.filesDir, "playlists.json"))
    private val storageLimit = 24 * 1024 * 1024

    private fun read(file: AtomicFile): String? = try {
        file.openRead().use { PlaylistCore.readBounded(it, storageLimit).toString(Charsets.UTF_8) }
    } catch (e: FileNotFoundException) {
        if (file.baseFile.exists()) throw e else null
    }

    private fun write(file: AtomicFile, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        require(bytes.size <= storageLimit) { "Lokaler Playlist-Speicher ist voll." }
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    private fun encodeChannels(channels: List<Channel>): JSONArray = JSONArray().apply {
        channels.forEach { channel ->
            put(JSONObject().apply {
                put("name", channel.name)
                put("url", channel.url)
                put("group", channel.group)
                put("id", channel.id)
                put("type", channel.type)
                put("alternatives", JSONArray(channel.alternatives))
            })
        }
    }

    private fun decodeChannels(json: JSONArray): List<Channel> {
        require(json.length() in 1..PlaylistCore.MAX_CHANNELS)
        return List(json.length()) { index ->
            val item = json.getJSONObject(index)
            val url = PlaylistCore.uri(item.getString("url")) ?: error("Ungültige Senderadresse.")
            val alternate = item.optJSONArray("alternatives") ?: JSONArray()
            require(alternate.length() <= 3)
            Channel(item.getString("name").take(180), url, item.optString("group", "Allgemein").take(100),
                item.optString("id").take(160), item.optString("type").take(40),
                List(alternate.length()) { i -> PlaylistCore.uri(alternate.getString(i)) ?: error("Ungültige Alternative.") })
        }
    }

    fun loadCatalog(): List<Channel> = read(catalog)?.let { decodeChannels(JSONArray(it)) } ?: emptyList()
    fun saveCatalog(channels: List<Channel>) { require(channels.isNotEmpty()); write(catalog, encodeChannels(channels).toString()) }

    fun loadPlaylists(): List<Playlist> {
        val text = read(playlists) ?: return emptyList()
        val root = JSONObject(text)
        require(root.getInt("version") == 1)
        val items = root.getJSONArray("playlists")
        require(items.length() <= PlaylistCore.MAX_PLAYLISTS)
        val result = List(items.length()) { index ->
            val p = items.getJSONObject(index)
            Playlist(p.getString("id"), p.getString("name").take(80), decodeChannels(p.getJSONArray("channels")))
        }
        require(result.map { it.id }.distinct().size == result.size &&
            result.sumOf { it.channels.size } <= PlaylistCore.MAX_TOTAL_CHANNELS)
        return result
    }

    fun savePlaylists(items: List<Playlist>) {
        require(items.size <= PlaylistCore.MAX_PLAYLISTS && items.sumOf { it.channels.size } <= PlaylistCore.MAX_TOTAL_CHANNELS)
        val json = JSONObject().put("version", 1).put("playlists", JSONArray().apply {
            items.forEach { playlist ->
                put(JSONObject().put("id", playlist.id).put("name", playlist.name).put("channels", encodeChannels(playlist.channels)))
            }
        })
        write(playlists, json.toString())
    }
}
