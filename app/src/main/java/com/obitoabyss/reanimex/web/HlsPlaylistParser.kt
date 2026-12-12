package com.obitoabyss.reanimex.web

import java.net.URI
import java.util.Locale

/**
 * Lightweight RFC 8216 HLS Media Playlist parser for raw `.m3u8` playlists and JVM tests.
 *
 * Supports:
 * - `METHOD=NONE`, `METHOD=AES-128` (`KEYFORMAT="identity"` or omitted), per-segment key rotation.
 * - Multi-`KEYFORMAT` declarations: ignores unsupported DRM `KEYFORMAT` entries when a supported
 *   `identity` key applies, and fails explicitly when only unsupported methods (e.g. `SAMPLE-AES`) apply.
 * - Explicit 128-bit hex IV and 64-bit sequence-derived IVs.
 * - `#EXT-X-MAP` (including encrypted map explicit-IV check per RFC 8216 §4.3.2.5 and byte ranges).
 * - `#EXT-X-BYTERANGE` (explicit and sequential omitted-offset continuation per RFC 8216 §4.3.2.2).
 * - Independent `#EXT-X-DISCONTINUITY`, `#EXT-X-DISCONTINUITY-SEQUENCE`, `#EXT-X-GAP`.
 */
object HlsPlaylistParser {

    class UnsupportedEncryptionException(message: String) : IllegalArgumentException(message)

    fun parseMediaPlaylist(
        text: String,
        baseUrl: String,
        episodeKey: String = "test:1:sub:HD-1",
        isAudioTrack: Boolean = false
    ): Result<NormalizedTrackManifest> {
        return runCatching {
            val lines = text.replace("\r\n", "\n").replace("\r", "\n").split("\n")
            require(lines.any { it.trim().startsWith("#EXTM3U") }) { "Missing #EXTM3U header" }

            val baseUri = URI(baseUrl.trim())
            var mediaSeqStart = 0L
            var discSeqStart = 0
            var currentDiscSeq = 0
            var pendingDuration = 5.0
            var pendingDiscontinuity = false
            var pendingGap = false
            var pendingByteRangeRaw: String? = null
            var lastByteRangeUri: String? = null
            var lastByteRangeNextOffset: Long? = null
            var currentMap: InitMapSpec? = null
            var sawAnyKeyTag = false
            var hasAnyDiscontinuity = false

            // Track keys per KEYFORMAT so multi-KEYFORMAT playlists (e.g., FairPlay + identity) work per RFC 8216 §4.3.2.4
            val activeKeysByFormat = LinkedHashMap<String, TrackEncryptionState>()
            val segments = ArrayList<NormalizedSegment>()

            fun resolveEffectiveEncryption(): TrackEncryptionState {
                if (!sawAnyKeyTag || activeKeysByFormat.isEmpty()) {
                    return TrackEncryptionState.ConfirmedPlaintext
                }
                val identity = activeKeysByFormat["identity"]
                if (identity != null) {
                    if (identity is TrackEncryptionState.Unsupported) {
                        throw UnsupportedEncryptionException("Unsupported HLS encryption method: ${identity.method}")
                    }
                    return identity
                }
                val first = activeKeysByFormat.values.first()
                if (first is TrackEncryptionState.Unsupported) {
                    throw UnsupportedEncryptionException("Unsupported HLS encryption: ${first.method} (${first.keyFormat})")
                }
                return first
            }

            for (rawLine in lines) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue

                when {
                    line.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true) -> {
                        mediaSeqStart = line.substringAfter(":").trim().toLongOrNull()
                            ?: throw IllegalArgumentException("Invalid #EXT-X-MEDIA-SEQUENCE: $line")
                    }
                    line.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE:", ignoreCase = true) -> {
                        discSeqStart = line.substringAfter(":").trim().toIntOrNull() ?: 0
                        currentDiscSeq = discSeqStart
                    }
                    line.equals("#EXT-X-DISCONTINUITY", ignoreCase = true) -> {
                        pendingDiscontinuity = true
                        hasAnyDiscontinuity = true
                        currentDiscSeq += 1
                    }
                    line.equals("#EXT-X-GAP", ignoreCase = true) -> {
                        pendingGap = true
                    }
                    line.startsWith("#EXT-X-KEY:", ignoreCase = true) -> {
                        sawAnyKeyTag = true
                        val attrs = parseAttributes(line.substringAfter(":"))
                        val method = attrs["METHOD"]?.uppercase(Locale.US).orEmpty()
                        val keyFormat = attrs["KEYFORMAT"]?.ifBlank { "identity" } ?: "identity"
                        when (method) {
                            "NONE" -> {
                                activeKeysByFormat.clear()
                                activeKeysByFormat["identity"] = TrackEncryptionState.ConfirmedPlaintext
                            }
                            "AES-128" -> {
                                if (keyFormat.equals("identity", ignoreCase = true)) {
                                    val rawUri = attrs["URI"].orEmpty().trim()
                                    require(rawUri.isNotEmpty()) { "AES-128 #EXT-X-KEY missing URI" }
                                    val resolvedKeyUri = baseUri.resolve(rawUri).toString()
                                    val ivHex = attrs["IV"].orEmpty().trim()
                                    if (ivHex.isNotEmpty()) {
                                        Aes128StreamDecryptor.parseExplicitIvHex(ivHex).getOrThrow()
                                    }
                                    activeKeysByFormat["identity"] = TrackEncryptionState.ConfirmedAes128(
                                        keyUri = resolvedKeyUri,
                                        explicitIvHex = ivHex,
                                        keyFormat = "identity"
                                    )
                                } else {
                                    activeKeysByFormat[keyFormat] = TrackEncryptionState.Unsupported(method, keyFormat)
                                }
                            }
                            else -> {
                                activeKeysByFormat[keyFormat] = TrackEncryptionState.Unsupported(method.ifBlank { "UNKNOWN" }, keyFormat)
                            }
                        }
                    }
                    line.startsWith("#EXT-X-MAP:", ignoreCase = true) -> {
                        val attrs = parseAttributes(line.substringAfter(":"))
                        val rawUri = attrs["URI"].orEmpty().trim()
                        require(rawUri.isNotEmpty()) { "#EXT-X-MAP missing URI" }
                        val resolvedMapUri = baseUri.resolve(rawUri).toString()
                        val mapRange = attrs["BYTERANGE"]?.let { parseByteRange(it, defaultOffset = 0L) }
                        val mapEnc = resolveEffectiveEncryption()
                        // RFC 8216 §4.3.2.5: AES-128 encrypted EXT-X-MAP REQUIRES an explicit IV
                        if (mapEnc is TrackEncryptionState.ConfirmedAes128 && mapEnc.explicitIvHex.isBlank()) {
                            throw IllegalArgumentException(
                                "RFC 8216 §4.3.2.5 violation: AES-128 encrypted #EXT-X-MAP requires explicit IV"
                            )
                        }
                        currentMap = InitMapSpec(uri = resolvedMapUri, byteRange = mapRange, encryption = mapEnc)
                    }
                    line.startsWith("#EXT-X-BYTERANGE:", ignoreCase = true) -> {
                        pendingByteRangeRaw = line.substringAfter(":").trim()
                    }
                    line.startsWith("#EXTINF:", ignoreCase = true) -> {
                        val durPart = line.substringAfter(":").substringBefore(",").trim()
                        pendingDuration = durPart.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 5.0
                    }
                    line.startsWith("#") -> {
                        // Other HLS tags ignored
                    }
                    else -> {
                        val resolvedSegUri = baseUri.resolve(line).toString()
                        val effEnc = resolveEffectiveEncryption()
                        val rawBr = pendingByteRangeRaw
                        val segRange = if (rawBr != null) {
                            val hasExplicitOffset = rawBr.contains("@")
                            val implicitOffset = if (hasExplicitOffset) {
                                0L
                            } else {
                                if (lastByteRangeUri != resolvedSegUri || lastByteRangeNextOffset == null) {
                                    throw IllegalArgumentException(
                                        "RFC 8216 §4.3.2.2 violation: implicit #EXT-X-BYTERANGE offset requires preceding sub-range of same URI"
                                    )
                                }
                                lastByteRangeNextOffset!!
                            }
                            parseByteRange(rawBr, defaultOffset = implicitOffset)
                        } else {
                            null
                        }
                        if (segRange != null) {
                            lastByteRangeUri = resolvedSegUri
                            lastByteRangeNextOffset = segRange.start + segRange.length
                        } else {
                            lastByteRangeUri = null
                            lastByteRangeNextOffset = null
                        }
                        val idx = segments.size
                        segments.add(
                            NormalizedSegment(
                                index = idx,
                                url = resolvedSegUri,
                                durationSec = pendingDuration,
                                mediaSequence = mediaSeqStart + idx.toLong(),
                                discontinuitySeq = currentDiscSeq,
                                isDiscontinuity = pendingDiscontinuity,
                                byteRange = segRange,
                                encryption = effEnc,
                                initMap = currentMap,
                                isGap = pendingGap
                            )
                        )
                        pendingDuration = 5.0
                        pendingDiscontinuity = false
                        pendingGap = false
                        pendingByteRangeRaw = null
                    }
                }
            }

            require(segments.isNotEmpty()) { "HLS media playlist contains no segments" }
            val isFmp4 = segments.any { it.initMap != null } ||
                segments.any { it.url.substringBefore("?").lowercase(Locale.US).let { p -> p.endsWith(".m4s") || p.endsWith(".mp4") } }

            NormalizedTrackManifest(
                episodeKey = episodeKey,
                isAudioTrack = isAudioTrack,
                segments = segments,
                mediaSequenceStart = mediaSeqStart,
                discontinuitySequenceStart = discSeqStart,
                hasDiscontinuity = hasAnyDiscontinuity,
                isFmp4 = isFmp4
            )
        }
    }

    private fun parseByteRange(raw: String, defaultOffset: Long): ByteRangeSpec {
        val clean = raw.trim().removeSurrounding("\"")
        val parts = clean.split("@")
        val len = parts[0].toLongOrNull() ?: throw IllegalArgumentException("Invalid BYTERANGE length: $raw")
        require(len > 0L) { "BYTERANGE length must be > 0: $raw" }
        val offset = if (parts.size >= 2) {
            parts[1].toLongOrNull() ?: throw IllegalArgumentException("Invalid BYTERANGE offset: $raw")
        } else {
            defaultOffset
        }
        require(offset >= 0L) { "BYTERANGE offset must be >= 0: $raw" }
        return ByteRangeSpec(start = offset, length = len)
    }

    private fun parseAttributes(attrList: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        var i = 0
        val n = attrList.length
        while (i < n) {
            while (i < n && (attrList[i] == ',' || attrList[i] == ' ')) i++
            val keyStart = i
            while (i < n && attrList[i] != '=' && attrList[i] != ',') i++
            if (i >= n || attrList[i] != '=') break
            val key = attrList.substring(keyStart, i).trim().uppercase(Locale.US)
            i++ // skip '='
            val value: String
            if (i < n && attrList[i] == '"') {
                i++ // skip opening quote
                val valStart = i
                while (i < n && attrList[i] != '"') i++
                value = attrList.substring(valStart, i)
                if (i < n) i++ // skip closing quote
            } else {
                val valStart = i
                while (i < n && attrList[i] != ',') i++
                value = attrList.substring(valStart, i).trim()
            }
            if (key.isNotEmpty()) result[key] = value
        }
        return result
    }
}
