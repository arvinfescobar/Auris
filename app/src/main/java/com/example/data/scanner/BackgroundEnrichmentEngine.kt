package com.example.data.scanner

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Process
import android.util.Log
import com.example.data.art.ArtworkExtractor
import com.example.data.art.ArtworkManager
import com.example.data.db.TrackDao
import com.example.data.model.AudioFormatType
import com.example.data.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileInputStream
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

/**
 * Bounded concurrent Stage C (Metadata Extraction) and Stage D (Artwork Thumbnail Processing).
 * Designed to avoid thread explosion, memory spikes, bitmap OOMs, and playback interruption.
 */
class BackgroundEnrichmentEngine(
    private val context: Context,
    private val trackDao: TrackDao,
    private val isPlaybackActive: () -> Boolean = { false }
) {

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun createMetadataDispatcher(maxWorkers: Int? = null) =
        Dispatchers.IO.limitedParallelism(
            (maxWorkers ?: (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4))
                .coerceIn(1, 6)
        )

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun createArtworkDispatcher() = Dispatchers.IO.limitedParallelism(2)

    data class EnrichmentTimings(
        val metadataProcessed: Int,
        val metadataMs: Long,
        val artworkProcessed: Int,
        val artworkMs: Long,
        val duplicatesRemoved: Int
    )

    suspend fun runStagesCAndD(
        initialProgress: HybridScanProgress,
        onProgress: (HybridScanProgress) -> Unit,
        metadataConcurrency: Int? = null,
        albumIdHintsByUri: Map<String, Long> = emptyMap()
    ): EnrichmentTimings {
        var progress = initialProgress

        // ---- STAGE C: Metadata Extraction ----
        val metaTotal = trackDao.getPendingMetadataCount()
        val metaStartMs = System.currentTimeMillis()
        var metaProcessedTotal = 0
        var dupRemovedTotal = 0

        if (metaTotal > 0) {
            progress = progress.copy(
                activeStage = ScanStage.METADATA,
                metadataStatus = StageStatus.RUNNING,
                metadataProcessed = 0,
                metadataTotal = metaTotal,
                currentDetail = "Extracting tags & audio stream info..."
            )
            onProgress(progress)

            // Pre-seed meaningful extracted metadata signatures to avoid post-tag duplicates across folders
            val knownSigs = Collections.synchronizedSet(HashSet<String>())
            trackDao.getTrackIndexEntries()
                .filter { it.metadataStatus == Track.METADATA_EXTRACTED }
                .forEach { entry ->
                    if (ScanPathNormalizer.isMeaningfulMetadataForDedup(
                            entry.title, entry.artist, entry.album, entry.durationMs
                        )
                    ) {
                        knownSigs.add(
                            ScanPathNormalizer.buildMetadataSignature(
                                entry.title, entry.artist, entry.album, entry.durationMs
                            )
                        )
                    }
                }

            val dispatcher = createMetadataDispatcher(metadataConcurrency)
            val processedCounter = AtomicInteger(0)

            while (true) {
                coroutineContext.ensureActive()
                val batch = trackDao.getTracksPendingMetadata(limit = METADATA_BATCH_SIZE)
                if (batch.isEmpty()) break

                if (isPlaybackActive()) {
                    delay(12)
                }

                val outcomes = coroutineScope {
                    batch.map { track ->
                        async(dispatcher) {
                            coroutineContext.ensureActive()
                            lowerBackgroundPrioritySafely()
                            if (isPlaybackActive()) delay(4)
                            extractMetadataOutcome(track)
                        }
                    }.awaitAll()
                }

                val toUpdate = ArrayList<Track>(batch.size)
                val toDeleteIds = ArrayList<Long>()

                for (outcome in outcomes) {
                    if (outcome is MetadataOutcome.Updated) {
                        val t = outcome.track
                        val meaningful = ScanPathNormalizer.isMeaningfulMetadataForDedup(
                            t.title, t.artist, t.album, t.durationMs
                        )
                        val sig = if (meaningful) {
                            ScanPathNormalizer.buildMetadataSignature(
                                t.title, t.artist, t.album, t.durationMs
                            )
                        } else null

                        if (sig != null && !knownSigs.add(sig)) {
                            // Duplicate audio metadata across distinct files -> drop duplicate DB row only
                            toDeleteIds.add(t.id)
                            dupRemovedTotal++
                        } else {
                            toUpdate.add(t)
                        }
                    }
                    val countNow = processedCounter.incrementAndGet()
                    metaProcessedTotal = countNow
                }

                if (toUpdate.isNotEmpty()) {
                    trackDao.updateTracksChunked(toUpdate)
                }
                if (toDeleteIds.isNotEmpty()) {
                    trackDao.deleteTracksByIdsChunked(toDeleteIds)
                }

                progress = progress.copy(
                    activeStage = ScanStage.METADATA,
                    metadataStatus = StageStatus.RUNNING,
                    metadataProcessed = metaProcessedTotal.coerceAtMost(metaTotal),
                    metadataTotal = metaTotal,
                    currentDetail = outcomes.lastOrNull()?.let {
                        when (it) {
                            is MetadataOutcome.Updated -> "${it.track.artist} — ${it.track.title}"
                        }
                    } ?: "Extracting tags..."
                )
                onProgress(progress)
            }
        }
        val metaDurationMs = System.currentTimeMillis() - metaStartMs
        progress = progress.copy(
            metadataStatus = if (metaTotal > 0) StageStatus.DONE else StageStatus.SKIPPED,
            metadataProcessed = metaTotal,
            metadataTotal = metaTotal
        )
        onProgress(progress)

        // ---- STAGE D: Artwork Thumbnail Processing ----
        val artTotal = trackDao.getPendingArtworkCount()
        val artStartMs = System.currentTimeMillis()
        var artProcessedTotal = 0

        if (artTotal > 0) {
            progress = progress.copy(
                activeStage = ScanStage.ARTWORK,
                artworkStatus = StageStatus.RUNNING,
                artworkProcessed = 0,
                artworkTotal = artTotal,
                currentDetail = "Generating artwork thumbnails..."
            )
            onProgress(progress)

            val artworkDispatcher = createArtworkDispatcher()
            val albumThumbCache = ConcurrentHashMap<String, String>()
            val sharedAlbumThumbCache = ConcurrentHashMap<String, String>()
            val artCounter = AtomicInteger(0)

            while (true) {
                coroutineContext.ensureActive()
                val batch = trackDao.getTracksPendingArtwork(limit = ARTWORK_BATCH_SIZE)
                if (batch.isEmpty()) break

                if (isPlaybackActive()) {
                    delay(16)
                }

                val updatedBatch = coroutineScope {
                    batch.map { track ->
                        async(artworkDispatcher) {
                            coroutineContext.ensureActive()
                            lowerBackgroundPrioritySafely()
                            if (isPlaybackActive()) delay(6)
                            processArtworkForTrack(
                                track = track,
                                albumThumbCache = albumThumbCache,
                                sharedAlbumThumbCache = sharedAlbumThumbCache,
                                albumIdHint = albumIdHintsByUri[track.uri]
                            )
                        }
                    }.awaitAll()
                }

                trackDao.updateTracksChunked(updatedBatch)
                artProcessedTotal = artCounter.addAndGet(updatedBatch.size)

                progress = progress.copy(
                    activeStage = ScanStage.ARTWORK,
                    artworkStatus = StageStatus.RUNNING,
                    artworkProcessed = artProcessedTotal.coerceAtMost(artTotal),
                    artworkTotal = artTotal,
                    currentDetail = updatedBatch.lastOrNull()?.album?.takeIf { it.isNotBlank() }
                        ?: "Artwork thumbnails"
                )
                onProgress(progress)
            }

            // Backfill any tracks in the same album that were processed before a sibling yielded valid artwork
            propagateAlbumArtworkToMissedTracks(sharedAlbumThumbCache)
        }

        val artDurationMs = System.currentTimeMillis() - artStartMs
        progress = progress.copy(
            isScanning = false,
            isBackgroundEnriching = false,
            isFullyComplete = true,
            activeStage = ScanStage.COMPLETED,
            artworkStatus = if (artTotal > 0) StageStatus.DONE else StageStatus.SKIPPED,
            artworkProcessed = artTotal,
            artworkTotal = artTotal,
            currentDetail = "Completed"
        )
        onProgress(progress)

        return EnrichmentTimings(
            metadataProcessed = metaProcessedTotal,
            metadataMs = metaDurationMs,
            artworkProcessed = artProcessedTotal,
            artworkMs = artDurationMs,
            duplicatesRemoved = dupRemovedTotal
        )
    }

    private sealed class MetadataOutcome {
        data class Updated(val track: Track) : MetadataOutcome()
    }

    private fun extractMetadataOutcome(track: Track): MetadataOutcome {
        val filePath = track.filePath
        val uri = track.uri

        val formatType = AudioFormatType.fromFileName(filePath.ifEmpty { uri }.ifEmpty { track.title })
        var resolvedFormat = if (track.format.isNotBlank() && track.format != "Audio") track.format else formatType.displayName
        val isExplicitAlac = formatType == AudioFormatType.ALAC ||
            ((formatType == AudioFormatType.M4A || filePath.lowercase().endsWith(".m4a")) &&
                ScanPathNormalizer.isAlacContainerFile(filePath, uri, context.contentResolver))
        if (isExplicitAlac) {
            resolvedFormat = AudioFormatType.ALAC.displayName
        }

        var title = track.title
        var artist = track.artist
        var album = track.album
        var albumArtist = track.albumArtist
        var composer = track.composer
        var genre = track.genre
        var trackNumber = track.trackNumber
        var discNumber = track.discNumber
        var year = track.year
        var finalDuration = track.durationMs
        var sampleRate = track.sampleRate
        var bitDepth = track.bitDepth
        var channels = track.channels
        var bitrate = track.bitrateKbps
        var lyricsRaw = track.lyricsRaw
        var replayGainTrackDb = track.replayGainTrackDb
        var replayGainTrackPeak = track.replayGainTrackPeak

        val hasLocalFile = filePath.isNotEmpty() && !filePath.startsWith("content://") && File(filePath).let { it.exists() && it.canRead() }
        val hasContentUri = uri.startsWith("content://") || uri.startsWith("file://")

        var extractionSucceeded = false

        if (hasLocalFile || hasContentUri) {
            val mmr = MediaMetadataRetriever()
            try {
                var dataSourceSet = false
                if (hasLocalFile) {
                    try {
                        mmr.setDataSource(filePath)
                        dataSourceSet = true
                    } catch (_: Exception) {}
                }
                if (!dataSourceSet && hasContentUri) {
                    try {
                        mmr.setDataSource(context, Uri.parse(uri))
                        dataSourceSet = true
                    } catch (_: Exception) {}
                }

                if (dataSourceSet) {
                    extractionSucceeded = true

                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()
                        ?.takeIf { it.isNotBlank() }?.let { title = it }

                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()
                        ?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                        ?.let { artist = it }

                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()
                        ?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                        ?.let { album = it }

                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim()
                        ?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                        ?.let { albumArtist = it }

                    // Never assign incorrect default composers or genres
                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER)?.trim()
                        ?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) && !it.equals("<unknown>", ignoreCase = true) }
                        ?.let { composer = it }

                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)?.trim()
                        ?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) && !it.equals("<unknown>", ignoreCase = true) }
                        ?.let { genre = it }

                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                        ?.split("/")?.firstOrNull()?.trim()?.toIntOrNull()
                        ?.takeIf { it > 0 }?.let { trackNumber = it }

                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)
                        ?.split("/")?.firstOrNull()?.trim()?.toIntOrNull()
                        ?.takeIf { it > 0 }?.let { discNumber = it }

                    (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                        ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE))
                        ?.trim()?.take(4)?.takeIf { it.isNotBlank() && it != "0" }
                        ?.let { year = it }

                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                        ?.takeIf { it > 0L }?.let { finalDuration = it }

                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()
                        ?.takeIf { it > 0 }?.let { bitrate = it / 1000 }

                    var sr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()
                    } else null
                    var bd = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull()
                    } else null
                    if (sr != null && sr > 0) sampleRate = sr
                    if (bd != null && bd > 0) bitDepth = bd

                    val skipMediaExtractor = formatType == AudioFormatType.DSF || formatType == AudioFormatType.DFF
                    if (!skipMediaExtractor && (sr == null || bd == null)) {
                        val extractor = MediaExtractor()
                        try {
                            var extOpened = false
                            if (hasLocalFile) {
                                try {
                                    extractor.setDataSource(filePath)
                                    extOpened = true
                                } catch (_: Exception) {}
                            }
                            if (!extOpened && hasContentUri) {
                                try {
                                    extractor.setDataSource(context, Uri.parse(uri), null)
                                    extOpened = true
                                } catch (_: Exception) {}
                            }
                            if (extOpened) {
                                for (i in 0 until extractor.trackCount) {
                                    val fmt = extractor.getTrackFormat(i)
                                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                                    if (mime.startsWith("audio/")) {
                                        if (sr == null && fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                            sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                            if (sr != null && sr > 0) sampleRate = sr
                                        }
                                        if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                            channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                                        }
                                        if (bd == null && fmt.containsKey("bits-per-sample")) {
                                            bd = fmt.getInteger("bits-per-sample")
                                            if (bd != null && bd > 0) bitDepth = bd
                                        }
                                        break
                                    }
                                }
                            }
                        } catch (_: Exception) {
                        } finally {
                            try { extractor.release() } catch (_: Exception) {}
                        }
                    }

                    if (lyricsRaw.isNullOrBlank()) {
                        lyricsRaw = extractLyricsForTrack(context, track)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.w(TAG, "Metadata extraction failed for $filePath: ${e.message}")
            } finally {
                try { mmr.release() } catch (_: Exception) {}
            }
        }

        // Native AIFF / AIFC header + ID3/IFF metadata fallback (handles files Android MMR/MediaExtractor miss)
        if (formatType == AudioFormatType.AIFF && (hasLocalFile || hasContentUri)) {
            val aiffMeta = extractNativeAiffMetadata(filePath, uri)
            if (aiffMeta != null) {
                extractionSucceeded = true
                sampleRate = aiffMeta.sampleRate
                bitDepth = aiffMeta.bitDepth
                channels = aiffMeta.channels
                if (aiffMeta.durationMs > 0L) finalDuration = aiffMeta.durationMs
                if (aiffMeta.bitrateKbps > 0) bitrate = aiffMeta.bitrateKbps
                resolvedFormat = AudioFormatType.AIFF.displayName
                aiffMeta.title?.let { if (title.isBlank() || title.equals("Unknown Track", true) || title == track.title) title = it }
                aiffMeta.artist?.let { if (artist.isBlank() || artist.equals("Unknown Artist", true)) artist = it }
                aiffMeta.album?.let { if (album.isBlank() || album.equals("Unknown Album", true)) album = it }
            }
        }

        // Native ALAC container atom inspection (sampleRate, exact 16/20/24/32 bitDepth, channels, duration, ilst tags)
        if ((isExplicitAlac || resolvedFormat == AudioFormatType.ALAC.displayName) && (hasLocalFile || hasContentUri)) {
            val alacMeta = extractNativeAlacMetadata(filePath, uri)
            if (alacMeta != null) {
                extractionSucceeded = true
                sampleRate = alacMeta.sampleRate
                bitDepth = alacMeta.bitDepth
                channels = alacMeta.channels
                if (alacMeta.durationMs > 0L) finalDuration = alacMeta.durationMs
                if (alacMeta.bitrateKbps > 0) bitrate = alacMeta.bitrateKbps
                resolvedFormat = AudioFormatType.ALAC.displayName
            }
        }

        // Native FLAC container inspection (exact bit depth 16/24/32, high-rate up to 768kHz, Vorbis comments)
        if (formatType == AudioFormatType.FLAC && (hasLocalFile || hasContentUri)) {
            val flacMeta = extractNativeFlacMetadata(filePath, uri)
            if (flacMeta != null) {
                extractionSucceeded = true
                sampleRate = flacMeta.sampleRate
                bitDepth = flacMeta.bitDepth
                channels = flacMeta.channels
                if (flacMeta.durationMs > 0L) finalDuration = flacMeta.durationMs
                if (flacMeta.bitrateKbps > 0) bitrate = flacMeta.bitrateKbps
                resolvedFormat = AudioFormatType.FLAC.displayName
                flacMeta.title?.let { if (title.isBlank() || title.equals("Unknown Track", true) || title == track.title) title = it }
                flacMeta.artist?.let { if (artist.isBlank() || artist.equals("Unknown Artist", true)) artist = it }
                flacMeta.album?.let { if (album.isBlank() || album.equals("Unknown Album", true)) album = it }
                flacMeta.albumArtist?.let { if (albumArtist.isNullOrBlank()) albumArtist = it }
                flacMeta.composer?.let { if (composer.isNullOrBlank()) composer = it }
                flacMeta.genre?.let { if (genre.isNullOrBlank()) genre = it }
                flacMeta.trackNumber?.let { if (trackNumber <= 0) trackNumber = it }
                flacMeta.discNumber?.let { if (discNumber <= 0) discNumber = it }
                flacMeta.year?.let { if (year.isNullOrBlank()) year = it }
            }
        }

        // Native DSD (.dsf / .dff) container & trailing/chunk ID3v2 inspection
        if ((formatType == AudioFormatType.DSF || formatType == AudioFormatType.DFF) && (hasLocalFile || hasContentUri)) {
            val dsdMeta = extractNativeDsdMetadata(filePath, uri, formatType == AudioFormatType.DFF)
            if (dsdMeta != null) {
                extractionSucceeded = true
                sampleRate = dsdMeta.sampleRate
                bitDepth = 1
                channels = dsdMeta.channels
                if (dsdMeta.durationMs > 0L) finalDuration = dsdMeta.durationMs
                if (dsdMeta.bitrateKbps > 0) bitrate = dsdMeta.bitrateKbps
                resolvedFormat = formatType.displayName
                dsdMeta.title?.let { if (title.isBlank() || title.equals("Unknown Track", true) || title == track.title) title = it }
                dsdMeta.artist?.let { if (artist.isBlank() || artist.equals("Unknown Artist", true)) artist = it }
                dsdMeta.album?.let { if (album.isBlank() || album.equals("Unknown Album", true)) album = it }
                dsdMeta.albumArtist?.let { if (albumArtist.isNullOrBlank()) albumArtist = it }
                dsdMeta.composer?.let { if (composer.isNullOrBlank()) composer = it }
                dsdMeta.genre?.let { if (genre.isNullOrBlank()) genre = it }
                dsdMeta.trackNumber?.let { if (trackNumber <= 0) trackNumber = it }
                dsdMeta.discNumber?.let { if (discNumber <= 0) discNumber = it }
                dsdMeta.year?.let { if (year.isNullOrBlank()) year = it }
            }
        }

        if (lyricsRaw.isNullOrBlank() && (hasLocalFile || hasContentUri)) {
            lyricsRaw = extractLyricsForTrack(context, track)
        }
        if (lyricsRaw.isNullOrBlank() && hasLocalFile) {
            lyricsRaw = findSidecarLyrics(filePath)
        }
        if (replayGainTrackDb == null && replayGainTrackPeak == null && (hasLocalFile || hasContentUri)) {
            val rgPair = extractReplayGainForTrack(context, track)
            replayGainTrackDb = rgPair.first
            replayGainTrackPeak = rgPair.second
        }

        val resolvedBitDepth = if (bitDepth > 0) bitDepth else formatType.defaultBitDepth
        val isHiRes = sampleRate >= 88200 || resolvedBitDepth >= 24 || formatType == AudioFormatType.DSF || formatType == AudioFormatType.DFF
        val embeddedDr = com.example.audio.analysis.DynamicRangeAnalyzer.extractEmbeddedDynamicRange(context, track)
        val preservedScore = embeddedDr.score ?: track.dynamicRangeScore
        val preservedSource = when {
            embeddedDr.score != null -> embeddedDr.source.name
            track.dynamicRangeScore != null -> track.resolvedDynamicRangeSource.name
            else -> com.example.data.model.DynamicRangeSource.UNAVAILABLE.name
        }
        val preservedDrStatus = when {
            embeddedDr.score != null || track.dynamicRangeScore != null -> Track.DR_RESOLVED
            else -> Track.DR_PENDING
        }

        return MetadataOutcome.Updated(
            track.copy(
                title = title,
                artist = artist,
                album = album,
                albumArtist = albumArtist,
                composer = composer,
                genre = genre,
                trackNumber = trackNumber,
                discNumber = discNumber,
                year = year,
                durationMs = finalDuration.coerceAtLeast(1000L),
                sampleRate = sampleRate,
                bitDepth = resolvedBitDepth,
                channels = channels,
                bitrateKbps = bitrate,
                format = resolvedFormat,
                isHiRes = isHiRes,
                dynamicRangeScore = preservedScore,
                dynamicRangeSource = preservedSource,
                dynamicRangeStatus = preservedDrStatus,
                lyricsRaw = lyricsRaw,
                replayGainTrackDb = replayGainTrackDb,
                replayGainTrackPeak = replayGainTrackPeak,
                metadataStatus = if (extractionSucceeded) Track.METADATA_EXTRACTED else Track.METADATA_FAILED
            )
        )
    }

    private data class NativeContainerMetadata(
        val sampleRate: Int,
        val bitDepth: Int,
        val channels: Int,
        val durationMs: Long,
        val bitrateKbps: Int,
        val title: String? = null,
        val artist: String? = null,
        val album: String? = null,
        val albumArtist: String? = null,
        val composer: String? = null,
        val genre: String? = null,
        val trackNumber: Int? = null,
        val discNumber: Int? = null,
        val year: String? = null
    )

    private fun extractNativeAiffMetadata(filePath: String, uri: String): NativeContainerMetadata? {
        return try {
            val bytes = readHeaderBytesUpTo(filePath, uri, 512 * 1024) ?: return null
            val hdr = com.example.audio.decoder.DirectAiffPcmReader.parseHeaderFromBytes(bytes) ?: return null
            var tagTitle: String? = null
            var tagArtist: String? = null
            val totalDurationMs = (hdr.durationUs / 1000L).coerceAtLeast(1000L)
            val kbps = ((hdr.sampleRate.toLong() * hdr.channelCount * hdr.bitsPerSample) / 1000L).toInt().coerceAtLeast(1)

            // Parse optional IFF text chunks (NAME / AUTH)
            var pos = 12
            while (pos + 8 <= bytes.size) {
                val id = String(bytes, pos, 4, Charsets.ISO_8859_1)
                val len = java.nio.ByteBuffer.wrap(bytes, pos + 4, 4).order(java.nio.ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                val start = pos + 8
                if ((id == "NAME" || id == "AUTH") && len in 1..4096 && start + len <= bytes.size) {
                    val txt = decodeTextWithBomDetection(bytes.copyOfRange(start, (start + len).toInt())).trim()
                    if (txt.isNotBlank()) {
                        if (id == "NAME") tagTitle = txt else tagArtist = txt
                    }
                }
                val next = start + (len + (len and 1L))
                if (next <= pos || next > bytes.size.toLong()) break
                pos = next.toInt()
            }

            NativeContainerMetadata(
                sampleRate = hdr.sampleRate,
                bitDepth = hdr.bitsPerSample,
                channels = hdr.channelCount,
                durationMs = totalDurationMs,
                bitrateKbps = kbps,
                title = tagTitle,
                artist = tagArtist
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun extractNativeAlacMetadata(filePath: String, uri: String): NativeContainerMetadata? {
        return try {
            val fromChannel = withSeekableChannel(filePath, uri) { ch, len ->
                if (len >= 32L) parseAlacMp4MetadataFromChannel(ch, 0L, len) else null
            }
            if (fromChannel != null) return fromChannel
            val bytes = readHeaderBytesUpTo(filePath, uri, 256 * 1024) ?: return null
            parseAlacConfigFromBytes(bytes, 0L)
        } catch (_: Exception) {
            null
        }
    }

    private fun extractNativeFlacMetadata(filePath: String, uri: String): NativeContainerMetadata? {
        return try {
            withSeekableChannel(filePath, uri) { ch, len ->
                if (len < 42L) return@withSeekableChannel null
                ch.position(0L)
                val magic = readChannelBytes(ch, 4)
                if (magic.size < 4 || String(magic, Charsets.ISO_8859_1) != "fLaC") return@withSeekableChannel null

                var sr = 0
                var chCount = 2
                var bps = 16
                var durationMs = 0L
                var title: String? = null
                var artist: String? = null
                var album: String? = null
                var albumArtist: String? = null
                var composer: String? = null
                var genre: String? = null
                var trackNum: Int? = null
                var discNum: Int? = null
                var year: String? = null

                while (ch.position() + 4L <= len) {
                    val hdr = readChannelBytes(ch, 4)
                    if (hdr.size < 4) break
                    val b0 = hdr[0].toInt() and 0xFF
                    val isLast = (b0 and 0x80) != 0
                    val blockType = b0 and 0x7F
                    val blockLen = ((hdr[1].toInt() and 0xFF) shl 16) or
                        ((hdr[2].toInt() and 0xFF) shl 8) or
                        (hdr[3].toInt() and 0xFF)
                    val nextPos = ch.position() + blockLen.toLong()
                    if (blockLen < 0 || nextPos > len) break

                    if (blockType == 0 && blockLen >= 34) {
                        val si = readChannelBytes(ch, 34)
                        if (si.size >= 18) {
                            sr = ((si[10].toInt() and 0xFF) shl 12) or
                                ((si[11].toInt() and 0xFF) shl 4) or
                                ((si[12].toInt() and 0xF0) ushr 4)
                            chCount = ((si[12].toInt() and 0x0E) ushr 1) + 1
                            bps = (((si[12].toInt() and 0x01) shl 4) or ((si[13].toInt() and 0xF0) ushr 4)) + 1
                            val totalSamples = ((si[13].toLong() and 0x0FL) shl 32) or
                                ((si[14].toLong() and 0xFFL) shl 24) or
                                ((si[15].toLong() and 0xFFL) shl 16) or
                                ((si[16].toLong() and 0xFFL) shl 8) or
                                (si[17].toLong() and 0xFFL)
                            if (sr > 0 && totalSamples > 0L) {
                                durationMs = (totalSamples * 1000L) / sr.toLong()
                            }
                        }
                    } else if (blockType == 4 && blockLen in 8..(4 * 1024 * 1024)) {
                        val vc = readChannelBytes(ch, blockLen)
                        val buf = java.nio.ByteBuffer.wrap(vc).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                        val vLen = buf.int
                        if (vLen >= 0 && vLen <= buf.remaining()) {
                            buf.position(buf.position() + vLen)
                            if (buf.remaining() >= 4) {
                                val count = buf.int.coerceAtMost(4096)
                                for (i in 0 until count) {
                                    if (buf.remaining() < 4) break
                                    val itemLen = buf.int
                                    if (itemLen <= 0 || itemLen > buf.remaining()) break
                                    val itemBytes = ByteArray(itemLen)
                                    buf.get(itemBytes)
                                    val entry = String(itemBytes, Charsets.UTF_8)
                                    val eq = entry.indexOf('=')
                                    if (eq > 0) {
                                        val key = entry.substring(0, eq).uppercase()
                                        val value = entry.substring(eq + 1).removePrefix("\uFEFF").trim()
                                        if (value.isNotEmpty()) {
                                            when (key) {
                                                "TITLE" -> if (title == null) title = value
                                                "ARTIST" -> if (artist == null) artist = value
                                                "ALBUM" -> if (album == null) album = value
                                                "ALBUMARTIST", "ALBUM ARTIST" -> if (albumArtist == null) albumArtist = value
                                                "COMPOSER" -> if (composer == null) composer = value
                                                "GENRE" -> if (genre == null) genre = value
                                                "TRACKNUMBER", "TRACK" -> if (trackNum == null) trackNum = value.split('/').firstOrNull()?.trim()?.toIntOrNull()
                                                "DISCNUMBER", "DISC" -> if (discNum == null) discNum = value.split('/').firstOrNull()?.trim()?.toIntOrNull()
                                                "DATE", "YEAR" -> if (year == null) year = value.take(4).takeIf { it.isNotBlank() && it != "0" }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    ch.position(nextPos)
                    if (isLast) break
                }

                if (sr <= 0) return@withSeekableChannel null
                val kbps = if (durationMs > 0L) ((len * 8L) / durationMs).toInt().coerceAtLeast(1) else 0
                NativeContainerMetadata(
                    sampleRate = sr,
                    bitDepth = bps,
                    channels = chCount.coerceIn(1, 8),
                    durationMs = durationMs,
                    bitrateKbps = kbps,
                    title = title,
                    artist = artist,
                    album = album,
                    albumArtist = albumArtist,
                    composer = composer,
                    genre = genre,
                    trackNumber = trackNum,
                    discNumber = discNum,
                    year = year
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractNativeDsdMetadata(
        filePath: String,
        uri: String,
        preferDffHint: Boolean
    ): NativeContainerMetadata? {
        return try {
            withSeekableChannel(filePath, uri) { ch, fileLength ->
                if (fileLength < 32L) return@withSeekableChannel null
                ch.position(0L)
                val head = readChannelBytes(ch, 16)
                if (head.size < 16) return@withSeekableChannel null
                val magic4 = String(head, 0, 4, Charsets.ISO_8859_1)
                if (magic4 == "DSD " || (!preferDffHint && magic4 != "FRM8")) {
                    return@withSeekableChannel parseDsfMetadataFromChannel(ch, fileLength)
                }
                if (magic4 == "FRM8" && String(head, 8, 4, Charsets.ISO_8859_1) == "DSD ") {
                    return@withSeekableChannel parseDffMetadataFromChannel(ch, fileLength)
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseDsfMetadataFromChannel(
        ch: java.nio.channels.FileChannel,
        fileLength: Long
    ): NativeContainerMetadata? {
        if (fileLength < 80L) return null
        ch.position(0L)
        val header = readChannelBytes(ch, 80)
        if (header.size < 80 || String(header, 0, 4, Charsets.ISO_8859_1) != "DSD ") return null
        val bb = java.nio.ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val metadataOffset = bb.getLong(20)
        if (String(header, 28, 4, Charsets.ISO_8859_1) != "fmt ") return null
        val chNum = bb.getInt(52).coerceIn(1, 8)
        val sr = bb.getInt(56)
        val sampleCount = bb.getLong(64)
        if (sr <= 0) return null
        val durationMs = if (sampleCount > 0L) (sampleCount * 1000L) / sr.toLong() else 0L
        val kbps = ((sr.toLong() * chNum) / 1000L).toInt().coerceAtLeast(1)

        var id3Meta: Map<String, String> = emptyMap()
        if (metadataOffset > 28L && metadataOffset + 10L <= fileLength) {
            ch.position(metadataOffset)
            val id3Hdr = readChannelBytes(ch, 10)
            if (id3Hdr.size == 10 && String(id3Hdr, 0, 3, Charsets.ISO_8859_1) == "ID3") {
                val majorVer = id3Hdr[3].toInt() and 0xFF
                val flags = id3Hdr[5].toInt() and 0xFF
                val tagSize = ((id3Hdr[6].toInt() and 0x7F) shl 21) or
                    ((id3Hdr[7].toInt() and 0x7F) shl 14) or
                    ((id3Hdr[8].toInt() and 0x7F) shl 7) or
                    (id3Hdr[9].toInt() and 0x7F)
                val toRead = minOf(tagSize.toLong(), minOf(fileLength - metadataOffset - 10L, MAX_TAG_SCAN_BYTES.toLong())).toInt()
                if (toRead > 0) {
                    val body = readChannelBytes(ch, toRead)
                    id3Meta = parseId3v2TextFieldsFromTagBody(
                        rawBody = body,
                        majorVer = majorVer,
                        unsync = (flags and 0x80) != 0,
                        hasExtendedHeader = (flags and 0x40) != 0
                    )
                }
            }
        }

        return NativeContainerMetadata(
            sampleRate = sr,
            bitDepth = 1,
            channels = chNum,
            durationMs = durationMs,
            bitrateKbps = kbps,
            title = id3Meta["TIT2"],
            artist = id3Meta["TPE1"],
            album = id3Meta["TALB"],
            albumArtist = id3Meta["TPE2"],
            composer = id3Meta["TCOM"],
            genre = id3Meta["TCON"],
            trackNumber = id3Meta["TRCK"]?.split('/')?.firstOrNull()?.trim()?.toIntOrNull(),
            discNumber = id3Meta["TPOS"]?.split('/')?.firstOrNull()?.trim()?.toIntOrNull(),
            year = (id3Meta["TDRC"] ?: id3Meta["TYER"])?.take(4)?.takeIf { it.isNotBlank() && it != "0" }
        )
    }

    private fun parseDffMetadataFromChannel(
        ch: java.nio.channels.FileChannel,
        fileLength: Long
    ): NativeContainerMetadata? {
        var sr = 0
        var chCount = 2
        var dsdDataBytes = 0L
        var title: String? = null
        var artist: String? = null
        var id3Meta: Map<String, String> = emptyMap()

        var pos = 16L
        val chunkHdr = java.nio.ByteBuffer.allocate(12).order(java.nio.ByteOrder.BIG_ENDIAN)
        while (pos + 12L <= fileLength) {
            ch.position(pos)
            chunkHdr.clear()
            var cr = 0
            while (cr < 12) {
                val n = ch.read(chunkHdr)
                if (n <= 0) break
                cr += n
            }
            if (cr < 12) break
            chunkHdr.flip()
            val cIdBytes = ByteArray(4)
            chunkHdr.get(cIdBytes)
            val chunkId = String(cIdBytes, Charsets.ISO_8859_1)
            val chunkLen = chunkHdr.long
            val chunkStart = pos + 12L
            if (chunkLen < 0L || chunkStart + chunkLen > fileLength) break

            when (chunkId) {
                "PROP" -> {
                    val propBuf = readChannelBytes(ch, minOf(chunkLen, 4096L).toInt())
                    if (propBuf.size >= 4 && String(propBuf, 0, 4, Charsets.ISO_8859_1) == "SND ") {
                        var sub = 4
                        while (sub + 12 <= propBuf.size) {
                            val subId = String(propBuf, sub, 4, Charsets.ISO_8859_1)
                            val subLen = java.nio.ByteBuffer.wrap(propBuf, sub + 4, 8).order(java.nio.ByteOrder.BIG_ENDIAN).long
                            val subStart = sub + 12
                            if (subLen < 0L || subStart + subLen > propBuf.size) break
                            if (subId == "FS  " && subLen >= 4L) {
                                sr = java.nio.ByteBuffer.wrap(propBuf, subStart, 4).order(java.nio.ByteOrder.BIG_ENDIAN).int
                            } else if (subId == "CHNL" && subLen >= 2L) {
                                chCount = (java.nio.ByteBuffer.wrap(propBuf, subStart, 2).order(java.nio.ByteOrder.BIG_ENDIAN).short.toInt() and 0xFFFF).coerceIn(1, 8)
                            }
                            sub = subStart + (subLen + (subLen and 1L)).toInt()
                        }
                    }
                }
                "DSD " -> dsdDataBytes = chunkLen
                "DIIN" -> {
                    val diinBuf = readChannelBytes(ch, minOf(chunkLen, 65536L).toInt())
                    var sub = 0
                    while (sub + 12 <= diinBuf.size) {
                        val subId = String(diinBuf, sub, 4, Charsets.ISO_8859_1)
                        val subLen = java.nio.ByteBuffer.wrap(diinBuf, sub + 4, 8).order(java.nio.ByteOrder.BIG_ENDIAN).long
                        val subStart = sub + 12
                        if (subLen < 0L || subStart + subLen > diinBuf.size) break
                        if ((subId == "DITI" || subId == "DIAR") && subLen > 4L) {
                            val txt = decodeTextWithBomDetection(diinBuf.copyOfRange(subStart + 4, (subStart + subLen).toInt())).trim()
                            if (txt.isNotBlank()) {
                                if (subId == "DITI") title = txt else artist = txt
                            }
                        }
                        sub = subStart + (subLen + (subLen and 1L)).toInt()
                    }
                }
                "ID3 " -> {
                    if (chunkLen in 10L..MAX_TAG_SCAN_BYTES.toLong()) {
                        val header = readChannelBytes(ch, 10)
                        if (header.size == 10 && String(header, 0, 3, Charsets.ISO_8859_1) == "ID3") {
                            val majorVer = header[3].toInt() and 0xFF
                            val flags = header[5].toInt() and 0xFF
                            val tagSize = ((header[6].toInt() and 0x7F) shl 21) or
                                ((header[7].toInt() and 0x7F) shl 14) or
                                ((header[8].toInt() and 0x7F) shl 7) or
                                (header[9].toInt() and 0x7F)
                            val toRead = minOf(tagSize.toLong(), chunkLen - 10L).toInt()
                            if (toRead > 0) {
                                id3Meta = parseId3v2TextFieldsFromTagBody(
                                    rawBody = readChannelBytes(ch, toRead),
                                    majorVer = majorVer,
                                    unsync = (flags and 0x80) != 0,
                                    hasExtendedHeader = (flags and 0x40) != 0
                                )
                            }
                        }
                    }
                }
            }
            pos = chunkStart + chunkLen + (chunkLen and 1L)
        }

        if (sr <= 0) return null
        val durationMs = if (dsdDataBytes > 0L) (dsdDataBytes * 8L * 1000L) / (sr.toLong() * chCount.toLong()) else 0L
        val kbps = ((sr.toLong() * chCount) / 1000L).toInt().coerceAtLeast(1)
        return NativeContainerMetadata(
            sampleRate = sr,
            bitDepth = 1,
            channels = chCount,
            durationMs = durationMs,
            bitrateKbps = kbps,
            title = id3Meta["TIT2"] ?: title,
            artist = id3Meta["TPE1"] ?: artist,
            album = id3Meta["TALB"],
            albumArtist = id3Meta["TPE2"],
            composer = id3Meta["TCOM"],
            genre = id3Meta["TCON"],
            trackNumber = id3Meta["TRCK"]?.split('/')?.firstOrNull()?.trim()?.toIntOrNull(),
            discNumber = id3Meta["TPOS"]?.split('/')?.firstOrNull()?.trim()?.toIntOrNull(),
            year = (id3Meta["TDRC"] ?: id3Meta["TYER"])?.take(4)?.takeIf { it.isNotBlank() && it != "0" }
        )
    }

    private fun parseId3v2TextFieldsFromTagBody(
        rawBody: ByteArray,
        majorVer: Int,
        unsync: Boolean,
        hasExtendedHeader: Boolean
    ): Map<String, String> {
        if (majorVer < 3) return emptyMap()
        val body = if (unsync) removeId3Unsync(rawBody) else rawBody
        var pos = 0
        if (hasExtendedHeader && body.size >= 4) {
            val extSize = if (majorVer >= 4) {
                ((body[0].toInt() and 0x7F) shl 21) or
                    ((body[1].toInt() and 0x7F) shl 14) or
                    ((body[2].toInt() and 0x7F) shl 7) or
                    (body[3].toInt() and 0x7F)
            } else {
                4 + (((body[0].toInt() and 0xFF) shl 24) or
                    ((body[1].toInt() and 0xFF) shl 16) or
                    ((body[2].toInt() and 0xFF) shl 8) or
                    (body[3].toInt() and 0xFF))
            }
            if (extSize in 4..body.size) pos = extSize
        }
        val map = LinkedHashMap<String, String>()
        val wanted = setOf("TIT2", "TPE1", "TALB", "TPE2", "TCOM", "TCON", "TRCK", "TPOS", "TDRC", "TYER")
        while (pos + 10 <= body.size) {
            val frameId = String(body, pos, 4, Charsets.ISO_8859_1)
            if (frameId[0] == '\u0000') break
            val size = if (majorVer >= 4) {
                ((body[pos + 4].toInt() and 0x7F) shl 21) or
                    ((body[pos + 5].toInt() and 0x7F) shl 14) or
                    ((body[pos + 6].toInt() and 0x7F) shl 7) or
                    (body[pos + 7].toInt() and 0x7F)
            } else {
                ((body[pos + 4].toInt() and 0xFF) shl 24) or
                    ((body[pos + 5].toInt() and 0xFF) shl 16) or
                    ((body[pos + 6].toInt() and 0xFF) shl 8) or
                    (body[pos + 7].toInt() and 0xFF)
            }
            val frameFlagsLow = body[pos + 9].toInt() and 0xFF
            pos += 10
            if (size <= 0 || pos + size > body.size) break
            if (frameId in wanted && size >= 2 && !map.containsKey(frameId)) {
                var pStart = pos
                val pEnd = pos + size
                if (majorVer >= 4 && (frameFlagsLow and 0x01) != 0 && pStart + 4 <= pEnd) {
                    pStart += 4
                }
                val frameBytes = if (majorVer >= 4 && (frameFlagsLow and 0x02) != 0) {
                    removeId3Unsync(body.copyOfRange(pStart, pEnd))
                } else {
                    body.copyOfRange(pStart, pEnd)
                }
                if (frameBytes.size >= 2) {
                    val enc = frameBytes[0].toInt() and 0xFF
                    val txt = decodeId3Text(frameBytes, 1, frameBytes.size, enc).trim()
                    if (txt.isNotBlank()) map[frameId] = txt
                }
            }
            pos += size
        }
        return map
    }

    private inline fun <T> withSeekableChannel(
        filePath: String,
        uri: String,
        block: (java.nio.channels.FileChannel, Long) -> T?
    ): T? {
        if (filePath.isNotEmpty() && !filePath.startsWith("content://")) {
            val f = File(filePath)
            if (f.exists() && f.canRead()) {
                return java.io.RandomAccessFile(f, "r").use { raf ->
                    val ch = raf.channel
                    val size = try { ch.size().takeIf { it > 0L } ?: raf.length() } catch (_: Exception) { raf.length() }
                    block(ch, size)
                }
            }
        }
        if (uri.startsWith("content://")) {
            context.contentResolver.openFileDescriptor(Uri.parse(uri), "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    val ch = fis.channel
                    val size = try { ch.size().takeIf { it > 0L } ?: pfd.statSize } catch (_: Exception) { pfd.statSize }
                    return block(ch, size)
                }
            }
        }
        return null
    }

    private fun readHeaderBytesUpTo(filePath: String, uri: String, maxBytes: Int): ByteArray? {
        if (filePath.isNotEmpty() && !filePath.startsWith("content://")) {
            val f = File(filePath)
            if (f.exists() && f.canRead()) {
                return FileInputStream(f).use { readStreamUpTo(it, maxBytes) }
            }
        }
        if (uri.startsWith("content://")) {
            return context.contentResolver.openInputStream(Uri.parse(uri))?.use { readStreamUpTo(it, maxBytes) }
        }
        return null
    }

    private fun parseAlacMp4MetadataFromChannel(
        channel: java.nio.channels.FileChannel,
        start: Long,
        end: Long,
        depth: Int = 0
    ): NativeContainerMetadata? {
        if (depth > 6 || start >= end) return null
        var offset = start
        val hdr = java.nio.ByteBuffer.allocate(8)
        var mdhdTimescale = 0L
        var mdhdDuration = 0L
        while (offset + 8L <= end) {
            hdr.clear()
            channel.position(offset)
            var r = 0
            while (r < 8) {
                val n = channel.read(hdr)
                if (n <= 0) return null
                r += n
            }
            hdr.flip()
            val rawSize = hdr.int.toLong() and 0xFFFFFFFFL
            val typeBytes = ByteArray(4)
            hdr.get(typeBytes)
            var headerSize = 8L
            var boxSize = rawSize
            if (rawSize == 1L) {
                if (offset + 16L > end) break
                val ext = java.nio.ByteBuffer.allocate(8)
                channel.read(ext)
                ext.flip()
                boxSize = ext.long
                headerSize = 16L
            } else if (rawSize == 0L) {
                boxSize = end - offset
            }
            if (boxSize < headerSize || offset + boxSize > end) break
            val payloadStart = offset + headerSize
            val payloadEnd = offset + boxSize
            val boxType = String(typeBytes, Charsets.ISO_8859_1)

            when (boxType) {
                "moov", "trak", "mdia", "minf", "stbl" -> {
                    parseAlacMp4MetadataFromChannel(channel, payloadStart, payloadEnd, depth + 1)?.let { meta ->
                        if (meta.durationMs <= 1000L && mdhdTimescale > 0L && mdhdDuration > 0L) {
                            return meta.copy(durationMs = ((mdhdDuration * 1000L) / mdhdTimescale).coerceAtLeast(1000L))
                        }
                        return meta
                    }
                }
                "mdhd" -> {
                    val len = (payloadEnd - payloadStart).toInt().coerceIn(0, 48)
                    if (len >= 20) {
                        channel.position(payloadStart)
                        val b = readChannelBytes(channel, len)
                        val bb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.BIG_ENDIAN)
                        val ver = b[0].toInt() and 0xFF
                        if (ver == 0 && b.size >= 20) {
                            mdhdTimescale = bb.getInt(12).toLong() and 0xFFFFFFFFL
                            mdhdDuration = bb.getInt(16).toLong() and 0xFFFFFFFFL
                        } else if (ver == 1 && b.size >= 32) {
                            mdhdTimescale = bb.getInt(20).toLong() and 0xFFFFFFFFL
                            mdhdDuration = bb.getLong(24)
                        }
                    }
                }
                "stsd" -> {
                    val len = (payloadEnd - payloadStart).toInt().coerceIn(0, 65536)
                    if (len >= 48) {
                        channel.position(payloadStart)
                        val stsdBytes = readChannelBytes(channel, len)
                        val durMs = if (mdhdTimescale > 0L && mdhdDuration > 0L) {
                            (mdhdDuration * 1000L) / mdhdTimescale
                        } else 0L
                        parseAlacConfigFromBytes(stsdBytes, durMs)?.let { return it }
                    }
                }
            }
            offset = payloadEnd
        }
        return null
    }

    private fun parseAlacConfigFromBytes(bytes: ByteArray, durationMsHint: Long): NativeContainerMetadata? {
        val tag = "alac".toByteArray(Charsets.ISO_8859_1)
        var searchFrom = 0
        while (searchFrom + 28 < bytes.size) {
            val idx = indexOfBytesIgnoreCaseAscii(bytes, tag, searchFrom)
            if (idx < 0) break
            // Case 1: FullBox child 'alac' with 4-byte version/flags + 24-byte ALACSpecificConfig
            val candidates = listOf(idx + 8, idx + 4)
            for (cfgStart in candidates) {
                if (cfgStart + 24 <= bytes.size) {
                    val bb = java.nio.ByteBuffer.wrap(bytes, cfgStart, 24).order(java.nio.ByteOrder.BIG_ENDIAN)
                    val frameLen = bb.getInt(cfgStart).toLong() and 0xFFFFFFFFL
                    val bitDepth = bytes[cfgStart + 5].toInt() and 0xFF
                    val ch = bytes[cfgStart + 9].toInt() and 0xFF
                    val avgBr = (bb.getInt(cfgStart + 16).toLong() and 0xFFFFFFFFL) / 1000L
                    val sr = bb.getInt(cfgStart + 20)
                    if (frameLen in 256L..65536L &&
                        (bitDepth == 16 || bitDepth == 20 || bitDepth == 24 || bitDepth == 32) &&
                        ch in 1..8 &&
                        sr in 8000..768000
                    ) {
                        return NativeContainerMetadata(
                            sampleRate = sr,
                            bitDepth = if (bitDepth == 20) 24 else bitDepth,
                            channels = ch,
                            durationMs = durationMsHint,
                            bitrateKbps = avgBr.toInt().coerceAtLeast(0)
                        )
                    }
                }
            }
            searchFrom = idx + 4
        }
        return null
    }

    private suspend fun processArtworkForTrack(
        track: Track,
        albumThumbCache: ConcurrentHashMap<String, String>,
        sharedAlbumThumbCache: ConcurrentHashMap<String, String>,
        albumIdHint: Long?
    ): Track {
        return try {
            val albumKey = buildAlbumCacheKey(track)
            val sharedAlbumKey = buildSharedAlbumKey(track)

            if (albumKey != null) {
                albumThumbCache[albumKey]?.let { cached ->
                    return track.copy(
                        artworkUri = cached,
                        artworkStatus = Track.ARTWORK_PROCESSED
                    )
                }
                ArtworkManager.findReusableAlbumThumbnail(context, albumKey)?.let { diskCached ->
                    albumThumbCache[albumKey] = diskCached
                    if (sharedAlbumKey != null) sharedAlbumThumbCache.putIfAbsent(sharedAlbumKey, diskCached)
                    return track.copy(
                        artworkUri = diskCached,
                        artworkStatus = Track.ARTWORK_PROCESSED
                    )
                }
            }

            val extracted = ArtworkExtractor.extractArtwork(
                context = context,
                filePath = track.filePath,
                contentUri = track.uri,
                albumId = albumIdHint
            )

            var resolvedUri = when (extracted) {
                is ArtworkExtractor.ExtractedArtwork.EmbeddedBytes -> {
                    val key = albumKey ?: track.signatureHash
                    ArtworkManager.persistThumbnailArtwork(context, key, extracted.bytes, maxDimension = 512)
                        ?: ArtworkManager.persistRawArtworkBytes(context, track.signatureHash, extracted.bytes, extracted.extension)
                }
                is ArtworkExtractor.ExtractedArtwork.ExternalUri -> extracted.uriOrPath
                null -> null
            }

            if (resolvedUri == null && sharedAlbumKey != null) {
                resolvedUri = sharedAlbumThumbCache[sharedAlbumKey]
            }
            val albumOnlyKey = buildAlbumOnlyKey(track)
            if (resolvedUri == null && albumOnlyKey != null) {
                resolvedUri = sharedAlbumThumbCache[albumOnlyKey]
            }
            val folderKey = buildFolderCacheKey(track)
            if (resolvedUri == null && folderKey != null) {
                resolvedUri = sharedAlbumThumbCache[folderKey]
            }
            if (resolvedUri == null && track.album.isNotBlank() && !track.album.equals("Unknown Album", ignoreCase = true)) {
                resolvedUri = try {
                    trackDao.findSiblingAlbumArtworkUri(track.album, track.id)
                } catch (_: Exception) {
                    null
                }
            }
            if (resolvedUri == null && track.filePath.contains('/')) {
                val folderPrefix = track.filePath.substringBeforeLast('/') + "/"
                resolvedUri = try {
                    trackDao.findSiblingArtworkByFolderPrefix(folderPrefix, track.album, track.id)
                } catch (_: Exception) {
                    null
                }
            }

            if (resolvedUri != null) {
                if (albumKey != null) albumThumbCache[albumKey] = resolvedUri
                if (sharedAlbumKey != null) sharedAlbumThumbCache.putIfAbsent(sharedAlbumKey, resolvedUri)
                if (albumOnlyKey != null) sharedAlbumThumbCache.putIfAbsent(albumOnlyKey, resolvedUri)
                if (folderKey != null) sharedAlbumThumbCache.putIfAbsent(folderKey, resolvedUri)
            }

            track.copy(
                artworkUri = resolvedUri ?: track.artworkUri,
                artworkStatus = if (resolvedUri != null || !track.artworkUri.isNullOrBlank()) {
                    Track.ARTWORK_PROCESSED
                } else {
                    Track.ARTWORK_NONE
                }
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            Log.w(TAG, "Low-memory protection triggered in artwork processing for ${track.title}", oom)
            ArtworkManager.clearMemoryCache()
            track.copy(artworkStatus = Track.ARTWORK_NONE)
        } catch (t: Throwable) {
            Log.w(TAG, "Artwork processing failed safely for ${track.title}: ${t.message}")
            track.copy(artworkStatus = Track.ARTWORK_NONE)
        }
    }

    private suspend fun propagateAlbumArtworkToMissedTracks(
        sharedAlbumThumbCache: ConcurrentHashMap<String, String>
    ) {
        try {
            val allTracks = trackDao.getAllTracksSnapshot()
            val artBySharedKey = HashMap<String, String>()
            val artByAlbumOnly = HashMap<String, String>()
            val artByFolderAndAlbum = HashMap<String, String>()
            for (t in allTracks) {
                if (!t.artworkUri.isNullOrBlank() && t.artworkStatus == Track.ARTWORK_PROCESSED) {
                    buildSharedAlbumKey(t)?.let { artBySharedKey.putIfAbsent(it, t.artworkUri) }
                    buildAlbumOnlyKey(t)?.let { artByAlbumOnly.putIfAbsent(it, t.artworkUri) }
                    buildFolderCacheKey(t)?.let { artByFolderAndAlbum.putIfAbsent(it, t.artworkUri) }
                }
            }
            val rescued = ArrayList<Track>()
            for (t in allTracks) {
                if (t.artworkUri.isNullOrBlank()) {
                    val sharedKey = buildSharedAlbumKey(t)
                    val albumKey = buildAlbumOnlyKey(t)
                    val folderKey = buildFolderCacheKey(t)
                    val found = (sharedKey?.let { sharedAlbumThumbCache[it] ?: artBySharedKey[it] })
                        ?: (folderKey?.let { sharedAlbumThumbCache[it] ?: artByFolderAndAlbum[it] })
                        ?: (albumKey?.let { sharedAlbumThumbCache[it] ?: artByAlbumOnly[it] })
                    if (!found.isNullOrBlank()) {
                        rescued.add(
                            t.copy(
                                artworkUri = found,
                                artworkStatus = Track.ARTWORK_PROCESSED
                            )
                        )
                    }
                }
            }
            if (rescued.isNotEmpty()) {
                trackDao.updateTracksChunked(rescued)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {}
    }

    private fun buildAlbumCacheKey(track: Track): String? {
        val folder = track.filePath.substringBeforeLast('/', "").lowercase()
        val album = normalizeAlbumTitle(track.album)
        if (album.isBlank() || album == "unknown album") {
            return if (folder.isNotBlank()) "dir_${folder.hashCode().toUInt().toString(16)}" else null
        }
        val groupArtist = (track.albumArtist ?: track.artist).trim().lowercase()
        return "alb_${album.hashCode().toUInt().toString(16)}_${groupArtist.hashCode().toUInt().toString(16)}_${folder.hashCode().toUInt().toString(16)}"
    }

    private fun buildSharedAlbumKey(track: Track): String? {
        val album = normalizeAlbumTitle(track.album)
        if (album.isBlank() || album == "unknown album") return null
        val groupArtist = track.albumArtist?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        return if (groupArtist != null) {
            "shared_${album.hashCode().toUInt().toString(16)}_${groupArtist.hashCode().toUInt().toString(16)}"
        } else {
            "shared_alb_${album.hashCode().toUInt().toString(16)}"
        }
    }

    private fun buildAlbumOnlyKey(track: Track): String? {
        val album = normalizeAlbumTitle(track.album)
        if (album.isBlank() || album == "unknown album") return null
        return "shared_alb_${album.hashCode().toUInt().toString(16)}"
    }

    private fun buildFolderCacheKey(track: Track): String? {
        val folder = track.filePath.substringBeforeLast('/', "").lowercase()
        if (folder.isBlank()) return null
        val album = normalizeAlbumTitle(track.album)
        val suffix = if (album.isNotBlank() && album != "unknown album") album.hashCode().toUInt().toString(16) else "dir"
        return "shared_dir_${folder.hashCode().toUInt().toString(16)}_$suffix"
    }

    private fun normalizeAlbumTitle(raw: String): String {
        return raw.trim().replace(Regex("\\s+"), " ").lowercase()
    }

    private fun lowerBackgroundPrioritySafely() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        } catch (_: Throwable) {}
    }

    companion object {
        private const val TAG = "BackgroundEnrichment"
        private const val METADATA_BATCH_SIZE = 40
        private const val ARTWORK_BATCH_SIZE = 30
        private const val MAX_TAG_SCAN_BYTES = 24 * 1024 * 1024 // 24 MB cap for large ID3v2/FLAC blocks containing cover art

        fun findSidecarLyrics(filePath: String): String? {
            return try {
                val file = File(filePath)
                val lrc1 = File(file.parentFile, "${file.nameWithoutExtension}.lrc")
                if (lrc1.exists() && lrc1.canRead() && lrc1.length() in 1..2_097_152L) {
                    return decodeTextWithBomDetection(lrc1.readBytes())
                }
                val lrc2 = File("${filePath}.lrc")
                if (lrc2.exists() && lrc2.canRead() && lrc2.length() in 1..2_097_152L) {
                    return decodeTextWithBomDetection(lrc2.readBytes())
                }
                null
            } catch (_: Exception) {
                null
            }
        }

        fun extractLyricsForTrack(context: Context, track: Track): String? {
            val filePath = track.filePath
            val contentUri = track.uri
            val hasLocalFile = filePath.isNotEmpty() && !filePath.startsWith("content://") &&
                File(filePath).let { it.exists() && it.canRead() }
            if (hasLocalFile) {
                val sidecar = findSidecarLyrics(filePath)
                if (!sidecar.isNullOrBlank()) return sidecar
                val embedded = extractEmbeddedLyricsFromFile(File(filePath))
                if (!embedded.isNullOrBlank()) return embedded
            }
            if (contentUri.startsWith("content://")) {
                val fromUri = extractEmbeddedLyricsFromContentUri(context, contentUri, filePath)
                if (!fromUri.isNullOrBlank()) return fromUri
            }
            return null
        }

        private fun extractEmbeddedLyricsFromContentUri(
            context: Context,
            contentUri: String,
            filePathHint: String
        ): String? {
            return try {
                val uri = Uri.parse(contentUri)
                val lower = (filePathHint.ifBlank { contentUri }).lowercase()
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    FileInputStream(pfd.fileDescriptor).use { fis ->
                        val ch = fis.channel
                        val size = try { ch.size() } catch (_: Exception) { -1L }
                        if (size >= 16L) {
                            return extractEmbeddedLyricsFromChannel(ch, size, lower)
                        }
                    }
                }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val bytes = readStreamUpTo(stream, minOf(MAX_TAG_SCAN_BYTES, 8 * 1024 * 1024))
                    extractEmbeddedLyricsFromBytes(bytes, lower)
                }
            } catch (_: Exception) {
                null
            }
        }

        internal fun extractEmbeddedLyricsFromFile(file: File): String? {
            if (!file.exists() || !file.canRead() || file.length() < 16L) return null
            return try {
                java.io.RandomAccessFile(file, "r").use { raf ->
                    extractEmbeddedLyricsFromChannel(raf.channel, raf.length(), file.name.lowercase())
                }
            } catch (_: Exception) {
                null
            }
        }

        internal fun extractEmbeddedLyricsFromChannel(
            channel: java.nio.channels.FileChannel,
            fileLength: Long,
            lowerName: String
        ): String? {
            if (fileLength < 16L) return null
            channel.position(0L)
            val magicBuf = java.nio.ByteBuffer.allocate(12)
            var magicRead = 0
            while (magicRead < 12) {
                val n = channel.read(magicBuf)
                if (n <= 0) break
                magicRead += n
            }
            if (magicRead < 4) return null
            val magic = magicBuf.array()
            val magic4 = String(magic, 0, 4, Charsets.ISO_8859_1)
            val isMp4 = (magicRead >= 8 && String(magic, 4, 4, Charsets.ISO_8859_1) == "ftyp") ||
                lowerName.endsWith(".m4a") || lowerName.endsWith(".mp4") || lowerName.endsWith(".aac") ||
                lowerName.endsWith(".alac")

            channel.position(0L)
            return when {
                magic4.startsWith("ID3") -> {
                    val header = readChannelBytes(channel, 10)
                    if (header.size < 10) return null
                    val majorVer = header[3].toInt() and 0xFF
                    val flags = header[5].toInt() and 0xFF
                    val tagSize = ((header[6].toInt() and 0x7F) shl 21) or
                        ((header[7].toInt() and 0x7F) shl 14) or
                        ((header[8].toInt() and 0x7F) shl 7) or
                        (header[9].toInt() and 0x7F)
                    val toRead = minOf(tagSize.toLong(), minOf(fileLength - 10L, MAX_TAG_SCAN_BYTES.toLong())).toInt()
                    if (toRead <= 0) return null
                    val body = readChannelBytes(channel, toRead)
                    extractId3v2LyricsFromTagBody(
                        rawBody = body,
                        majorVer = majorVer,
                        unsync = (flags and 0x80) != 0,
                        hasExtendedHeader = (flags and 0x40) != 0
                    )
                }
                magic4 == "fLaC" -> extractFlacLyricsFromChannel(channel, fileLength)
                isMp4 -> extractMp4LyricsFromChannel(channel, 0L, fileLength)
                magic4 == "FORM" || magic4 == "RIFF" || magic4 == "RF64" -> {
                    extractIffOrRiffId3Lyrics(channel, fileLength, isBigEndian = (magic4 == "FORM"))
                }
                magic4 == "OggS" || lowerName.endsWith(".ogg") || lowerName.endsWith(".opus") -> {
                    val cap = minOf(fileLength, (4 * 1024 * 1024).toLong()).toInt()
                    val buf = readChannelBytes(channel, cap)
                    extractVorbisCommentLyricsFromBytes(buf)
                }
                magic4 == "DSD " || lowerName.endsWith(".dsf") -> {
                    extractDsfId3LyricsFromChannel(channel, fileLength)
                }
                (magic4 == "FRM8" && magicRead >= 12 && String(magic, 8, 4, Charsets.ISO_8859_1) == "DSD ") ||
                    lowerName.endsWith(".dff") -> {
                    extractDffId3LyricsFromChannel(channel, fileLength)
                }
                else -> {
                    val cap = minOf(fileLength, (4 * 1024 * 1024).toLong()).toInt()
                    val buf = readChannelBytes(channel, cap)
                    extractEmbeddedLyricsFromBytes(buf, lowerName)
                }
            }
        }

        private fun extractDsfId3LyricsFromChannel(
            channel: java.nio.channels.FileChannel,
            fileLength: Long
        ): String? {
            if (fileLength < 28L) return null
            channel.position(0L)
            val dsfHdr = readChannelBytes(channel, 28)
            if (dsfHdr.size < 28 || String(dsfHdr, 0, 4, Charsets.ISO_8859_1) != "DSD ") return null
            val metadataOffset = java.nio.ByteBuffer.wrap(dsfHdr, 20, 8).order(java.nio.ByteOrder.LITTLE_ENDIAN).long
            if (metadataOffset <= 28L || metadataOffset + 10L > fileLength) return null
            channel.position(metadataOffset)
            val header = readChannelBytes(channel, 10)
            if (header.size < 10 || String(header, 0, 3, Charsets.ISO_8859_1) != "ID3") return null
            val majorVer = header[3].toInt() and 0xFF
            val flags = header[5].toInt() and 0xFF
            val tagSize = ((header[6].toInt() and 0x7F) shl 21) or
                ((header[7].toInt() and 0x7F) shl 14) or
                ((header[8].toInt() and 0x7F) shl 7) or
                (header[9].toInt() and 0x7F)
            val toRead = minOf(tagSize.toLong(), minOf(fileLength - metadataOffset - 10L, MAX_TAG_SCAN_BYTES.toLong())).toInt()
            if (toRead <= 0) return null
            return extractId3v2LyricsFromTagBody(
                rawBody = readChannelBytes(channel, toRead),
                majorVer = majorVer,
                unsync = (flags and 0x80) != 0,
                hasExtendedHeader = (flags and 0x40) != 0
            )
        }

        private fun extractDffId3LyricsFromChannel(
            channel: java.nio.channels.FileChannel,
            fileLength: Long
        ): String? {
            if (fileLength < 16L) return null
            var pos = 16L
            val chunkHdr = java.nio.ByteBuffer.allocate(12).order(java.nio.ByteOrder.BIG_ENDIAN)
            while (pos + 12L <= fileLength) {
                channel.position(pos)
                chunkHdr.clear()
                var r = 0
                while (r < 12) {
                    val n = channel.read(chunkHdr)
                    if (n <= 0) return null
                    r += n
                }
                chunkHdr.flip()
                val idBytes = ByteArray(4)
                chunkHdr.get(idBytes)
                val id = String(idBytes, Charsets.ISO_8859_1)
                val chunkLen = chunkHdr.long
                val chunkStart = pos + 12L
                if (chunkLen < 0L || chunkStart + chunkLen > fileLength) break
                if (id.equals("ID3 ", ignoreCase = true) && chunkLen in 10L..MAX_TAG_SCAN_BYTES.toLong()) {
                    channel.position(chunkStart)
                    val header = readChannelBytes(channel, 10)
                    if (header.size >= 10 && String(header, 0, 3, Charsets.ISO_8859_1) == "ID3") {
                        val majorVer = header[3].toInt() and 0xFF
                        val flags = header[5].toInt() and 0xFF
                        val tagSize = ((header[6].toInt() and 0x7F) shl 21) or
                            ((header[7].toInt() and 0x7F) shl 14) or
                            ((header[8].toInt() and 0x7F) shl 7) or
                            (header[9].toInt() and 0x7F)
                        val toRead = minOf(tagSize.toLong(), chunkLen - 10L).toInt()
                        if (toRead > 0) {
                            return extractId3v2LyricsFromTagBody(
                                rawBody = readChannelBytes(channel, toRead),
                                majorVer = majorVer,
                                unsync = (flags and 0x80) != 0,
                                hasExtendedHeader = (flags and 0x40) != 0
                            )
                        }
                    }
                    return null
                }
                pos = chunkStart + chunkLen + (chunkLen and 1L)
            }
            return null
        }

        private fun extractIffOrRiffId3Lyrics(
            channel: java.nio.channels.FileChannel,
            fileLength: Long,
            isBigEndian: Boolean
        ): String? {
            if (fileLength < 12L) return null
            var pos = 12L
            val order = if (isBigEndian) java.nio.ByteOrder.BIG_ENDIAN else java.nio.ByteOrder.LITTLE_ENDIAN
            val chunkHdr = java.nio.ByteBuffer.allocate(8).order(order)
            while (pos + 8L <= fileLength) {
                channel.position(pos)
                chunkHdr.clear()
                var r = 0
                while (r < 8) {
                    val n = channel.read(chunkHdr)
                    if (n <= 0) return null
                    r += n
                }
                chunkHdr.flip()
                val idBytes = ByteArray(4)
                chunkHdr.get(idBytes)
                val id = String(idBytes, Charsets.ISO_8859_1)
                val chunkLen = chunkHdr.int.toLong() and 0xFFFFFFFFL
                val chunkStart = pos + 8L
                if (id.equals("id3 ", ignoreCase = true) && chunkLen in 10L..MAX_TAG_SCAN_BYTES.toLong() && chunkStart + chunkLen <= fileLength) {
                    channel.position(chunkStart)
                    val header = readChannelBytes(channel, 10)
                    if (header.size >= 10 && String(header, 0, 3, Charsets.ISO_8859_1) == "ID3") {
                        val majorVer = header[3].toInt() and 0xFF
                        val flags = header[5].toInt() and 0xFF
                        val tagSize = ((header[6].toInt() and 0x7F) shl 21) or
                            ((header[7].toInt() and 0x7F) shl 14) or
                            ((header[8].toInt() and 0x7F) shl 7) or
                            (header[9].toInt() and 0x7F)
                        val toRead = minOf(tagSize.toLong(), chunkLen - 10L).toInt()
                        if (toRead > 0) {
                            return extractId3v2LyricsFromTagBody(
                                rawBody = readChannelBytes(channel, toRead),
                                majorVer = majorVer,
                                unsync = (flags and 0x80) != 0,
                                hasExtendedHeader = (flags and 0x40) != 0
                            )
                        }
                    }
                    return null
                }
                val padded = chunkLen + (chunkLen and 1L)
                pos = chunkStart + padded
            }
            return null
        }

        internal fun extractEmbeddedLyricsFromBytes(bytes: ByteArray, lowerName: String = ""): String? {
            if (bytes.size < 16) return null
            val magic4 = String(bytes, 0, 4, Charsets.ISO_8859_1)
            return when {
                magic4.startsWith("ID3") -> {
                    val majorVer = bytes[3].toInt() and 0xFF
                    val flags = bytes[5].toInt() and 0xFF
                    val tagSize = ((bytes[6].toInt() and 0x7F) shl 21) or
                        ((bytes[7].toInt() and 0x7F) shl 14) or
                        ((bytes[8].toInt() and 0x7F) shl 7) or
                        (bytes[9].toInt() and 0x7F)
                    val avail = minOf(tagSize, bytes.size - 10)
                    if (avail <= 0) null
                    else extractId3v2LyricsFromTagBody(
                        rawBody = bytes.copyOfRange(10, 10 + avail),
                        majorVer = majorVer,
                        unsync = (flags and 0x80) != 0,
                        hasExtendedHeader = (flags and 0x40) != 0
                    )
                }
                magic4 == "OggS" || magic4 == "fLaC" || lowerName.endsWith(".flac") ||
                    lowerName.endsWith(".ogg") || lowerName.endsWith(".opus") -> {
                    extractVorbisCommentLyricsFromBytes(bytes)
                }
                else -> extractVorbisCommentLyricsFromBytes(bytes)
            }
        }

        internal fun extractId3v2LyricsFromTagBody(
            rawBody: ByteArray,
            majorVer: Int,
            unsync: Boolean,
            hasExtendedHeader: Boolean
        ): String? {
            val body = if (unsync) removeId3Unsync(rawBody) else rawBody
            var pos = 0
            if (hasExtendedHeader && majorVer >= 3 && body.size >= 4) {
                val extSize = if (majorVer >= 4) {
                    ((body[0].toInt() and 0x7F) shl 21) or
                        ((body[1].toInt() and 0x7F) shl 14) or
                        ((body[2].toInt() and 0x7F) shl 7) or
                        (body[3].toInt() and 0x7F)
                } else {
                    4 + (((body[0].toInt() and 0xFF) shl 24) or
                        ((body[1].toInt() and 0xFF) shl 16) or
                        ((body[2].toInt() and 0xFF) shl 8) or
                        (body[3].toInt() and 0xFF))
                }
                if (extSize in 4..body.size) pos = extSize
            }

            if (majorVer < 3) return null

            var bestSylt: String? = null
            var bestUslt: String? = null

            while (pos + 10 <= body.size) {
                val frameId = String(body, pos, 4, Charsets.ISO_8859_1)
                if (frameId[0] == '\u0000') break
                val size = if (majorVer >= 4) {
                    ((body[pos + 4].toInt() and 0x7F) shl 21) or
                        ((body[pos + 5].toInt() and 0x7F) shl 14) or
                        ((body[pos + 6].toInt() and 0x7F) shl 7) or
                        (body[pos + 7].toInt() and 0x7F)
                } else {
                    ((body[pos + 4].toInt() and 0xFF) shl 24) or
                        ((body[pos + 5].toInt() and 0xFF) shl 16) or
                        ((body[pos + 6].toInt() and 0xFF) shl 8) or
                        (body[pos + 7].toInt() and 0xFF)
                }
                val frameFlagsLow = body[pos + 9].toInt() and 0xFF
                pos += 10
                if (size <= 0 || pos + size > body.size) break

                // ID3v2.4 unsync flag per-frame bit 1 (0x02) & data length indicator (0x01)
                var payloadStart = pos
                val payloadEnd = pos + size
                if (majorVer >= 4 && (frameFlagsLow and 0x01) != 0 && payloadStart + 4 <= payloadEnd) {
                    payloadStart += 4
                }
                val frameBytes = if (majorVer >= 4 && (frameFlagsLow and 0x02) != 0) {
                    removeId3Unsync(body.copyOfRange(payloadStart, payloadEnd))
                } else {
                    body.copyOfRange(payloadStart, payloadEnd)
                }

                if (frameId == "SYLT" && bestSylt == null) {
                    parseSyltFrame(frameBytes)?.takeIf { it.isNotBlank() }?.let { bestSylt = it }
                } else if (frameId == "USLT" && bestUslt == null) {
                    parseUsltFrame(frameBytes)?.takeIf { it.isNotBlank() }?.let { bestUslt = it }
                }

                pos += size
            }
            return bestSylt ?: bestUslt
        }

        internal fun parseUsltFrame(data: ByteArray): String? {
            if (data.size < 5) return null
            val enc = data[0].toInt() and 0xFF
            // bytes 1..3: language, then null-terminated content descriptor, then lyrics text
            val textStart = skipNullTerminatedString(data, 4, data.size, enc)
            if (textStart >= data.size) return null
            return decodeId3Text(data, textStart, data.size, enc)
                .trimEnd('\u0000')
                .trim()
                .takeIf { it.isNotBlank() }
        }

        internal fun parseSyltFrame(data: ByteArray): String? {
            if (data.size < 7) return null
            val enc = data[0].toInt() and 0xFF
            val timestampFormat = data[4].toInt() and 0xFF // 2 = milliseconds
            // byte 5 = contentType, byte 6+ = content descriptor (null terminated)
            var cursor = skipNullTerminatedString(data, 6, data.size, enc)
            val sb = StringBuilder()
            val isUtf16 = enc == 1 || enc == 2
            while (cursor < data.size) {
                val strStart = cursor
                val strEnd: Int
                if (isUtf16) {
                    var p = cursor
                    while (p + 1 < data.size && !(data[p] == 0.toByte() && data[p + 1] == 0.toByte())) {
                        p += 2
                    }
                    strEnd = p
                    cursor = minOf(data.size, p + 2)
                } else {
                    var p = cursor
                    while (p < data.size && data[p] != 0.toByte()) p++
                    strEnd = p
                    cursor = minOf(data.size, p + 1)
                }
                if (cursor + 4 > data.size) break
                val rawTime = ((data[cursor].toInt() and 0xFF) shl 24) or
                    ((data[cursor + 1].toInt() and 0xFF) shl 16) or
                    ((data[cursor + 2].toInt() and 0xFF) shl 8) or
                    (data[cursor + 3].toInt() and 0xFF)
                cursor += 4
                val text = decodeId3Text(data, strStart, strEnd, enc)
                    .replace('\r', ' ')
                    .replace('\n', ' ')
                    .trim()
                if (text.isNotEmpty()) {
                    if (timestampFormat == 2) {
                        val ms = rawTime.toLong() and 0xFFFFFFFFL
                        val min = ms / 60_000L
                        val sec = (ms / 1_000L) % 60L
                        val remMs = ms % 1_000L
                        sb.append(java.lang.String.format(java.util.Locale.US, "[%02d:%02d.%03d]%s\n", min, sec, remMs, text))
                    } else {
                        sb.append(text).append('\n')
                    }
                }
            }
            return sb.toString().trim().takeIf { it.isNotBlank() }
        }

        internal fun decodeId3Text(data: ByteArray, start: Int, end: Int, encoding: Int): String {
            if (end <= start) return ""
            val len = end - start
            val raw = when (encoding) {
                0 -> {
                    // ISO-8859-1 per spec, but many taggers store valid UTF-8 with enc=0; validate strict UTF-8 first
                    val slice = data.copyOfRange(start, end)
                    decodeUtf8OrLatin1Fallback(slice)
                }
                1 -> {
                    // UTF-16 with BOM (or BOM-less LE/BE heuristic fallback)
                    if (len >= 2 && data[start] == 0xFF.toByte() && data[start + 1] == 0xFE.toByte()) {
                        String(data, start + 2, len - 2, Charsets.UTF_16LE)
                    } else if (len >= 2 && data[start] == 0xFE.toByte() && data[start + 1] == 0xFF.toByte()) {
                        String(data, start + 2, len - 2, Charsets.UTF_16BE)
                    } else {
                        String(data, start, len, detectBomlessUtf16Charset(data, start, end))
                    }
                }
                2 -> String(data, start, len, Charsets.UTF_16BE)
                3 -> {
                    val hasBom = len >= 3 && data[start] == 0xEF.toByte() &&
                        data[start + 1] == 0xBB.toByte() && data[start + 2] == 0xBF.toByte()
                    val offset = if (hasBom) start + 3 else start
                    val sliceLen = end - offset
                    if (sliceLen <= 0) "" else String(data, offset, sliceLen, Charsets.UTF_8)
                }
                else -> decodeUtf8OrLatin1Fallback(data.copyOfRange(start, end))
            }
            return raw.removePrefix("\uFEFF").trimEnd('\u0000')
        }

        private fun detectBomlessUtf16Charset(data: ByteArray, start: Int, end: Int): java.nio.charset.Charset {
            var evenZeros = 0
            var oddZeros = 0
            var idx = start
            while (idx + 1 < end) {
                if (data[idx] == 0.toByte() && data[idx + 1] != 0.toByte()) evenZeros++
                if (data[idx + 1] == 0.toByte() && data[idx] != 0.toByte()) oddZeros++
                idx += 2
            }
            return when {
                oddZeros > evenZeros -> Charsets.UTF_16LE
                evenZeros > oddZeros -> Charsets.UTF_16BE
                else -> Charsets.UTF_16
            }
        }

        private fun skipNullTerminatedString(data: ByteArray, start: Int, limit: Int, textEncoding: Int): Int {
            var cursor = start
            val isUtf16 = textEncoding == 1 || textEncoding == 2
            if (isUtf16) {
                while (cursor + 1 < limit) {
                    if (data[cursor] == 0.toByte() && data[cursor + 1] == 0.toByte()) return cursor + 2
                    cursor += 2
                }
                return limit
            } else {
                while (cursor < limit) {
                    if (data[cursor] == 0.toByte()) return cursor + 1
                    cursor++
                }
                return limit
            }
        }

        private fun extractFlacLyricsFromChannel(
            channel: java.nio.channels.FileChannel,
            fileLength: Long
        ): String? {
            channel.position(4L)
            val hdr = ByteArray(4)
            val hdrBuf = java.nio.ByteBuffer.wrap(hdr)
            while (channel.position() + 4L <= fileLength) {
                hdrBuf.clear()
                var r = 0
                while (r < 4) {
                    val n = channel.read(hdrBuf)
                    if (n <= 0) return null
                    r += n
                }
                val b0 = hdr[0].toInt() and 0xFF
                val isLast = (b0 and 0x80) != 0
                val blockType = b0 and 0x7F
                val length = ((hdr[1].toInt() and 0xFF) shl 16) or
                    ((hdr[2].toInt() and 0xFF) shl 8) or
                    (hdr[3].toInt() and 0xFF)
                val nextPos = channel.position() + length.toLong()
                if (length < 0 || nextPos > fileLength) break
                if (blockType == 4 && length in 8..4 * 1024 * 1024) {
                    val block = readChannelBytes(channel, length)
                    parseVorbisCommentBlock(block)?.let { return it }
                } else {
                    channel.position(nextPos)
                }
                if (isLast) break
            }
            return null
        }

        private fun parseVorbisCommentBlock(block: ByteArray): String? {
            if (block.size < 8) return null
            val buf = java.nio.ByteBuffer.wrap(block).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val vendorLen = buf.int
            if (vendorLen < 0 || vendorLen > buf.remaining()) return null
            buf.position(buf.position() + vendorLen)
            if (buf.remaining() < 4) return null
            val count = buf.int.coerceAtMost(4096)
            var fallback: String? = null
            for (i in 0 until count) {
                if (buf.remaining() < 4) break
                val itemLen = buf.int
                if (itemLen <= 0 || itemLen > buf.remaining()) break
                val itemBytes = ByteArray(itemLen)
                buf.get(itemBytes)
                val entry = String(itemBytes, Charsets.UTF_8)
                val eq = entry.indexOf('=')
                if (eq > 0) {
                    val key = entry.substring(0, eq).uppercase()
                    val value = entry.substring(eq + 1).removePrefix("\uFEFF").trim()
                    if (value.isNotEmpty()) {
                        if (key == "SYNCEDLYRICS" || key == "SYNCED LYRICS") return value
                        if ((key == "LYRICS" || key == "UNSYNCEDLYRICS" || key == "UNSYNCED LYRICS" || key == "USLT") && fallback == null) {
                            fallback = value
                        }
                    }
                }
            }
            return fallback
        }

        private fun extractVorbisCommentLyricsFromBytes(bytes: ByteArray): String? {
            val keys = listOf("SYNCEDLYRICS=", "SYNCED LYRICS=", "LYRICS=", "UNSYNCEDLYRICS=", "UNSYNCED LYRICS=")
            for (kw in keys) {
                val target = kw.toByteArray(Charsets.ISO_8859_1)
                var searchFrom = 4
                while (true) {
                    val idx = indexOfBytesIgnoreCaseAscii(bytes, target, searchFrom)
                    if (idx < 4) break
                    // Check preceding 4-byte LE length framing (typical for Vorbis/FLAC comments)
                    val leLen = (bytes[idx - 4].toInt() and 0xFF) or
                        ((bytes[idx - 3].toInt() and 0xFF) shl 8) or
                        ((bytes[idx - 2].toInt() and 0xFF) shl 16) or
                        ((bytes[idx - 1].toInt() and 0xFF) shl 24)
                    val valueStart = idx + target.size
                    if (leLen in target.size..(bytes.size - idx) && leLen < 512 * 1024) {
                        val str = String(bytes, valueStart, leLen - target.size, Charsets.UTF_8)
                            .removePrefix("\uFEFF")
                            .trim()
                        if (str.isNotBlank()) return str
                    }
                    searchFrom = idx + target.size
                }
            }
            return null
        }

        private fun extractMp4LyricsFromChannel(
            channel: java.nio.channels.FileChannel,
            start: Long,
            end: Long,
            depth: Int = 0
        ): String? {
            if (depth > 8 || start >= end) return null
            var offset = start
            val hdr = java.nio.ByteBuffer.allocate(8)
            while (offset + 8L <= end) {
                hdr.clear()
                channel.position(offset)
                var r = 0
                while (r < 8) {
                    val n = channel.read(hdr)
                    if (n <= 0) return null
                    r += n
                }
                hdr.flip()
                val rawSize = hdr.int.toLong() and 0xFFFFFFFFL
                val typeBytes = ByteArray(4)
                hdr.get(typeBytes)
                var headerSize = 8L
                var boxSize = rawSize
                if (rawSize == 1L) {
                    if (offset + 16L > end) break
                    val ext = java.nio.ByteBuffer.allocate(8)
                    channel.read(ext)
                    ext.flip()
                    boxSize = ext.long
                    headerSize = 16L
                } else if (rawSize == 0L) {
                    boxSize = end - offset
                }
                if (boxSize < headerSize || offset + boxSize > end) break
                val payloadStart = offset + headerSize
                val payloadEnd = offset + boxSize

                val isLyrBox = (typeBytes[0] == 0xA9.toByte() &&
                    typeBytes[1] == 'l'.code.toByte() &&
                    typeBytes[2] == 'y'.code.toByte() &&
                    typeBytes[3] == 'r'.code.toByte())
                val boxType = String(typeBytes, Charsets.ISO_8859_1)

                when {
                    isLyrBox -> {
                        val found = extractMp4LyricsFromChannel(channel, payloadStart, payloadEnd, depth + 1)
                        if (!found.isNullOrBlank()) return found
                    }
                    boxType == "moov" || boxType == "udta" || boxType == "ilst" -> {
                        val found = extractMp4LyricsFromChannel(channel, payloadStart, payloadEnd, depth + 1)
                        if (!found.isNullOrBlank()) return found
                    }
                    boxType == "meta" -> {
                        val foundFull = extractMp4LyricsFromChannel(channel, payloadStart + 4L, payloadEnd, depth + 1)
                        if (!foundFull.isNullOrBlank()) return foundFull
                        val foundDirect = extractMp4LyricsFromChannel(channel, payloadStart, payloadEnd, depth + 1)
                        if (!foundDirect.isNullOrBlank()) return foundDirect
                    }
                    boxType == "data" && depth >= 4 -> {
                        val textStart = payloadStart + 8L
                        val textLen = (payloadEnd - textStart).toInt()
                        if (textStart < payloadEnd && textLen in 1..512 * 1024) {
                            channel.position(textStart)
                            val textBytes = readChannelBytes(channel, textLen)
                            val decoded = decodeTextWithBomDetection(textBytes).trim()
                            if (decoded.isNotBlank()) return decoded
                        }
                    }
                }
                offset = payloadEnd
            }
            return null
        }

        internal fun decodeTextWithBomDetection(bytes: ByteArray): String {
            if (bytes.isEmpty()) return ""
            val decoded = when {
                bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                    String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
                bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                    String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
                bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                    String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
                else -> {
                    val guessedUtf16 = if (bytes.size >= 4 && bytes.size % 2 == 0) {
                        var zeroCount = 0
                        for (b in bytes) if (b == 0.toByte()) zeroCount++
                        if (zeroCount > bytes.size / 4) detectBomlessUtf16Charset(bytes, 0, bytes.size) else null
                    } else null
                    if (guessedUtf16 != null) String(bytes, guessedUtf16) else decodeUtf8OrLatin1Fallback(bytes)
                }
            }
            return decoded.removePrefix("\uFEFF").trimEnd('\u0000')
        }

        private fun decodeUtf8OrLatin1Fallback(bytes: ByteArray): String {
            return try {
                val decoder = Charsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
            } catch (_: Exception) {
                String(bytes, Charsets.ISO_8859_1)
            }
        }

        private fun removeId3Unsync(input: ByteArray): ByteArray {
            val out = ByteArray(input.size)
            var outIdx = 0
            var i = 0
            while (i < input.size) {
                val b = input[i]
                out[outIdx++] = b
                if (b == 0xFF.toByte() && i + 1 < input.size && input[i + 1] == 0x00.toByte()) {
                    i += 2
                } else {
                    i++
                }
            }
            return out.copyOf(outIdx)
        }

        private fun readChannelBytes(channel: java.nio.channels.FileChannel, count: Int): ByteArray {
            val buf = ByteArray(count)
            val bb = java.nio.ByteBuffer.wrap(buf)
            while (bb.hasRemaining()) {
                val n = channel.read(bb)
                if (n <= 0) break
            }
            val pos = bb.position()
            return if (pos == count) buf else buf.copyOf(pos)
        }

        private fun readStreamUpTo(stream: java.io.InputStream, maxBytes: Int): ByteArray {
            val buf = ByteArray(maxBytes)
            var total = 0
            while (total < maxBytes) {
                val n = stream.read(buf, total, maxBytes - total)
                if (n <= 0) break
                total += n
            }
            return if (total == maxBytes) buf else buf.copyOf(total)
        }

        private fun indexOfBytesIgnoreCaseAscii(source: ByteArray, targetUpperAscii: ByteArray, fromIndex: Int): Int {
            if (targetUpperAscii.isEmpty() || source.size < targetUpperAscii.size) return -1
            outer@ for (i in fromIndex.coerceAtLeast(0)..source.size - targetUpperAscii.size) {
                for (j in targetUpperAscii.indices) {
                    val b = source[i + j].toInt() and 0xFF
                    val upperB = if (b in 'a'.code..'z'.code) b - 32 else b
                    if (upperB != (targetUpperAscii[j].toInt() and 0xFF)) continue@outer
                }
                return i
            }
            return -1
        }

        fun extractReplayGainForTrack(context: Context, track: Track): Pair<Float?, Float?> {
            if (track.replayGainTrackDb != null || track.replayGainTrackPeak != null) {
                return track.replayGainTrackDb to track.replayGainTrackPeak
            }
            val filePath = track.filePath
            val contentUri = track.uri
            val hasLocalFile = filePath.isNotEmpty() && !filePath.startsWith("content://") &&
                File(filePath).let { it.exists() && it.canRead() }
            if (hasLocalFile) {
                val fromFile = extractReplayGainFromFile(File(filePath))
                if (fromFile.first != null || fromFile.second != null) return fromFile
            }
            if (contentUri.startsWith("content://")) {
                val fromUri = extractReplayGainFromContentUri(context, contentUri, filePath)
                if (fromUri.first != null || fromUri.second != null) return fromUri
            }
            return null to null
        }

        internal fun extractReplayGainFromFile(file: File): Pair<Float?, Float?> {
            if (!file.exists() || !file.canRead() || file.length() < 16L) return null to null
            return try {
                java.io.RandomAccessFile(file, "r").use { raf ->
                    extractReplayGainFromChannel(raf.channel, raf.length(), file.name.lowercase())
                }
            } catch (_: Exception) {
                null to null
            }
        }

        private fun extractReplayGainFromContentUri(
            context: Context,
            contentUri: String,
            filePathHint: String
        ): Pair<Float?, Float?> {
            return try {
                val uri = Uri.parse(contentUri)
                val lower = (filePathHint.ifBlank { contentUri }).lowercase()
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    FileInputStream(pfd.fileDescriptor).use { fis ->
                        val ch = fis.channel
                        val size = try { ch.size() } catch (_: Exception) { -1L }
                        if (size >= 16L) {
                            return extractReplayGainFromChannel(ch, size, lower)
                        }
                    }
                }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val bytes = readStreamUpTo(stream, minOf(MAX_TAG_SCAN_BYTES, 4 * 1024 * 1024))
                    extractReplayGainFromBytes(bytes, lower)
                } ?: (null to null)
            } catch (_: Exception) {
                null to null
            }
        }

        internal fun extractReplayGainFromChannel(
            channel: java.nio.channels.FileChannel,
            fileLength: Long,
            lowerName: String
        ): Pair<Float?, Float?> {
            if (fileLength < 16L) return null to null
            channel.position(0L)
            val magicBuf = java.nio.ByteBuffer.allocate(12)
            var magicRead = 0
            while (magicRead < 12) {
                val n = channel.read(magicBuf)
                if (n <= 0) break
                magicRead += n
            }
            if (magicRead < 4) return null to null
            val magic = magicBuf.array()
            val magic4 = String(magic, 0, 4, Charsets.ISO_8859_1)
            val isMp4 = (magicRead >= 8 && String(magic, 4, 4, Charsets.ISO_8859_1) == "ftyp") ||
                lowerName.endsWith(".m4a") || lowerName.endsWith(".mp4") || lowerName.endsWith(".aac") ||
                lowerName.endsWith(".alac")

            channel.position(0L)
            return when {
                magic4.startsWith("ID3") -> {
                    val header = readChannelBytes(channel, 10)
                    if (header.size < 10) return null to null
                    val majorVer = header[3].toInt() and 0xFF
                    val flags = header[5].toInt() and 0xFF
                    val tagSize = ((header[6].toInt() and 0x7F) shl 21) or
                        ((header[7].toInt() and 0x7F) shl 14) or
                        ((header[8].toInt() and 0x7F) shl 7) or
                        (header[9].toInt() and 0x7F)
                    val toRead = minOf(tagSize.toLong(), minOf(fileLength - 10L, MAX_TAG_SCAN_BYTES.toLong())).toInt()
                    if (toRead <= 0) return null to null
                    val body = readChannelBytes(channel, toRead)
                    extractId3v2ReplayGainFromTagBody(
                        rawBody = body,
                        majorVer = majorVer,
                        unsync = (flags and 0x80) != 0,
                        hasExtendedHeader = (flags and 0x40) != 0
                    )
                }
                magic4 == "fLaC" -> extractFlacReplayGainFromChannel(channel, fileLength)
                isMp4 -> extractMp4ReplayGainFromChannel(channel, 0L, fileLength)
                magic4 == "FORM" || magic4 == "RIFF" || magic4 == "RF64" -> {
                    extractIffOrRiffId3ReplayGain(channel, fileLength, isBigEndian = (magic4 == "FORM"))
                }
                magic4 == "OggS" || lowerName.endsWith(".ogg") || lowerName.endsWith(".opus") -> {
                    val cap = minOf(fileLength, (2 * 1024 * 1024).toLong()).toInt()
                    val buf = readChannelBytes(channel, cap)
                    extractVorbisCommentReplayGainFromBytes(buf)
                }
                magic4 == "DSD " || lowerName.endsWith(".dsf") -> {
                    extractDsfId3ReplayGainFromChannel(channel, fileLength)
                }
                (magic4 == "FRM8" && magicRead >= 12 && String(magic, 8, 4, Charsets.ISO_8859_1) == "DSD ") ||
                    lowerName.endsWith(".dff") -> {
                    extractDffId3ReplayGainFromChannel(channel, fileLength)
                }
                else -> {
                    val cap = minOf(fileLength, (2 * 1024 * 1024).toLong()).toInt()
                    val buf = readChannelBytes(channel, cap)
                    extractReplayGainFromBytes(buf, lowerName)
                }
            }
        }

        private fun extractDsfId3ReplayGainFromChannel(
            channel: java.nio.channels.FileChannel,
            fileLength: Long
        ): Pair<Float?, Float?> {
            if (fileLength < 28L) return null to null
            channel.position(0L)
            val dsfHdr = readChannelBytes(channel, 28)
            if (dsfHdr.size < 28 || String(dsfHdr, 0, 4, Charsets.ISO_8859_1) != "DSD ") return null to null
            val metadataOffset = java.nio.ByteBuffer.wrap(dsfHdr, 20, 8).order(java.nio.ByteOrder.LITTLE_ENDIAN).long
            if (metadataOffset <= 28L || metadataOffset + 10L > fileLength) return null to null
            channel.position(metadataOffset)
            val header = readChannelBytes(channel, 10)
            if (header.size < 10 || String(header, 0, 3, Charsets.ISO_8859_1) != "ID3") return null to null
            val majorVer = header[3].toInt() and 0xFF
            val flags = header[5].toInt() and 0xFF
            val tagSize = ((header[6].toInt() and 0x7F) shl 21) or
                ((header[7].toInt() and 0x7F) shl 14) or
                ((header[8].toInt() and 0x7F) shl 7) or
                (header[9].toInt() and 0x7F)
            val toRead = minOf(tagSize.toLong(), minOf(fileLength - metadataOffset - 10L, MAX_TAG_SCAN_BYTES.toLong())).toInt()
            if (toRead <= 0) return null to null
            return extractId3v2ReplayGainFromTagBody(
                rawBody = readChannelBytes(channel, toRead),
                majorVer = majorVer,
                unsync = (flags and 0x80) != 0,
                hasExtendedHeader = (flags and 0x40) != 0
            )
        }

        private fun extractDffId3ReplayGainFromChannel(
            channel: java.nio.channels.FileChannel,
            fileLength: Long
        ): Pair<Float?, Float?> {
            if (fileLength < 16L) return null to null
            var pos = 16L
            val chunkHdr = java.nio.ByteBuffer.allocate(12).order(java.nio.ByteOrder.BIG_ENDIAN)
            while (pos + 12L <= fileLength) {
                channel.position(pos)
                chunkHdr.clear()
                var r = 0
                while (r < 12) {
                    val n = channel.read(chunkHdr)
                    if (n <= 0) return null to null
                    r += n
                }
                chunkHdr.flip()
                val idBytes = ByteArray(4)
                chunkHdr.get(idBytes)
                val id = String(idBytes, Charsets.ISO_8859_1)
                val chunkLen = chunkHdr.long
                val chunkStart = pos + 12L
                if (chunkLen < 0L || chunkStart + chunkLen > fileLength) break
                if (id.equals("ID3 ", ignoreCase = true) && chunkLen in 10L..MAX_TAG_SCAN_BYTES.toLong()) {
                    channel.position(chunkStart)
                    val header = readChannelBytes(channel, 10)
                    if (header.size >= 10 && String(header, 0, 3, Charsets.ISO_8859_1) == "ID3") {
                        val majorVer = header[3].toInt() and 0xFF
                        val flags = header[5].toInt() and 0xFF
                        val tagSize = ((header[6].toInt() and 0x7F) shl 21) or
                            ((header[7].toInt() and 0x7F) shl 14) or
                            ((header[8].toInt() and 0x7F) shl 7) or
                            (header[9].toInt() and 0x7F)
                        val toRead = minOf(tagSize.toLong(), chunkLen - 10L).toInt()
                        if (toRead > 0) {
                            return extractId3v2ReplayGainFromTagBody(
                                rawBody = readChannelBytes(channel, toRead),
                                majorVer = majorVer,
                                unsync = (flags and 0x80) != 0,
                                hasExtendedHeader = (flags and 0x40) != 0
                            )
                        }
                    }
                    return null to null
                }
                pos = chunkStart + chunkLen + (chunkLen and 1L)
            }
            return null to null
        }

        private fun extractIffOrRiffId3ReplayGain(
            channel: java.nio.channels.FileChannel,
            fileLength: Long,
            isBigEndian: Boolean
        ): Pair<Float?, Float?> {
            if (fileLength < 12L) return null to null
            var pos = 12L
            val order = if (isBigEndian) java.nio.ByteOrder.BIG_ENDIAN else java.nio.ByteOrder.LITTLE_ENDIAN
            val chunkHdr = java.nio.ByteBuffer.allocate(8).order(order)
            while (pos + 8L <= fileLength) {
                channel.position(pos)
                chunkHdr.clear()
                var r = 0
                while (r < 8) {
                    val n = channel.read(chunkHdr)
                    if (n <= 0) return null to null
                    r += n
                }
                chunkHdr.flip()
                val idBytes = ByteArray(4)
                chunkHdr.get(idBytes)
                val id = String(idBytes, Charsets.ISO_8859_1)
                val chunkLen = chunkHdr.int.toLong() and 0xFFFFFFFFL
                val chunkStart = pos + 8L
                if (id.equals("id3 ", ignoreCase = true) && chunkLen in 10L..MAX_TAG_SCAN_BYTES.toLong() && chunkStart + chunkLen <= fileLength) {
                    channel.position(chunkStart)
                    val header = readChannelBytes(channel, 10)
                    if (header.size >= 10 && String(header, 0, 3, Charsets.ISO_8859_1) == "ID3") {
                        val majorVer = header[3].toInt() and 0xFF
                        val flags = header[5].toInt() and 0xFF
                        val tagSize = ((header[6].toInt() and 0x7F) shl 21) or
                            ((header[7].toInt() and 0x7F) shl 14) or
                            ((header[8].toInt() and 0x7F) shl 7) or
                            (header[9].toInt() and 0x7F)
                        val toRead = minOf(tagSize.toLong(), chunkLen - 10L).toInt()
                        if (toRead > 0) {
                            return extractId3v2ReplayGainFromTagBody(
                                rawBody = readChannelBytes(channel, toRead),
                                majorVer = majorVer,
                                unsync = (flags and 0x80) != 0,
                                hasExtendedHeader = (flags and 0x40) != 0
                            )
                        }
                    }
                    return null to null
                }
                val padded = chunkLen + (chunkLen and 1L)
                pos = chunkStart + padded
            }
            return null to null
        }

        internal fun extractReplayGainFromBytes(bytes: ByteArray, lowerName: String = ""): Pair<Float?, Float?> {
            if (bytes.size < 16) return null to null
            val magic4 = String(bytes, 0, 4, Charsets.ISO_8859_1)
            return when {
                magic4.startsWith("ID3") -> {
                    val majorVer = bytes[3].toInt() and 0xFF
                    val flags = bytes[5].toInt() and 0xFF
                    val tagSize = ((bytes[6].toInt() and 0x7F) shl 21) or
                        ((bytes[7].toInt() and 0x7F) shl 14) or
                        ((bytes[8].toInt() and 0x7F) shl 7) or
                        (bytes[9].toInt() and 0x7F)
                    val avail = minOf(tagSize, bytes.size - 10)
                    if (avail <= 0) null to null
                    else extractId3v2ReplayGainFromTagBody(
                        rawBody = bytes.copyOfRange(10, 10 + avail),
                        majorVer = majorVer,
                        unsync = (flags and 0x80) != 0,
                        hasExtendedHeader = (flags and 0x40) != 0
                    )
                }
                else -> extractVorbisCommentReplayGainFromBytes(bytes)
            }
        }

        internal fun parseReplayGainDbValue(raw: String): Float? {
            val cleaned = raw.trim().replace(',', '.')
            val token = Regex("""[-+]?\d+(?:\.\d+)?""").find(cleaned)?.value ?: return null
            return token.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(-60f, 24f)
        }

        internal fun parseReplayGainPeakValue(raw: String): Float? {
            val cleaned = raw.trim().replace(',', '.')
            val token = Regex("""[-+]?\d+(?:\.\d+)?""").find(cleaned)?.value ?: return null
            return token.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }?.coerceAtMost(10f)
        }

        internal fun extractId3v2ReplayGainFromTagBody(
            rawBody: ByteArray,
            majorVer: Int,
            unsync: Boolean,
            hasExtendedHeader: Boolean
        ): Pair<Float?, Float?> {
            if (majorVer < 3) return null to null
            val body = if (unsync) removeId3Unsync(rawBody) else rawBody
            var pos = 0
            if (hasExtendedHeader && body.size >= 4) {
                val extSize = if (majorVer >= 4) {
                    ((body[0].toInt() and 0x7F) shl 21) or
                        ((body[1].toInt() and 0x7F) shl 14) or
                        ((body[2].toInt() and 0x7F) shl 7) or
                        (body[3].toInt() and 0x7F)
                } else {
                    4 + (((body[0].toInt() and 0xFF) shl 24) or
                        ((body[1].toInt() and 0xFF) shl 16) or
                        ((body[2].toInt() and 0xFF) shl 8) or
                        (body[3].toInt() and 0xFF))
                }
                if (extSize in 4..body.size) pos = extSize
            }

            var gainDb: Float? = null
            var peak: Float? = null
            var rva2TrackGain: Float? = null

            while (pos + 10 <= body.size) {
                val frameId = String(body, pos, 4, Charsets.ISO_8859_1)
                if (frameId[0] == '\u0000') break
                val size = if (majorVer >= 4) {
                    ((body[pos + 4].toInt() and 0x7F) shl 21) or
                        ((body[pos + 5].toInt() and 0x7F) shl 14) or
                        ((body[pos + 6].toInt() and 0x7F) shl 7) or
                        (body[pos + 7].toInt() and 0x7F)
                } else {
                    ((body[pos + 4].toInt() and 0xFF) shl 24) or
                        ((body[pos + 5].toInt() and 0xFF) shl 16) or
                        ((body[pos + 6].toInt() and 0xFF) shl 8) or
                        (body[pos + 7].toInt() and 0xFF)
                }
                val frameFlagsLow = body[pos + 9].toInt() and 0xFF
                pos += 10
                if (size <= 0 || pos + size > body.size) break

                var payloadStart = pos
                val payloadEnd = pos + size
                if (majorVer >= 4 && (frameFlagsLow and 0x01) != 0 && payloadStart + 4 <= payloadEnd) {
                    payloadStart += 4
                }
                val frameBytes = if (majorVer >= 4 && (frameFlagsLow and 0x02) != 0) {
                    removeId3Unsync(body.copyOfRange(payloadStart, payloadEnd))
                } else {
                    body.copyOfRange(payloadStart, payloadEnd)
                }

                if (frameId == "TXXX" && frameBytes.size >= 3) {
                    val enc = frameBytes[0].toInt() and 0xFF
                    val descEnd = skipNullTerminatedString(frameBytes, 1, frameBytes.size, enc)
                    val descBytesEnd = if (enc == 1 || enc == 2) (descEnd - 2).coerceAtLeast(1) else (descEnd - 1).coerceAtLeast(1)
                    val desc = decodeId3Text(frameBytes, 1, descBytesEnd, enc).trim().lowercase()
                    val value = if (descEnd < frameBytes.size) {
                        decodeId3Text(frameBytes, descEnd, frameBytes.size, enc).trim()
                    } else ""
                    if (value.isNotEmpty()) {
                        when (desc) {
                            "replaygain_track_gain" -> parseReplayGainDbValue(value)?.let { gainDb = it }
                            "replaygain_track_peak" -> parseReplayGainPeakValue(value)?.let { peak = it }
                        }
                    }
                } else if (frameId == "RVA2" && frameBytes.size >= 5) {
                    val idEnd = skipNullTerminatedString(frameBytes, 0, frameBytes.size, 0)
                    val ident = decodeId3Text(frameBytes, 0, (idEnd - 1).coerceAtLeast(0), 0).trim().lowercase()
                    if ((ident == "track" || ident.isEmpty()) && idEnd + 4 <= frameBytes.size) {
                        val rawFixed = ((frameBytes[idEnd + 1].toInt() shl 8) or (frameBytes[idEnd + 2].toInt() and 0xFF)).toShort().toInt()
                        val dbVal = (rawFixed / 512.0f).coerceIn(-60f, 24f)
                        if (ident == "track" || rva2TrackGain == null) {
                            rva2TrackGain = dbVal
                        }
                    }
                }

                pos += size
            }
            return (gainDb ?: rva2TrackGain) to peak
        }

        private fun extractFlacReplayGainFromChannel(
            channel: java.nio.channels.FileChannel,
            fileLength: Long
        ): Pair<Float?, Float?> {
            channel.position(4L)
            val hdr = ByteArray(4)
            val hdrBuf = java.nio.ByteBuffer.wrap(hdr)
            while (channel.position() + 4L <= fileLength) {
                hdrBuf.clear()
                var r = 0
                while (r < 4) {
                    val n = channel.read(hdrBuf)
                    if (n <= 0) return null to null
                    r += n
                }
                val b0 = hdr[0].toInt() and 0xFF
                val isLast = (b0 and 0x80) != 0
                val blockType = b0 and 0x7F
                val length = ((hdr[1].toInt() and 0xFF) shl 16) or
                    ((hdr[2].toInt() and 0xFF) shl 8) or
                    (hdr[3].toInt() and 0xFF)
                val nextPos = channel.position() + length.toLong()
                if (length < 0 || nextPos > fileLength) break
                if (blockType == 4 && length in 8..4 * 1024 * 1024) {
                    val block = readChannelBytes(channel, length)
                    return parseVorbisCommentReplayGainBlock(block)
                } else {
                    channel.position(nextPos)
                }
                if (isLast) break
            }
            return null to null
        }

        internal fun parseVorbisCommentReplayGainBlock(block: ByteArray): Pair<Float?, Float?> {
            if (block.size < 8) return null to null
            val buf = java.nio.ByteBuffer.wrap(block).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val vendorLen = buf.int
            if (vendorLen < 0 || vendorLen > buf.remaining()) return null to null
            buf.position(buf.position() + vendorLen)
            if (buf.remaining() < 4) return null to null
            val count = buf.int.coerceAtMost(4096)
            var gainDb: Float? = null
            var r128GainDb: Float? = null
            var peak: Float? = null
            for (i in 0 until count) {
                if (buf.remaining() < 4) break
                val itemLen = buf.int
                if (itemLen <= 0 || itemLen > buf.remaining()) break
                val itemBytes = ByteArray(itemLen)
                buf.get(itemBytes)
                val entry = String(itemBytes, Charsets.UTF_8)
                val eq = entry.indexOf('=')
                if (eq > 0) {
                    val key = entry.substring(0, eq).uppercase()
                    val value = entry.substring(eq + 1).removePrefix("\uFEFF").trim()
                    if (value.isNotEmpty()) {
                        when (key) {
                            "REPLAYGAIN_TRACK_GAIN" -> parseReplayGainDbValue(value)?.let { gainDb = it }
                            "REPLAYGAIN_TRACK_PEAK" -> parseReplayGainPeakValue(value)?.let { peak = it }
                            "R128_TRACK_GAIN" -> {
                                value.toIntOrNull()?.let { q78 ->
                                    r128GainDb = ((q78 / 256.0f) + 5.0f).coerceIn(-60f, 24f)
                                }
                            }
                        }
                    }
                }
            }
            return (gainDb ?: r128GainDb) to peak
        }

        private fun extractVorbisCommentReplayGainFromBytes(bytes: ByteArray): Pair<Float?, Float?> {
            var gainDb: Float? = null
            var r128GainDb: Float? = null
            var peak: Float? = null
            val keys = listOf("REPLAYGAIN_TRACK_GAIN=", "REPLAYGAIN_TRACK_PEAK=", "R128_TRACK_GAIN=")
            for (kw in keys) {
                val target = kw.toByteArray(Charsets.ISO_8859_1)
                var searchFrom = 4
                while (true) {
                    val idx = indexOfBytesIgnoreCaseAscii(bytes, target, searchFrom)
                    if (idx < 4) break
                    val leLen = (bytes[idx - 4].toInt() and 0xFF) or
                        ((bytes[idx - 3].toInt() and 0xFF) shl 8) or
                        ((bytes[idx - 2].toInt() and 0xFF) shl 16) or
                        ((bytes[idx - 1].toInt() and 0xFF) shl 24)
                    val valueStart = idx + target.size
                    if (leLen in target.size..(bytes.size - idx) && leLen < 4096) {
                        val str = String(bytes, valueStart, leLen - target.size, Charsets.UTF_8)
                            .removePrefix("\uFEFF")
                            .trim()
                        when (kw) {
                            "REPLAYGAIN_TRACK_GAIN=" -> parseReplayGainDbValue(str)?.let { gainDb = it }
                            "REPLAYGAIN_TRACK_PEAK=" -> parseReplayGainPeakValue(str)?.let { peak = it }
                            "R128_TRACK_GAIN=" -> str.toIntOrNull()?.let { q78 ->
                                r128GainDb = ((q78 / 256.0f) + 5.0f).coerceIn(-60f, 24f)
                            }
                        }
                    }
                    searchFrom = idx + target.size
                }
            }
            return (gainDb ?: r128GainDb) to peak
        }

        private fun extractMp4ReplayGainFromChannel(
            channel: java.nio.channels.FileChannel,
            start: Long,
            end: Long,
            depth: Int = 0
        ): Pair<Float?, Float?> {
            if (depth > 8 || start >= end) return null to null
            var gainDb: Float? = null
            var peak: Float? = null
            var offset = start
            val hdr = java.nio.ByteBuffer.allocate(8)
            while (offset + 8L <= end) {
                hdr.clear()
                channel.position(offset)
                var r = 0
                while (r < 8) {
                    val n = channel.read(hdr)
                    if (n <= 0) return gainDb to peak
                    r += n
                }
                hdr.flip()
                val rawSize = hdr.int.toLong() and 0xFFFFFFFFL
                val typeBytes = ByteArray(4)
                hdr.get(typeBytes)
                var headerSize = 8L
                var boxSize = rawSize
                if (rawSize == 1L) {
                    if (offset + 16L > end) break
                    val ext = java.nio.ByteBuffer.allocate(8)
                    channel.read(ext)
                    ext.flip()
                    boxSize = ext.long
                    headerSize = 16L
                } else if (rawSize == 0L) {
                    boxSize = end - offset
                }
                if (boxSize < headerSize || offset + boxSize > end) break
                val payloadStart = offset + headerSize
                val payloadEnd = offset + boxSize
                val boxType = String(typeBytes, Charsets.ISO_8859_1)

                when {
                    boxType == "moov" || boxType == "udta" || boxType == "ilst" -> {
                        val sub = extractMp4ReplayGainFromChannel(channel, payloadStart, payloadEnd, depth + 1)
                        if (sub.first != null && gainDb == null) gainDb = sub.first
                        if (sub.second != null && peak == null) peak = sub.second
                    }
                    boxType == "meta" -> {
                        val subFull = extractMp4ReplayGainFromChannel(channel, payloadStart + 4L, payloadEnd, depth + 1)
                        if (subFull.first != null || subFull.second != null) {
                            if (subFull.first != null && gainDb == null) gainDb = subFull.first
                            if (subFull.second != null && peak == null) peak = subFull.second
                        } else {
                            val subDir = extractMp4ReplayGainFromChannel(channel, payloadStart, payloadEnd, depth + 1)
                            if (subDir.first != null && gainDb == null) gainDb = subDir.first
                            if (subDir.second != null && peak == null) peak = subDir.second
                        }
                    }
                    boxType == "----" -> {
                        val subFreeform = parseMp4FreeformReplayGainAtom(channel, payloadStart, payloadEnd)
                        if (subFreeform.first != null && gainDb == null) gainDb = subFreeform.first
                        if (subFreeform.second != null && peak == null) peak = subFreeform.second
                    }
                }
                if (gainDb != null && peak != null) return gainDb to peak
                offset = payloadEnd
            }
            return gainDb to peak
        }

        private fun parseMp4FreeformReplayGainAtom(
            channel: java.nio.channels.FileChannel,
            start: Long,
            end: Long
        ): Pair<Float?, Float?> {
            var nameLower = ""
            var dataValue = ""
            var offset = start
            val hdr = java.nio.ByteBuffer.allocate(8)
            while (offset + 8L <= end) {
                hdr.clear()
                channel.position(offset)
                var r = 0
                while (r < 8) {
                    val n = channel.read(hdr)
                    if (n <= 0) return null to null
                    r += n
                }
                hdr.flip()
                val rawSize = hdr.int.toLong() and 0xFFFFFFFFL
                val typeBytes = ByteArray(4)
                hdr.get(typeBytes)
                if (rawSize < 8L || offset + rawSize > end) break
                val boxType = String(typeBytes, Charsets.ISO_8859_1)
                val payloadStart = offset + 8L
                val payloadEnd = offset + rawSize
                if (boxType == "name" && payloadStart + 4L < payloadEnd) {
                    val len = (payloadEnd - payloadStart - 4L).toInt().coerceIn(0, 256)
                    channel.position(payloadStart + 4L)
                    nameLower = String(readChannelBytes(channel, len), Charsets.UTF_8).trim().lowercase()
                } else if (boxType == "data" && payloadStart + 8L < payloadEnd) {
                    val len = (payloadEnd - payloadStart - 8L).toInt().coerceIn(0, 256)
                    channel.position(payloadStart + 8L)
                    dataValue = decodeTextWithBomDetection(readChannelBytes(channel, len)).trim()
                }
                offset = payloadEnd
            }
            return when {
                nameLower == "replaygain_track_gain" -> parseReplayGainDbValue(dataValue) to null
                nameLower == "replaygain_track_peak" -> null to parseReplayGainPeakValue(dataValue)
                else -> null to null
            }
        }
    }
}
