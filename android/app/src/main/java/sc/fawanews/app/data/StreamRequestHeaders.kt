package sc.fawanews.app.data

import java.net.URI

object StreamRequestHeaders {
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    val properties: Map<String, String> = mapOf(
        "Referer" to FawaRepository.BASE_URL,
        "Origin" to "http://www.fawanews.sc",
        "User-Agent" to USER_AGENT,
        "Accept" to "*/*",
    )

    /**
     * Builds stream headers for a source. Passing `referer = ""` omits both Referer and Origin
     * (used when a CDN rejects cross-site referers). Passing `referer = null` defaults to [FawaRepository.BASE_URL].
     */
    fun forSource(referer: String? = null, includeOrigin: Boolean = true): Map<String, String> {
        val map = linkedMapOf(
            "User-Agent" to USER_AGENT,
            "Accept" to "*/*",
        )
        if (referer == "") return map
        val effectiveReferer = referer?.takeIf { it.startsWith("http", ignoreCase = true) }
            ?: FawaRepository.BASE_URL
        map["Referer"] = effectiveReferer
        if (includeOrigin) {
            val origin = runCatching {
                val uri = URI(effectiveReferer)
                val port = if (uri.port > 0) ":${uri.port}" else ""
                "${uri.scheme}://${uri.host}$port"
            }.getOrNull() ?: "http://www.fawanews.sc"
            map["Origin"] = origin
        }
        return map
    }
}
