package com.obitoabyss.reanimex.web

import java.io.File
import java.io.RandomAccessFile

/**
 * Bounded generic ISO/IEC 14496-12 (ISO BMFF) top-level box walker for Phase 4 fMP4 validation.
 *
 * Scope distinction:
 * - Detects structural truncation, malformed box headers, overflowed sizes, and missing required
 *   HLS fMP4 top-level boxes (`ftyp` + `moov` for init sections; `moof` + `mdat` for fragments).
 * - Preserves unknown but structurally valid 4CC box types (no rigid allowlist).
 * - Does NOT guarantee codec decodability, track-ID matching, or timestamp synchronization.
 */
object IsoBmffValidator {

    private const val MAX_TOP_LEVEL_BOXES = 4096

    data class BoxInfo(val type: String, val offset: Long, val size: Long)

    sealed class ValidationResult {
        data class Valid(val boxes: List<BoxInfo>) : ValidationResult()
        data class Invalid(val reason: String) : ValidationResult()
    }

    fun validateInitSection(file: File): ValidationResult {
        val parsed = walkTopLevelBoxes(file)
        if (parsed !is ValidationResult.Valid) return parsed
        val types = parsed.boxes.mapTo(HashSet()) { it.type }
        if (!types.contains("ftyp")) {
            return ValidationResult.Invalid("fMP4 init section missing required 'ftyp' box")
        }
        if (!types.contains("moov")) {
            return ValidationResult.Invalid("fMP4 init section missing required 'moov' box")
        }
        return parsed
    }

    fun validateMediaFragment(file: File): ValidationResult {
        val parsed = walkTopLevelBoxes(file)
        if (parsed !is ValidationResult.Valid) return parsed
        val types = parsed.boxes.mapTo(HashSet()) { it.type }
        if (!types.contains("moof")) {
            return ValidationResult.Invalid("fMP4 fragment missing required 'moof' box")
        }
        if (!types.contains("mdat")) {
            return ValidationResult.Invalid("fMP4 fragment missing required 'mdat' box")
        }
        return parsed
    }

    fun walkTopLevelBoxes(file: File): ValidationResult {
        if (!file.exists()) return ValidationResult.Invalid("File does not exist")
        val fileLen = file.length()
        if (fileLen < 8L) return ValidationResult.Invalid("File too small for ISO BMFF box ($fileLen bytes)")

        val boxes = ArrayList<BoxInfo>()
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                var offset = 0L
                val hdr8 = ByteArray(8)
                val ext8 = ByteArray(8)

                while (offset < fileLen) {
                    if (boxes.size >= MAX_TOP_LEVEL_BOXES) {
                        return@use ValidationResult.Invalid("Exceeded max top-level box count ($MAX_TOP_LEVEL_BOXES)")
                    }
                    val remaining = fileLen - offset
                    if (remaining < 8L) {
                        return@use ValidationResult.Invalid("Truncated box header at offset $offset ($remaining bytes left)")
                    }
                    raf.seek(offset)
                    raf.readFully(hdr8)

                    val size32 = readUInt32(hdr8, 0)
                    val typeBytes = hdr8.copyOfRange(4, 8)
                    if (!isValidFourCc(typeBytes)) {
                        return@use ValidationResult.Invalid("Invalid 4CC box type at offset $offset")
                    }
                    val type = String(typeBytes, Charsets.ISO_8859_1)

                    val boxSize: Long = when {
                        size32 == 0L -> remaining // Extends to EOF (valid only for final box)
                        size32 == 1L -> {
                            if (remaining < 16L) {
                                return@use ValidationResult.Invalid("Truncated 64-bit largesize header for '$type' at $offset")
                            }
                            raf.readFully(ext8)
                            val large = readLong64(ext8, 0)
                            if (large < 16L) {
                                return@use ValidationResult.Invalid("Invalid 64-bit box size ($large) for '$type' at $offset")
                            }
                            large
                        }
                        size32 in 2L..7L -> {
                            return@use ValidationResult.Invalid("Invalid box size ($size32) for '$type' at $offset")
                        }
                        else -> size32
                    }

                    // Overflow-safe bounds check
                    if (boxSize > remaining) {
                        return@use ValidationResult.Invalid(
                            "Truncated box '$type' at offset $offset (declared=$boxSize, remaining=$remaining)"
                        )
                    }

                    boxes.add(BoxInfo(type = type, offset = offset, size = boxSize))
                    offset += boxSize
                }

                if (boxes.isEmpty()) {
                    ValidationResult.Invalid("No ISO BMFF boxes found")
                } else {
                    ValidationResult.Valid(boxes)
                }
            }
        }.getOrElse {
            ValidationResult.Invalid("ISO BMFF read error: ${it.message}")
        }
    }

    private fun isValidFourCc(b: ByteArray): Boolean =
        b.size == 4 && b.all { byte ->
            val v = byte.toInt() and 0xFF
            v in 0x20..0x7E
        }

    private fun readUInt32(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFF) shl 24) or
            ((b[off + 1].toLong() and 0xFF) shl 16) or
            ((b[off + 2].toLong() and 0xFF) shl 8) or
            (b[off + 3].toLong() and 0xFF)

    private fun readLong64(b: ByteArray, off: Int): Long {
        var v = 0L
        for (i in 0 until 8) {
            v = (v shl 8) or (b[off + i].toLong() and 0xFF)
        }
        return v
    }
}
