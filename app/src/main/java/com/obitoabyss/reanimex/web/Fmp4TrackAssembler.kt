package com.obitoabyss.reanimex.web

import java.io.File
import java.util.Locale
import kotlin.math.ceil

/**
 * Phase 4 fMP4 local playlist reconstruction & storage layout helper (strictly behind activation gate).
 *
 * Keeps `#EXT-X-MAP` and `#EXT-X-DISCONTINUITY` completely independent, caches init sections by
 * collision-resistant `InitMapSpec.cacheIdentity()`, and emits clean decrypted local `.m3u8`
 * playlists (without stale remote `#EXT-X-KEY` references) for multi-MAP / separate-track playback.
 */
object Fmp4TrackAssembler {

    data class LocalFmp4Segment(
        val index: Int,
        val file: File,
        val durationSec: Double,
        val initMapFile: File?,
        val isDiscontinuity: Boolean
    )

    fun initFileFor(episodeDir: File, map: InitMapSpec): File {
        val mapsDir = File(episodeDir, "fmp4_maps").apply { mkdirs() }
        return File(mapsDir, "init_${map.cacheIdentity()}.mp4")
    }

    fun fragmentFileFor(episodeDir: File, trackPrefix: String, segIndex: Int): File {
        val segsDir = File(episodeDir, "fmp4_${trackPrefix}_segs").apply { mkdirs() }
        return File(segsDir, "seg_%05d.m4s".format(Locale.US, segIndex))
    }

    /**
     * Writes a local decrypted RFC 8216 v7 media playlist preserving exact `#EXT-X-MEDIA-SEQUENCE`,
     * `#EXT-X-DISCONTINUITY-SEQUENCE`, `#EXT-X-DISCONTINUITY`, `#EXTINF`, and `#EXT-X-MAP` transitions.
     */
    fun writeLocalMediaPlaylist(
        destFile: File,
        mediaSequenceStart: Long,
        discontinuitySequenceStart: Int,
        segments: List<LocalFmp4Segment>
    ): File {
        val maxDur = (segments.maxOfOrNull { it.durationSec }?.let { ceil(it).toInt() } ?: 10).coerceAtLeast(1)
        val body = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:7")
            appendLine("#EXT-X-TARGETDURATION:$maxDur")
            appendLine("#EXT-X-MEDIA-SEQUENCE:$mediaSequenceStart")
            if (discontinuitySequenceStart > 0) {
                appendLine("#EXT-X-DISCONTINUITY-SEQUENCE:$discontinuitySequenceStart")
            }
            appendLine("#EXT-X-PLAYLIST-TYPE:VOD")
            var lastMapPath: String? = null
            segments.forEach { seg ->
                if (seg.isDiscontinuity) {
                    appendLine("#EXT-X-DISCONTINUITY")
                }
                val mapPath = seg.initMapFile?.toURI()?.toString()
                if (mapPath != null && mapPath != lastMapPath) {
                    appendLine("#EXT-X-MAP:URI=\"$mapPath\"")
                    lastMapPath = mapPath
                }
                appendLine("#EXTINF:${String.format(Locale.US, "%.3f", seg.durationSec.coerceIn(0.1, 120.0))},")
                appendLine(seg.file.toURI().toString())
            }
            appendLine("#EXT-X-ENDLIST")
        }
        val tmp = File(destFile.parentFile, "${destFile.name}.tmp")
        tmp.writeText(body, Charsets.UTF_8)
        if (!tmp.renameTo(destFile)) {
            destFile.writeText(body, Charsets.UTF_8)
            tmp.delete()
        }
        return destFile
    }

    /**
     * Writes a local master playlist referencing separate local video and audio media playlists
     * so `libmpv` can synchronize separate fMP4 tracks natively via HLS demuxing.
     */
    fun writeLocalMasterPlaylist(
        destFile: File,
        videoPlaylist: File,
        audioPlaylist: File
    ): File {
        val body = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:7")
            appendLine("#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aud\",NAME=\"Audio\",DEFAULT=YES,AUTOSELECT=YES,URI=\"${audioPlaylist.toURI()}\"")
            appendLine("#EXT-X-STREAM-INF:BANDWIDTH=4000000,AUDIO=\"aud\"")
            appendLine(videoPlaylist.toURI().toString())
        }
        val tmp = File(destFile.parentFile, "${destFile.name}.tmp")
        tmp.writeText(body, Charsets.UTF_8)
        if (!tmp.renameTo(destFile)) {
            destFile.writeText(body, Charsets.UTF_8)
            tmp.delete()
        }
        return destFile
    }
}
