package com.obitoabyss.reanimex.web

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

data class ByteRangeSpec(
    val start: Long,
    val length: Long
) {
    val endInclusive: Long get() = start + length - 1L
}

data class InitMapSpec(
    val uri: String,
    val byteRange: ByteRangeSpec? = null,
    val encryption: TrackEncryptionState = TrackEncryptionState.ConfirmedPlaintext
) {
    fun cacheIdentity(): String {
        val encTag = when (encryption) {
            is TrackEncryptionState.ConfirmedAes128 -> "AES:${encryption.keyUri}:${encryption.explicitIvHex}"
            is TrackEncryptionState.ConfirmedPlaintext -> "NONE"
            else -> encryption.javaClass.simpleName
        }
        val rangeTag = byteRange?.let { "${it.start}:${it.length}" } ?: "FULL"
        val raw = "$uri|$rangeTag|$encTag"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }
}

data class NormalizedSegment(
    val index: Int,
    val url: String,
    val durationSec: Double,
    val mediaSequence: Long,
    val discontinuitySeq: Int = 0,
    val isDiscontinuity: Boolean = false,
    val byteRange: ByteRangeSpec? = null,
    val encryption: TrackEncryptionState = TrackEncryptionState.Unknown,
    val initMap: InitMapSpec? = null,
    val isGap: Boolean = false
)

/**
 * Normalized per-track manifest produced either by feature-detected HLS.js extraction
 * or by `HlsPlaylistParser` (for raw `.m3u8` playlists/tests), and persisted to `track_*.json`
 * with a structural fingerprint so resume never appends an incompatible playlist.
 */
data class NormalizedTrackManifest(
    val episodeKey: String,
    val isAudioTrack: Boolean,
    val segments: List<NormalizedSegment>,
    val mediaSequenceStart: Long = 0L,
    val discontinuitySequenceStart: Int = 0,
    val hasDiscontinuity: Boolean = false,
    val isFmp4: Boolean = false,
    val watchUrl: String = "",
    val capturedAtMs: Long = System.currentTimeMillis(),
    val expectsSeparateAudio: Boolean? = null
) {
    val totalDurationSec: Double
        get() = segments.sumOf { if (it.durationSec > 0.0) it.durationSec else 5.0 }

    val fingerprint: String by lazy { computeFingerprint() }

    private fun computeFingerprint(): String {
        val sb = StringBuilder(segments.size * 80)
        sb.append(isAudioTrack).append('|').append(isFmp4).append('|').append(mediaSequenceStart).append('|').append(segments.size)
        segments.forEach { s ->
            sb.append(';').append(s.mediaSequence).append(':').append(s.discontinuitySeq)
            sb.append(':').append(if (s.isDiscontinuity) "D" else "-").append(if (s.isGap) "G" else "-")
            sb.append(':').append(Math.round(s.durationSec * 10.0))
            sb.append(':').append(normalizeSegmentUrlForFingerprint(s.url))
            sb.append(':').append(s.byteRange?.let { "${it.start}@${it.length}" } ?: "-")
            sb.append(':').append(s.initMap?.cacheIdentity() ?: "-")
            val enc = when (val e = s.encryption) {
                is TrackEncryptionState.ConfirmedAes128 -> "A:${e.explicitIvHex}"
                is TrackEncryptionState.ConfirmedPlaintext -> "P"
                is TrackEncryptionState.Unsupported -> "U:${e.method}"
                is TrackEncryptionState.MissingKey -> "M"
                TrackEncryptionState.Unknown -> "?"
            }
            sb.append(':').append(enc)
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    fun toJson(): JSONObject {
        val root = JSONObject()
        root.put("schemaVersion", 1)
        root.put("episodeKey", episodeKey)
        root.put("isAudioTrack", isAudioTrack)
        root.put("mediaSequenceStart", mediaSequenceStart)
        root.put("discontinuitySequenceStart", discontinuitySequenceStart)
        root.put("hasDiscontinuity", hasDiscontinuity)
        root.put("isFmp4", isFmp4)
        root.put("watchUrl", watchUrl)
        root.put("capturedAtMs", capturedAtMs)
        root.put("fingerprint", fingerprint)
        if (expectsSeparateAudio != null) root.put("expectsSeparateAudio", expectsSeparateAudio)

        val arr = JSONArray()
        segments.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("index", s.index)
                    put("url", s.url)
                    put("durationSec", s.durationSec)
                    put("mediaSequence", s.mediaSequence)
                    put("discontinuitySeq", s.discontinuitySeq)
                    put("isDiscontinuity", s.isDiscontinuity)
                    put("isGap", s.isGap)
                    s.byteRange?.let { br ->
                        put("brStart", br.start)
                        put("brLen", br.length)
                    }
                    put("enc", encodeEnc(s.encryption))
                    s.initMap?.let { m ->
                        put("map", JSONObject().apply {
                            put("uri", m.uri)
                            m.byteRange?.let { br ->
                                put("brStart", br.start)
                                put("brLen", br.length)
                            }
                            put("enc", encodeEnc(m.encryption))
                        })
                    }
                }
            )
        }
        root.put("segments", arr)
        return root
    }

    companion object {
        private val VOLATILE_QUERY_PARAMS = setOf(
            "token", "sig", "signature", "expires", "exp", "hdnts", "policy",
            "key-pair-id", "auth", "md5", "hash", "t", "e", "h", "hmac",
            "st", "se", "sp", "sv", "sr", "wmsauthsign",
            "x-amz-signature", "x-amz-credential", "x-amz-date",
            "x-amz-expires", "x-amz-security-token", "x-amz-signedheaders", "x-amz-algorithm"
        )

        /**
         * Preserves stable resource path and non-volatile query parameters while ignoring
         * rotating CDN edge subdomains and short-lived authentication tokens.
         */
        internal fun normalizeSegmentUrlForFingerprint(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return ""
            return runCatching {
                val uri = URI(trimmed)
                val path = (uri.rawPath ?: "").ifBlank { trimmed.substringBefore("?") }
                val rawQuery = uri.rawQuery.orEmpty()
                if (rawQuery.isBlank()) {
                    path
                } else {
                    val kept = rawQuery.split('&')
                        .mapNotNull { pair ->
                            if (pair.isBlank()) return@mapNotNull null
                            val key = pair.substringBefore('=').trim().lowercase(Locale.US)
                            if (key.isBlank() || key in VOLATILE_QUERY_PARAMS) null else pair
                        }
                        .sorted()
                    if (kept.isEmpty()) path else "$path?${kept.joinToString("&")}"
                }
            }.getOrElse { trimmed.substringBefore("?") }
        }
        private fun encodeEnc(e: TrackEncryptionState): JSONObject = JSONObject().apply {
            when (e) {
                TrackEncryptionState.ConfirmedPlaintext -> put("type", "PLAINTEXT")
                is TrackEncryptionState.ConfirmedAes128 -> {
                    put("type", "AES128")
                    put("keyUri", e.keyUri)
                    put("iv", e.explicitIvHex)
                    put("keyFormat", e.keyFormat)
                }
                is TrackEncryptionState.MissingKey -> {
                    put("type", "MISSING_KEY")
                    put("keyUri", e.keyUri)
                    put("reason", e.reason)
                }
                is TrackEncryptionState.Unsupported -> {
                    put("type", "UNSUPPORTED")
                    put("method", e.method)
                    put("keyFormat", e.keyFormat)
                }
                TrackEncryptionState.Unknown -> put("type", "UNKNOWN")
            }
        }

        private fun decodeEnc(obj: JSONObject?): TrackEncryptionState {
            if (obj == null) return TrackEncryptionState.Unknown
            return when (obj.optString("type", "UNKNOWN")) {
                "PLAINTEXT" -> TrackEncryptionState.ConfirmedPlaintext
                "AES128" -> TrackEncryptionState.ConfirmedAes128(
                    keyUri = obj.optString("keyUri", ""),
                    explicitIvHex = obj.optString("iv", ""),
                    keyFormat = obj.optString("keyFormat", "identity")
                )
                "MISSING_KEY" -> TrackEncryptionState.MissingKey(
                    keyUri = obj.optString("keyUri", ""),
                    reason = obj.optString("reason", "Key unavailable")
                )
                "UNSUPPORTED" -> TrackEncryptionState.Unsupported(
                    method = obj.optString("method", ""),
                    keyFormat = obj.optString("keyFormat", "")
                )
                else -> TrackEncryptionState.Unknown
            }
        }

        fun fromJson(root: JSONObject): NormalizedTrackManifest? {
            return runCatching {
                val ek = root.optString("episodeKey", "").trim()
                if (ek.isBlank()) return null
                val arr = root.optJSONArray("segments") ?: return null
                val segs = ArrayList<NormalizedSegment>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val br = if (o.has("brStart") && o.has("brLen")) {
                        ByteRangeSpec(o.getLong("brStart"), o.getLong("brLen"))
                    } else null
                    val mapObj = o.optJSONObject("map")
                    val initMap = if (mapObj != null && mapObj.optString("uri").isNotBlank()) {
                        val mBr = if (mapObj.has("brStart") && mapObj.has("brLen")) {
                            ByteRangeSpec(mapObj.getLong("brStart"), mapObj.getLong("brLen"))
                        } else null
                        InitMapSpec(
                            uri = mapObj.getString("uri"),
                            byteRange = mBr,
                            encryption = decodeEnc(mapObj.optJSONObject("enc"))
                        )
                    } else null
                    segs.add(
                        NormalizedSegment(
                            index = o.optInt("index", i),
                            url = o.getString("url"),
                            durationSec = o.optDouble("durationSec", 5.0),
                            mediaSequence = o.optLong("mediaSequence", i.toLong()),
                            discontinuitySeq = o.optInt("discontinuitySeq", 0),
                            isDiscontinuity = o.optBoolean("isDiscontinuity", false),
                            byteRange = br,
                            encryption = decodeEnc(o.optJSONObject("enc")),
                            initMap = initMap,
                            isGap = o.optBoolean("isGap", false)
                        )
                    )
                }
                NormalizedTrackManifest(
                    episodeKey = ek,
                    isAudioTrack = root.optBoolean("isAudioTrack", false),
                    segments = segs,
                    mediaSequenceStart = root.optLong("mediaSequenceStart", 0L),
                    discontinuitySequenceStart = root.optInt("discontinuitySequenceStart", 0),
                    hasDiscontinuity = root.optBoolean("hasDiscontinuity", false),
                    isFmp4 = root.optBoolean("isFmp4", false),
                    watchUrl = root.optString("watchUrl", ""),
                    capturedAtMs = root.optLong("capturedAtMs", 0L),
                    expectsSeparateAudio = if (root.has("expectsSeparateAudio")) root.optBoolean("expectsSeparateAudio") else null
                )
            }.getOrNull()
        }

        /**
         * Compatibility adapter for legacy `enqueueTrackDownload()` callers where only flat URL lists
         * and optional single `keyUrl`/`keyIvHex` are supplied.
         * Explicitly tags blank `keyUrl` as `TrackEncryptionState.Unknown` (NEVER `ConfirmedPlaintext`).
         */
        fun fromLegacyTrack(
            episodeKey: String,
            urls: List<String>,
            durations: List<Double>,
            isAudioTrack: Boolean,
            keyUrl: String,
            keyIvHex: String,
            mediaSequence: Long,
            hasDiscontinuity: Boolean,
            watchUrl: String = ""
        ): NormalizedTrackManifest {
            val enc = if (keyUrl.isNotBlank()) {
                TrackEncryptionState.ConfirmedAes128(keyUri = keyUrl.trim(), explicitIvHex = keyIvHex.trim())
            } else {
                TrackEncryptionState.Unknown
            }
            val segs = urls.mapIndexed { idx, u ->
                NormalizedSegment(
                    index = idx,
                    url = u,
                    durationSec = durations.getOrNull(idx)?.takeIf { it > 0.0 } ?: 5.0,
                    mediaSequence = mediaSequence + idx.toLong(),
                    encryption = enc
                )
            }
            return NormalizedTrackManifest(
                episodeKey = episodeKey,
                isAudioTrack = isAudioTrack,
                segments = segs,
                mediaSequenceStart = mediaSequence,
                hasDiscontinuity = hasDiscontinuity,
                isFmp4 = false,
                watchUrl = watchUrl
            )
        }
    }
}
