package com.obitoabyss.reanimex.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExtensionIntegrityTest {
    private val reAnimePkg = "eu.kanade.tachiyomi.animeextension.en.reanime"

    @Test
    fun officialHelperPinIsPresent() {
        assertEquals(
            "c97f116ec598ecbd4cfac35f0ec37fceb795b1a32964c276745afd7fd5161986",
            ExtensionIntegrity.expectedSha256(reAnimePkg, 22L)
        )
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
    fun apkWithWrongHashIsRejected() {
        val file = File.createTempFile("extension-integrity-", ".apk")
        try {
            file.writeBytes(ByteArray(2048) { 0x41 })
            val result = ExtensionIntegrity.verifyApk(file, reAnimePkg, 22L)
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("SHA-256"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun unpinnedPackageOrVersionIsRejected() {
        val file = File.createTempFile("extension-integrity-", ".apk")
        try {
            file.writeBytes(ByteArray(2048) { 0x41 })
            assertTrue(ExtensionIntegrity.verifyApk(file, "eu.kanade.tachiyomi.animeextension.en.reanime.poc", 990001L).isFailure)
            assertTrue(ExtensionIntegrity.verifyApk(file, reAnimePkg, 23L).isFailure)
        } finally {
            file.delete()
        }
    }
}
