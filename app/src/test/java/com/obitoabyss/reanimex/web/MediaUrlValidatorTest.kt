package com.obitoabyss.reanimex.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import okhttp3.Dns
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException

class MediaUrlValidatorTest {

    @Test
    fun allowsPublicMultiDomainCdnUrls() {
        val res = MediaUrlValidator.validate("https://cdn-edge-04.example-media.net/hls/seg_001.ts?token=abc")
        assertTrue(res.isSuccess)
        assertEquals("cdn-edge-04.example-media.net", res.getOrThrow().host)
    }

    @Test
    fun resolvesRelativeUrlsAgainstBase() {
        val res = MediaUrlValidator.validate("../keys/ep1.key", baseUrl = "https://cdn.example.com/v1/pl/index.m3u8")
        assertTrue(res.isSuccess)
        assertEquals("https://cdn.example.com/v1/keys/ep1.key", res.getOrThrow().toString())
    }

    @Test
    fun rejectsDangerousSchemesAndPrivateNetworks() {
        assertTrue(MediaUrlValidator.validate("file:///etc/passwd").isFailure)
        assertTrue(MediaUrlValidator.validate("content://com.example/secret").isFailure)
        assertTrue(MediaUrlValidator.validate("javascript:alert(1)").isFailure)
        assertTrue(MediaUrlValidator.validate("https://localhost/seg.ts").isFailure)
        assertTrue(MediaUrlValidator.validate("https://127.0.0.1/seg.ts").isFailure)
        assertTrue(MediaUrlValidator.validate("https://192.168.1.10/seg.ts").isFailure)
        assertTrue(MediaUrlValidator.validate("https://10.0.0.5/seg.ts").isFailure)
        assertTrue(MediaUrlValidator.validate("https://[::1]/seg.ts").isFailure)
        assertTrue(MediaUrlValidator.validate("https://[fc00::1]/seg.ts").isFailure)
    }

    @Test
    fun allowsLocalHttpOnlyWhenAllowLocalTestEnabled() {
        assertTrue(MediaUrlValidator.validate("http://127.0.0.1:8080/test.ts", allowLocalTest = false).isFailure)
        assertTrue(MediaUrlValidator.validate("http://127.0.0.1:8080/test.ts", allowLocalTest = true).isSuccess)
    }

    @Test
    fun redirectAllowsUpgradeAndBlocksHttpsDowngrade() {
        val httpOrigin = URI("http://cdn.example.com/a.ts")
        val httpsOrigin = URI("https://cdn.example.com/a.ts")

        assertTrue(MediaUrlValidator.validateRedirect(httpOrigin, "https://cdn2.example.org/b.ts").isSuccess)
        assertTrue(MediaUrlValidator.validateRedirect(httpsOrigin, "http://cdn2.example.org/b.ts").isFailure)
        assertTrue(MediaUrlValidator.validateRedirect(httpsOrigin, "/relative/c.ts").isSuccess)
    }

    @Test
    fun sameOriginChecksSchemeHostAndEffectivePort() {
        assertTrue(MediaUrlValidator.isSameOrigin(URI("https://a.example.com/1"), URI("https://a.example.com:443/2")))
        assertFalse(MediaUrlValidator.isSameOrigin(URI("https://a.example.com/1"), URI("https://b.example.com/1")))
        assertFalse(MediaUrlValidator.isSameOrigin(URI("http://a.example.com/1"), URI("https://a.example.com/1")))
    }

    @Test
    fun localExtensionProxyExemptionMatchesOnlyRegisteredLoopbackPorts() {
        assertFalse(MediaUrlValidator.isLocalExtensionProxy(URI("http://127.0.0.1:41234/_kp/stream.m3u8")))
        assertTrue(MediaUrlValidator.validate("http://127.0.0.1:41234/_kp/stream.m3u8", allowLocalTest = false).isFailure)
        MediaUrlValidator.registerExtensionLoopbackPort(41234)
        try {
            assertTrue(MediaUrlValidator.isLocalExtensionProxy(URI("http://127.0.0.1:41234/_kp/stream.m3u8")))
            assertTrue(MediaUrlValidator.validate("http://127.0.0.1:41234/_kp/stream.m3u8", allowLocalTest = false).isSuccess)
            assertTrue(MediaUrlValidator.isLocalExtensionProxy(URI("http://127.0.0.1:41234/other/stream.m3u8")))
            assertFalse(MediaUrlValidator.isLocalExtensionProxy(URI("http://127.0.0.1:49999/_kp/stream.m3u8")))
            assertTrue(MediaUrlValidator.validate("http://127.0.0.1:49999/_kp/stream.m3u8", allowLocalTest = false).isFailure)
        } finally {
            MediaUrlValidator.unregisterExtensionLoopbackPort(41234)
        }
    }

    @Test
    fun validatedDnsBlocksPrivateRebindingAndAllowsPublicIps() {
        val evilDns = MediaHttpClient.createValidatedDns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = listOf(InetAddress.getByName("10.0.0.5"))
        })
        var threw = false
        try {
            evilDns.lookup("rebind.example.com")
        } catch (_: UnknownHostException) {
            threw = true
        }
        assertTrue(threw)

        val goodDns = MediaHttpClient.createValidatedDns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = listOf(InetAddress.getByName("93.184.216.34"))
        })
        assertEquals(1, goodDns.lookup("cdn.example.com").size)
    }
}
