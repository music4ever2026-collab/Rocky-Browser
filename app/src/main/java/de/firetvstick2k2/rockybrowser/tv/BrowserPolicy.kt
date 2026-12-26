package de.firetvstick2k2.rockybrowser.tv

import java.net.URI
import java.util.Locale

object BrowserPolicy {
    val favorites = linkedMapOf("huhu.to" to "https://huhu.to", "oha.to" to "https://oha.to",
        "geil.to" to "https://geil.to", "Google" to "https://www.google.com")
    private val exceptionHosts = setOf("huhu.to", "www.huhu.to", "oha.to", "www.oha.to", "geil.to", "www.geil.to")
    private fun host(address: String?): String? = runCatching { URI(address ?: "").host?.lowercase(Locale.ROOT) }.getOrNull()
    fun allowCertificateException(enabled: Boolean, currentTopLevel: String?, errorAddress: String?): Boolean {
        val current = host(currentTopLevel); val error = host(errorAddress)
        return enabled && current != null && current == error && current in exceptionHosts
    }
}
