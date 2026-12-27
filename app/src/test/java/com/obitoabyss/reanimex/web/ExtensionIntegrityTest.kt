package com.obitoabyss.reanimex.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExtensionIntegrityTest {
    private val reAnimePkg = ExtensionIntegrity.OFFICIAL_REANIME_PKG
    private val yuzonoCertSha256 = "cbec121aa82ebb02aaa73806992e0368a97d47b5451ed6524816d03084c45905"
    private val v22FileSha256 = "c97f116ec598ecbd4cfac35f0ec37fceb795b1a32964c276745afd7fd5161986"

    @Test
    fun officialYuzonoCertAndFallbackPinsArePresent() {
        assertTrue(ExtensionIntegrity.expectedCertSha256(reAnimePkg)?.contains(yuzonoCertSha256) == true)
        assertEquals(v22FileSha256, ExtensionIntegrity.expectedFileSha256(reAnimePkg, 22L))
    }

    @Test
    fun trustedYuzonoCertPassesForAnyVersion() {
        assertTrue(ExtensionIntegrity.verifyCertDigests(reAnimePkg, listOf(yuzonoCertSha256)).isSuccess)
        assertTrue(ExtensionIntegrity.verifyCertDigests(reAnimePkg, listOf(yuzonoCertSha256.uppercase())).isSuccess)
    }

    @Test
    fun unsignedOrWrongCertIsRejected() {
        val unsignedRes = ExtensionIntegrity.verifyCertDigests(reAnimePkg, emptyList())
        assertTrue(unsignedRes.isFailure)

        val wrongCertRes = ExtensionIntegrity.verifyCertDigests(
            reAnimePkg,
            listOf("0000000000000000000000000000000000000000000000000000000000000000")
        )
        assertTrue(wrongCertRes.isFailure)

        val wrongPkgRes = ExtensionIntegrity.verifyCertDigests(
            "eu.kanade.tachiyomi.animeextension.en.reanime.poc",
            listOf(yuzonoCertSha256)
        )
        assertTrue(wrongPkgRes.isFailure)
    }

    @Test
    fun sha256MatchesKnownVector() {
        val file = File.createTempFile("extension-integrity-", ".bin")
        try {
            file.writeText("abc")
            assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                ExtensionIntegrity.sha256Hex(file)
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun fallbackRejectsWrongHashAndUnpinnedVersion() {
        val file = File.createTempFile("extension-integrity-", ".apk")
        try {
            file.writeBytes(ByteArray(2048) { 0x41 })
            val wrongHash = ExtensionIntegrity.verifyFileHashFallback(file, reAnimePkg, 22L)
            assertTrue(wrongHash.isFailure)
            assertTrue(wrongHash.exceptionOrNull()?.message.orEmpty().contains("SHA-256"))
            assertTrue(ExtensionIntegrity.verifyFileHashFallback(file, reAnimePkg, 23L).isFailure)
            assertTrue(
                ExtensionIntegrity.verifyFileHashFallback(
                    file,
                    "eu.kanade.tachiyomi.animeextension.en.reanime.poc",
                    990001L
                ).isFailure
            )
        } finally {
            file.delete()
        }
    }
}
