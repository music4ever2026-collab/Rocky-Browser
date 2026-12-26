package de.firetvstick2k2.rockybrowser.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.util.concurrent.Executors

@UnstableApi
class MainActivity : Activity() {
    private enum class Screen { LIVE, M3U, PLAYER, BROWSER }
    private var screen = Screen.LIVE
    private var playbackPage = Screen.LIVE
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var store: PlaylistStore
    private lateinit var downloads: TvDownloads
    private var browser: TvBrowserView? = null
    private var root: LinearLayout? = null
    private var list: ListView? = null
    private var filterBox: EditText? = null
    private var groupButton: android.widget.Button? = null
    private var status: TextView? = null
    private var listName: android.widget.Button? = null
    private var catalog = emptyList<Channel>()
    private var playlists = emptyList<Playlist>()
    private var playlistId: String? = null
    private var storageEditable = true
    private var loading = false
    private var refreshing = false
    private var importing = false
    private var search = ""
    private var group: String? = null
    private var visible = emptyList<Channel>()
    private var scrollIndex = 0
    private var scrollTop = 0
    private var player: ExoPlayer? = null
    private var playerView: PlayerView? = null
    private var playingIndex = 0
    private var sourceIndex = 0
    private var playbackTitle: TextView? = null
    private var stoppedPlayer = false
    private val filterJob = Runnable { applyFilter(false) }
    private val hidePlaybackTitle = Runnable { playbackTitle?.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        store = PlaylistStore(this)
        downloads = TvDownloads(this, worker)
        showList(Screen.LIVE, reset = true)
        loadLocal()
        handleImportIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); setIntent(intent); handleImportIntent(intent)
    }

    private fun handleImportIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        if (uri.scheme == "content" || uri.scheme == "file") {
            if (loading) main.postDelayed({ if (alive()) handleImportIntent(intent) }, 300)
            else importFile(uri)
        }
    }

    private fun alive() = !isFinishing && !isDestroyed
    private fun tell(message: String) {
        if (alive()) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun loadLocal() {
        loading = true
        status?.text = "Lokale Listen werden geladen …"
        worker.execute {
            val localCatalog = runCatching { store.loadCatalog() }.getOrDefault(emptyList())
            val stored = runCatching { store.loadPlaylists() }
            runOnUiThread {
                if (!alive()) return@runOnUiThread
                loading = false; catalog = localCatalog
                stored.onSuccess { playlists = it; playlistId = it.firstOrNull()?.id }
                    .onFailure { storageEditable = false; tell("Gespeicherte M3U-Listen konnten nicht gelesen werden; sie bleiben unverändert.") }
                if (screen == Screen.LIVE || screen == Screen.M3U) showList(screen, reset = false)
                if (catalog.isEmpty()) refreshCatalog()
            }
        }
    }

    private fun refreshCatalog() {
        if (refreshing) return
        refreshing = true; if (screen == Screen.LIVE) status?.text = "Senderliste wird aktualisiert …"
        val hadCache = catalog.isNotEmpty()
        worker.execute {
            val result = runCatching {
                val fresh = PlaylistNetwork.loadCatalog()
                if (fresh.sourcesOk == fresh.totalSources || !hadCache) store.saveCatalog(fresh.channels)
                fresh
            }
            runOnUiThread {
                if (!alive()) return@runOnUiThread
                refreshing = false
                result.onSuccess { fresh ->
                    val complete = fresh.sourcesOk == fresh.totalSources
                    if (complete || !hadCache) catalog = fresh.channels
                    if (screen == Screen.LIVE) {
                        applyFilter(true)
                        if (!complete) status?.text = "Eine Quelle nicht erreichbar; ${catalog.size} Sender verfügbar."
                    }
                }.onFailure {
                    if (screen == Screen.LIVE) status?.text = if (catalog.isEmpty()) "Senderquellen derzeit nicht verfügbar." else "Aktualisierung fehlgeschlagen; vorhandene Liste bleibt."
                }
            }
        }
    }

    private fun selectedPlaylist() = playlists.firstOrNull { it.id == playlistId }
    private fun rowsForCurrent() = if (screen == Screen.LIVE) catalog else selectedPlaylist()?.channels.orEmpty()

    private fun showList(next: Screen, reset: Boolean) {
        releasePlayer(); browser?.release(); browser = null
        screen = next; if (reset) { search = ""; group = null; scrollIndex = 0; scrollTop = 0 }
        main.removeCallbacks(filterJob)
        val column = TvUi.col(this).apply {
            setBackgroundColor(TvUi.navy)
            val pad = TvUi.dp(this@MainActivity, 20); setPadding(pad, pad, pad, pad)
        }
        root = column; setContentView(column)
        column.addView(TvUi.heading(this, "Rocky Browser"))
        val navigation = TvUi.row(this)
        TvUi.addAction(navigation, TvUi.button(this, "Live-TV") { showList(Screen.LIVE, true) })
        TvUi.addAction(navigation, TvUi.button(this, "Meine M3U") { showList(Screen.M3U, true) })
        TvUi.addAction(navigation, TvUi.button(this, "Browser") { showBrowser() })
        TvUi.addAction(navigation, TvUi.button(this, "Einstellungen") { showSettings() })
        column.addView(TvUi.scrollRow(this, navigation))
        val actions = TvUi.row(this)
        if (screen == Screen.LIVE) {
            TvUi.addAction(actions, TvUi.button(this, "Sender aktualisieren") { refreshCatalog() })
            listName = null
        } else {
            listName = TvUi.button(this, selectedPlaylist()?.name ?: "Playlist auswählen") { choosePlaylist() }.apply {
                isEnabled = playlists.isNotEmpty()
            }
            TvUi.addAction(actions, listName!!)
            TvUi.addAction(actions, TvUi.button(this, "M3U-Datei") { pickFile() })
            TvUi.addAction(actions, TvUi.button(this, "M3U-URL") { importUrlDialog() })
            TvUi.addAction(actions, TvUi.button(this, "Liste entfernen") { removePlaylist() }.apply { isEnabled = selectedPlaylist() != null })
        }
        column.addView(TvUi.scrollRow(this, actions))
        val filters = TvUi.row(this)
        val query = EditText(this).apply {
            isSingleLine = true; textSize = 20f; hint = "Sender suchen …"; imeOptions = EditorInfo.IME_ACTION_SEARCH
            setText(search); setSelectAllOnFocus(false)
        }
        filterBox = query
        filters.addView(query, LinearLayout.LayoutParams(0, -2, 1f))
        groupButton = TvUi.button(this, group ?: "Alle Gruppen") { chooseGroup() }
        TvUi.addAction(filters, groupButton!!)
        column.addView(filters)
        val hint = TvUi.label(this, "", 17f, TvUi.soft)
        status = hint; column.addView(hint)
        val items = ListView(this).apply {
            divider = null; setItemsCanFocus(false)
            isFocusable = true; isFocusableInTouchMode = false
            selector = TvUi.focusBackground(this@MainActivity)
            choiceMode = ListView.CHOICE_MODE_NONE
        }
        list = items
        column.addView(items, LinearLayout.LayoutParams(-1, 0, 1f))
        items.setOnItemClickListener { _, _, position, _ ->
            scrollIndex = items.firstVisiblePosition; scrollTop = items.getChildAt(0)?.top ?: 0
            if (position in visible.indices) showPlayer(position)
        }
        query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                search = s.toString(); main.removeCallbacks(filterJob); main.postDelayed(filterJob, 120)
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        query.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) { applyFilter(false); items.requestFocus(); true } else false
        }
        applyFilter(!reset)
        if (visible.isNotEmpty()) { items.requestFocus(); items.setSelectionFromTop(scrollIndex.coerceIn(0, visible.lastIndex), scrollTop) }
        else navigation.getChildAt(if (screen == Screen.LIVE) 0 else 1)?.requestFocus()
    }

    private fun applyFilter(keepPosition: Boolean) {
        if (screen != Screen.LIVE && screen != Screen.M3U) return
        val items = rowsForCurrent()
        if (group != null && items.none { it.group == group }) group = null
        val q = search.trim()
        visible = items.filter { (group == null || it.group == group) &&
            (q.isEmpty() || it.name.contains(q, true) || it.group.contains(q, true)) }
        list?.adapter = ChannelAdapter(visible)
        groupButton?.text = group ?: "Alle Gruppen"
        status?.text = when {
            loading -> "Lokale Listen werden geladen …"
            screen == Screen.LIVE && refreshing -> "Senderliste wird aktualisiert …"
            screen == Screen.M3U && items.isEmpty() -> "M3U-Datei oder M3U-URL importieren."
            else -> "${visible.size} von ${items.size} Sendern"
        }
        if (!keepPosition) { scrollIndex = 0; scrollTop = 0 }
        if (visible.isNotEmpty()) list?.setSelectionFromTop(scrollIndex.coerceIn(0, visible.lastIndex), scrollTop)
    }

    private inner class ChannelAdapter(private val rows: List<Channel>) : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView as? TextView ?: TvUi.label(this@MainActivity, "", 22f).apply {
                minHeight = TvUi.dp(this@MainActivity, 54)
                setPadding(TvUi.dp(this@MainActivity, 14), 0, TvUi.dp(this@MainActivity, 14), 0)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END; isFocusable = false
            }
            val c = rows[position]
            view.text = "${position + 1}  ${c.name}   ·   ${c.group}"
            return view
        }
    }

    private fun chooseGroup() {
        val groups = rowsForCurrent().map { it.group }.distinct().sorted()
        val labels = listOf("Alle Gruppen") + groups
        AlertDialog.Builder(this).setTitle("Sendergruppe").setSingleChoiceItems(labels.toTypedArray(), if (group == null) 0 else groups.indexOf(group) + 1) { dialog, index ->
            group = if (index == 0) null else groups[index - 1]; applyFilter(false); dialog.dismiss(); list?.requestFocus()
        }.setNegativeButton("Abbrechen", null).show()
    }

    private fun choosePlaylist() {
        if (playlists.isEmpty()) return
        AlertDialog.Builder(this).setTitle("Meine M3U-Listen").setItems(playlists.map { "${it.name} · ${it.channels.size} Sender" }.toTypedArray()) { _, index ->
            playlistId = playlists[index].id; showList(Screen.M3U, true)
        }.setNegativeButton("Abbrechen", null).show()
    }
    private fun removePlaylist() {
        val current = selectedPlaylist() ?: return
        if (!storageEditable || importing || loading) return
        AlertDialog.Builder(this).setTitle("Liste entfernen?").setMessage(current.name)
            .setPositiveButton("Entfernen") { _, _ ->
                saveLibrary(playlists.filterNot { it.id == current.id }, null)
            }.setNegativeButton("Abbrechen", null).show()
    }
    private fun saveLibrary(newItems: List<Playlist>, active: String?) {
        if (importing || !storageEditable) return
        importing = true
        worker.execute {
            val result = runCatching { store.savePlaylists(newItems) }
            runOnUiThread {
                if (!alive()) return@runOnUiThread
                importing = false
                result.onSuccess {
                    playlists = newItems; playlistId = active ?: newItems.firstOrNull()?.id
                    showList(Screen.M3U, true); tell("M3U-Listen gespeichert.")
                }.onFailure { tell("Liste konnte nicht gespeichert werden. Vorherige Listen bleiben erhalten.") }
            }
        }
    }
    @Suppress("DEPRECATION")
    private fun pickFile() {
        if (importing || loading || !storageEditable) return
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }
        try { startActivityForResult(intent, 41) }
        catch (_: ActivityNotFoundException) {
            try { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }, 41) }
            catch (_: ActivityNotFoundException) { tell("Kein Dateiauswahldienst vorhanden. M3U über URL oder einen Dateimanager öffnen.") }
        }
    }
    @Deprecated("Compatibility activity result for Android TV")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 41 && resultCode == RESULT_OK) data?.data?.let(::importFile)
    }
    private fun importFile(uri: Uri) {
        if (importing || !storageEditable) return
        importing = true; tell("M3U-Datei wird eingelesen …")
        worker.execute {
            val result = runCatching {
                val name = if (uri.scheme == "content") runCatching {
                    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }
                }.getOrNull() else null
                val bytes = contentResolver.openInputStream(uri)?.use { PlaylistCore.readBounded(it) } ?: error("Datei nicht verfügbar.")
                PlaylistCore.parse(bytes.toString(Charsets.UTF_8)) to (name?.substringBeforeLast('.')?.take(80) ?: "Neue Playlist")
            }
            runOnUiThread {
                if (!alive()) return@runOnUiThread
                importing = false
                result.onSuccess { (channels, name) -> nameImport(name, channels) }.onFailure { tell(it.message ?: "Import fehlgeschlagen.") }
            }
        }
    }
    private fun importUrlDialog() {
        if (importing || loading || !storageEditable) return
        val input = EditText(this).apply { isSingleLine = true; hint = "https://…/playlist.m3u" }
        AlertDialog.Builder(this).setTitle("M3U per URL importieren").setView(input)
            .setPositiveButton("Einlesen") { _, _ ->
                val url = PlaylistCore.uri(input.text.toString(), stream = false)
                if (url == null) tell("Ungültige HTTP-/HTTPS-Adresse.")
                else {
                    importing = true; tell("Playlist wird eingelesen …")
                    worker.execute {
                        val result = runCatching { PlaylistNetwork.importUrl(url) }
                        runOnUiThread {
                            if (!alive()) return@runOnUiThread
                            importing = false
                            result.onSuccess { nameImport("Neue Playlist", it) }.onFailure { tell("URL-Import fehlgeschlagen.") }
                        }
                    }
                }
            }.setNegativeButton("Abbrechen", null).show()
    }

    private fun nameImport(defaultName: String, channels: List<Channel>) {
        val input = EditText(this).apply { setText(defaultName); isSingleLine = true; setSelectAllOnFocus(true) }
        AlertDialog.Builder(this).setTitle("${channels.size} Sender – Listenname").setView(input)
            .setPositiveButton("Speichern") { _, _ ->
                runCatching { PlaylistCore.newPlaylist(input.text.toString(), channels, playlists) }
                    .onSuccess { entry -> saveLibrary(playlists + entry, entry.id) }
                    .onFailure { tell(it.message ?: "Ungültige Liste.") }
            }.setNegativeButton("Abbrechen", null).show()
    }

    private fun showPlayer(index: Int) {
        if (index !in visible.indices) return
        playbackPage = screen; screen = Screen.PLAYER
        releasePlayer(); playingIndex = index; sourceIndex = 0
        val container = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val view = PlayerView(this).apply {
            useController = true; controllerShowTimeoutMs = 4000; setShowNextButton(false); setShowPreviousButton(false)
            isFocusable = true; keepScreenOn = true
        }
        container.addView(view, FrameLayout.LayoutParams(-1, -1))
        val title = TvUi.label(this, "", 23f).apply { setPadding(TvUi.dp(this@MainActivity, 12), TvUi.dp(this@MainActivity, 6), TvUi.dp(this@MainActivity, 12), TvUi.dp(this@MainActivity, 6)); setBackgroundColor(0xDD080B12.toInt()) }
        container.addView(title, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
        playbackTitle = title; setContentView(container)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val engine = ExoPlayer.Builder(this).build()
        player = engine; playerView = view; view.player = engine
        engine.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (player !== engine || screen != Screen.PLAYER) return
                val urls = visible.getOrNull(playingIndex)?.urls().orEmpty()
                if (sourceIndex + 1 < urls.size) { sourceIndex++; startChannel() }
                else view.setCustomErrorMessage("Stream derzeit nicht abspielbar. Zurück oder anderen Sender wählen.")
            }
        })
        startChannel(); view.requestFocus()
    }

    private fun startChannel() {
        val channel = visible.getOrNull(playingIndex) ?: return
        val url = channel.urls().getOrNull(sourceIndex) ?: return
        playerView?.setCustomErrorMessage(null)
        playbackTitle?.text = channel.name
        playbackTitle?.visibility = View.VISIBLE; main.removeCallbacks(hidePlaybackTitle); main.postDelayed(hidePlaybackTitle, 3500)
        player?.apply { setMediaItem(MediaItem.fromUri(url)); prepare(); playWhenReady = true }
    }
    private fun changeChannel(delta: Int) {
        if (visible.isEmpty()) return
        playingIndex = (playingIndex + delta + visible.size) % visible.size; sourceIndex = 0; startChannel()
    }
    private fun releasePlayer() {
        main.removeCallbacks(hidePlaybackTitle); playbackTitle = null
        playerView?.player = null; playerView = null
        player?.release(); player = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun showBrowser() {
        releasePlayer(); browser?.release(); screen = Screen.BROWSER
        val view = TvBrowserView(this, { showList(Screen.LIVE, false) }, { url, mime, disposition, size ->
            downloads.request(url, mime, disposition, size)
        }, { showSettings() })
        browser = view; setContentView(view)
    }
    private fun showSettings() {
        val prefs = getSharedPreferences("browser_settings", MODE_PRIVATE)
        val mixed = browser?.mixedContentEnabled() ?: prefs.getBoolean("preset_http_content", BrowserPolicy.DEFAULT_PRESET_HTTP)
        val cert = browser?.certificateExceptionEnabled() ?: prefs.getBoolean("preset_ssl_exception", true)
        val options = arrayOf(
            "HTTP-Inhalte auf Favoriten: " + if (mixed) "AN" else "AUS",
            "Zertifikat-Ausnahme: " + if (cert) "AN" else "AUS",
            "Download-Link eingeben", "Downloads", "Nach Updates suchen"
        )
        AlertDialog.Builder(this).setTitle("Rocky Browser · Menü").setItems(options) { _, choice ->
            when (choice) {
                0 -> browser?.toggleMixedContent() ?: showMixedContentSetting()
                1 -> browser?.toggleCertificateException() ?: showCertificateSetting()
                2 -> browser?.requestDirectDownload() ?: directDownloadDialog()
                3 -> downloads.show()
                4 -> downloads.checkUpdate()
            }
        }.setNegativeButton("Schließen", null).show()
    }

    private fun directDownloadDialog() {
        val input = EditText(this).apply { hint = "https://…/datei.apk"; isSingleLine = true }
        AlertDialog.Builder(this).setTitle("Download-Link").setView(input)
            .setPositiveButton("Download prüfen") { _, _ ->
                val url = PlaylistCore.uri(input.text.toString(), stream = false)
                if (url == null) tell("Ungültiger Download-Link.")
                else downloads.request(url, null, null, -1)
            }.setNegativeButton("Abbrechen", null).show()
    }

    private fun showMixedContentSetting() {
        val prefs = getSharedPreferences("browser_settings", MODE_PRIVATE)
        val enabled = prefs.getBoolean("preset_http_content", BrowserPolicy.DEFAULT_PRESET_HTTP)
        AlertDialog.Builder(this).setTitle("HTTP-Inhalte auf Favoriten")
            .setMessage("Nur huhu.to, oha.to und geil.to (einschließlich www). Unverschlüsselte Seiteninhalte können manipuliert werden. Keine Passwörter auf diesen Seiten eingeben. Andere Seiten, Google, Downloads und Updates behalten ihre Schutzvorgaben.")
            .setPositiveButton(if (enabled) "Abschalten" else "Erlauben") { _, _ ->
                prefs.edit().putBoolean("preset_http_content", !enabled).apply()
            }.setNegativeButton("Abbrechen", null).show()
    }
    private fun showCertificateSetting() {
        val prefs = getSharedPreferences("browser_settings", MODE_PRIVATE)
        val enabled = prefs.getBoolean("preset_ssl_exception", true)
        AlertDialog.Builder(this).setTitle("Zertifikatsausnahme")
            .setMessage("Nur huhu.to, oha.to und geil.to. Alle anderen Seiten, Google und Updates behalten ihre Zertifikatsprüfung.")
            .setPositiveButton(if (enabled) "Ausnahme abschalten" else "Ausnahme einschalten") { _, _ ->
                prefs.edit().putBoolean("preset_ssl_exception", !enabled).apply()
            }.setNegativeButton("Abbrechen", null).show()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (screen == Screen.BROWSER && browser?.handleRemote(event) == true) return true
        if (screen == Screen.PLAYER && event.keyCode in intArrayOf(KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0)
                changeChannel(if (event.keyCode == KeyEvent.KEYCODE_CHANNEL_UP || event.keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) 1 else -1)
            return true
        }
        return super.dispatchKeyEvent(event)
    }
    @Deprecated("TV remote back compatibility")
    override fun onBackPressed() {
        when (screen) {
            Screen.PLAYER -> { scrollIndex = playingIndex; scrollTop = 0; showList(playbackPage, false) }
            Screen.BROWSER -> browser?.handleBack()
            Screen.M3U -> showList(Screen.LIVE, true)
            Screen.LIVE -> super.onBackPressed()
        }
    }
    override fun onPause() { player?.pause(); browser?.pause(); super.onPause() }
    override fun onStop() {
        if (screen == Screen.PLAYER) { stoppedPlayer = true; releasePlayer() }
        super.onStop()
    }
    override fun onResume() {
        super.onResume(); browser?.resume()
        if (stoppedPlayer) { stoppedPlayer = false; showList(playbackPage, false) }
    }
    override fun onDestroy() {
        main.removeCallbacksAndMessages(null); releasePlayer(); browser?.release(); worker.shutdownNow()
        super.onDestroy()
    }
}
