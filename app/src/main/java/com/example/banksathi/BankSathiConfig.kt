package com.example.banksathi

import com.example.BuildConfig
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Runtime configuration resolver for BankSathi production integration.
 * Reads owner-provided secrets injected into BuildConfig via the Secrets Gradle Plugin (.env / AI Studio Secrets Panel).
 */
data class BankSathiConfig(
    val apiKey: String,
    val ivKey: String,
    val baseUrl: String,
    val advisorCode: String,
    val widgetBaseUrl: String
) {
    val isB2bApiConfigured: Boolean
        get() = isRealSecret(apiKey) && isRealSecret(ivKey) && isSafeHttpsBaseUrl(baseUrl)

    val isAdvisorWidgetConfigured: Boolean
        get() = isRealSecret(advisorCode) && isSafeHttpsBaseUrl(widgetBaseUrl)

    val isAnyIntegrationConfigured: Boolean
        get() = isB2bApiConfigured || isAdvisorWidgetConfigured

    val normalizedBaseUrl: String
        get() = baseUrl.trim().let { if (it.endsWith("/")) it else "$it/" }

    val missingSecretNames: List<String>
        get() = buildList {
            if (!isRealSecret(apiKey)) add("BANKSATHI_API_KEY")
            if (!isRealSecret(ivKey)) add("BANKSATHI_IV_KEY")
            if (!isRealSecret(advisorCode)) add("BANKSATHI_ADVISOR_CODE")
        }

    /**
     * Builds a URL-encoded BankSathi B2B2C Advisor Widget referral link (`hkg`) for commission attribution.
     * Returns null if advisor code or widget base URL is not safely configured.
     */
    fun buildAdvisorWidgetUrl(
        serviceType: BankSathiServiceType? = null,
        customerName: String? = null,
        customerMobile: String? = null,
        customerEmail: String? = null
    ): String? {
        if (!isAdvisorWidgetConfigured) return null
        val base = widgetBaseUrl.trim().trimEnd('/')
        val params = linkedMapOf<String, String>()
        params["hkg"] = advisorCode.trim()
        serviceType?.widgetSlug?.takeIf { it.isNotBlank() }?.let { params["category"] = it }
        customerName?.trim()?.takeIf { it.isNotBlank() }?.let { params["name"] = it }
        customerMobile?.filter { it.isDigit() }?.takeLast(10)?.takeIf { it.length == 10 }?.let {
            params["mobile"] = it
        }
        customerEmail?.trim()?.takeIf { it.contains("@") }?.let { params["email"] = it }

        val query = params.entries.joinToString("&") { (k, v) ->
            "${encodeQueryParam(k)}=${encodeQueryParam(v)}"
        }
        val candidate = "$base/?$query"
        return candidate.takeIf { isSafeExternalUrl(it) }
    }

    companion object {
        const val DEFAULT_PRODUCTION_BASE_URL = "https://leadapi.banksathi.com/api/b2b/"
        const val DEFAULT_WIDGET_BASE_URL = "https://app.banksathi.com/"

        fun fromBuildConfig(): BankSathiConfig = BankSathiConfig(
            apiKey = BuildConfig.BANKSATHI_API_KEY,
            ivKey = BuildConfig.BANKSATHI_IV_KEY,
            baseUrl = BuildConfig.BANKSATHI_BASE_URL.ifBlank { DEFAULT_PRODUCTION_BASE_URL },
            advisorCode = BuildConfig.BANKSATHI_ADVISOR_CODE,
            widgetBaseUrl = BuildConfig.BANKSATHI_WIDGET_BASE_URL.ifBlank { DEFAULT_WIDGET_BASE_URL }
        )

        fun isRealSecret(value: String?): Boolean {
            val trimmed = value?.trim().orEmpty()
            if (trimmed.isBlank()) return false
            val lower = trimmed.lowercase()
            return !lower.startsWith("your_") &&
                !lower.startsWith("default_") &&
                !lower.startsWith("placeholder") &&
                lower != "null" &&
                lower != "changeme"
        }

        fun isSafeHttpsBaseUrl(url: String?): Boolean {
            val trimmed = url?.trim().orEmpty()
            if (trimmed.isBlank()) return false
            return try {
                val uri = URI(trimmed)
                uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
            } catch (_: Exception) {
                false
            }
        }

        /**
         * Strictly validates external handoff URLs before opening via Intent.ACTION_VIEW.
         * Rejects javascript:, intent:, file:, data:, http://, or malformed URIs.
         */
        fun isSafeExternalUrl(url: String?): Boolean {
            val trimmed = url?.trim().orEmpty()
            if (trimmed.isBlank() || trimmed.length > 2048) return false
            return try {
                val uri = URI(trimmed)
                val schemeOk = uri.scheme.equals("https", ignoreCase = true)
                val hostOk = !uri.host.isNullOrBlank() && !uri.host.contains(" ")
                schemeOk && hostOk
            } catch (_: Exception) {
                false
            }
        }

        private fun encodeQueryParam(value: String): String =
            URLEncoder.encode(value, StandardCharsets.UTF_8.name())
    }
}
