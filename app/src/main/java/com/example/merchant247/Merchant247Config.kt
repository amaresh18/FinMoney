package com.example.merchant247

import com.example.BuildConfig
import java.net.URI

/**
 * Runtime configuration resolver for Merchant247 External APIs v1.
 *
 * Supports two secure connection modes:
 * 1. **Backend Proxy Mode (Recommended for Production)**:
 *    `MERCHANT247_BASE_URL` points to your deployed `backend/merchant247-proxy` HTTPS service
 *    running behind a static whitelisted IP. Client credentials stay strictly server-side; the
 *    app authenticates to the proxy via Firebase Auth ID token or `MERCHANT247_PROXY_TOKEN`.
 * 2. **Direct Gateway Mode (Sandbox / Whitelisted Dev)**:
 *    `MERCHANT247_BASE_URL` points to `sandbox.merchant247.in` or `live.merchant247.in` and
 *    `MERCHANT247_CLIENT_ID` + `MERCHANT247_CLIENT_SECRET` are supplied via the Secrets panel.
 */
data class Merchant247Config(
    val baseUrl: String,
    val proxyToken: String = "",
    val clientId: String = "",
    val clientSecret: String = ""
) {
    val isDirectGatewayHost: Boolean
        get() = try {
            val host = URI(baseUrl.trim()).host.orEmpty().lowercase()
            host == "live.merchant247.in" || host == "sandbox.merchant247.in"
        } catch (_: Exception) {
            false
        }

    val isBackendProxyMode: Boolean
        get() = isSafeHttpsBaseUrl(baseUrl) && !isDirectGatewayHost && !isPlaceholderHost(baseUrl)

    val isDirectCredentialsMode: Boolean
        get() = isSafeHttpsBaseUrl(baseUrl) &&
            !isPlaceholderHost(baseUrl) &&
            isRealSecret(clientId) &&
            isRealSecret(clientSecret)

    val isConfigured: Boolean
        get() = isBackendProxyMode || isDirectCredentialsMode

    val normalizedBaseUrl: String
        get() = baseUrl.trim().let { if (it.endsWith("/")) it else "$it/" }

    val originUrl: String?
        get() {
            if (!isSafeHttpsBaseUrl(baseUrl) || isPlaceholderHost(baseUrl)) return null
            return try {
                val uri = URI(baseUrl.trim())
                val portSuffix = if (uri.port > 0 && uri.port != 443) ":${uri.port}" else ""
                "${uri.scheme}://${uri.host}$portSuffix"
            } catch (_: Exception) {
                null
            }
        }

    val normalizedProxyToken: String
        get() = sanitizeBearerToken(proxyToken)

    val missingConfigHints: List<String>
        get() = buildList {
            if (!isSafeHttpsBaseUrl(baseUrl) || isPlaceholderHost(baseUrl)) {
                add("MERCHANT247_BASE_URL")
            }
            if (isDirectGatewayHost) {
                if (!isRealSecret(clientId)) add("MERCHANT247_CLIENT_ID")
                if (!isRealSecret(clientSecret)) add("MERCHANT247_CLIENT_SECRET")
            }
        }

    companion object {
        const val LIVE_GATEWAY_URL = "https://live.merchant247.in/api/v1/external/"
        const val SANDBOX_GATEWAY_URL = "https://sandbox.merchant247.in/api/v1/external/"
        const val WEBHOOK_SOURCE_IP = "13.204.248.112"

        fun fromBuildConfig(): Merchant247Config = Merchant247Config(
            baseUrl = BuildConfig.MERCHANT247_BASE_URL,
            proxyToken = BuildConfig.MERCHANT247_PROXY_TOKEN,
            clientId = BuildConfig.MERCHANT247_CLIENT_ID,
            clientSecret = BuildConfig.MERCHANT247_CLIENT_SECRET
        )

        fun sanitizeSecret(value: String?): String {
            var trimmed = value?.trim().orEmpty()
            if (trimmed.length >= 2 &&
                ((trimmed.startsWith("\"") && trimmed.endsWith("\"")) ||
                    (trimmed.startsWith("'") && trimmed.endsWith("'")))
            ) {
                trimmed = trimmed.substring(1, trimmed.length - 1).trim()
            }
            return trimmed
        }

        fun sanitizeBearerToken(value: String?): String {
            val cleaned = sanitizeSecret(value)
            return if (cleaned.startsWith("bearer ", ignoreCase = true)) {
                cleaned.substring(7).trim()
            } else {
                cleaned
            }
        }

        fun isRealSecret(value: String?): Boolean {
            val trimmed = sanitizeSecret(value)
            if (trimmed.isBlank()) return false
            val lower = trimmed.lowercase()
            return !lower.startsWith("your_") &&
                !lower.startsWith("replace_") &&
                !lower.startsWith("default_") &&
                !lower.startsWith("placeholder") &&
                lower != "null" &&
                lower != "changeme"
        }

        fun isPlaceholderHost(url: String?): Boolean {
            val trimmed = url?.trim().orEmpty()
            if (trimmed.isBlank()) return true
            return try {
                val host = URI(trimmed).host.orEmpty().lowercase()
                host.isBlank() ||
                    host.contains("example.com") ||
                    host.startsWith("your-") ||
                    host == "placeholder"
            } catch (_: Exception) {
                true
            }
        }

        fun isSafeHttpsBaseUrl(url: String?): Boolean {
            val trimmed = url?.trim().orEmpty()
            if (trimmed.isBlank() || trimmed.length > 2048) return false
            return try {
                val uri = URI(trimmed)
                val schemeOk = uri.scheme.equals("https", ignoreCase = true)
                val host = uri.host.orEmpty()
                schemeOk && host.isNotBlank() && !host.contains(" ")
            } catch (_: Exception) {
                false
            }
        }
    }
}
