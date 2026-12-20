package com.example.core.security

import java.net.URI

sealed class ProxyUrlValidation {
    data class Valid(val normalizedUrl: String) : ProxyUrlValidation()
    data class Invalid(val reason: String) : ProxyUrlValidation()
}

/**
 * Enforces HTTPS-only proxy endpoints in production.
 * Rejects cleartext http://, missing hosts, embedded credentials, and malformed URLs.
 */
object UrlSecurityValidator {

    fun validateProxyUrl(rawUrl: String): ProxyUrlValidation {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return ProxyUrlValidation.Invalid("Proxy URL is not configured.")
        }

        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return ProxyUrlValidation.Invalid("Malformed URL format.")

        val scheme = uri.scheme?.lowercase()
        if (scheme != "https") {
            return ProxyUrlValidation.Invalid("HTTPS is required for all production Groq proxy endpoints.")
        }
        if (uri.host.isNullOrBlank()) {
            return ProxyUrlValidation.Invalid("Proxy URL must include a valid hostname.")
        }
        if (!uri.userInfo.isNullOrEmpty()) {
            return ProxyUrlValidation.Invalid("Do not embed credentials inside the proxy URL.")
        }
        val normalized = trimmed.trimEnd('/') + "/"
        return ProxyUrlValidation.Valid(normalized)
    }
}
