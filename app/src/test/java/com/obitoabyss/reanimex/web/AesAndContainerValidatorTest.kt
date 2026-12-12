package com.obitoabyss.reanimex.web

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class AesAndContainerValidatorTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = createTempDir(prefix = "aes_container_test")
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun aesDecryptsValidPayloadAndRejectsWrongKeyOrTruncation() {
        val key = ByteArray(16) { (it * 7 + 3).toByte() }
        val wrongKey = ByteArray(16) { (it * 5 + 1).toByte() }
        val iv = Aes128StreamDecryptor.buildSequenceIv(4294967297L) // > 2^32
        val plain = ByteArray(188 * 5) { idx -> if (idx % 188 == 0) 0x47 else (idx and 0xFF).toByte() }

        val encCipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        encCipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val cipherBytes = encCipher.doFinal(plain)

        val src = File(tempDir, "seg.enc").apply { writeBytes(cipherBytes) }
        val dst = File(tempDir, "seg.dec")

        val ok = Aes128StreamDecryptor.decryptFile(src, dst, key, iv)
        assertTrue(ok.isSuccess)
        assertArrayEquals(plain, dst.readBytes())

        val badDst = File(tempDir, "bad.dec")
        assertTrue(Aes128StreamDecryptor.decryptFile(src, badDst, wrongKey, iv).isFailure)

        val truncSrc = File(tempDir, "trunc.enc").apply { writeBytes(cipherBytes.copyOf(cipherBytes.size - 3)) }
        assertTrue(Aes128StreamDecryptor.decryptFile(truncSrc, badDst, key, iv).isFailure)
        assertTrue(Aes128StreamDecryptor.parseExplicitIvHex("0xZZZZ").isFailure)
    }

    @Test
    fun mpegTsValidatorSupportsOffsetZeroDisguisedPrefixAndRejectsHtml() {
        val ts = ByteArray(188 * 4) { idx -> if (idx % 188 == 0) 0x47 else 0x11 }
        val res0 = MpegTsValidator.validateBytes(ts)
        assertTrue(res0 is MpegTsValidator.ValidationResult.Valid)
        assertEquals(0, (res0 as MpegTsValidator.ValidationResult.Valid).syncOffset)

        val disguised = ByteArray(12) { 0x52 } + ts
        val resDisg = MpegTsValidator.validateBytes(disguised)
        assertTrue(resDisg is MpegTsValidator.ValidationResult.Valid)
        assertEquals(12, (resDisg as MpegTsValidator.ValidationResult.Valid).syncOffset)

        val html = "<!DOCTYPE html><html><body>Error 502</body></html>".toByteArray()
        assertTrue(MpegTsValidator.validateBytes(html) is MpegTsValidator.ValidationResult.Invalid)

        val randomJunk = ByteArray(1024) { 0x22 }
        assertTrue(MpegTsValidator.validateBytes(randomJunk) is MpegTsValidator.ValidationResult.Invalid)
    }

    @Test
    fun isoBmffValidatorHandlesInitFragmentUnknownBoxesAndTruncation() {
        fun box(type: String, payloadSize: Int): ByteArray {
            val total = 8 + payloadSize
            val out = ByteBuffer.allocate(total)
            out.putInt(total)
            out.put(type.toByteArray(Charsets.ISO_8859_1))
            return out.array()
        }

        val initBytes = ByteArrayOutputStream().apply {
            write(box("ftyp", 16))
            write(box("free", 8)) // unknown/optional box tolerated
            write(box("moov", 24))
        }.toByteArray()
        val initFile = File(tempDir, "init.mp4").apply { writeBytes(initBytes) }
        assertTrue(IsoBmffValidator.validateInitSection(initFile) is IsoBmffValidator.ValidationResult.Valid)

        val fragBytes = ByteArrayOutputStream().apply {
            write(box("styp", 12))
            write(box("uuid", 16)) // unknown box tolerated
            write(box("moof", 20))
            write(box("mdat", 32))
        }.toByteArray()
        val fragFile = File(tempDir, "seg.m4s").apply { writeBytes(fragBytes) }
        assertTrue(IsoBmffValidator.validateMediaFragment(fragFile) is IsoBmffValidator.ValidationResult.Valid)

        val truncFrag = File(tempDir, "trunc.m4s").apply { writeBytes(fragBytes.copyOf(fragBytes.size - 5)) }
        assertTrue(IsoBmffValidator.validateMediaFragment(truncFrag) is IsoBmffValidator.ValidationResult.Invalid)
    }
}
