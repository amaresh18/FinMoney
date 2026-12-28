package com.example.merchant247

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale

/**
 * Extracts specific, meaningful upstream error messages from Merchant247 / NPCI Bharat Connect
 * JSON responses instead of falling back to generic text like "BBPS request failed.".
 */
object BbpsErrorMessages {

    private val GENERIC_MESSAGES = setOf(
        "bbps request failed.",
        "bbps request failed",
        "request failed",
        "request failed.",
        "error",
        "failed",
        "failure",
        "something went wrong",
        "something went wrong.",
        "internal server error",
        "bad gateway",
        "service unavailable",
        "gateway timeout",
        "upstream merchant247 request failed.",
        "unknown error"
    )

    private val MESSAGE_KEYS = listOf(
        "errorMessage",
        "error_message",
        "error_description",
        "responseReason",
        "response_reason",
        "status_message",
        "statusMessage",
        "message",
        "detail",
        "details",
        "reason",
        "description",
        "msg",
        "error"
    )

    private val NESTED_CONTAINERS = listOf(
        "errorInfo",
        "error_info",
        "errors",
        "billFetchResponse",
        "bill_fetch_response",
        "fetch_response",
        "fetchResponse",
        "response",
        "data",
        "meta"
    )

    private val CODE_KEYS = listOf("errorCode", "error_code", "responseCode", "response_code", "code")

    fun isGenericMessage(raw: String?): Boolean {
        val norm = raw?.trim()?.lowercase(Locale.US).orEmpty()
        if (norm.isBlank()) return true
        return norm in GENERIC_MESSAGES
    }

    /**
     * Walks the JSON tree up to depth 4 to find the most specific upstream error message
     * (preferring non-generic messages and including an informative error code when helpful).
     */
    fun extractUpstreamMessage(root: JsonObject?): String? {
        if (root == null) return null
        val specific = mutableListOf<String>()
        val generic = mutableListOf<String>()
        var foundCode: String? = null

        fun recordCandidate(raw: String?) {
            val cleaned = raw?.trim().orEmpty()
            if (cleaned.isBlank()) return
            // Skip plain HTML error pages or trivial status words
            if (cleaned.startsWith("<") || cleaned.equals("false", true) || cleaned.equals("true", true)) return
            if (isGenericMessage(cleaned)) {
                if (cleaned !in generic) generic.add(cleaned)
            } else {
                if (cleaned !in specific) specific.add(cleaned)
            }
        }

        fun visit(el: JsonElement?, depth: Int) {
            if (el == null || el.isJsonNull || depth > 8) return
            when {
                el.isJsonPrimitive && el.asJsonPrimitive.isString -> recordCandidate(el.asString)
                el.isJsonArray -> el.asJsonArray.forEach { visit(it, depth + 1) }
                el.isJsonObject -> {
                    val obj = el.asJsonObject
                    if (foundCode == null) {
                        for (ck in CODE_KEYS) {
                            val rawCode = obj.get(ck)?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                            if (rawCode.isNotBlank() && rawCode !in setOf("0", "00", "000", "200", "201", "202")) {
                                foundCode = rawCode
                                break
                            }
                        }
                    }
                    // Prioritize nested errorInfo / billFetchResponse details before generic outer message
                    for (nk in NESTED_CONTAINERS) {
                        if (obj.has(nk)) visit(obj.get(nk), depth + 1)
                    }
                    for (mk in MESSAGE_KEYS) {
                        val child = obj.get(mk) ?: continue
                        if (child.isJsonNull) continue
                        if (child.isJsonPrimitive && child.asJsonPrimitive.isString) {
                            recordCandidate(child.asString)
                        } else if (child.isJsonObject || child.isJsonArray) {
                            visit(child, depth + 1)
                        }
                    }
                }
            }
        }

        visit(root, 0)

        val best = specific.firstOrNull() ?: generic.firstOrNull() ?: return null
        val code = foundCode?.takeIf { it.isNotBlank() && !best.contains(it, ignoreCase = true) }
        return if (code != null && !isGenericMessage(best)) {
            "$best ($code)"
        } else {
            best
        }
    }

    /**
     * Produces a clear, helpful user-facing error message combining upstream detail and HTTP outage context.
     */
    fun formatHttpErrorMessage(
        httpCode: Int,
        upstreamMessage: String?,
        fieldErrors: Map<String, List<String>> = emptyMap(),
        rawFallback: String = ""
    ): String {
        val cleanUpstream = upstreamMessage?.trim().orEmpty()
            .ifBlank {
                rawFallback.trim()
                    .takeIf { it.isNotBlank() && !it.startsWith("<") }
                    ?.take(220)
                    .orEmpty()
            }

        if (httpCode == 422 && fieldErrors.isNotEmpty()) {
            val details = fieldErrors.entries.joinToString("; ") { (field, msgs) ->
                "$field: ${msgs.joinToString(", ")}"
            }
            if (details.isNotBlank()) return details
        }

        val hasSpecificUpstream = cleanUpstream.isNotBlank() && !isGenericMessage(cleanUpstream)

        return when (httpCode) {
            429 -> if (hasSpecificUpstream) {
                "Too many requests: $cleanUpstream. Please wait a moment and try again."
            } else {
                "Too many requests to the bill payment service. Please wait a moment and try again."
            }
            500 -> if (hasSpecificUpstream) {
                "$cleanUpstream (Server error 500)."
            } else {
                "The bill payment service encountered a server error (500). Please try again shortly."
            }
            502 -> if (hasSpecificUpstream) {
                "$cleanUpstream (Upstream gateway error 502)."
            } else {
                "The biller gateway is temporarily unreachable (502). Please try again shortly."
            }
            503 -> if (hasSpecificUpstream) {
                "$cleanUpstream (Service unavailable 503)."
            } else {
                "This bill payment service is temporarily down for maintenance (503). Please try again later."
            }
            504 -> if (hasSpecificUpstream) {
                "$cleanUpstream (Timed out 504)."
            } else {
                "The biller took too long to respond (504). Please try again in a moment."
            }
            404 -> if (hasSpecificUpstream) {
                cleanUpstream
            } else {
                "This biller or service endpoint is currently unavailable (404)."
            }
            else -> if (hasSpecificUpstream) {
                cleanUpstream
            } else if (cleanUpstream.isNotBlank()) {
                "$cleanUpstream (HTTP $httpCode)"
            } else {
                "Bill payment service returned an error (HTTP $httpCode). Please try again shortly."
            }
        }
    }

    /**
     * Converts network/IO exceptions into clear user-friendly outage messages.
     */
    fun formatNetworkException(error: Throwable): String = when (error) {
        is SocketTimeoutException ->
            "The bill payment service timed out while responding. Please try again in a moment."
        is UnknownHostException ->
            "Unable to reach the bill payment server. Please check your internet connection and try again."
        else -> {
            val detail = error.localizedMessage?.trim().orEmpty()
            if (detail.isNotBlank()) {
                "Connection error: $detail. Please try again."
            } else {
                "Unable to connect to the bill payment service. Please try again."
            }
        }
    }
}
