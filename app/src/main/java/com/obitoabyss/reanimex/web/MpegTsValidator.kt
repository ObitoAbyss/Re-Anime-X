package com.obitoabyss.reanimex.web

import java.io.File
import java.io.FileInputStream
import java.util.Locale

/**
 * Validates MPEG-TS segments while preserving the existing 4 KB disguised-header scan.
 *
 * Key guarantees:
 * - Rejects HTML/JSON error pages explicitly.
 * - Requires consecutive 188-byte `0x47` packet boundaries (4 consecutive packets when >= 752 B,
 *   down to 2 consecutive packets for short tail segments, or 1 exact 188 B packet).
 * - NEVER returns offset `0` on failure; returns `ValidationResult.Invalid`.
 * - Does NOT automatically strip ID3 tags from MPEG-TS.
 */
object MpegTsValidator {

    private const val TS_PACKET_SIZE = 188
    private const val MAX_HEADER_SCAN_BYTES = 4096
    private const val PROBE_BYTES = MAX_HEADER_SCAN_BYTES + TS_PACKET_SIZE * 4

    sealed class ValidationResult {
        data class Valid(val syncOffset: Int, val verifiedPackets: Int) : ValidationResult()
        data class Invalid(val reason: String) : ValidationResult()
    }

    sealed class FullValidationResult {
        data class Valid(val syncOffset: Int, val totalPackets: Int) : FullValidationResult()
        data class Invalid(val reason: String, val badOffset: Long = -1L) : FullValidationResult()
    }

    /**
     * Performs full-segment MPEG-TS framing validation:
     * 1. Runs the initial 4 KB prefix scan to locate syncOffset and reject text/HTML error pages.
     * 2. Verifies exact 188-byte packet alignment (rejects incomplete trailing bytes).
     * 3. Scans EVERY 188-byte packet boundary across the entire segment for 0x47 sync bytes.
     */
    fun validateFullSegmentFile(file: File): FullValidationResult {
        val initial = validateFile(file)
        if (initial !is ValidationResult.Valid) {
            return FullValidationResult.Invalid((initial as ValidationResult.Invalid).reason)
        }
        val syncOffset = initial.syncOffset
        val totalLen = file.length()
        val payloadLen = totalLen - syncOffset.toLong()
        if (payloadLen < TS_PACKET_SIZE.toLong()) {
            return FullValidationResult.Invalid("Segment payload shorter than 188B ($payloadLen bytes)", syncOffset.toLong())
        }
        val trailing = (payloadLen % TS_PACKET_SIZE.toLong()).toInt()
        if (trailing != 0) {
            return FullValidationResult.Invalid("Incomplete trailing MPEG-TS packet ($trailing extra bytes)", totalLen - trailing)
        }
        val totalPackets = (payloadLen / TS_PACKET_SIZE.toLong()).toInt()
        return runCatching {
            FileInputStream(file).use { fis ->
                var skipped = 0L
                while (skipped < syncOffset.toLong()) {
                    val n = fis.skip(syncOffset.toLong() - skipped)
                    if (n <= 0L) {
                        if (fis.read() < 0) return@runCatching FullValidationResult.Invalid("Unexpected EOF skipping syncOffset")
                        skipped++
                    } else {
                        skipped += n
                    }
                }
                val chunkBuf = ByteArray(TS_PACKET_SIZE * 256) // 48,128 bytes (exact multiple of 188)
                var filePos = syncOffset.toLong()
                var carry = 0
                while (true) {
                    val read = fis.read(chunkBuf, carry, chunkBuf.size - carry)
                    if (read <= 0) break
                    val avail = carry + read
                    val aligned = (avail / TS_PACKET_SIZE) * TS_PACKET_SIZE
                    var p = 0
                    while (p < aligned) {
                        if ((chunkBuf[p].toInt() and 0xFF) != 0x47) {
                            return@runCatching FullValidationResult.Invalid(
                                "Corrupted MPEG-TS sync byte 0x%02X at offset ${filePos + p}".format(chunkBuf[p].toInt() and 0xFF),
                                filePos + p
                            )
                        }
                        p += TS_PACKET_SIZE
                    }
                    filePos += aligned
                    val rem = avail - aligned
                    if (rem > 0) {
                        System.arraycopy(chunkBuf, aligned, chunkBuf, 0, rem)
                    }
                    carry = rem
                }
                if (carry != 0) {
                    return@runCatching FullValidationResult.Invalid("Unaligned trailing bytes ($carry) at EOF", filePos)
                }
                FullValidationResult.Valid(syncOffset = syncOffset, totalPackets = totalPackets)
            }
        }.getOrElse { err ->
            FullValidationResult.Invalid("Full TS validation I/O error: ${err.message}")
        }
    }

    fun validateFile(file: File): ValidationResult {
        if (!file.exists()) return ValidationResult.Invalid("Segment file does not exist")
        val len = file.length()
        if (len < TS_PACKET_SIZE.toLong()) {
            return ValidationResult.Invalid("Segment too small for MPEG-TS ($len bytes)")
        }

        val probeLen = minOf(len, PROBE_BYTES.toLong()).toInt()
        val buf = ByteArray(probeLen)
        val read = runCatching {
            FileInputStream(file).use { it.read(buf) }
        }.getOrDefault(-1)
        if (read < TS_PACKET_SIZE) {
            return ValidationResult.Invalid("Unable to read MPEG-TS probe bytes ($read)")
        }
        return validateBytes(buf, read)
    }

    fun validateBytes(buf: ByteArray, length: Int = buf.size): ValidationResult {
        val n = minOf(buf.size, length)
        if (n < TS_PACKET_SIZE) {
            return ValidationResult.Invalid("Buffer too small for MPEG-TS ($n bytes)")
        }

        // Fast-reject obvious HTML / XML / JSON error bodies before scanning
        if (looksLikeTextError(buf, n)) {
            return ValidationResult.Invalid("Response appears to be HTML/JSON/text error instead of MPEG-TS")
        }

        val requiredPackets = when {
            n >= TS_PACKET_SIZE * 4 -> 4
            n >= TS_PACKET_SIZE * 2 -> 2
            else -> 1
        }

        val maxStart = minOf(MAX_HEADER_SCAN_BYTES, n - TS_PACKET_SIZE * requiredPackets)
        if (maxStart < 0) {
            return ValidationResult.Invalid("Insufficient bytes for $requiredPackets TS packets")
        }

        for (offset in 0..maxStart) {
            if (buf[offset] != 0x47.toByte()) continue
            var allMatch = true
            for (p in 1 until requiredPackets) {
                if (buf[offset + p * TS_PACKET_SIZE] != 0x47.toByte()) {
                    allMatch = false
                    break
                }
            }
            if (allMatch) {
                return ValidationResult.Valid(syncOffset = offset, verifiedPackets = requiredPackets)
            }
        }

        return ValidationResult.Invalid("No valid $requiredPackets-packet 188B MPEG-TS 0x47 sync found within first 4 KB")
    }

    private fun looksLikeTextError(buf: ByteArray, n: Int): Boolean {
        var i = 0
        while (i < minOf(n, 64) && (buf[i] == ' '.code.toByte() || buf[i] == '\n'.code.toByte() || buf[i] == '\r'.code.toByte() || buf[i] == '\t'.code.toByte())) {
            i++
        }
        if (i >= n) return true
        val head = String(buf, i, minOf(32, n - i), Charsets.US_ASCII).lowercase(Locale.US)
        return head.startsWith("<!doctype") ||
            head.startsWith("<html") ||
            head.startsWith("<?xml") ||
            head.startsWith("{\"error") ||
            head.startsWith("{\"message") ||
            head.startsWith("{\"status")
    }
}
