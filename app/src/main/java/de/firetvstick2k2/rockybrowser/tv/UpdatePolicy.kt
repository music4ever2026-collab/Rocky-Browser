package de.firetvstick2k2.rockybrowser.tv

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val versionCode: Int, val tag: String, val url: String, val sha256: String, val bytes: Long)

object UpdatePolicy {
    const val REPO = "music4ever2026-collab/Rocky-Browser"
    const val ASSET = "Rocky-Browser-TV.apk"
    private const val API = "https://api.github.com/repos/$REPO/releases?per_page=30"
    private val buildTag = Regex("rocky-browser-build-([0-9]+)-[0-9]+")
    private val digest = Regex("sha256:([a-fA-F0-9]{64})")

    fun newerRelease(json: String, installedCode: Int): UpdateInfo? {
        val releases = JSONArray(json)
        val candidates = ArrayList<UpdateInfo>()
        for (index in 0 until minOf(releases.length(), 30)) {
            val release = releases.getJSONObject(index)
            if (release.optBoolean("draft", true)) continue
            val tag = release.optString("tag_name")
            val code = buildTag.matchEntire(tag)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            if (code <= installedCode) continue
            val assets = release.optJSONArray("assets") ?: continue
            for (i in 0 until minOf(assets.length(), 16)) {
                val asset = assets.getJSONObject(i)
                if (asset.optString("name") != ASSET || asset.optString("state") != "uploaded") continue
                val url = asset.optString("browser_download_url")
                if (url != "https://github.com/$REPO/releases/download/$tag/$ASSET") continue
                val sum = digest.matchEntire(asset.optString("digest"))?.groupValues?.get(1)?.lowercase() ?: continue
                val size = asset.optLong("size")
                if (size !in 100_000L..200L * 1024 * 1024) continue
                candidates += UpdateInfo(code, tag, url, sum, size)
            }
        }
        return candidates.maxByOrNull { it.versionCode }
    }

    /** Separate HTTPS stack; the browser's user-selectable exceptions are never used. */
    fun check(installedCode: Int): UpdateInfo? {
        val connection = URL(API).openConnection() as HttpURLConnection
        connection.connectTimeout = 12_000
        connection.readTimeout = 15_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "RockyBrowser-TV")
        return try {
            require(connection.responseCode == 200) { "GitHub derzeit nicht erreichbar." }
            val json = connection.inputStream.use { PlaylistCore.readBounded(it, 1024 * 1024) }.toString(Charsets.UTF_8)
            newerRelease(json, installedCode)
        } finally { connection.disconnect() }
    }
}
