package de.firetvstick2k2.rockybrowser.tv

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream

class CoreTest {
    @Test fun m3uMetadataAndQuotedCommas() {
        val input = "\uFEFF#EXTM3U\r\n#EXTINF:-1 tvg-id=\"one.de\" group-title=\"News, Live\",Sender 1\r\nhttps://example.test/one.m3u8\r\n#EXTGRP:Kids\r\nhttps://example.test/two.ts"
        val channels = PlaylistCore.parse(input)
        assertEquals(2, channels.size)
        assertEquals("Sender 1", channels[0].name)
        assertEquals("News, Live", channels[0].group)
        assertEquals("one.de", channels[0].id)
        assertEquals("Kids", channels[1].group)
    }
    @Test fun rejectsLocalAndMalformedAddress() {
        assertNull(PlaylistCore.uri("file:///data/example"))
        assertNull(PlaylistCore.uri("https://"))
        assertNull(PlaylistCore.uri("javascript:alert(1)"))
        assertNull(PlaylistCore.webAddress("https://example.test/ a"))
        assertEquals("https://example.test/live", PlaylistCore.webAddress("example.test/live"))
    }
    @Test fun relativePlaylistLinksOnlyWithSource() {
        val text = "#EXTM3U\n#EXTINF:-1,Sender\nlive.m3u8"
        assertEquals("https://example.test/list/live.m3u8", PlaylistCore.parse(text,"https://example.test/list/channels.m3u")[0].url)
        assertThrows(IllegalArgumentException::class.java) { PlaylistCore.parse(text) }
        assertThrows(IllegalArgumentException::class.java) { PlaylistCore.parse("Unavailable", "https://example.test/list.m3u") }
    }
    @Test fun hlsManifestIsOneStreamNotSegmentList() {
        val text="#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:8,\nsegment.ts\n"
        assertThrows(IllegalArgumentException::class.java) { PlaylistCore.parse(text) }
        val channels=PlaylistCore.parse(text,"https://example.test/hls.m3u8")
        assertEquals(1,channels.size);assertEquals("https://example.test/hls.m3u8",channels[0].url)
    }
    @Test fun mergeKeepsDifferentProvidersAndPublicFilters() {
        val rows=listOf(Channel("One","https://example.test/a","Germany","one.de"),
            Channel("One HD","https://example.test/b","Germany","one.de"),
            Channel("Other","http://example.test/a"),Channel("DRM","https://example.test/drm"))
        val merged=PlaylistCore.mergeCatalog(rows)
        assertEquals(1,merged.size);assertEquals(listOf("https://example.test/a","https://example.test/b"),merged[0].urls())
        assertEquals("Deutsch",merged[0].group)
    }
    @Test fun boundedInputAndListName() {
        assertThrows(IllegalArgumentException::class.java) { PlaylistCore.readBounded(ByteArrayInputStream(ByteArray(11)),10) }
        val channel=Channel("TV","https://example.test/live")
        val p=PlaylistCore.newPlaylist("Test",listOf(channel),emptyList())
        assertEquals("Test",p.name)
        assertThrows(IllegalArgumentException::class.java) { PlaylistCore.newPlaylist("test",listOf(channel),listOf(p)) }
    }
    @Test fun certificatePolicyRestrictedToChosenTopLevelHosts() {
        assertTrue(BrowserPolicy.allowCertificateException(true,"https://huhu.to/a","https://huhu.to/v"))
        assertTrue(BrowserPolicy.allowCertificateException(true,"https://www.oha.to","https://www.oha.to"))
        assertFalse(BrowserPolicy.allowCertificateException(false,"https://huhu.to","https://huhu.to"))
        assertFalse(BrowserPolicy.allowCertificateException(true,"https://huhu.to","https://google.com"))
        assertFalse(BrowserPolicy.allowCertificateException(true,"https://huhu.to.example.test","https://huhu.to.example.test"))
        assertFalse(BrowserPolicy.allowCertificateException(true,"https://geil.to","https://oha.to"))
        assertFalse(BrowserPolicy.allowCertificateException(true,"https://www.google.com","https://www.google.com"))
    }
    @Test fun mixedContentDefaultAndOptOutAreBoundedToPresetHttpsPages() {
        assertTrue(BrowserPolicy.DEFAULT_PRESET_HTTP)
        assertTrue(BrowserPolicy.allowMixedContent(BrowserPolicy.DEFAULT_PRESET_HTTP, "https://oha.to/"))
        assertFalse(BrowserPolicy.allowMixedContent(BrowserPolicy.DEFAULT_PRESET_HTTP, "https://other.example/"))
        assertTrue(BrowserPolicy.allowMixedContent(true, "https://geil.to/"))
        assertTrue(BrowserPolicy.allowMixedContent(true, "https://www.huhu.to/path"))
        assertFalse(BrowserPolicy.allowMixedContent(false, "https://geil.to/"))
        assertFalse(BrowserPolicy.allowMixedContent(true, "http://geil.to/"))
        assertFalse(BrowserPolicy.allowMixedContent(true, "https://www.google.com"))
        assertFalse(BrowserPolicy.allowMixedContent(true, "https://geil.to.example.test"))
        assertFalse(BrowserPolicy.allowMixedContent(true, "https://example.test/?site=geil.to"))
        assertFalse(BrowserPolicy.allowMixedContent(true, "about:blank"))
    }
    private fun release(code:Int, url:String?=null, draft:Boolean=false, hash:String="sha256:"+"a".repeat(64)): JSONObject {
        val tag="rocky-browser-build-$code-1"
        return JSONObject().put("tag_name",tag).put("draft",draft).put("assets",JSONArray().put(JSONObject()
            .put("name",UpdatePolicy.ASSET).put("state","uploaded")
            .put("browser_download_url",url ?: "https://github.com/${UpdatePolicy.REPO}/releases/download/$tag/${UpdatePolicy.ASSET}")
            .put("digest",hash).put("size",500000)))
    }
    @Test fun updaterOnlyOffersNewerExactOfficialAssetWithDigest() {
        val releases=JSONArray().put(release(2)).put(release(4,draft=true)).put(release(5,"https://other.example/file.apk")).put(release(6,hash=""))
        val found=UpdatePolicy.newerRelease(releases.toString(),1)
        assertEquals(2,found?.versionCode);assertEquals("a".repeat(64),found?.sha256)
        assertNull(UpdatePolicy.newerRelease(releases.toString(),2))
    }
}
