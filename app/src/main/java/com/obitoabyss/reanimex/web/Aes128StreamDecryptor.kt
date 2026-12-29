package com.obitoabyss.reanimex.web

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Explicit encryption state for a track or segment (never conflates UNKNOWN with CONFIRMED_PLAINTEXT).
 */
sealed class TrackEncryptionState {
    data object ConfirmedPlaintext : TrackEncryptionState()
    data class ConfirmedAes128(
        val keyUri: String,
        val explicitIvHex: String = "",
        val keyFormat: String = "identity"
    ) : TrackEncryptionState()
    data class MissingKey(val keyUri: String, val reason: String) : TrackEncryptionState()
    data class Unsupported(val method: String, val keyFormat: String = "") : TrackEncryptionState()
    data object Unknown : TrackEncryptionState()
}

/**
 * Streaming AES-128-CBC decryptor using explicit `Cipher.update()` + `Cipher.doFinal()`
 * over a bounded 64 KB buffer.
 *
 * Design notes:
 * - Does NOT use `CipherInputStream` (avoids early-close exception suppression ambiguity).
 * - Does NOT fall back to `AES/CBC/NoPadding` or raw ciphertext.
 * - Cryptographic note: AES-CBC + PKCS#7 padding is NOT authenticated encryption (AEAD).
 *   Successful `doFinal()` + container validation raises practical confidence but does not
 *   cryptographically prove key authenticity or ciphertext integrity.
 */
object Aes128StreamDecryptor {

    private const val STREAM_BUF_BYTES = 64 * 1024

    fun decryptFile(
        src: File,
        dest: File,
        key: ByteArray,
        iv: ByteArray
    ): Result<Long> {
        return runCatching {
            require(key.size == 16) { "AES-128 key must be exactly 16 bytes, got ${key.size}" }
            require(iv.size == 16) { "AES-128 IV must be exactly 16 bytes, got ${iv.size}" }
            require(src.exists() && src.length() > 0L) { "Encrypted segment is missing or empty" }
            require(src.length() % 16L == 0L) {
                "AES-128-CBC ciphertext length (${src.length()}) is not a multiple of 16 bytes"
            }

            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))

            var totalOut = 0L
            try {
                BufferedInputStream(FileInputStream(src), STREAM_BUF_BYTES).use { inp ->
                    BufferedOutputStream(FileOutputStream(dest), STREAM_BUF_BYTES).use { out ->
                        val inBuf = ByteArray(STREAM_BUF_BYTES)
                        while (true) {
                            val n = inp.read(inBuf)
                            if (n <= 0) break
                            val chunk = cipher.update(inBuf, 0, n)
                            if (chunk != null && chunk.isNotEmpty()) {
                                out.write(chunk)
                                totalOut += chunk.size
                            }
                        }
                        val finalBlock = cipher.doFinal()
                        if (finalBlock != null && finalBlock.isNotEmpty()) {
                            out.write(finalBlock)
                            totalOut += finalBlock.size
                        }
                        out.flush()
                    }
                }
            } catch (t: Throwable) {
                runCatching { dest.delete() }
                throw t
            }
            require(totalOut > 0L) { "Decryption produced 0 plaintext bytes" }
            totalOut
        }
    }

    /**
     * In-memory AES-128-CBC decryption for normal HLS segments (<= 8 MB) so we avoid
     * writing an extra intermediate `.dec` file to flash storage on every segment.
     */
    fun decryptFileToBytes(
        src: File,
        key: ByteArray,
        iv: ByteArray
    ): Result<ByteArray> {
        return runCatching {
            require(key.size == 16) { "AES-128 key must be exactly 16 bytes, got ${key.size}" }
            require(iv.size == 16) { "AES-128 IV must be exactly 16 bytes, got ${iv.size}" }
            require(src.exists() && src.length() > 0L) { "Encrypted segment is missing or empty" }
            require(src.length() <= 8L * 1024L * 1024L) { "Encrypted segment exceeds 8 MB in-memory cap (${src.length()} B)" }
            require(src.length() % 16L == 0L) {
                "AES-128-CBC ciphertext length (${src.length()}) is not a multiple of 16 bytes"
            }
            val encrypted = src.readBytes()
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            val plain = cipher.doFinal(encrypted)
            require(plain.isNotEmpty()) { "Decryption produced 0 plaintext bytes" }
            plain
        }
    }

    /**
     * Parses an explicit RFC 8216 hex IV (`0x...`, 1..32 hex digits, left-padded to 16 bytes).
     * Rejects malformed characters or lengths > 32 hex digits.
     */
    fun parseExplicitIvHex(rawHex: String): Result<ByteArray> {
        return runCatching {
            val trimmed = rawHex.trim()
            require(trimmed.isNotEmpty()) { "Explicit IV is empty" }
            val clean = if (trimmed.startsWith("0x", ignoreCase = true)) {
                trimmed.substring(2)
            } else {
                trimmed
            }
            require(clean.isNotEmpty() && clean.length <= 32) {
                "Invalid explicit IV length: ${clean.length} hex chars"
            }
            require(clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                "Malformed explicit IV hex characters"
            }
            val padded = clean.padStart(32, '0')
            ByteArray(16) { i ->
                padded.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        }
    }

    /**
     * Builds a 16-byte big-endian RFC 8216 §5.2 IV from a 64-bit media sequence number.
     */
    fun buildSequenceIv(mediaSequence: Long): ByteArray {
        require(mediaSequence >= 0L) { "Negative media sequence number: $mediaSequence" }
        val iv = ByteArray(16)
        ByteBuffer.wrap(iv, 8, 8).putLong(mediaSequence)
        return iv
    }
}
