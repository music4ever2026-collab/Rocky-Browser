package de.firetvstick2k2.rockybrowser.tv

import java.net.URI
import java.util.Locale

object BrowserPolicy {
    // Andre explicitly opted in for these three hosts. Stored OFF wins.
    const val DEFAULT_PRESET_HTTP = true
    val favorites = linkedMapOf("huhu.to" to "https://huhu.to", "oha.to" to "https://oha.to",
        "geil.to" to "https://geil.to", "Google" to "https://www.google.com")
    private val exceptionHosts = setOf("huhu.to", "www.huhu.to", "oha.to", "www.oha.to", "geil.to", "www.geil.to")
    private fun host(address: String?): String? = runCatching { URI(address ?: "").host?.lowercase(Locale.ROOT) }.getOrNull()
    /** Mixed content is independent of certificate errors. The opt-in is
     * only meaningful on these explicitly named HTTPS top-level hosts. */
    fun allowMixedContent(enabled: Boolean, currentTopLevel: String?): Boolean {
        val uri = runCatching { URI(currentTopLevel ?: "") }.getOrNull() ?: return false
        val current = host(currentTopLevel) ?: return false
        return enabled && uri.scheme.equals("https", true) && current in exceptionHosts
    }

    fun allowCertificateException(enabled: Boolean, currentTopLevel: String?, errorAddress: String?): Boolean {
        val current = host(currentTopLevel); val error = host(errorAddress)
        return enabled && current != null && current == error && current in exceptionHosts
    }
}
