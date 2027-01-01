package com.example.merchant247

import java.net.URI

/**
 * Normalizes Merchant247 / BBPS partner logo URLs and upgrades common thumbnail patterns for crisp UI.
 */
object BbpsBrandLogoResolver {

    fun normalizePartnerLogoUrl(
        raw: String,
        gatewayBaseUrl: String = Merchant247Config.fromBuildConfig().normalizedBaseUrl
    ): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank() || trimmed.equals("null", ignoreCase = true)) return ""
        if (trimmed.any { it.isWhitespace() }) return ""

        val absolute = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("http://", ignoreCase = true) -> "https://${trimmed.substring(7)}"
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> {
                val origin = gatewayAssetOrigin(gatewayBaseUrl) ?: return ""
                "$origin$trimmed"
            }
            else -> return ""
        }
        return enhanceLogoUrlForHd(absolute)
    }

    /**
     * Picks the best raster/bitmap remote logo supported by Coil without coil-svg:
     * official Merchant247 asset when renderable, otherwise empty so bundled/official fallbacks run.
     */
    fun pickPartnerLogoUrl(apiLogoUrl: String): String {
        val normalized = normalizePartnerLogoUrl(apiLogoUrl)
        return if (isRenderableRemoteLogoUrl(normalized)) normalized else ""
    }

    fun isRenderableRemoteLogoUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return false
        val pathOnly = trimmed.substringBefore('?').substringBefore('#').lowercase()
        if (pathOnly.endsWith(".svg") || trimmed.contains("image/svg+xml", ignoreCase = true)) {
            return false
        }
        return true
    }

    fun enhanceLogoUrlForHd(url: String): String {
        var u = url.trim()
        if (u.isBlank()) return ""

        // Google favicon CDN — request max supported size for list tiles.
        if (u.contains("google.com/s2/favicons", ignoreCase = true) && !u.contains("sz=", ignoreCase = true)) {
            u = if (u.contains("?")) "$u&sz=128" else "$u?sz=128"
        }

        // Common CDN resize query params → prefer ~128–256px for biller avatars.
        u = u.replace(Regex("""([?&])(w|width|h|height|sz|size)=(16|24|32|48|64)\b""", RegexOption.IGNORE_CASE), "$1$2=128")

        return u
    }

    private fun gatewayAssetOrigin(baseUrl: String): String? {
        return runCatching {
            val uri = URI(baseUrl.trim().trimEnd('/'))
            val host = uri.host ?: return@runCatching null
            val port = uri.port
            val portSuffix = if (port > 0 && port != 443 && port != 80) ":$port" else ""
            "${uri.scheme ?: "https"}://$host$portSuffix"
        }.getOrNull()
    }
}