package de.firetvstick2k2.rockybrowser.tv

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.webkit.URLUtil
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ExecutorService

class TvDownloads(private val activity: Activity, private val executor: ExecutorService) {
    private val prefs = activity.getSharedPreferences("rocky_downloads", Context.MODE_PRIVATE)
    private val manager get() = activity.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
    private data class Record(val id: Long, val name: String, val path: String, val mime: String,
        val hash: String = "", val size: Long = -1, val updateCode: Int = 0)
    private var records = runCatching {
        val items = JSONArray(prefs.getString("records", "[]"))
        List(minOf(items.length(), 20)) { i -> items.getJSONObject(i).let {
            Record(it.getLong("id"), it.getString("name"), it.getString("path"), it.optString("mime"),
                it.optString("hash"), it.optLong("size", -1), it.optInt("code"))
        } }.toMutableList()
    }.getOrDefault(mutableListOf())
    private var checking = false

    private fun save() {
        prefs.edit().putString("records", JSONArray().apply {
            records.forEach { r -> put(JSONObject().put("id", r.id).put("name", r.name).put("path", r.path)
                .put("mime", r.mime).put("hash", r.hash).put("size", r.size).put("code", r.updateCode)) }
        }.toString()).apply()
    }
    private fun message(text: String) { if (!activity.isFinishing && !activity.isDestroyed) Toast.makeText(activity, text, Toast.LENGTH_LONG).show() }
    private fun live() = !activity.isFinishing && !activity.isDestroyed
    @Suppress("DEPRECATION")
    private fun installedCode() = activity.packageManager.getPackageInfo(activity.packageName, 0).let {
        if (Build.VERSION.SDK_INT >= 28) it.longVersionCode.toInt() else it.versionCode
    }
    fun checkUpdate() {
        if (checking) return
        checking = true; message("Suche nach Rocky-Browser-Updates …")
        executor.execute {
            val result = runCatching { UpdatePolicy.check(installedCode()) }
            activity.runOnUiThread {
                checking = false
                if (!live()) return@runOnUiThread
                result.onSuccess { info ->
                    if (info == null) message("Kein neuer signierter Build gefunden.")
                    else AlertDialog.Builder(activity).setTitle("Neuer Rocky Browser: Build ${info.versionCode}")
                        .setMessage("Offizielles GitHub-APK · ${info.bytes / 1024 / 1024} MB. SHA256 wird nach Download überprüft.")
                        .setPositiveButton("Download") { _, _ ->
                            enqueue(info.url, UpdatePolicy.ASSET, "application/vnd.android.package-archive", info.sha256, info.bytes, info.versionCode)
                        }.setNegativeButton("Später", null).show()
                }.onFailure { message("Updateprüfung fehlgeschlagen. Bitte später erneut versuchen.") }
            }
        }
    }

    fun request(url: String, mime: String?, disposition: String?, bytes: Long) {
        val valid = PlaylistCore.uri(url, stream = false)
        if (valid == null) { message("Nur HTTP-/HTTPS-Downloads werden unterstützt."); return }
        val guessed = runCatching { URLUtil.guessFileName(valid, disposition, mime) }.getOrDefault("download.bin").replace(Regex("[^A-Za-z0-9._-]"), "_").takeLast(100)
        val name = guessed.ifBlank { "download.bin" }
        val type = if (name.endsWith(".apk", true)) "application/vnd.android.package-archive" else mime.orEmpty()
        val sizeHint = if (bytes > 0) "\n${bytes / 1024 / 1024} MB" else ""
        AlertDialog.Builder(activity).setTitle("Datei herunterladen?")
            .setMessage("$name\n${Uri.parse(valid).host}$sizeHint\nNur Dateien aus vertrauenswürdigen Quellen installieren.")
            .setPositiveButton("Herunterladen") { _, _ -> enqueue(valid, name, type, "", -1, 0) }
            .setNegativeButton("Abbrechen", null).show()
    }

    private fun enqueue(url: String, name: String, mime: String, hash: String, size: Long, updateCode: Int) {
        if (records.size >= 20) { message("Bitte zuerst einen alten Download entfernen."); return }
        try {
            val dm = manager ?: error("Downloadmanager nicht vorhanden")
            val filename = "${System.currentTimeMillis()}-${name.replace(Regex("[^A-Za-z0-9._-]"), "_")}"
            val req = DownloadManager.Request(Uri.parse(url)).setTitle(name)
                .setDescription("Rocky Browser Download")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(activity, Environment.DIRECTORY_DOWNLOADS, filename)
            if (mime.isNotBlank()) req.setMimeType(mime)
            val id = dm.enqueue(req)
            records.add(0, Record(id, name, filename, mime, hash, size, updateCode)); save()
            message("Download gestartet. Fortschritt unter Downloads.")
        } catch (_: Exception) { message("Download konnte nicht gestartet werden.") }
    }

    private data class Status(val code: Int, val downloaded: Long, val total: Long)
    private fun status(record: Record): Status? = runCatching {
        manager?.query(DownloadManager.Query().setFilterById(record.id))?.use { cursor ->
            if (!cursor.moveToFirst()) null else Status(
                cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)))
        }
    }.getOrNull()

    fun show() {
        if (records.isEmpty()) { message("Noch keine Downloads."); return }
        val snapshot = records.toList()
        val labels = snapshot.map { record ->
            val s = status(record)
            val text = when (s?.code) {
                DownloadManager.STATUS_SUCCESSFUL -> "Fertig"
                DownloadManager.STATUS_FAILED -> "Fehlgeschlagen"
                DownloadManager.STATUS_RUNNING -> if (s != null && s.total > 0) "${s.downloaded * 100 / s.total} %" else "Lädt …"
                DownloadManager.STATUS_PAUSED -> "Wartet"
                DownloadManager.STATUS_PENDING -> "In Warteschlange"
                else -> "Nicht verfügbar"
            }
            "${record.name} · $text"
        }.toTypedArray()
        AlertDialog.Builder(activity).setTitle("Downloads").setItems(labels) { _, i ->
            val record = snapshot[i]
            val actions = if (status(record)?.code == DownloadManager.STATUS_SUCCESSFUL)
                arrayOf("Öffnen / Installieren", "Entfernen") else arrayOf("Status aktualisieren", "Entfernen")
            AlertDialog.Builder(activity).setTitle(record.name).setItems(actions) { _, action ->
                if (action == 0) {
                    if (status(record)?.code == DownloadManager.STATUS_SUCCESSFUL) open(record) else show()
                } else AlertDialog.Builder(activity).setMessage("Diesen App-Download entfernen?")
                    .setPositiveButton("Entfernen") { _, _ ->
                        runCatching { manager?.remove(record.id) }; records.removeAll { it.id == record.id }; save()
                    }.setNegativeButton("Abbrechen", null).show()
            }.setNegativeButton("Zurück") { _, _ -> show() }.show()
        }.setNegativeButton("Schließen", null).show()
    }

    private fun open(record: Record) {
        if (record.updateCode > 0) {
            message("Prüfe APK und SHA256 …")
            executor.execute {
                val valid = runCatching { verifyUpdate(record) }.getOrDefault(false)
                activity.runOnUiThread {
                    if (!live()) return@runOnUiThread
                    if (valid) launch(record) else message("Update-Prüfung fehlgeschlagen. Diese APK wird nicht geöffnet.")
                }
            }
        } else launch(record)
    }
    @Suppress("DEPRECATION")
    private fun verifyUpdate(record: Record): Boolean {
        val directory = activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return false
        val file = File(directory, record.path)
        if (file.canonicalFile.parentFile != directory.canonicalFile || file.length() != record.size) return false
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16384)
            while (true) {
                val n = input.read(buffer); if (n < 0) break
                if (n > 0) md.update(buffer, 0, n)
            }
        }
        val sum = md.digest().joinToString("") { "%02x".format(it.toUByte().toInt()) }
        if (!sum.equals(record.hash, true)) return false
        val archive = activity.packageManager.getPackageArchiveInfo(file.absolutePath, 0) ?: return false
        val code = if (Build.VERSION.SDK_INT >= 28) archive.longVersionCode.toInt() else archive.versionCode
        return archive.packageName == activity.packageName && code == record.updateCode && code > installedCode()
    }
    private fun launch(record: Record) {
        try {
            val dm = manager ?: return
            val uri = dm.getUriForDownloadedFile(record.id) ?: error("Datei fehlt")
            val mime = if (record.name.endsWith(".apk", true)) "application/vnd.android.package-archive"
                else dm.getMimeTypeForDownloadedFile(record.id) ?: record.mime.ifBlank { "*/*" }
            if (mime == "application/vnd.android.package-archive" && !activity.packageManager.canRequestPackageInstalls()) {
                AlertDialog.Builder(activity).setTitle("APK installieren")
                    .setMessage("Android benötigt zuerst die Erlaubnis zur Installation aus dieser Quelle. Danach den Download erneut öffnen.")
                    .setPositiveButton("Systemeinstellungen") { _, _ ->
                        runCatching { activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))) }
                            .onFailure { message("Bitte die Installationsberechtigung in den Systemeinstellungen prüfen.") }
                    }.setNegativeButton("Abbrechen", null).show()
                return
            }
            activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: Exception) { message("Datei kann auf diesem Gerät nicht geöffnet werden.") }
    }
}
