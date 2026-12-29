package com.obitoabyss.reanimex.web

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * Pure-Kotlin, Streaming Low-RAM Matroska (`.mkv`) remuxer for Re:anime X.
 *
 * Streams decrypted MPEG-TS (`video.ts` + optional separate `audio.ts`) directly into Matroska
 * Clusters on disk with ~6-10 MB constant RAM (safe for 500 MB+ episodes & 32-bit ARMv7 devices!).
 * Packs H.264 video, AAC audio, raw `.ass`/`.vtt`/`.srt` subtitles (with full styling/effects),
 * Intro/Outro chapters, and a Matroska `Cues` keyframe seek index.
 */
object MkvPacker {

    data class SubtitleInput(
        val label: String,
        val file: File,
        val isAss: Boolean
    )

    data class ChapterInput(
        val title: String,
        val startMs: Long,
        val endMs: Long
    )

    data class AttachmentInput(
        val fileName: String,
        val mimeType: String,
        val file: File
    )

    enum class PmtAudioClassification {
        AAC,
        UNSUPPORTED_KNOWN_AUDIO,
        UNKNOWN_OR_PRIVATE_STREAM,
        NONE
    }

    data class AudioTrackInput(
        val file: File,
        val label: String,
        val langCode: String = "und",
        val isDefault: Boolean = false,
        val trackId: String = ""
    )

    private data class ProbedAudioTrack(
        val trackId: String,
        val isMuxed: Boolean,
        val trackNum: Int,
        val label: String,
        val langCode: String,
        val isDefault: Boolean,
        val aacConfig: ByteArray,
        val sampleRate: Int,
        val channels: Int,
        val reader: TsSampleReader? // null means muxed inside vStream
    )

    data class PackResult(
        val success: Boolean,
        val outputFile: File? = null,
        val videoFrames: Int = 0,
        val audioFrames: Int = 0,
        val reason: String = "",
        val stagedCandidateFile: File? = outputFile,
        val includedAudioTrackIds: List<String> = emptyList(),
        val muxedAudioIncluded: Boolean = false,
        val rejectedAudioTracks: List<Pair<String, String>> = emptyList(),
        val primaryAudioClassification: PmtAudioClassification = PmtAudioClassification.NONE
    )

    private data class PesSample(
        val ptsMs: Long,
        val data: ByteArray,
        val isKeyFrame: Boolean
    )

    private data class CuePoint(
        val timeMs: Long,
        val clusterRelPos: Long
    )

    private data class SubtitleCue(
        val startMs: Long,
        val durationMs: Long,
        val payload: ByteArray
    )

    internal data class ProbeInfo(
        var isH264: Boolean = false,
        var videoPid: Int = -1,
        var audioPid: Int = -1,
        var sps: ByteArray? = null,
        var pps: ByteArray? = null,
        var aacConfig: ByteArray? = null,
        var sampleRate: Int = 48000,
        var channels: Int = 2,
        var firstVideoPtsMs: Long = Long.MAX_VALUE,
        var firstAudioPtsMs: Long = Long.MAX_VALUE,
        var pmtParsed: Boolean = false,
        var audioClassification: PmtAudioClassification = PmtAudioClassification.NONE,
        val detectedAudioStreamTypes: MutableList<Int> = mutableListOf(),
        var hasAdditionalUnsupportedAudio: Boolean = false,
        val additionalAudioStreamTypes: MutableList<Int> = mutableListOf()
    )

    /**
     * Streaming 2-pass remuxer:
     * - Pass 1 (Fast Probe, reads first ~1.5 MB only): discovers PIDs, SPS/PPS, AAC config, and base PTS.
     * - Pass 2 (Streaming Interleave): reads `videoTs` (+ optional `audioTs`) incrementally and writes
     *   ~4s Matroska Clusters straight to `episode.mkv.tmp`, keeping RAM < 10 MB even for 500 MB episodes.
     */
    fun packToMkv(
        videoTs: File,
        audioTs: File?,
        subtitles: List<SubtitleInput>,
        chapters: List<ChapterInput>,
        outputMkv: File,
        attachments: List<AttachmentInput> = emptyList(),
        primaryAudioLabel: String = "Audio 1",
        primaryAudioLang: String = "und",
        extraAudioTracks: List<AudioTrackInput> = emptyList(),
        primaryAudioTrackId: String = "",
        primaryAudioIsDefault: Boolean = true
    ): PackResult {
        if (!videoTs.exists() || videoTs.length() < 64 * 1024L) {
            return PackResult(false, reason = "video.ts missing or too small")
        }

        val hasExternalAudio = audioTs != null && audioTs.exists() && audioTs.length() > 8 * 1024L
        val vProbe = probeTsFile(videoTs, wantVideo = true, wantAudio = !hasExternalAudio)
        if (!vProbe.isH264 || vProbe.videoPid < 0 || vProbe.sps == null || vProbe.pps == null) {
            return PackResult(false, reason = "Non-H.264 or missing SPS/PPS")
        }
        val aProbe = if (hasExternalAudio) probeTsFile(audioTs!!, wantVideo = false, wantAudio = true) else vProbe
        val hasPrimaryAudio = aProbe.audioPid > 0 && aProbe.aacConfig != null

        var minPts = minOf(
            vProbe.firstVideoPtsMs,
            if (hasPrimaryAudio) aProbe.firstAudioPtsMs else Long.MAX_VALUE
        )

        val parsedSubs = subtitles.mapNotNull { sub ->
            if (!sub.file.exists() || sub.file.length() < 12L) return@mapNotNull null
            val raw = runCatching { sub.file.readText(Charsets.UTF_8).replace("\uFEFF", "") }.getOrNull() ?: return@mapNotNull null
            if (sub.isAss || raw.contains("[Events]", ignoreCase = true) || raw.contains("Dialogue:", ignoreCase = true)) {
                parseAssTrack(sub.label, raw)
            } else {
                parseVttTrack(sub.label, raw)
            }
        }

        val tmpOut = File(outputMkv.parentFile, "${outputMkv.name}.work")
        if (tmpOut.exists()) tmpOut.delete()

        val vStream = TsSampleReader(videoTs, vProbe.videoPid, -1)
        val audioTracks = mutableListOf<ProbedAudioTrack>()
        val rejectedAudioTracks = mutableListOf<Pair<String, String>>()
        val writtenFramesByTrackNum = HashMap<Int, Int>()
        var nextAudioTrackNum = 2
        if (hasPrimaryAudio && aProbe.aacConfig != null) {
            val primaryReader = if (hasExternalAudio) {
                TsSampleReader(audioTs!!, -1, aProbe.audioPid)
            } else {
                TsSampleReader(videoTs, -1, vProbe.audioPid)
            }
            audioTracks.add(
                ProbedAudioTrack(
                    trackId = if (hasExternalAudio) primaryAudioTrackId else "",
                    isMuxed = !hasExternalAudio,
                    trackNum = nextAudioTrackNum++,
                    label = primaryAudioLabel.ifBlank { "Audio 1" },
                    langCode = primaryAudioLang.ifBlank { "und" },
                    isDefault = primaryAudioIsDefault,
                    aacConfig = aProbe.aacConfig!!,
                    sampleRate = aProbe.sampleRate.takeIf { it > 0 } ?: 48000,
                    channels = aProbe.channels.takeIf { it > 0 } ?: 2,
                    reader = primaryReader
                )
            )
        } else if (hasExternalAudio || aProbe.audioClassification != PmtAudioClassification.NONE) {
            val tid = if (hasExternalAudio) primaryAudioTrackId.ifBlank { primaryAudioLabel } else "__muxed__"
            val reason = when (aProbe.audioClassification) {
                PmtAudioClassification.UNSUPPORTED_KNOWN_AUDIO -> "Unsupported primary audio codec (streamTypes=${aProbe.detectedAudioStreamTypes.map { "0x%02X".format(it) }})"
                PmtAudioClassification.UNKNOWN_OR_PRIVATE_STREAM -> "Unrecognized private stream in primary audio (streamTypes=${aProbe.detectedAudioStreamTypes.map { "0x%02X".format(it) }})"
                else -> "Primary audio AAC probe failed"
            }
            rejectedAudioTracks.add(tid to reason)
        }
        for (extra in extraAudioTracks) {
            val tid = extra.trackId.ifBlank { extra.label }
            if (!extra.file.exists() || extra.file.length() < 8 * 1024L) {
                rejectedAudioTracks.add(tid to "Audio file missing or too small")
                continue
            }
            val ep = probeTsFile(extra.file, wantVideo = false, wantAudio = true)
            if (ep.audioPid > 0 && ep.aacConfig != null) {
                if (ep.firstAudioPtsMs < minPts) minPts = ep.firstAudioPtsMs
                audioTracks.add(
                    ProbedAudioTrack(
                        trackId = tid,
                        isMuxed = false,
                        trackNum = nextAudioTrackNum++,
                        label = extra.label.ifBlank { "Audio ${audioTracks.size + 1}" },
                        langCode = extra.langCode.ifBlank { "und" },
                        isDefault = extra.isDefault,
                        aacConfig = ep.aacConfig!!,
                        sampleRate = ep.sampleRate.takeIf { it > 0 } ?: 48000,
                        channels = ep.channels.takeIf { it > 0 } ?: 2,
                        reader = TsSampleReader(extra.file, -1, ep.audioPid)
                    )
                )
            } else {
                val reason = when (ep.audioClassification) {
                    PmtAudioClassification.UNSUPPORTED_KNOWN_AUDIO -> "Unsupported audio codec (streamTypes=${ep.detectedAudioStreamTypes.map { "0x%02X".format(it) }})"
                    PmtAudioClassification.UNKNOWN_OR_PRIVATE_STREAM -> "Unrecognized private stream (streamTypes=${ep.detectedAudioStreamTypes.map { "0x%02X".format(it) }})"
                    else -> "No valid AAC audio PID/ADTS found in TS"
                }
                rejectedAudioTracks.add(tid to reason)
            }
        }
        // Ensure exactly one audio track has FlagDefault = 1 when tracks exist
        if (audioTracks.isNotEmpty()) {
            val defaultIdx = audioTracks.indexOfFirst { it.isDefault }.takeIf { it >= 0 } ?: 0
            for (i in audioTracks.indices) {
                val shouldBeDefault = (i == defaultIdx)
                if (audioTracks[i].isDefault != shouldBeDefault) {
                    audioTracks[i] = audioTracks[i].copy(isDefault = shouldBeDefault)
                }
            }
        }
        minPts = if (minPts == Long.MAX_VALUE) 0L else minPts.coerceAtLeast(0L)

        var vCount = 0
        var aCount = 0
        var maxPtsMs = 1000L

        try {
            val avccPrivate = buildAvcc(vProbe.sps!!, vProbe.pps!!)
            val (videoWidth, videoHeight) = parseH264SpsDimensions(vProbe.sps!!) ?: (1920 to 1080)
            val tracksBytes = buildTracksElement(
                avccPrivate = avccPrivate,
                width = videoWidth,
                height = videoHeight,
                audioTracks = audioTracks,
                subTracks = parsedSubs
            )
            // Reserve 8-byte Duration float in Info so we can patch exact duration after streaming
            val infoBytes = buildInfoElement(1000.0)
            val chaptersBytes = if (chapters.isNotEmpty()) buildChaptersElement(chapters) else ByteArray(0)

            val cues = ArrayList<CuePoint>()
            var segmentDataStart = 0L
            var durationFileOffset = -1L

            BufferedOutputStream(FileOutputStream(tmpOut), 256 * 1024).use { out ->
                out.write(buildEbmlHeader())

                // Segment Header (8-byte VINT size patched at end)
                out.write(byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67))
                out.write(byteArrayOf(0x01, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))
                out.flush()
                segmentDataStart = tmpOut.length()

                // Locate Duration float offset inside Info element before writing
                val durMarkerIdx = findDurationValueOffset(infoBytes)
                if (durMarkerIdx >= 0) {
                    durationFileOffset = segmentDataStart + durMarkerIdx
                }
                out.write(infoBytes)
                out.write(tracksBytes)
                if (chaptersBytes.isNotEmpty()) out.write(chaptersBytes)
                if (attachments.isNotEmpty()) writeAttachmentsElement(out, attachments)
                out.flush()

                val subIndices = IntArray(parsedSubs.size)
                var clusterStartMs = 0L
                var clusterInitialized = false
                val clusterBuf = ByteArrayOutputStream(256 * 1024)
                var currentClusterRelPos = tmpOut.length() - segmentDataStart
                var bytesWritten = tmpOut.length()

                fun flushCluster() {
                    if (clusterBuf.size() == 0) return
                    val sizeBytes = encodeVintSize(clusterBuf.size().toLong())
                    out.write(CLUSTER_ID_BYTES)
                    out.write(sizeBytes)
                    clusterBuf.writeTo(out)
                    bytesWritten += CLUSTER_ID_BYTES.size + sizeBytes.size + clusterBuf.size()
                    clusterBuf.reset()
                    out.flush()
                    currentClusterRelPos = bytesWritten - segmentDataStart
                }

                fun startCluster(tsMs: Long, recordCue: Boolean) {
                    clusterStartMs = tsMs
                    clusterInitialized = true
                    if (recordCue) {
                        cues.add(CuePoint(tsMs, currentClusterRelPos))
                    }
                    clusterBuf.write(encodeElement(0xE7, encodeUInt(tsMs)))
                }

                fun emitDueSubtitles(upToMs: Long) {
                    val baseSubTrack = 2 + audioTracks.size
                    for (t in parsedSubs.indices) {
                        val track = parsedSubs[t]
                        while (subIndices[t] < track.cues.size && track.cues[subIndices[t]].startMs <= upToMs) {
                            val cue = track.cues[subIndices[t]++]
                            val safeCueStart = if (clusterInitialized && cue.startMs < clusterStartMs) {
                                clusterStartMs
                            } else {
                                cue.startMs.coerceAtLeast(0L)
                            }
                            if (!clusterInitialized) {
                                startCluster(safeCueStart, recordCue = true)
                            }
                            var rel = safeCueStart - clusterStartMs
                            if (rel !in -32768L..32767L) {
                                flushCluster()
                                startCluster(safeCueStart, recordCue = false)
                                rel = safeCueStart - clusterStartMs
                            }
                            writeBlockGroup(clusterBuf, baseSubTrack + t, rel.toInt(), cue.durationMs.coerceAtLeast(100L), cue.payload)
                        }
                    }
                }

                // Stream-interleave video + all audio tracks cleanly in timestamp order
                var nextV = vStream.nextVideoSample()
                val nextAudios = Array<PesSample?>(audioTracks.size) { idx ->
                    val tr = audioTracks[idx]
                    if (tr.reader != null) tr.reader.nextAudioSample() else vStream.nextAudioSample()
                }

                while (nextV != null || nextAudios.any { it != null }) {
                    val vPts = nextV?.let { (it.ptsMs - minPts).coerceAtLeast(0L) } ?: Long.MAX_VALUE
                    var bestAIdx = -1
                    var bestAPts = Long.MAX_VALUE
                    for (i in nextAudios.indices) {
                        val s = nextAudios[i] ?: continue
                        val p = (s.ptsMs - minPts).coerceAtLeast(0L)
                        if (p < bestAPts) {
                            bestAPts = p
                            bestAIdx = i
                        }
                    }

                    if (vPts <= bestAPts && nextV != null) {
                        val s = nextV
                        nextV = vStream.nextVideoSample()
                        if (!clusterInitialized) {
                            startCluster(vPts, recordCue = true)
                        } else {
                            val rel = vPts - clusterStartMs
                            if ((s.isKeyFrame && rel >= 2000L) || rel !in -32_000L..30_000L || clusterBuf.size() > 3 * 1024 * 1024) {
                                flushCluster()
                                startCluster(vPts, recordCue = s.isKeyFrame)
                            }
                        }
                        val tc = (vPts - clusterStartMs).coerceIn(-32768L, 32767L).toInt()
                        writeSimpleBlock(clusterBuf, 1, tc, if (s.isKeyFrame) 0x80 else 0x00, s.data)
                        vCount++
                        if (vPts > maxPtsMs) maxPtsMs = vPts
                        emitDueSubtitles(vPts)
                    } else if (bestAIdx >= 0) {
                        val s = nextAudios[bestAIdx]!!
                        val tr = audioTracks[bestAIdx]
                        nextAudios[bestAIdx] = if (tr.reader != null) tr.reader.nextAudioSample() else vStream.nextAudioSample()
                        if (!clusterInitialized) {
                            startCluster(bestAPts, recordCue = false)
                        } else {
                            val rel = bestAPts - clusterStartMs
                            if (rel !in -32_000L..30_000L || clusterBuf.size() > 3 * 1024 * 1024) {
                                flushCluster()
                                startCluster(bestAPts, recordCue = false)
                            }
                        }
                        val tc = (bestAPts - clusterStartMs).coerceIn(-32768L, 32767L).toInt()
                        writeSimpleBlock(clusterBuf, tr.trackNum, tc, 0x80, s.data)
                        writtenFramesByTrackNum[tr.trackNum] = (writtenFramesByTrackNum[tr.trackNum] ?: 0) + 1
                        aCount++
                        if (bestAPts > maxPtsMs) maxPtsMs = bestAPts
                        emitDueSubtitles(bestAPts)
                    }
                }
                flushCluster()

                if (cues.isNotEmpty()) {
                    out.write(buildCuesElement(cues))
                }
                out.flush()
            }

            if (vCount < 10 || tmpOut.length() < (videoTs.length() * 0.40).toLong()) {
                runCatching { tmpOut.delete() }
                return PackResult(false, reason = "Output MKV incomplete (vFrames=$vCount, size=${tmpOut.length()})")
            }

            // Patch exact Segment size + exact Duration in place
            val totalLen = tmpOut.length()
            val segSize = totalLen - segmentDataStart
            RandomAccessFile(tmpOut, "rw").use { raf ->
                if (segSize in 1L..0x00FFFFFFFFFFFFFEL) {
                    raf.seek(segmentDataStart - 8L)
                    raf.write(encode8ByteVint(segSize))
                }
                if (durationFileOffset > 0L) {
                    raf.seek(durationFileOffset)
                    raf.write(ByteBuffer.allocate(8).putDouble(maxPtsMs.toDouble()).array())
                }
            }

            if (outputMkv.exists()) outputMkv.delete()
            if (!tmpOut.renameTo(outputMkv)) {
                tmpOut.copyTo(outputMkv, overwrite = true)
                tmpOut.delete()
            }
            val includedIds = mutableListOf<String>()
            var muxedWritten = false
            for (tr in audioTracks) {
                val frames = writtenFramesByTrackNum[tr.trackNum] ?: 0
                if (frames > 0) {
                    if (tr.isMuxed) {
                        muxedWritten = true
                    } else if (tr.trackId.isNotBlank()) {
                        includedIds.add(tr.trackId)
                    }
                } else {
                    rejectedAudioTracks.add((tr.trackId.ifBlank { tr.label }) to "0 audio frames written during mux")
                }
            }
            return PackResult(
                success = true,
                outputFile = outputMkv,
                videoFrames = vCount,
                audioFrames = aCount,
                stagedCandidateFile = outputMkv,
                includedAudioTrackIds = includedIds,
                muxedAudioIncluded = muxedWritten,
                rejectedAudioTracks = rejectedAudioTracks,
                primaryAudioClassification = aProbe.audioClassification
            )
        } catch (t: Throwable) {
            runCatching { tmpOut.delete() }
            return PackResult(false, reason = "Mux exception: ${t.message}")
        } finally {
            vStream.close()
            audioTracks.forEach { tr -> runCatching { tr.reader?.close() } }
        }
    }

    // ── Pass 1: Fast Header Probe (~1.5 MB max) ──

    internal fun probeTsFile(tsFile: File, wantVideo: Boolean = true, wantAudio: Boolean = true): ProbeInfo {
        val info = ProbeInfo()
        var pmtPid = -1
        val vPesBuf = ByteArrayOutputStream(32768)
        var vPesPts = -1L
        val aPesBuf = ByteArrayOutputStream(8192)
        var aPesPts = -1L
        var bytesScanned = 0L
        val maxProbeBytes = 3L * 1024L * 1024L

        fun checkVideoProbe() {
            if (vPesBuf.size() <= 0 || vPesPts < 0L) { vPesBuf.reset(); return }
            val raw = vPesBuf.toByteArray()
            vPesBuf.reset()
            if (info.firstVideoPtsMs == Long.MAX_VALUE) info.firstVideoPtsMs = vPesPts
            extractSpsPps(raw, info)
        }

        fun checkAudioProbe() {
            if (aPesBuf.size() <= 0 || aPesPts < 0L) { aPesBuf.reset(); return }
            val raw = aPesBuf.toByteArray()
            aPesBuf.reset()
            if (info.firstAudioPtsMs == Long.MAX_VALUE) info.firstAudioPtsMs = aPesPts
            extractAacConfig(raw, info)
        }

        val pkt = ByteArray(188)
        BufferedInputStream(FileInputStream(tsFile), 64 * 1024).use { inp ->
            while (bytesScanned < maxProbeBytes) {
                var off = 0
                while (off < 188) {
                    val n = inp.read(pkt, off, 188 - off)
                    if (n <= 0) break
                    off += n
                }
                if (off < 188) break
                if (pkt[0] != 0x47.toByte()) {
                    val syncIdx = (1 until 188).firstOrNull { pkt[it] == 0x47.toByte() } ?: -1
                    if (syncIdx < 0) { bytesScanned += 188; continue }
                    val rem = 188 - syncIdx
                    System.arraycopy(pkt, syncIdx, pkt, 0, rem)
                    var rOff = rem
                    while (rOff < 188) {
                        val n = inp.read(pkt, rOff, 188 - rOff)
                        if (n <= 0) break
                        rOff += n
                    }
                    if (rOff < 188) break
                    bytesScanned += syncIdx
                }
                bytesScanned += 188

                val pusi = (pkt[1].toInt() and 0x40) != 0
                val pid = ((pkt[1].toInt() and 0x1F) shl 8) or (pkt[2].toInt() and 0xFF)
                val afc = (pkt[3].toInt() ushr 4) and 0x03
                if (afc == 0 || afc == 2) continue
                var pos = 4
                if (afc == 3) {
                    pos = 5 + (pkt[4].toInt() and 0xFF)
                    if (pos >= 188) continue
                }

                if (pid == 0 && pusi && pmtPid < 0) {
                    val sec = pos + 1 + (pkt[pos].toInt() and 0xFF)
                    if (sec + 12 < 188 && (pkt[sec].toInt() and 0xFF) == 0x00) {
                        val secLen = ((pkt[sec + 1].toInt() and 0x0F) shl 8) or (pkt[sec + 2].toInt() and 0xFF)
                        var p = sec + 8
                        val end = minOf(188, sec + 3 + secLen - 4)
                        while (p + 4 <= end) {
                            val progNum = ((pkt[p].toInt() and 0xFF) shl 8) or (pkt[p + 1].toInt() and 0xFF)
                            val candPid = ((pkt[p + 2].toInt() and 0x1F) shl 8) or (pkt[p + 3].toInt() and 0xFF)
                            if (progNum != 0) { pmtPid = candPid; break }
                            p += 4
                        }
                    }
                } else if (pid == pmtPid && pmtPid > 0 && pusi && (info.videoPid < 0 || info.audioPid < 0)) {
                    val sec = pos + 1 + (pkt[pos].toInt() and 0xFF)
                    if (sec + 12 < 188 && (pkt[sec].toInt() and 0xFF) == 0x02) {
                        val secLen = ((pkt[sec + 1].toInt() and 0x0F) shl 8) or (pkt[sec + 2].toInt() and 0xFF)
                        val progInfoLen = ((pkt[sec + 10].toInt() and 0x0F) shl 8) or (pkt[sec + 11].toInt() and 0xFF)
                        var p = sec + 12 + progInfoLen
                        val end = minOf(188, sec + 3 + secLen - 4)
                        info.pmtParsed = true
                        var hasAac = false
                        var hasUnsupportedKnown = false
                        var hasUnknownPrivate = false
                        val extraNonAacTypes = mutableListOf<Int>()
                        while (p + 5 <= end) {
                            val st = pkt[p].toInt() and 0xFF
                            val esPid = ((pkt[p + 1].toInt() and 0x1F) shl 8) or (pkt[p + 2].toInt() and 0xFF)
                            val esLen = ((pkt[p + 3].toInt() and 0x0F) shl 8) or (pkt[p + 4].toInt() and 0xFF)
                            if (st == 0x1B && info.videoPid < 0) {
                                info.videoPid = esPid
                                info.isH264 = true
                            } else if (st == 0x0F) {
                                if (info.audioPid < 0) info.audioPid = esPid
                                hasAac = true
                                if (st !in info.detectedAudioStreamTypes) info.detectedAudioStreamTypes.add(st)
                            } else if (st == 0x03 || st == 0x04 || st == 0x11 || st == 0x80 || st == 0x81 || st == 0x82 || st == 0x86 || st == 0x87) {
                                hasUnsupportedKnown = true
                                if (st !in info.detectedAudioStreamTypes) info.detectedAudioStreamTypes.add(st)
                                if (st !in extraNonAacTypes) extraNonAacTypes.add(st)
                            } else if (st == 0x06 || st in 0x80..0xFF) {
                                if (st !in info.detectedAudioStreamTypes) info.detectedAudioStreamTypes.add(st)
                                val descStart = p + 5
                                val descEnd = minOf(end, descStart + esLen)
                                var isKnownAudioDesc = false
                                var dp = descStart
                                while (dp + 2 <= descEnd) {
                                    val tag = pkt[dp].toInt() and 0xFF
                                    val dLen = pkt[dp + 1].toInt() and 0xFF
                                    if (tag == 0x6A || tag == 0x7A || tag == 0x7B) {
                                        isKnownAudioDesc = true
                                    } else if (tag == 0x05 && dLen >= 4 && dp + 2 + 4 <= descEnd) {
                                        val fourcc = String(pkt, dp + 2, 4, Charsets.US_ASCII)
                                        if (fourcc == "AC-3" || fourcc == "EAC3" || fourcc == "Opus") {
                                            isKnownAudioDesc = true
                                        }
                                    }
                                    dp += 2 + dLen
                                }
                                if (isKnownAudioDesc) {
                                    hasUnsupportedKnown = true
                                } else {
                                    hasUnknownPrivate = true
                                }
                                if (st !in extraNonAacTypes) extraNonAacTypes.add(st)
                            }
                            p += 5 + esLen
                        }
                        // Order-independent aggregation: AAC never erases evidence of unsupported/private audio
                        info.audioClassification = when {
                            hasAac -> PmtAudioClassification.AAC
                            hasUnsupportedKnown -> PmtAudioClassification.UNSUPPORTED_KNOWN_AUDIO
                            hasUnknownPrivate -> PmtAudioClassification.UNKNOWN_OR_PRIVATE_STREAM
                            else -> PmtAudioClassification.NONE
                        }
                        if (hasAac && (hasUnsupportedKnown || hasUnknownPrivate)) {
                            info.hasAdditionalUnsupportedAudio = true
                            extraNonAacTypes.forEach { t ->
                                if (t !in info.additionalAudioStreamTypes) info.additionalAudioStreamTypes.add(t)
                            }
                        }
                    }
                } else if (wantVideo && pid == info.videoPid && info.videoPid > 0) {
                    if (pusi) {
                        checkVideoProbe()
                        if (pos + 9 <= 188 && pkt[pos] == 0.toByte() && pkt[pos + 1] == 0.toByte() && pkt[pos + 2] == 1.toByte()) {
                            val flags = pkt[pos + 7].toInt() and 0xFF
                            val hdrLen = pkt[pos + 8].toInt() and 0xFF
                            if ((flags and 0x80) != 0 && pos + 14 <= 188) vPesPts = parsePesPtsMs(pkt, pos + 9)
                            val ds = pos + 9 + hdrLen
                            if (ds < 188) vPesBuf.write(pkt, ds, 188 - ds)
                        }
                    } else if (vPesPts >= 0L) {
                        vPesBuf.write(pkt, pos, 188 - pos)
                    }
                } else if (wantAudio && pid == info.audioPid && info.audioPid > 0) {
                    if (pusi) {
                        checkAudioProbe()
                        if (pos + 9 <= 188 && pkt[pos] == 0.toByte() && pkt[pos + 1] == 0.toByte() && pkt[pos + 2] == 1.toByte()) {
                            val flags = pkt[pos + 7].toInt() and 0xFF
                            val hdrLen = pkt[pos + 8].toInt() and 0xFF
                            if ((flags and 0x80) != 0 && pos + 14 <= 188) aPesPts = parsePesPtsMs(pkt, pos + 9)
                            val ds = pos + 9 + hdrLen
                            if (ds < 188) aPesBuf.write(pkt, ds, 188 - ds)
                        }
                    } else if (aPesPts >= 0L) {
                        aPesBuf.write(pkt, pos, 188 - pos)
                    }
                }

                val vDone = !wantVideo || (info.sps != null && info.pps != null && info.firstVideoPtsMs != Long.MAX_VALUE)
                val aDone = !wantAudio || (info.aacConfig != null && info.firstAudioPtsMs != Long.MAX_VALUE)
                if (vDone && aDone) break
            }
        }
        if (wantVideo) checkVideoProbe()
        if (wantAudio) checkAudioProbe()
        return info
    }

    // ── Pass 2: Pull-Based Streaming MPEG-TS Sample Reader (<2 MB RAM) ──

    private class TsSampleReader(
        tsFile: File,
        private val videoPid: Int,
        private val audioPid: Int
    ) {
        private val inp = BufferedInputStream(FileInputStream(tsFile), 128 * 1024)
        private val pkt = ByteArray(188)
        private val vPesBuf = ByteArrayOutputStream(65536)
        private var vPesPts = -1L
        private val aPesBuf = ByteArrayOutputStream(16384)
        private var aPesPts = -1L
        private val videoQueue = ArrayDeque<PesSample>()
        private val audioQueue = ArrayDeque<PesSample>()
        private var eof = false

        fun nextVideoSample(): PesSample? {
            while (videoQueue.isEmpty() && !eof) {
                readPacket()
            }
            return if (videoQueue.isNotEmpty()) videoQueue.removeFirst() else null
        }

        fun nextAudioSample(): PesSample? {
            while (audioQueue.isEmpty() && !eof) {
                readPacket()
            }
            return if (audioQueue.isNotEmpty()) audioQueue.removeFirst() else null
        }

        private fun flushVideo() {
            if (vPesBuf.size() <= 0 || vPesPts < 0L) { vPesBuf.reset(); return }
            val raw = vPesBuf.toByteArray()
            vPesBuf.reset()
            val (avcc, isKey) = convertAnnexBToAvcc(raw)
            if (avcc.isNotEmpty()) videoQueue.addLast(PesSample(vPesPts, avcc, isKey))
        }

        private fun flushAudio() {
            if (aPesBuf.size() <= 0 || aPesPts < 0L) { aPesBuf.reset(); return }
            val raw = aPesBuf.toByteArray()
            aPesBuf.reset()
            extractAdtsIntoQueue(raw, aPesPts, audioQueue)
        }

        private fun readPacket() {
            while (true) {
                var off = 0
                while (off < 188) {
                    val n = inp.read(pkt, off, 188 - off)
                    if (n <= 0) {
                        eof = true
                        if (videoPid > 0) flushVideo()
                        if (audioPid > 0) flushAudio()
                        return
                    }
                    off += n
                }
                if (pkt[0] != 0x47.toByte()) {
                    val syncIdx = (1 until 188).firstOrNull { pkt[it] == 0x47.toByte() } ?: continue
                    val rem = 188 - syncIdx
                    System.arraycopy(pkt, syncIdx, pkt, 0, rem)
                    var rOff = rem
                    while (rOff < 188) {
                        val n = inp.read(pkt, rOff, 188 - rOff)
                        if (n <= 0) {
                            eof = true
                            if (videoPid > 0) flushVideo()
                            if (audioPid > 0) flushAudio()
                            return
                        }
                        rOff += n
                    }
                }
                val pusi = (pkt[1].toInt() and 0x40) != 0
                val pid = ((pkt[1].toInt() and 0x1F) shl 8) or (pkt[2].toInt() and 0xFF)
                val afc = (pkt[3].toInt() ushr 4) and 0x03
                if (afc == 0 || afc == 2) continue
                var pos = 4
                if (afc == 3) {
                    pos = 5 + (pkt[4].toInt() and 0xFF)
                    if (pos >= 188) continue
                }

                if (pid == videoPid && videoPid > 0) {
                    if (pusi) {
                        flushVideo()
                        if (pos + 9 <= 188 && pkt[pos] == 0.toByte() && pkt[pos + 1] == 0.toByte() && pkt[pos + 2] == 1.toByte()) {
                            val flags = pkt[pos + 7].toInt() and 0xFF
                            val hdrLen = pkt[pos + 8].toInt() and 0xFF
                            if ((flags and 0x80) != 0 && pos + 14 <= 188) vPesPts = parsePesPtsMs(pkt, pos + 9)
                            val ds = pos + 9 + hdrLen
                            if (ds < 188) vPesBuf.write(pkt, ds, 188 - ds)
                        }
                        if (videoQueue.isNotEmpty()) return
                    } else if (vPesPts >= 0L) {
                        vPesBuf.write(pkt, pos, 188 - pos)
                    }
                } else if (pid == audioPid && audioPid > 0) {
                    if (pusi) {
                        flushAudio()
                        if (pos + 9 <= 188 && pkt[pos] == 0.toByte() && pkt[pos + 1] == 0.toByte() && pkt[pos + 2] == 1.toByte()) {
                            val flags = pkt[pos + 7].toInt() and 0xFF
                            val hdrLen = pkt[pos + 8].toInt() and 0xFF
                            if ((flags and 0x80) != 0 && pos + 14 <= 188) aPesPts = parsePesPtsMs(pkt, pos + 9)
                            val ds = pos + 9 + hdrLen
                            if (ds < 188) aPesBuf.write(pkt, ds, 188 - ds)
                        }
                        if (audioQueue.isNotEmpty()) return
                    } else if (aPesPts >= 0L) {
                        aPesBuf.write(pkt, pos, 188 - pos)
                    }
                }
            }
        }

        fun close() {
            runCatching { inp.close() }
        }
    }

    private fun parsePesPtsMs(pkt: ByteArray, off: Int): Long {
        val b0 = pkt[off].toLong() and 0xFF
        val b1 = pkt[off + 1].toLong() and 0xFF
        val b2 = pkt[off + 2].toLong() and 0xFF
        val b3 = pkt[off + 3].toLong() and 0xFF
        val b4 = pkt[off + 4].toLong() and 0xFF
        val pts90k = ((b0 and 0x0E) shl 29) or
            (b1 shl 22) or
            ((b2 and 0xFE) shl 14) or
            (b3 shl 7) or
            (b4 ushr 1)
        return pts90k / 90L
    }

    private fun extractSpsPps(raw: ByteArray, info: ProbeInfo) {
        var i = 0
        val n = raw.size
        while (i < n) {
            var scLen = 0
            while (i + 2 < n) {
                if (raw[i] == 0.toByte() && raw[i + 1] == 0.toByte()) {
                    if (raw[i + 2] == 1.toByte()) { scLen = 3; break }
                    if (i + 3 < n && raw[i + 2] == 0.toByte() && raw[i + 3] == 1.toByte()) { scLen = 4; break }
                }
                i++
            }
            if (scLen == 0) break
            val nalStart = i + scLen
            var next = nalStart
            while (next + 2 < n) {
                if (raw[next] == 0.toByte() && raw[next + 1] == 0.toByte() &&
                    (raw[next + 2] == 1.toByte() || (next + 3 < n && raw[next + 2] == 0.toByte() && raw[next + 3] == 1.toByte()))
                ) break
                next++
            }
            val nalEnd = if (next + 2 >= n) n else next
            if (nalEnd > nalStart) {
                val nalType = raw[nalStart].toInt() and 0x1F
                if (nalType == 7 && info.sps == null) info.sps = raw.copyOfRange(nalStart, nalEnd)
                else if (nalType == 8 && info.pps == null) info.pps = raw.copyOfRange(nalStart, nalEnd)
            }
            i = nalEnd
        }
    }

    private fun convertAnnexBToAvcc(raw: ByteArray): Pair<ByteArray, Boolean> {
        val out = ByteArrayOutputStream(raw.size)
        var isKey = false
        var i = 0
        val n = raw.size
        while (i < n) {
            var scLen = 0
            while (i + 2 < n) {
                if (raw[i] == 0.toByte() && raw[i + 1] == 0.toByte()) {
                    if (raw[i + 2] == 1.toByte()) { scLen = 3; break }
                    if (i + 3 < n && raw[i + 2] == 0.toByte() && raw[i + 3] == 1.toByte()) { scLen = 4; break }
                }
                i++
            }
            if (scLen == 0) break
            val nalStart = i + scLen
            var next = nalStart
            while (next + 2 < n) {
                if (raw[next] == 0.toByte() && raw[next + 1] == 0.toByte() &&
                    (raw[next + 2] == 1.toByte() || (next + 3 < n && raw[next + 2] == 0.toByte() && raw[next + 3] == 1.toByte()))
                ) break
                next++
            }
            val nalEnd = if (next + 2 >= n) n else next
            val nalLen = nalEnd - nalStart
            if (nalLen > 0) {
                val nalType = raw[nalStart].toInt() and 0x1F
                if (nalType == 5) isKey = true
                if (nalType == 9) { i = nalEnd; continue }
                out.write((nalLen ushr 24) and 0xFF)
                out.write((nalLen ushr 16) and 0xFF)
                out.write((nalLen ushr 8) and 0xFF)
                out.write(nalLen and 0xFF)
                out.write(raw, nalStart, nalLen)
            }
            i = nalEnd
        }
        return out.toByteArray() to isKey
    }

    private val AAC_SAMPLE_RATES = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
    private val CLUSTER_ID_BYTES = byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75)
    private val ASS_TIME_REGEX = Regex("""(\d+):(\d{2}):(\d{2})\.(\d{1,3})""")

    private fun extractAacConfig(raw: ByteArray, info: ProbeInfo) {
        val sampleRates = AAC_SAMPLE_RATES
        var off = 0
        while (off + 7 <= raw.size) {
            if ((raw[off].toInt() and 0xFF) != 0xFF || (raw[off + 1].toInt() and 0xF6) != 0xF0) {
                off++
                continue
            }
            val profile = ((raw[off + 2].toInt() ushr 6) and 0x03) + 1
            val srIdx = (raw[off + 2].toInt() ushr 2) and 0x0F
            val chCfg = ((raw[off + 2].toInt() and 0x01) shl 2) or ((raw[off + 3].toInt() ushr 6) and 0x03)
            if (srIdx in sampleRates.indices) {
                info.sampleRate = sampleRates[srIdx]
                info.channels = chCfg.coerceAtLeast(1)
                val b0 = ((profile shl 3) or (srIdx ushr 1)).toByte()
                val b1 = (((srIdx and 0x01) shl 7) or (chCfg shl 3)).toByte()
                info.aacConfig = byteArrayOf(b0, b1)
                return
            }
            off++
        }
    }

    private fun extractAdtsIntoQueue(raw: ByteArray, basePtsMs: Long, queue: ArrayDeque<PesSample>) {
        val sampleRates = AAC_SAMPLE_RATES
        var off = 0
        var frameIdx = 0
        while (off + 7 <= raw.size) {
            if ((raw[off].toInt() and 0xFF) != 0xFF || (raw[off + 1].toInt() and 0xF6) != 0xF0) {
                off++
                continue
            }
            val protectionAbsent = (raw[off + 1].toInt() and 0x01) != 0
            val srIdx = (raw[off + 2].toInt() ushr 2) and 0x0F
            val frameLen = ((raw[off + 3].toInt() and 0x03) shl 11) or
                ((raw[off + 4].toInt() and 0xFF) shl 3) or
                ((raw[off + 5].toInt() ushr 5) and 0x07)
            val hdrLen = if (protectionAbsent) 7 else 9
            if (frameLen <= hdrLen || off + frameLen > raw.size) break
            val sr = if (srIdx in sampleRates.indices) sampleRates[srIdx] else 48000
            val pts = basePtsMs + (frameIdx * 1024L * 1000L) / sr
            queue.addLast(PesSample(pts, raw.copyOfRange(off + hdrLen, off + frameLen), true))
            off += frameLen
            frameIdx++
        }
    }

    private fun buildAvcc(sps: ByteArray, pps: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0x01)
        out.write(if (sps.size > 1) sps[1].toInt() and 0xFF else 0x64)
        out.write(if (sps.size > 2) sps[2].toInt() and 0xFF else 0x00)
        out.write(if (sps.size > 3) sps[3].toInt() and 0xFF else 0x28)
        out.write(0xFF)
        out.write(0xE1)
        out.write((sps.size ushr 8) and 0xFF)
        out.write(sps.size and 0xFF)
        out.write(sps)
        out.write(0x01)
        out.write((pps.size ushr 8) and 0xFF)
        out.write(pps.size and 0xFF)
        out.write(pps)
        return out.toByteArray()
    }

    // ── Subtitle Parsers (Raw .ass + .vtt/.srt) ──

    private data class ParsedSubtitleTrack(
        val label: String,
        val codecId: String,
        val codecPrivate: ByteArray?,
        val cues: List<SubtitleCue>
    )

    private fun parseAssTrack(label: String, assText: String): ParsedSubtitleTrack? {
        val lines = assText.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val headerSb = StringBuilder()
        val cues = ArrayList<SubtitleCue>()
        var inEvents = false
        var readOrder = 0

        for (raw in lines) {
            val trimmed = raw.trim()
            if (trimmed.equals("[Events]", ignoreCase = true)) {
                inEvents = true
                headerSb.appendLine(raw)
                continue
            }
            if (inEvents && trimmed.startsWith("Dialogue:", ignoreCase = true)) {
                val body = trimmed.substringAfter(":").trimStart()
                val parts = body.split(",", limit = 10)
                if (parts.size >= 10) {
                    val startMs = parseAssMs(parts[1].trim())
                    val endMs = parseAssMs(parts[2].trim())
                    if (startMs != null && endMs != null && endMs > startMs) {
                        val mkvLine = "${readOrder++},${parts[0].trim()},${parts[3]},${parts[4]},${parts[5]},${parts[6]},${parts[7]},${parts[8]},${parts[9]}"
                        cues.add(SubtitleCue(startMs, endMs - startMs, mkvLine.toByteArray(Charsets.UTF_8)))
                    }
                }
            } else {
                headerSb.appendLine(raw)
            }
        }
        if (cues.isEmpty()) return null
        cues.sortBy { it.startMs }
        return ParsedSubtitleTrack(
            label = label,
            codecId = "S_TEXT/ASS",
            codecPrivate = headerSb.toString().toByteArray(Charsets.UTF_8),
            cues = cues
        )
    }

    private fun parseAssMs(ts: String): Long? {
        val m = ASS_TIME_REGEX.matchEntire(ts) ?: return null
        val h = m.groupValues[1].toLongOrNull() ?: return null
        val min = m.groupValues[2].toLongOrNull() ?: return null
        val sec = m.groupValues[3].toLongOrNull() ?: return null
        val frac = m.groupValues[4]
        val ms = when (frac.length) {
            1 -> (frac.toLongOrNull() ?: 0L) * 100L
            2 -> (frac.toLongOrNull() ?: 0L) * 10L
            else -> frac.take(3).toLongOrNull() ?: 0L
        }
        return ((h * 3600L + min * 60L + sec) * 1000L) + ms
    }

    private fun parseVttTrack(label: String, vttText: String): ParsedSubtitleTrack? {
        val lines = vttText.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val cues = ArrayList<SubtitleCue>()
        val timeRx = Regex("""(?:(\d{1,2}):)?(\d{2}):(\d{2})[.,](\d{3})\s*-->\s*(?:(\d{1,2}):)?(\d{2}):(\d{2})[.,](\d{3})""")
        var i = 0
        while (i < lines.size) {
            val m = timeRx.find(lines[i])
            if (m != null) {
                val sH = m.groupValues[1].toLongOrNull() ?: 0L
                val sM = m.groupValues[2].toLongOrNull() ?: 0L
                val sS = m.groupValues[3].toLongOrNull() ?: 0L
                val sMs = m.groupValues[4].toLongOrNull() ?: 0L
                val eH = m.groupValues[5].toLongOrNull() ?: 0L
                val eM = m.groupValues[6].toLongOrNull() ?: 0L
                val eS = m.groupValues[7].toLongOrNull() ?: 0L
                val eMs = m.groupValues[8].toLongOrNull() ?: 0L
                val startMs = ((sH * 3600 + sM * 60 + sS) * 1000) + sMs
                val endMs = ((eH * 3600 + eM * 60 + eS) * 1000) + eMs
                i++
                val textSb = StringBuilder()
                while (i < lines.size && lines[i].isNotBlank()) {
                    if (textSb.isNotEmpty()) textSb.append('\n')
                    textSb.append(lines[i])
                    i++
                }
                val clean = textSb.toString().trim()
                if (clean.isNotEmpty() && endMs > startMs) {
                    cues.add(SubtitleCue(startMs, endMs - startMs, clean.toByteArray(Charsets.UTF_8)))
                }
            } else {
                i++
            }
        }
        if (cues.isEmpty()) return null
        cues.sortBy { it.startMs }
        return ParsedSubtitleTrack(label, "S_TEXT/UTF8", null, cues)
    }

    // ── EBML / Matroska Binary Writers ──

    private fun buildEbmlHeader(): ByteArray {
        val body = ByteArrayOutputStream()
        body.write(encodeElement(0x4286, encodeUInt(1)))
        body.write(encodeElement(0x42F7, encodeUInt(1)))
        body.write(encodeElement(0x42F2, encodeUInt(4)))
        body.write(encodeElement(0x42F3, encodeUInt(8)))
        body.write(encodeElement(0x4282, "matroska".toByteArray(Charsets.US_ASCII)))
        body.write(encodeElement(0x4287, encodeUInt(4)))
        body.write(encodeElement(0x4285, encodeUInt(2)))
        return encodeElement(0x1A45DFA3, body.toByteArray())
    }

    private fun buildInfoElement(durationMs: Double): ByteArray {
        val body = ByteArrayOutputStream()
        body.write(encodeElement(0x2AD7B1, encodeUInt(1_000_000L)))
        val durBytes = ByteBuffer.allocate(8).putDouble(durationMs).array()
        body.write(encodeElement(0x4489, durBytes))
        body.write(encodeElement(0x4D80, "Re:anime X".toByteArray(Charsets.UTF_8)))
        body.write(encodeElement(0x5741, "Re:anime X MkvPacker".toByteArray(Charsets.UTF_8)))
        return encodeElement(0x1549A966, body.toByteArray())
    }

    private fun findDurationValueOffset(infoBytes: ByteArray): Int {
        for (i in 0 until infoBytes.size - 11) {
            if (infoBytes[i] == 0x44.toByte() && infoBytes[i + 1] == 0x89.toByte() && infoBytes[i + 2] == 0x88.toByte()) {
                return i + 3
            }
        }
        return -1
    }

    private fun buildTracksElement(
        avccPrivate: ByteArray,
        width: Int,
        height: Int,
        audioTracks: List<ProbedAudioTrack>,
        subTracks: List<ParsedSubtitleTrack>
    ): ByteArray {
        val tracks = ByteArrayOutputStream()

        val vTrack = ByteArrayOutputStream()
        vTrack.write(encodeElement(0xD7, encodeUInt(1)))
        vTrack.write(encodeElement(0x73C5, encodeUInt(1)))
        vTrack.write(encodeElement(0x83, encodeUInt(1)))
        vTrack.write(encodeElement(0x86, "V_MPEG4/ISO/AVC".toByteArray(Charsets.US_ASCII)))
        vTrack.write(encodeElement(0x63A2, avccPrivate))
        val vInfo = ByteArrayOutputStream()
        vInfo.write(encodeElement(0xB0, encodeUInt(width.toLong())))
        vInfo.write(encodeElement(0xBA, encodeUInt(height.toLong())))
        vTrack.write(encodeElement(0xE0, vInfo.toByteArray()))
        tracks.write(encodeElement(0xAE, vTrack.toByteArray()))

        var nextTrackNum = 2
        for (a in audioTracks) {
            val aTrack = ByteArrayOutputStream()
            aTrack.write(encodeElement(0xD7, encodeUInt(a.trackNum.toLong())))
            aTrack.write(encodeElement(0x73C5, encodeUInt(a.trackNum.toLong())))
            aTrack.write(encodeElement(0x83, encodeUInt(2)))
            aTrack.write(encodeElement(0x88, encodeUInt(if (a.isDefault) 1L else 0L)))
            aTrack.write(encodeElement(0x536E, a.label.toByteArray(Charsets.UTF_8)))
            if (a.langCode.isNotBlank()) {
                aTrack.write(encodeElement(0x22B59C, a.langCode.take(3).lowercase().toByteArray(Charsets.US_ASCII)))
            }
            aTrack.write(encodeElement(0x86, "A_AAC".toByteArray(Charsets.US_ASCII)))
            aTrack.write(encodeElement(0x63A2, a.aacConfig))
            val aInfo = ByteArrayOutputStream()
            aInfo.write(encodeElement(0xB5, ByteBuffer.allocate(4).putFloat(a.sampleRate.toFloat()).array()))
            aInfo.write(encodeElement(0x9F, encodeUInt(a.channels.toLong())))
            aTrack.write(encodeElement(0xE1, aInfo.toByteArray()))
            tracks.write(encodeElement(0xAE, aTrack.toByteArray()))
            nextTrackNum = maxOf(nextTrackNum, a.trackNum + 1)
        }

        subTracks.forEachIndexed { idx, sub ->
            val sTrack = ByteArrayOutputStream()
            val tNum = nextTrackNum + idx
            sTrack.write(encodeElement(0xD7, encodeUInt(tNum.toLong())))
            sTrack.write(encodeElement(0x73C5, encodeUInt(tNum.toLong())))
            sTrack.write(encodeElement(0x83, encodeUInt(0x11)))
            sTrack.write(encodeElement(0x88, encodeUInt(if (idx == 0) 1L else 0L)))
            sTrack.write(encodeElement(0x536E, sub.label.toByteArray(Charsets.UTF_8)))
            sTrack.write(encodeElement(0x86, sub.codecId.toByteArray(Charsets.US_ASCII)))
            if (sub.codecPrivate != null) sTrack.write(encodeElement(0x63A2, sub.codecPrivate))
            tracks.write(encodeElement(0xAE, sTrack.toByteArray()))
        }

        return encodeElement(0x1654AE6B, tracks.toByteArray())
    }

    private fun buildChaptersElement(chapters: List<ChapterInput>): ByteArray {
        val edition = ByteArrayOutputStream()
        edition.write(encodeElement(0x45BC, encodeUInt(1L)))
        chapters.forEachIndexed { idx, ch ->
            val atom = ByteArrayOutputStream()
            atom.write(encodeElement(0x73C4, encodeUInt((idx + 1).toLong())))
            atom.write(encodeElement(0x91, encodeUInt(ch.startMs.coerceAtLeast(0L) * 1_000_000L)))
            if (ch.endMs > ch.startMs) atom.write(encodeElement(0x92, encodeUInt(ch.endMs * 1_000_000L)))
            val disp = ByteArrayOutputStream()
            disp.write(encodeElement(0x85, ch.title.toByteArray(Charsets.UTF_8)))
            atom.write(encodeElement(0x80, disp.toByteArray()))
            edition.write(encodeElement(0xB6, atom.toByteArray()))
        }
        return encodeElement(0x1043A770, encodeElement(0x45B9, edition.toByteArray()))
    }

    private val MAX_SINGLE_ATTACHMENT_BYTES = 12L * 1024L * 1024L
    private val MAX_TOTAL_ATTACHMENTS_BYTES = 24L * 1024L * 1024L

    /**
     * Parses coded width and height from an H.264 Sequence Parameter Set (SPS) NALU,
     * applying frame cropping offsets and handling RBSP emulation-prevention bytes.
     * Accepts SPS with or without Annex-B start codes (`00 00 01` / `00 00 00 01`).
     */
    internal fun parseH264SpsDimensions(sps: ByteArray): Pair<Int, Int>? {
        if (sps.size < 5) return null
        var start = 0
        if (sps.size >= 4 && sps[0] == 0.toByte() && sps[1] == 0.toByte() && sps[2] == 0.toByte() && sps[3] == 1.toByte()) {
            start = 4
        } else if (sps.size >= 3 && sps[0] == 0.toByte() && sps[1] == 0.toByte() && sps[2] == 1.toByte()) {
            start = 3
        }
        if (start >= sps.size) return null
        val nalType = sps[start].toInt() and 0x1F
        if (nalType != 7) return null

        // Strip H.264 emulation-prevention bytes (0x00 0x00 0x03 -> 0x00 0x00)
        val rbsp = ByteArray(sps.size - start - 1)
        var rbspLen = 0
        var zeroCount = 0
        for (i in (start + 1) until sps.size) {
            val b = sps[i].toInt() and 0xFF
            if (zeroCount == 2 && b == 0x03) {
                zeroCount = 0
                continue
            }
            rbsp[rbspLen++] = b.toByte()
            zeroCount = if (b == 0) zeroCount + 1 else 0
        }
        if (rbspLen < 4) return null

        var bitPos = 0
        val totalBits = rbspLen * 8
        fun readBits(n: Int): Int? {
            if (n < 0 || bitPos + n > totalBits) return null
            var v = 0
            for (k in 0 until n) {
                val byteIdx = bitPos ushr 3
                val bitIdx = 7 - (bitPos and 7)
                v = (v shl 1) or ((rbsp[byteIdx].toInt() ushr bitIdx) and 1)
                bitPos++
            }
            return v
        }
        fun readUe(): Int? {
            var leadingZeros = 0
            while (true) {
                val bit = readBits(1) ?: return null
                if (bit == 1) break
                leadingZeros++
                if (leadingZeros > 30) return null
            }
            if (leadingZeros == 0) return 0
            val suffix = readBits(leadingZeros) ?: return null
            return ((1 shl leadingZeros) - 1) + suffix
        }
        fun readSe(): Int? {
            val codeNum = readUe() ?: return null
            val mag = (codeNum + 1) ushr 1
            return if ((codeNum and 1) == 1) mag else -mag
        }
        fun skipScalingList(sizeOfList: Int): Boolean {
            var lastScale = 8
            var nextScale = 8
            for (j in 0 until sizeOfList) {
                if (nextScale != 0) {
                    val delta = readSe() ?: return false
                    nextScale = (lastScale + delta + 256) % 256
                }
                lastScale = if (nextScale == 0) lastScale else nextScale
            }
            return true
        }

        val profileIdc = readBits(8) ?: return null
        if (readBits(8) == null) return null // constraint_set flags + reserved
        if (readBits(8) == null) return null // level_idc
        if (readUe() == null) return null    // seq_parameter_set_id

        var chromaFormatIdc = 1
        var separateColourPlaneFlag = 0
        if (profileIdc == 100 || profileIdc == 110 || profileIdc == 122 || profileIdc == 244 ||
            profileIdc == 44 || profileIdc == 83 || profileIdc == 86 || profileIdc == 118 ||
            profileIdc == 128 || profileIdc == 138 || profileIdc == 139 || profileIdc == 134 || profileIdc == 135
        ) {
            chromaFormatIdc = readUe() ?: return null
            if (chromaFormatIdc == 3) {
                separateColourPlaneFlag = readBits(1) ?: return null
            }
            if (readUe() == null) return null // bit_depth_luma_minus8
            if (readUe() == null) return null // bit_depth_chroma_minus8
            if (readBits(1) == null) return null // qpprime_y_zero_transform_bypass_flag
            val seqScalingMatrixPresent = readBits(1) ?: return null
            if (seqScalingMatrixPresent == 1) {
                val count = if (chromaFormatIdc != 3) 8 else 12
                for (i in 0 until count) {
                    val listPresent = readBits(1) ?: return null
                    if (listPresent == 1) {
                        if (!skipScalingList(if (i < 6) 16 else 64)) return null
                    }
                }
            }
        }

        if (readUe() == null) return null // log2_max_frame_num_minus4
        val picOrderCntType = readUe() ?: return null
        if (picOrderCntType == 0) {
            if (readUe() == null) return null // log2_max_pic_order_cnt_lsb_minus4
        } else if (picOrderCntType == 1) {
            if (readBits(1) == null) return null // delta_pic_order_always_zero_flag
            if (readSe() == null) return null    // offset_for_non_ref_pic
            if (readSe() == null) return null    // offset_for_top_to_bottom_field
            val numRefFramesInCycle = readUe() ?: return null
            if (numRefFramesInCycle > 256) return null
            for (i in 0 until numRefFramesInCycle) {
                if (readSe() == null) return null
            }
        }
        if (readUe() == null) return null    // max_num_ref_frames
        if (readBits(1) == null) return null // gaps_in_frame_num_value_allowed_flag

        val picWidthInMbsMinus1 = readUe() ?: return null
        val picHeightInMapUnitsMinus1 = readUe() ?: return null
        val frameMbsOnlyFlag = readBits(1) ?: return null
        if (frameMbsOnlyFlag == 0) {
            if (readBits(1) == null) return null // mb_adaptive_frame_field_flag
        }
        if (readBits(1) == null) return null // direct_8x8_inference_flag

        var cropLeft = 0
        var cropRight = 0
        var cropTop = 0
        var cropBottom = 0
        val frameCroppingFlag = readBits(1) ?: return null
        if (frameCroppingFlag == 1) {
            cropLeft = readUe() ?: return null
            cropRight = readUe() ?: return null
            cropTop = readUe() ?: return null
            cropBottom = readUe() ?: return null
        }

        val chromaArrayType = if (separateColourPlaneFlag == 0) chromaFormatIdc else 0
        val subWidthC = if (chromaFormatIdc == 1 || chromaFormatIdc == 2) 2 else 1
        val subHeightC = if (chromaFormatIdc == 1) 2 else 1
        val cropUnitX = if (chromaArrayType == 0) 1 else subWidthC
        val cropUnitY = if (chromaArrayType == 0) (2 - frameMbsOnlyFlag) else subHeightC * (2 - frameMbsOnlyFlag)

        val codedWidth = (picWidthInMbsMinus1 + 1) * 16
        val codedHeight = (2 - frameMbsOnlyFlag) * (picHeightInMapUnitsMinus1 + 1) * 16
        val width = codedWidth - (cropLeft + cropRight) * cropUnitX
        val height = codedHeight - (cropTop + cropBottom) * cropUnitY
        if (width !in 16..16384 || height !in 16..16384) return null
        return width to height
    }

    /**
     * Streams MKV font attachments directly to [out] using a fixed 64 KB buffer while enforcing
     * both per-file (12 MB) and aggregate (24 MB) size caps so large font packs never cause OOM.
     */
    private fun writeAttachmentsElement(out: java.io.OutputStream, attachments: List<AttachmentInput>) {
        data class PreparedAttachment(
            val file: File,
            val fileLen: Long,
            val nameElem: ByteArray,
            val mimeElem: ByteArray,
            val uidElem: ByteArray,
            val dataIdBytes: ByteArray,
            val dataSizeBytes: ByteArray,
            val attachedFileHeader: ByteArray
        )

        val prepared = ArrayList<PreparedAttachment>()
        var totalFontBytes = 0L
        var totalAttachmentsPayload = 0L
        var uidSeed = 901_001L
        val dataIdBytes = encodeId(0x465C)
        val attachedFileIdBytes = encodeId(0x61A7)

        for (att in attachments) {
            if (!att.file.exists() || !att.file.isFile) continue
            val fileLen = att.file.length()
            if (fileLen !in 1_024L..MAX_SINGLE_ATTACHMENT_BYTES) continue
            if (totalFontBytes + fileLen > MAX_TOTAL_ATTACHMENTS_BYTES) continue

            val nameElem = encodeElement(0x466E, att.fileName.toByteArray(Charsets.UTF_8))
            val mimeElem = encodeElement(0x4660, att.mimeType.toByteArray(Charsets.US_ASCII))
            val uidElem = encodeElement(0x46AE, encodeUInt(uidSeed++))
            val dataSizeBytes = encodeVintSize(fileLen)
            val afPayloadSize = nameElem.size.toLong() + mimeElem.size.toLong() +
                dataIdBytes.size.toLong() + dataSizeBytes.size.toLong() + fileLen +
                uidElem.size.toLong()
            val afSizeBytes = encodeVintSize(afPayloadSize)
            val afHeader = ByteArray(attachedFileIdBytes.size + afSizeBytes.size)
            System.arraycopy(attachedFileIdBytes, 0, afHeader, 0, attachedFileIdBytes.size)
            System.arraycopy(afSizeBytes, 0, afHeader, attachedFileIdBytes.size, afSizeBytes.size)

            prepared.add(
                PreparedAttachment(
                    file = att.file,
                    fileLen = fileLen,
                    nameElem = nameElem,
                    mimeElem = mimeElem,
                    uidElem = uidElem,
                    dataIdBytes = dataIdBytes,
                    dataSizeBytes = dataSizeBytes,
                    attachedFileHeader = afHeader
                )
            )
            totalFontBytes += fileLen
            totalAttachmentsPayload += afHeader.size.toLong() + afPayloadSize
        }

        if (prepared.isEmpty()) return
        out.write(encodeId(0x1941A469))
        out.write(encodeVintSize(totalAttachmentsPayload))
        val buf = ByteArray(64 * 1024)
        for (item in prepared) {
            out.write(item.attachedFileHeader)
            out.write(item.nameElem)
            out.write(item.mimeElem)
            out.write(item.dataIdBytes)
            out.write(item.dataSizeBytes)
            var remaining = item.fileLen
            FileInputStream(item.file).use { fis ->
                while (remaining > 0L) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val r = fis.read(buf, 0, toRead)
                    if (r <= 0) break
                    out.write(buf, 0, r)
                    remaining -= r
                }
            }
            if (remaining > 0L) {
                val zeros = ByteArray(minOf(buf.size.toLong(), remaining).toInt())
                while (remaining > 0L) {
                    val pad = minOf(zeros.size.toLong(), remaining).toInt()
                    out.write(zeros, 0, pad)
                    remaining -= pad
                }
            }
            out.write(item.uidElem)
        }
    }

    private fun buildCuesElement(cues: List<CuePoint>): ByteArray {
        val body = ByteArrayOutputStream()
        for (c in cues) {
            val pos = ByteArrayOutputStream()
            pos.write(encodeElement(0xF7, encodeUInt(1L)))
            pos.write(encodeElement(0xF1, encodeUInt(c.clusterRelPos)))
            val pt = ByteArrayOutputStream()
            pt.write(encodeElement(0xB3, encodeUInt(c.timeMs)))
            pt.write(encodeElement(0xB7, pos.toByteArray()))
            body.write(encodeElement(0xBB, pt.toByteArray()))
        }
        return encodeElement(0x1C53BB6B, body.toByteArray())
    }

    private fun writeSimpleBlock(out: ByteArrayOutputStream, trackNum: Int, relTimecode: Int, flags: Int, data: ByteArray) {
        val total = 4 + data.size
        out.write(0xA3)
        out.write(encodeVintSize(total.toLong()))
        out.write(0x80 or (trackNum and 0x7F))
        out.write((relTimecode ushr 8) and 0xFF)
        out.write(relTimecode and 0xFF)
        out.write(flags and 0xFF)
        out.write(data)
    }

    private fun writeBlockGroup(out: ByteArrayOutputStream, trackNum: Int, relTimecode: Int, durationMs: Long, data: ByteArray) {
        val grp = ByteArrayOutputStream(data.size + 24)
        val block = ByteArrayOutputStream(data.size + 4)
        block.write(0x80 or (trackNum and 0x7F))
        block.write((relTimecode ushr 8) and 0xFF)
        block.write(relTimecode and 0xFF)
        block.write(0x00)
        block.write(data)
        grp.write(encodeElement(0xA1, block.toByteArray()))
        grp.write(encodeElement(0x9B, encodeUInt(durationMs)))
        out.write(encodeElement(0xA0, grp.toByteArray()))
    }

    private fun encodeElement(id: Int, data: ByteArray): ByteArray {
        val idBytes = encodeId(id)
        val szBytes = encodeVintSize(data.size.toLong())
        val out = ByteArray(idBytes.size + szBytes.size + data.size)
        System.arraycopy(idBytes, 0, out, 0, idBytes.size)
        System.arraycopy(szBytes, 0, out, idBytes.size, szBytes.size)
        System.arraycopy(data, 0, out, idBytes.size + szBytes.size, data.size)
        return out
    }

    private fun encodeId(id: Int): ByteArray = when {
        id <= 0xFF -> byteArrayOf(id.toByte())
        id <= 0xFFFF -> byteArrayOf((id ushr 8).toByte(), id.toByte())
        id <= 0xFFFFFF -> byteArrayOf((id ushr 16).toByte(), (id ushr 8).toByte(), id.toByte())
        else -> byteArrayOf((id ushr 24).toByte(), (id ushr 16).toByte(), (id ushr 8).toByte(), id.toByte())
    }

    private fun encodeVintSize(size: Long): ByteArray = when {
        size < 0x7FL -> byteArrayOf((0x80L or size).toByte())
        size < 0x3FFFL -> byteArrayOf((0x40L or (size ushr 8)).toByte(), size.toByte())
        size < 0x1FFFFFL -> byteArrayOf((0x20L or (size ushr 16)).toByte(), (size ushr 8).toByte(), size.toByte())
        size < 0x0FFFFFFFL -> byteArrayOf((0x10L or (size ushr 24)).toByte(), (size ushr 16).toByte(), (size ushr 8).toByte(), size.toByte())
        else -> encode8ByteVint(size)
    }

    private fun encode8ByteVint(size: Long): ByteArray = byteArrayOf(
        0x01,
        (size ushr 48).toByte(),
        (size ushr 40).toByte(),
        (size ushr 32).toByte(),
        (size ushr 24).toByte(),
        (size ushr 16).toByte(),
        (size ushr 8).toByte(),
        size.toByte()
    )

    private fun encodeUInt(v: Long): ByteArray = when {
        v <= 0xFFL -> byteArrayOf(v.toByte())
        v <= 0xFFFFL -> byteArrayOf((v ushr 8).toByte(), v.toByte())
        v <= 0xFFFFFFL -> byteArrayOf((v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
        v <= 0xFFFFFFFFL -> byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
        else -> ByteBuffer.allocate(8).putLong(v).array()
    }
}
