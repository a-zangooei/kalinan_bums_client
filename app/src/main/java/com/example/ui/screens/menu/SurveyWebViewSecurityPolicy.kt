package com.example.ui.screens.menu

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object SurveyWebViewSecurityPolicy {

    fun resolveSafeSurveyUrl(
        rawSurveyUrl: String,
        fallbackUrl: String,
        basePortalUrl: String
    ): String {
        val trimmed = rawSurveyUrl.trim()
        if (trimmed.isBlank()) return fallbackUrl
        val candidate = trimmed.toHttpUrlOrNull() ?: return fallbackUrl
        val baseHost = basePortalUrl.toHttpUrlOrNull()?.host ?: return fallbackUrl
        val isHttpOrHttps = candidate.scheme.equals("https", ignoreCase = true) ||
            candidate.scheme.equals("http", ignoreCase = true)
        return if (isHttpOrHttps && candidate.host.equals(baseHost, ignoreCase = true)) {
            candidate.toString()
        } else {
            fallbackUrl
        }
    }

    fun isPortalHost(url: String?, portalHost: String): Boolean {
        if (url.isNullOrBlank() || portalHost.isBlank()) return false
        val parsed = url.toHttpUrlOrNull() ?: return false
        return parsed.host.equals(portalHost, ignoreCase = true)
    }

    fun shouldProceedOnSslError(
        isCompatibilityModeActive: Boolean,
        portalHost: String,
        errorUrl: String?
    ): Boolean {
        if (!isCompatibilityModeActive) return false
        if (portalHost.isBlank() || errorUrl.isNullOrBlank()) return false
        val parsed = errorUrl.toHttpUrlOrNull() ?: return false
        return parsed.scheme.equals("https", ignoreCase = true) &&
            parsed.host.equals(portalHost, ignoreCase = true)
    }

    fun shouldBlockScreenOnSslError(
        isCompatibilityModeActive: Boolean,
        portalHost: String,
        errorUrl: String?
    ): Boolean {
        if (shouldProceedOnSslError(isCompatibilityModeActive, portalHost, errorUrl)) {
            return false
        }
        return errorUrl.isNullOrBlank() || isPortalHost(errorUrl, portalHost)
    }

    fun isAllowedWebScheme(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val parsed = url.toHttpUrlOrNull() ?: return false
        return parsed.scheme.equals("https", ignoreCase = true) ||
            parsed.scheme.equals("http", ignoreCase = true)
    }
}
