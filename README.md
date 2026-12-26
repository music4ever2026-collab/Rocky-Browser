# Rocky Browser – Android TV

**Schlanker Streaming-Browser und Playlist-Player für Android TV.** Entwickelt von Andre Schlüter & Robo-Rocky. Eigenständiges Projekt, keine Änderung an Rocky Media Center Android oder Windows.

## Erster Entwicklungsumfang

- 📺 Live-TV mit den bewährten Senderlisten-Quellen aus RMC, Suche, Gruppen und lokalem Cache. Tatsächlicher Umfang und Verfügbarkeit hängen von den Quellen ab.
- Eigene M3U/M3U8-Dateien und HTTP-/HTTPS-Playlist-URLs importieren, benennen, lokal speichern und abspielen. Keine Änderung der Originaldateien.
- Fernbedienungsbedienung (D-Pad/OK/Zurück), großer Kontrast, Vollbild-Player mit Media3/ExoPlayer, HLS und RTSP. Nächster/vorheriger Sender über entsprechende Fernbedienungstasten, falls das Gerät sie an die App weitergibt.
- 🌐 Streaming-Browser mit direkt erreichbaren Favoriten huhu.to, oha.to, geil.to und Google, Adresseingabe, Zurück/Vorwärts, Vollbild, Fernbedienungs-Mausmodus und Web-Video-Vollbild, soweit das Android-WebView es unterstützt.
- Zertifikatsprüfung: gezielte Ausnahme für die drei gewünschten Streaming-Domains, standardmäßig aktiv und abschaltbar. Separater Schalter für HTTP-Inhalte auf diesen drei HTTPS-Favoriten (auf Andres Wunsch standardmäßig an, jederzeit abschaltbar); Zurück fokussiert das feste Browser-Menü. Google, andere Domains sowie Updates und Downloads behalten normale Zertifikatsprüfung. Keine Anmeldedaten bei unsicheren Verbindungen eingeben.
- Direkte Downloads über Android DownloadManager, inklusive APKs; Installieren immer über Androids eigene Nutzerbestätigung.
- Einstellungen → Nach Updates suchen: signierte neue Rocky-Browser-Entwicklungsbuilds aus dem eigenen GitHub-Repo, verifizierter SHA256 und Paketname vor Öffnen des Installationsdialogs.

## Zielgeräte

Android TV **ab Android 8 (API 26)**, insbesondere MagentaTV One (auch die ältere Generation) und andere Android-TV-Geräte. Native Android-Views ohne Compose, ohne LibVLC, iAdb, Commander, Audio-/Bücherbibliothek oder andere Zusatzmodule. Kein eigener TV-DRM-Ersatz, keine Umgehung von Zugangsbeschränkungen: nutze nur autorisierte Streams und Webseiten. Kompatibilität von WebView, Downloads, USB-Dateiauswahl und Fernbedienung hängt vom jeweiligen Gerät ab.

[Entwicklungs-Releases](https://github.com/music4ever2026-collab/Rocky-Browser/releases) enthalten signierte Test-APKs. App-ID `de.firetvstick2k2.rockybrowser.tv` ist unabhängig von RMC und bleibt stabil. Android-Installation aus dieser Quelle muss der Nutzer selbst erlauben. Die VersionCode steigt pro CI-Build; derselbe Signing-Schlüssel bleibt erforderlich. Keine privaten Schlüssel im Repository.

## Status und Entwicklung

Nur `development`; Main bleibt bis Andres Freigabe unangetastet. Coded in Kotlin/Android-Views, Media3, Android WebView und DownloadManager. Automatische CI prüft Parser, Update- und Zertifikatsregeln, Signatur, Architektur-/Launcher-Identität und direkte APK-Prüfsummen. Kein manueller Build oder Flash. Echter MagentaTV-One-Gerätetest steht aus.

[Detaillierte Dokumentation](docs/TV_START_2026-12-26.md) · [Android-TV-Entwicklerhinweise](https://developer.android.com/training/tv/get-started/create)
