package com.obitoabyss.reanimex.web

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight, dependency-free URL validator for Engine 2 media downloads.
 *
 * Threat model:
 * - Blocks dangerous schemes (`file:`, `content:`, `javascript:`, `data:`, etc.).
 * - Blocks loopback, link-local, unspecified, and RFC 1918 / IPv6 ULA private addresses
 *   (both IPv4 and IPv6 literals and `localhost` hostnames) unless `allowLocalTest = true`.
 * - Allows arbitrary public multi-domain CDN hostnames so legitimate media CDNs are never falsely blocked.
 * - Blocks `https -> http` protocol downgrades on redirects unless `allowLocalTest = true`.
 *
 * Known limitation:
 * Because `HttpURLConnection` performs its own DNS resolution internally, this validator inspects
 * URI syntax, hostnames, and IP literals rather than pinning resolved socket IPs; therefore it does
 * not provide complete protection against time-of-check/time-of-use DNS rebinding attacks.
 */
object MediaUrlValidator {

    private val registeredExtensionLoopbackPorts = ConcurrentHashMap.newKeySet<Int>()

    fun registerExtensionLoopbackPort(port: Int) {
        if (port > 0) registeredExtensionLoopbackPorts.add(port)
    }

    fun unregisterExtensionLoopbackPort(port: Int) {
        if (port > 0) registeredExtensionLoopbackPorts.remove(port)
    }

    fun clearExtensionLoopbackPorts() {
        registeredExtensionLoopbackPorts.clear()
    }

    fun isRegisteredExtensionLoopbackPort(port: Int): Boolean =
        port > 0 && registeredExtensionLoopbackPorts.contains(port)

    fun validate(
        rawUrl: String,
        baseUrl: String? = null,
        allowLocalTest: Boolean = false
    ): Result<URI> {
        return runCatching {
            val trimmed = rawUrl.trim()
            require(trimmed.isNotEmpty()) { "URL is empty" }

            val resolved: URI = if (!baseUrl.isNullOrBlank()) {
                val base = URI(baseUrl.trim())
                base.resolve(trimmed)
            } else {
                URI(trimmed)
            }

            val scheme = resolved.scheme?.lowercase(Locale.US)
                ?: throw IllegalArgumentException("URL missing scheme")
            if (scheme != "https" && !(allowLocalTest && scheme == "http") && scheme != "http") {
                throw IllegalArgumentException("Disallowed URL scheme: $scheme")
            }
            if (scheme == "http" && !allowLocalTest) {
                // Allow initial public HTTP only if explicitly public, never private/loopback;
                // redirects from HTTPS -> HTTP are blocked separately in validateRedirect().
            }

            val rawHost = resolved.host?.trim()?.lowercase(Locale.US)
                ?: throw IllegalArgumentException("URL missing host")
            require(rawHost.isNotEmpty()) { "URL has blank host" }

            val isExtensionStreamProxy = isLocalExtensionProxy(resolved)
            if (!allowLocalTest && !isExtensionStreamProxy) {
                if (rawHost == "localhost" || rawHost.endsWith(".localhost") || rawHost.endsWith(".local")) {
                    throw IllegalArgumentException("Local hostname blocked: $rawHost")
                }
                val ipLiteral = rawHost.removePrefix("[").removeSuffix("]")
                if (isIpLiteral(ipLiteral)) {
                    val addr = InetAddress.getByName(ipLiteral)
                    if (isRestrictedAddress(addr)) {
                        throw IllegalArgumentException("Private or loopback IP blocked: $ipLiteral")
                    }
                }
            }
            resolved
        }
    }

    fun validateRedirect(
        currentUri: URI,
        locationHeader: String,
        allowLocalTest: Boolean = false
    ): Result<URI> {
        return runCatching {
            val loc = locationHeader.trim()
            require(loc.isNotEmpty()) { "Empty redirect Location header" }
            val nextUri = validate(loc, baseUrl = currentUri.toString(), allowLocalTest = allowLocalTest).getOrThrow()
            val prevScheme = currentUri.scheme?.lowercase(Locale.US).orEmpty()
            val nextScheme = nextUri.scheme?.lowercase(Locale.US).orEmpty()
            if (prevScheme == "https" && nextScheme == "http" && !allowLocalTest) {
                throw IllegalArgumentException("Blocked insecure HTTPS -> HTTP redirect downgrade")
            }
            nextUri
        }
    }

    fun isLocalExtensionProxy(uri: URI): Boolean {
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        val rawHost = uri.host?.trim()?.lowercase(Locale.US).orEmpty()
        if (scheme != "http") return false
        if (rawHost != "localhost" && rawHost != "127.0.0.1") return false
        if (uri.port <= 0) return false
        return uri.rawPath?.startsWith("/_kp/") == true || registeredExtensionLoopbackPorts.contains(uri.port)
    }

    fun isSameOrigin(a: URI, b: URI): Boolean {
        val sA = a.scheme?.lowercase(Locale.US).orEmpty()
        val sB = b.scheme?.lowercase(Locale.US).orEmpty()
        val hA = a.host?.lowercase(Locale.US).orEmpty()
        val hB = b.host?.lowercase(Locale.US).orEmpty()
        if (sA != sB || hA != hB) return false
        return effectivePort(a) == effectivePort(b)
    }

    private fun effectivePort(uri: URI): Int {
        if (uri.port > 0) return uri.port
        return when (uri.scheme?.lowercase(Locale.US)) {
            "https" -> 443
            "http" -> 80
            else -> -1
        }
    }

    private fun isIpLiteral(host: String): Boolean {
        if (host.contains(':')) return true // IPv6 literal
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all { it.isDigit() } && (part.toIntOrNull() in 0..255)
        }
    }

    fun isRestrictedAddress(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress || addr.isMulticastAddress
        ) {
            return true
        }
        if (addr is Inet4Address) {
            val b = addr.address
            val b0 = b[0].toInt() and 0xFF
            val b1 = b[1].toInt() and 0xFF
            // 100.64.0.0/10 (CGNAT) and 0.0.0.0/8
            if (b0 == 0 || (b0 == 100 && b1 in 64..127)) return true
        } else if (addr is Inet6Address) {
            val b = addr.address
            val b0 = b[0].toInt() and 0xFF
            // fc00::/7 (Unique Local Address)
            if ((b0 and 0xFE) == 0xFC) return true
            // IPv4-mapped IPv6 ::ffff:0:0/96
            if (b.size == 16 && (0..9).all { b[it] == 0.toByte() } &&
                b[10] == 0xFF.toByte() && b[11] == 0xFF.toByte()
            ) {
                val v4 = InetAddress.getByAddress(b.copyOfRange(12, 16))
                return isRestrictedAddress(v4)
            }
        }
        return false
    }
}
