package com.example.ui.screens.menu

import com.example.data.network.PortalSecurityPolicy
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
        if (PortalSecurityPolicy.hasEmbeddedCredentials(candidate)) return fallbackUrl
        if (!candidate.scheme.equals("https", ignoreCase = true)) return fallbackUrl

        val baseHost = PortalSecurityPolicy.extractPortalHost(basePortalUrl)
        return if (PortalSecurityPolicy.isUniversityOrPortalHost(candidate.host, baseHost)) {
            candidate.toString()
        } else {
            fallbackUrl
        }
    }

    fun isPortalHost(url: String?, portalHost: String): Boolean {
        if (url.isNullOrBlank() || portalHost.isBlank()) return false
        val parsed = url.toHttpUrlOrNull() ?: return false
        if (PortalSecurityPolicy.hasEmbeddedCredentials(parsed)) return false
        return PortalSecurityPolicy.isUniversityOrPortalHost(parsed.host, portalHost)
    }

    fun shouldProceedOnSslError(
        isCompatibilityModeActive: Boolean,
        portalHost: String,
        errorUrl: String?
    ): Boolean {
        if (!isCompatibilityModeActive) return false
        if (portalHost.isBlank() || errorUrl.isNullOrBlank()) return false
        val parsed = errorUrl.toHttpUrlOrNull() ?: return false
        if (PortalSecurityPolicy.hasEmbeddedCredentials(parsed)) return false
        return parsed.scheme.equals("https", ignoreCase = true) &&
            PortalSecurityPolicy.isUniversityOrPortalHost(parsed.host, portalHost)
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
        if (PortalSecurityPolicy.hasEmbeddedCredentials(parsed)) return false
        return parsed.scheme.equals("https", ignoreCase = true)
    }

    fun isBlockedSubresourceScheme(scheme: String?): Boolean {
        val normalized = scheme?.trim()?.lowercase() ?: return true
        return normalized == "http" ||
            normalized == "file" ||
            normalized == "content" ||
            normalized == "ftp" ||
            normalized == "jar" ||
            normalized == "javascript"
    }
}
