package com.example.data.network

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.InetAddress

/**
 * Centralized network & TLS security policy helpers for validating university portal scopes,
 * preventing cleartext / embedded-credential downgrades, and verifying GitHub update URLs.
 */
object PortalSecurityPolicy {

    private const val OFFICIAL_UNIVERSITY_DOMAIN = "bums.ac.ir"
    private const val DEFAULT_PORTAL_HOST = "jeton.bums.ac.ir"

    /**
     * Extracts the normalized lowercase host from [basePortalUrl], falling back to the official portal host.
     */
    fun extractPortalHost(basePortalUrl: String = CullinanHttpClient.BASE_URL): String {
        val parsedHost = basePortalUrl.trim().toHttpUrlOrNull()?.host?.trimEnd('.')?.lowercase()
        return if (!parsedHost.isNullOrBlank()) parsedHost else DEFAULT_PORTAL_HOST
    }

    /**
     * Returns true if [host] is the active portal host or an official university subdomain.
     *
     * Rules:
     * - When the active portal is under `bums.ac.ir` (e.g. `jeton.bums.ac.ir`), accepts
     *   `bums.ac.ir` and any dot-boundary subdomain (`*.bums.ac.ir`).
     * - When overridden in tests to an IP literal or custom domain, only accepts that exact host
     *   (and subdomains for non-IP domains), never unrelated external domains or suffix-spoofs
     *   like `jeton.bums.ac.ir.evil.com` or `fakebums.ac.ir`.
     */
    fun isCompatibilityHostAllowed(
        host: String?,
        basePortalUrl: String = CullinanHttpClient.BASE_URL
    ): Boolean {
        val candidate = normalizeHost(host) ?: return false
        val portalHost = extractPortalHost(basePortalUrl)
        return isUniversityOrPortalHost(candidateHost = candidate, referenceHost = portalHost)
    }

    /**
     * Evaluates whether [candidateHost] belongs to the same portal / university domain boundary
     * represented by [referenceHost].
     */
    fun isUniversityOrPortalHost(
        candidateHost: String?,
        referenceHost: String?
    ): Boolean {
        val candidate = normalizeHost(candidateHost) ?: return false
        val reference = normalizeHost(referenceHost) ?: return false

        if (candidate == reference) return true

        val universityRoot = resolveUniversityRoot(reference)
        if (universityRoot != null) {
            return candidate == universityRoot || candidate.endsWith(".$universityRoot")
        }

        if (!isIpLiteral(reference) && reference.contains('.')) {
            return candidate.endsWith(".$reference")
        }

        return false
    }

    fun isPortalOrUniversityUrl(
        url: String?,
        basePortalUrl: String = CullinanHttpClient.BASE_URL
    ): Boolean {
        val parsed = url?.trim()?.toHttpUrlOrNull() ?: return false
        if (hasEmbeddedCredentials(parsed)) return false
        return isCompatibilityHostAllowed(parsed.host, basePortalUrl)
    }

    fun hasEmbeddedCredentials(url: HttpUrl): Boolean =
        url.username.isNotEmpty() || url.password.isNotEmpty()

    fun isLoopbackHost(host: String?): Boolean {
        val normalized = normalizeHost(host) ?: return false
        return normalized == "localhost" ||
            normalized == "127.0.0.1" ||
            normalized == "::1" ||
            normalized == "0:0:0:0:0:0:0:1"
    }

    /**
     * Requires HTTPS (without embedded credentials) for all production calls.
     * Cleartext HTTP is strictly rejected except when a unit test explicitly configures
     * a loopback [customBaseUrl] (`http://127.0.0.1:...` / `http://localhost:...`).
     */
    fun isSafeHttpUrlForClient(
        url: HttpUrl,
        customBaseUrl: String?
    ): Boolean {
        if (hasEmbeddedCredentials(url)) return false
        if (url.scheme.equals("https", ignoreCase = true)) return true
        if (!url.scheme.equals("http", ignoreCase = true)) return false

        val custom = customBaseUrl?.trim()?.toHttpUrlOrNull() ?: return false
        return custom.scheme.equals("http", ignoreCase = true) &&
            isLoopbackHost(custom.host) &&
            isLoopbackHost(url.host) &&
            url.host.equals(custom.host, ignoreCase = true) &&
            url.port == custom.port
    }

    fun isTrustedGitHubApiUrl(rawUrl: String?): Boolean {
        val parsed = parseCleanHttpsUrl(rawUrl) ?: return false
        val host = normalizeHost(parsed.host) ?: return false
        return parsed.port == 443 && host == "api.github.com"
    }

    fun isTrustedGitHubDownloadUrl(rawUrl: String?): Boolean {
        val parsed = parseCleanHttpsUrl(rawUrl) ?: return false
        val host = normalizeHost(parsed.host) ?: return false
        if (parsed.port != 443) return false
        return host == "github.com" ||
            host.endsWith(".github.com") ||
            host == "githubusercontent.com" ||
            host.endsWith(".githubusercontent.com")
    }

    fun isLoopbackHttpOverride(rawUrl: String?): Boolean {
        val parsed = rawUrl?.trim()?.toHttpUrlOrNull() ?: return false
        return !hasEmbeddedCredentials(parsed) &&
            (parsed.scheme.equals("http", ignoreCase = true) ||
                parsed.scheme.equals("https", ignoreCase = true)) &&
            isLoopbackHost(parsed.host)
    }

    private fun parseCleanHttpsUrl(rawUrl: String?): HttpUrl? {
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parsed = trimmed.toHttpUrlOrNull() ?: return null
        if (!parsed.scheme.equals("https", ignoreCase = true)) return null
        if (hasEmbeddedCredentials(parsed)) return null
        return parsed
    }

    private fun resolveUniversityRoot(host: String): String? {
        return if (host == OFFICIAL_UNIVERSITY_DOMAIN || host.endsWith(".$OFFICIAL_UNIVERSITY_DOMAIN")) {
            OFFICIAL_UNIVERSITY_DOMAIN
        } else {
            null
        }
    }

    private fun normalizeHost(rawHost: String?): String? {
        val trimmed = rawHost?.trim()?.trimStart('[')?.trimEnd(']')?.trimEnd('.')?.lowercase()
        return trimmed?.takeIf { it.isNotEmpty() }
    }

    private fun isIpLiteral(host: String): Boolean {
        if (host.contains(':')) return true
        if (host.all { it.isDigit() || it == '.' }) {
            return runCatching { InetAddress.getByName(host) }.isSuccess
        }
        return false
    }
}
