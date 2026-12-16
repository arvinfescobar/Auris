package com.example.data.art

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import coil.ImageLoader
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.ImageRequest
import coil.size.Scale
import com.example.data.model.Track
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 6-Stage Cinencci Artwork Pipeline:
 * 1. Extract artwork (embedded tags or external cover files) WITHOUT immediately decoding to pixels.
 * 2. Inspect image metadata (dimensions, MIME type, encoding, bit depth, animation, color profile).
 * 3. Decode with downsampling DURING decoding (`ImageDecoder.setTargetSize` / `inSampleSize`), never post-decode.
 * 4. Validate bitmap (non-null, non-recycled, valid dimensions, bounded memory allocation).
 * 5. Render artwork through Compose using a memory-bounded Coil ImageLoader pipeline.
 * 6. Fallback automatically across decoders (`ImageDecoder` -> `BitmapFactory` -> lower-resolution decode -> track source fallback).
 */
object ArtworkManager {

    private const val TAG = "ArtworkManager"
    private const val MAX_DISK_CACHE_BYTES = 32 * 1024 * 1024L // 32 MB
    private const val MAX_SINGLE_BITMAP_BYTES = 8 * 1024 * 1024 // 8 MB standard safety ceiling
    private const val MAX_RAW_BITMAP_BYTES = 24 * 1024 * 1024 // 24 MB raw high-res ceiling on capable 64-bit devices
    private const val MISS_CACHE_TTL_MS = 30_000L

    // Conservative memory cache: 1/12 of available app heap, clamped to 4MB..16MB
    private val maxMemoryBytes = (Runtime.getRuntime().maxMemory() / 12)
        .coerceIn(4 * 1024 * 1024L, 16 * 1024 * 1024L)
        .toInt()

    private val memoryCache = object : LruCache<String, Bitmap>(maxMemoryBytes) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int {
            return bitmap.allocationByteCount.coerceAtLeast(bitmap.byteCount)
        }
    }

    private data class ResolvedCacheEntry(
        val path: String?,
        val recordedAtMs: Long
    )

    private val metadataCache = LruCache<String, ArtworkMetadata>(256)
    private val resolvedTrackCache = ConcurrentHashMap<String, ResolvedCacheEntry>()

    @Volatile
    private var sharedImageLoader: ImageLoader? = null

    fun getOrCreateImageLoader(context: Context): ImageLoader {
        sharedImageLoader?.let { return it }
        return synchronized(this) {
            sharedImageLoader ?: ImageLoader.Builder(context.applicationContext)
                .memoryCache {
                    MemoryCache.Builder(context.applicationContext)
                        .maxSizeBytes(maxMemoryBytes)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(File(context.applicationContext.cacheDir, "coil_artwork_cache"))
                        .maxSizeBytes(MAX_DISK_CACHE_BYTES)
                        .build()
                }
                .allowRgb565(true)
                .crossfade(160)
                .build()
                .also { sharedImageLoader = it }
        }
    }

    /**
     * Stage 1: Persist extracted raw artwork bytes WITHOUT decoding into a Bitmap.
     */
    fun persistRawArtworkBytes(
        context: Context,
        hash: String,
        bytes: ByteArray,
        extensionHint: String? = null
    ): String? {
        if (bytes.isEmpty()) return null
        return try {
            val artDir = File(context.cacheDir, "artwork").apply { mkdirs() }
            val (_, detectedExt) = ArtworkExtractor.inferMimeAndExtension(bytes)
            val ext = extensionHint?.takeIf { it.isNotBlank() } ?: detectedExt
            val artFile = File(artDir, "art_$hash.$ext")
            if (artFile.exists() && artFile.length() == bytes.size.toLong()) {
                return artFile.absolutePath
            }
            pruneDiskCacheIfNeeded(artDir, bytes.size.toLong())
            artFile.writeBytes(bytes)
            artFile.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "Error persisting raw artwork bytes", e)
            null
        }
    }

    const val LIBRARY_THUMBNAIL_MAX_PX = 512
    const val NOW_PLAYING_DISPLAY_MAX_PX = 1080

    /**
     * Stage D Thumbnail & Display Cache Generator:
     * Inspects image bounds without full-resolution pixel allocation, decodes downsampled artwork
     * (up to 512px for list thumbnails or 1080px for Now Playing display) without upscaling,
     * and persists compressed artwork on disk.
     */
    fun persistThumbnailArtwork(
        context: Context,
        cacheKey: String,
        bytes: ByteArray,
        maxDimension: Int = LIBRARY_THUMBNAIL_MAX_PX
    ): String? {
        if (bytes.isEmpty()) return null
        val safeKey = cacheKey.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val targetDim = maxDimension.coerceIn(128, NOW_PLAYING_DISPLAY_MAX_PX)
        val filePrefix = if (targetDim > LIBRARY_THUMBNAIL_MAX_PX) "disp1080_" else "thumb_"
        val artDir = File(context.cacheDir, "artwork").apply { mkdirs() }
        val thumbFile = File(artDir, "$filePrefix$safeKey.jpg")
        if (thumbFile.exists() && thumbFile.length() > 0L) {
            return thumbFile.absolutePath
        }
        val pngFile = File(artDir, "$filePrefix$safeKey.png")
        if (pngFile.exists() && pngFile.length() > 0L) {
            return pngFile.absolutePath
        }

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        } catch (_: Throwable) {}

        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) {
            // Fall back to bounded raw persist if JVM/unusual image container lacks BitmapFactory bounds
            return if (bytes.size <= 512 * 1024) {
                persistRawArtworkBytes(context, safeKey, bytes)
            } else null
        }

        val (_, detectedExt) = ArtworkExtractor.inferMimeAndExtension(bytes)
        val hasAlpha = detectedExt == "png" || detectedExt == "webp"
        val sampleSize = calculateInSampleSize(rawW, rawH, targetDim, targetDim)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = if (hasAlpha) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
            inMutable = false
        }

        var decoded: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
            if (decoded == null || decoded.isRecycled || decoded.width <= 0 || decoded.height <= 0) {
                return null
            }
            val finalBmp = if (decoded.width > targetDim || decoded.height > targetDim) {
                val ratio = minOf(
                    targetDim.toFloat() / decoded.width.coerceAtLeast(1),
                    targetDim.toFloat() / decoded.height.coerceAtLeast(1)
                )
                val outW = (decoded.width * ratio).toInt().coerceAtLeast(1)
                val outH = (decoded.height * ratio).toInt().coerceAtLeast(1)
                scaled = Bitmap.createScaledBitmap(decoded, outW, outH, true)
                scaled
            } else {
                decoded
            }

            val outTarget = if (hasAlpha) pngFile else thumbFile
            val compressFmt = if (hasAlpha) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            val quality = if (hasAlpha) 90 else 84
            pruneDiskCacheIfNeeded(artDir, 65536L)
            outTarget.outputStream().use { fos ->
                finalBmp.compress(compressFmt, quality, fos)
            }
            if (outTarget.exists() && outTarget.length() > 0L) outTarget.absolutePath else null
        } catch (oom: OutOfMemoryError) {
            Log.w(TAG, "OOM avoided while generating artwork thumbnail for $safeKey", oom)
            clearMemoryCache()
            null
        } catch (t: Throwable) {
            Log.d(TAG, "Thumbnail generation fallback for $safeKey: ${t.message}")
            null
        } finally {
            if (scaled != null && scaled !== decoded && !scaled.isRecycled) {
                scaled.recycle()
            }
            if (decoded != null && !decoded.isRecycled) {
                decoded.recycle()
            }
        }
    }

    /**
     * Checks whether a cached thumbnail already exists for a shared album key before decoding again.
     */
    fun findReusableAlbumThumbnail(context: Context, albumCacheKey: String): String? {
        if (albumCacheKey.isBlank()) return null
        val safeKey = albumCacheKey.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val artDir = File(context.cacheDir, "artwork")
        val jpg = File(artDir, "thumb_$safeKey.jpg")
        if (jpg.exists() && jpg.length() > 0L) return jpg.absolutePath
        val png = File(artDir, "thumb_$safeKey.png")
        if (png.exists() && png.length() > 0L) return png.absolutePath
        return null
    }

    /**
     * Checks whether a cached 1080x1080 Now Playing display cover already exists before decoding again.
     */
    fun findReusableDisplayArtwork1080(context: Context, cacheKey: String): String? {
        if (cacheKey.isBlank()) return null
        val safeKey = cacheKey.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val artDir = File(context.cacheDir, "artwork")
        val jpg = File(artDir, "disp1080_$safeKey.jpg")
        if (jpg.exists() && jpg.length() > 0L) return jpg.absolutePath
        val png = File(artDir, "disp1080_$safeKey.png")
        if (png.exists() && png.length() > 0L) return png.absolutePath
        return null
    }

    /**
     * Backward-compatible Stage 1 entry point: extracts and persists raw artwork bytes without immediate decoding.
     */
    @Suppress("UNUSED_PARAMETER")
    fun saveArtworkBytesToDisk(
        context: Context,
        hash: String,
        bytes: ByteArray,
        maxDimension: Int = 512
    ): String? {
        return persistRawArtworkBytes(context, hash, bytes)
    }

    /**
     * Stage 1 fallback resolver for tracks whose artworkUri wasn't persisted yet, points to a smaller
     * list thumbnail when Now Playing 1080px or Raw Cover Art is requested, or whose cached file vanished.
     */
    fun resolveArtworkSourceForTrackSync(
        context: Context,
        track: Track?,
        rawArtworkEnabled: Boolean = false,
        targetSizePx: Int = LIBRARY_THUMBNAIL_MAX_PX
    ): String? {
        if (track == null) return null

        val rawAllowed = rawArtworkEnabled && RawArtworkCapabilityEvaluator.evaluate(context).isSupported
        val preferDisplay1080 = !rawAllowed && targetSizePx >= 600
        val desiredTier = when {
            rawAllowed -> "raw"
            preferDisplay1080 -> "1080"
            else -> "512"
        }

        val existing = track.artworkUri
        val existingIsThumb = !existing.isNullOrBlank() && existing.substringAfterLast('/').startsWith("thumb_")
        if (!existing.isNullOrBlank() && !(rawAllowed && existingIsThumb) && !(preferDisplay1080 && existingIsThumb)) {
            if (isSourceAccessible(context, existing)) return existing
        }

        if (preferDisplay1080) {
            findReusableDisplayArtwork1080(context, track.signatureHash)?.let { cached1080 ->
                if (isSourceAccessible(context, cached1080)) return cached1080
            }
        }

        val cacheKey = "${track.signatureHash}|${track.filePath}|${track.uri}|tier=$desiredTier"
        val now = System.currentTimeMillis()
        resolvedTrackCache[cacheKey]?.let { entry ->
            if (entry.path != null && isSourceAccessible(context, entry.path)) {
                return entry.path
            }
            if (entry.path == null && (now - entry.recordedAtMs) < MISS_CACHE_TTL_MS) {
                if (!existing.isNullOrBlank() && isSourceAccessible(context, existing)) return existing
                return null
            }
        }

        val extracted = ArtworkExtractor.extractArtwork(
            context = context,
            filePath = track.filePath,
            contentUri = track.uri
        )
        val resolved = when (extracted) {
            is ArtworkExtractor.ExtractedArtwork.EmbeddedBytes -> {
                when {
                    rawAllowed ->
                        persistRawArtworkBytes(context, track.signatureHash, extracted.bytes, extracted.extension)
                    preferDisplay1080 ->
                        persistThumbnailArtwork(context, track.signatureHash, extracted.bytes, maxDimension = NOW_PLAYING_DISPLAY_MAX_PX)
                            ?: persistRawArtworkBytes(context, track.signatureHash, extracted.bytes, extracted.extension)
                    else ->
                        persistThumbnailArtwork(context, track.signatureHash, extracted.bytes, maxDimension = LIBRARY_THUMBNAIL_MAX_PX)
                            ?: persistRawArtworkBytes(context, track.signatureHash, extracted.bytes, extracted.extension)
                }
            }
            is ArtworkExtractor.ExtractedArtwork.ExternalUri -> extracted.uriOrPath
            null -> null
        }

        if (resolved != null) {
            resolvedTrackCache[cacheKey] = ResolvedCacheEntry(resolved, now)
            return resolved
        }

        if (!existing.isNullOrBlank() && isSourceAccessible(context, existing)) {
            return existing
        }

        resolvedTrackCache[cacheKey] = ResolvedCacheEntry(null, now)
        return null
    }

    suspend fun resolveArtworkSourceForTrack(
        context: Context,
        track: Track?,
        rawArtworkEnabled: Boolean = false,
        targetSizePx: Int = LIBRARY_THUMBNAIL_MAX_PX
    ): String? = withContext(Dispatchers.IO) {
        val direct = resolveArtworkSourceForTrackSync(context, track, rawArtworkEnabled, targetSizePx)
        if (direct != null) return@withContext direct
        if (track != null && track.album.isNotBlank() && !track.album.equals("Unknown Album", ignoreCase = true)) {
            val siblingUri = try {
                com.example.data.db.AppDatabase.getDatabase(context)
                    .trackDao()
                    .findSiblingAlbumArtworkUri(track.album, track.id)
            } catch (_: Exception) {
                null
            }
            if (!siblingUri.isNullOrBlank() && isSourceAccessible(context, siblingUri)) {
                val rawAllowed = rawArtworkEnabled && RawArtworkCapabilityEvaluator.evaluate(context).isSupported
                val tier = when {
                    rawAllowed -> "raw"
                    targetSizePx >= 600 -> "1080"
                    else -> "512"
                }
                val cacheKey = "${track.signatureHash}|${track.filePath}|${track.uri}|tier=$tier"
                resolvedTrackCache[cacheKey] = ResolvedCacheEntry(siblingUri, System.currentTimeMillis())
                return@withContext siblingUri
            }
        }
        null
    }

    /**
     * Stage 2: Inspect artwork metadata (dimensions, MIME type, encoding, bit depth, animation, color profile)
     * without allocating a full-resolution Bitmap.
     */
    fun inspectMetadataSync(context: Context, source: String?): ArtworkMetadata? {
        if (source.isNullOrBlank()) return null
        metadataCache.get(source)?.let { return it }
        val meta = ArtworkExtractor.inspectImageMetadataFromSource(context, source)
        if (meta != null) {
            metadataCache.put(source, meta)
        }
        return meta
    }

    suspend fun inspectMetadata(context: Context, source: String?): ArtworkMetadata? = withContext(Dispatchers.IO) {
        inspectMetadataSync(context, source)
    }

    /**
     * Legacy overload without Context (supports local file paths cleanly).
     */
    suspend fun loadSampledBitmap(
        filePath: String?,
        targetWidth: Int = 320,
        targetHeight: Int = 320
    ): Bitmap? = loadSampledBitmap(
        context = null,
        source = filePath,
        targetWidth = targetWidth,
        targetHeight = targetHeight,
        trackFallback = null
    )

    /**
     * Stages 2 + 3 + 4 + 6 (Async IO wrapper).
     */
    suspend fun loadSampledBitmap(
        context: Context?,
        source: String?,
        targetWidth: Int = 320,
        targetHeight: Int = 320,
        trackFallback: Track? = null,
        rawArtworkEnabled: Boolean = false
    ): Bitmap? = withContext(Dispatchers.IO) {
        loadSampledBitmapBlocking(context, source, targetWidth, targetHeight, trackFallback, rawArtworkEnabled)
    }

    /**
     * Stages 2 + 3 + 4 + 6:
     * Inspect metadata -> decode directly with downsampling (or bounded full-res when rawArtworkEnabled is allowed)
     * -> validate bitmap -> cascade across decoders, lower resolutions, and track source re-extraction on failure.
     */
    fun loadSampledBitmapBlocking(
        context: Context?,
        source: String?,
        targetWidth: Int = 320,
        targetHeight: Int = 320,
        trackFallback: Track? = null,
        rawArtworkEnabled: Boolean = false
    ): Bitmap? {
        val rawReport = if (rawArtworkEnabled && context != null) {
            RawArtworkCapabilityEvaluator.evaluate(context)
        } else null
        val useRaw = rawReport?.isSupported == true
        val reqW = if (useRaw) maxOf(targetWidth, rawReport!!.maxRecommendedPx) else targetWidth.coerceAtLeast(32)
        val reqH = if (useRaw) maxOf(targetHeight, rawReport!!.maxRecommendedPx) else targetHeight.coerceAtLeast(32)
        val maxBitmapBytes = if (useRaw) MAX_RAW_BITMAP_BYTES else MAX_SINGLE_BITMAP_BYTES

        val candidateSources = linkedSetOf<String>()
        if (useRaw && context != null && trackFallback != null) {
            resolveArtworkSourceForTrackSync(context, trackFallback, rawArtworkEnabled = true, targetSizePx = reqW)?.let {
                candidateSources.add(it)
            }
        } else if (context != null && trackFallback != null && reqW >= 600) {
            resolveArtworkSourceForTrackSync(context, trackFallback, rawArtworkEnabled = false, targetSizePx = reqW)?.let {
                candidateSources.add(it)
            }
        }
        if (!source.isNullOrBlank()) candidateSources.add(source)
        if (context != null && trackFallback != null) {
            resolveArtworkSourceForTrackSync(context, trackFallback, rawArtworkEnabled = false, targetSizePx = reqW)?.let {
                candidateSources.add(it)
            }
        }
        if (candidateSources.isEmpty()) return null

        for (resolvedSource in candidateSources) {
            val cacheKey = "${resolvedSource}_${reqW}x${reqH}_raw=$useRaw"
            synchronized(memoryCache) {
                val cached = memoryCache.get(cacheKey)
                if (validateBitmap(cached, maxAllocationBytes = maxBitmapBytes)) {
                    return cached
                }
            }

            // Stage 2: Inspect metadata before decoding
            val metadata = if (context != null) {
                inspectMetadataSync(context, resolvedSource)
            } else {
                inspectLocalFileMetadata(resolvedSource)
            }

            // Stage 3 + 4 + 6: Cascade decoders & resolutions cleanly (never upscaling past original dimensions)
            val attempts = if (useRaw) {
                listOf(
                    reqW to reqH,
                    768 to 768,
                    384 to 384
                ).distinct()
            } else {
                listOf(
                    reqW to reqH,
                    maxOf(64, reqW / 2) to maxOf(64, reqH / 2),
                    maxOf(48, reqW / 4) to maxOf(48, reqH / 4)
                ).distinct()
            }

            for ((idx, dims) in attempts.withIndex()) {
                val (w, h) = dims
                val forceLowMem = idx > 0 || !useRaw

                // Decoder 1: Android ImageDecoder (API 28+) with hardware-free software target size downsampling
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val decoded = decodeWithImageDecoder(context, resolvedSource, metadata, w, h, forceLowMem)
                    if (validateBitmap(decoded, maxWidth = w, maxHeight = h, maxAllocationBytes = maxBitmapBytes)) {
                        cacheBitmap(cacheKey, decoded!!)
                        return decoded
                    } else if (decoded != null && !decoded.isRecycled) {
                        decoded.recycle()
                    }
                }

                // Decoder 2: BitmapFactory with inSampleSize downsampling during decode
                val bfDecoded = decodeWithBitmapFactory(context, resolvedSource, metadata, w, h, forceLowMem)
                if (validateBitmap(bfDecoded, maxWidth = w, maxHeight = h, maxAllocationBytes = maxBitmapBytes)) {
                    cacheBitmap(cacheKey, bfDecoded!!)
                    return bfDecoded
                } else if (bfDecoded != null && !bfDecoded.isRecycled) {
                    bfDecoded.recycle()
                }
            }

            // Stage 6 Source Fallback: MediaStore thumbnail API (API 29+)
            if (context != null && resolvedSource.startsWith("content://")) {
                val thumb = ArtworkExtractor.tryLoadPlatformThumbnail(context, resolvedSource, reqW, reqH)
                if (validateBitmap(thumb, maxAllocationBytes = maxBitmapBytes)) {
                    cacheBitmap(cacheKey, thumb!!)
                    return thumb
                }
            }
        }

        if (context != null && trackFallback != null && trackFallback.uri.isNotBlank()) {
            val thumb = ArtworkExtractor.tryLoadPlatformThumbnail(context, trackFallback.uri, targetWidth.coerceAtLeast(64), targetHeight.coerceAtLeast(64))
            if (validateBitmap(thumb, maxAllocationBytes = maxBitmapBytes)) {
                cacheBitmap("${trackFallback.uri}_${targetWidth}x${targetHeight}", thumb!!)
                return thumb
            }
        }

        return null
    }

    private fun inspectLocalFileMetadata(filePath: String): ArtworkMetadata? {
        val f = File(filePath)
        if (!f.exists() || !f.canRead() || f.length() == 0L) return null
        return try {
            val bytes = f.inputStream().use { stream ->
                val maxRead = minOf(f.length(), 131072L).toInt()
                val buf = ByteArray(maxRead)
                var total = 0
                while (total < maxRead) {
                    val r = stream.read(buf, total, maxRead - total)
                    if (r <= 0) break
                    total += r
                }
                if (total == maxRead) buf else buf.copyOf(total)
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(filePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val (mime, _) = ArtworkExtractor.inferMimeAndExtension(bytes)
            ArtworkMetadata(
                width = bounds.outWidth,
                height = bounds.outHeight,
                mimeType = bounds.outMimeType ?: mime,
                encoding = bounds.outMimeType ?: mime,
                bitDepth = 24,
                isAnimated = false,
                hasAlpha = mime == "image/png" || mime == "image/webp" || mime == "image/gif",
                colorProfile = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    bounds.outColorSpace?.name ?: "sRGB"
                } else "sRGB",
                byteSize = f.length()
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeWithImageDecoder(
        context: Context?,
        source: String,
        metadata: ArtworkMetadata?,
        targetWidth: Int,
        targetHeight: Int,
        forceLowMem: Boolean
    ): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return try {
            val imgSource = when {
                source.startsWith("content://") -> {
                    val ctx = context ?: return null
                    ImageDecoder.createSource(ctx.contentResolver, Uri.parse(source))
                }
                source.startsWith("file://") -> {
                    val path = source.removePrefix("file://")
                    val f = File(path)
                    if (!f.exists() || !f.canRead() || f.length() == 0L) return null
                    ImageDecoder.createSource(f)
                }
                else -> {
                    val f = File(source)
                    if (!f.exists() || !f.canRead() || f.length() == 0L) return null
                    ImageDecoder.createSource(f)
                }
            }

            ImageDecoder.decodeBitmap(imgSource) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val rawW = metadata?.width?.takeIf { it > 0 } ?: info.size.width
                val rawH = metadata?.height?.takeIf { it > 0 } ?: info.size.height
                if (rawW > targetWidth || rawH > targetHeight) {
                    val ratio = minOf(
                        targetWidth.toFloat() / rawW.coerceAtLeast(1),
                        targetHeight.toFloat() / rawH.coerceAtLeast(1)
                    )
                    val outW = (rawW * ratio).toInt().coerceAtLeast(1)
                    val outH = (rawH * ratio).toInt().coerceAtLeast(1)
                    decoder.setTargetSize(outW, outH)
                }
                if (forceLowMem || (metadata?.hasAlpha == false && targetWidth <= 512)) {
                    decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_LOW_RAM
                }
            }
        } catch (oom: OutOfMemoryError) {
            Log.w(TAG, "ImageDecoder OOM prevented for $source", oom)
            clearMemoryCache()
            null
        } catch (t: Throwable) {
            Log.d(TAG, "ImageDecoder fallback triggered for $source: ${t.message}")
            null
        }
    }

    private fun decodeWithBitmapFactory(
        context: Context?,
        source: String,
        metadata: ArtworkMetadata?,
        targetWidth: Int,
        targetHeight: Int,
        forceRgb565: Boolean
    ): Bitmap? {
        return try {
            val isContent = source.startsWith("content://")
            val cleanPath = if (source.startsWith("file://")) source.removePrefix("file://") else source

            val (rawW, rawH) = if (metadata != null && metadata.width > 0 && metadata.height > 0) {
                metadata.width to metadata.height
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                if (isContent) {
                    val ctx = context ?: return null
                    ctx.contentResolver.openInputStream(Uri.parse(source))?.use {
                        BitmapFactory.decodeStream(it, null, bounds)
                    }
                } else {
                    val f = File(cleanPath)
                    if (!f.exists() || !f.canRead() || f.length() == 0L) return null
                    BitmapFactory.decodeFile(cleanPath, bounds)
                }
                bounds.outWidth to bounds.outHeight
            }

            if (rawW <= 0 || rawH <= 0) return null

            val sampleSize = calculateInSampleSize(rawW, rawH, targetWidth, targetHeight)
            val preferRgb565 = forceRgb565 || (metadata?.hasAlpha != true && targetWidth <= 512)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = if (preferRgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
                inDither = true
                inMutable = false
            }

            if (isContent) {
                val ctx = context ?: return null
                ctx.contentResolver.openInputStream(Uri.parse(source))?.use {
                    BitmapFactory.decodeStream(it, null, decodeOpts)
                }
            } else {
                BitmapFactory.decodeFile(cleanPath, decodeOpts)
            }
        } catch (oom: OutOfMemoryError) {
            Log.e(TAG, "BitmapFactory OOM prevented for $source", oom)
            clearMemoryCache()
            null
        } catch (t: Throwable) {
            Log.w(TAG, "BitmapFactory decode failed for $source: ${t.message}")
            null
        }
    }

    internal fun calculateInSampleSize(rawWidth: Int, rawHeight: Int, reqWidth: Int, reqHeight: Int): Int {
        var inSampleSize = 1
        val safeReqW = reqWidth.coerceAtLeast(1)
        val safeReqH = reqHeight.coerceAtLeast(1)
        if (rawHeight > safeReqH || rawWidth > safeReqW) {
            while ((rawHeight / inSampleSize) > safeReqH || (rawWidth / inSampleSize) > safeReqW) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    /**
     * Stage 4: Validate bitmap dimensions, allocation size, and non-recycled state.
     */
    fun validateBitmap(
        bitmap: Bitmap?,
        maxWidth: Int = Int.MAX_VALUE,
        maxHeight: Int = Int.MAX_VALUE,
        maxAllocationBytes: Int = MAX_SINGLE_BITMAP_BYTES
    ): Boolean {
        if (bitmap == null || bitmap.isRecycled) return false
        if (bitmap.width <= 0 || bitmap.height <= 0) return false
        if (bitmap.width > maxWidth || bitmap.height > maxHeight) {
            Log.d(TAG, "Decoded bitmap (${bitmap.width}x${bitmap.height}) exceeded target (${maxWidth}x${maxHeight}); falling back")
            return false
        }
        val bytes = bitmap.allocationByteCount
        if (bytes <= 0 || bytes > maxAllocationBytes) {
            Log.w(TAG, "Rejected oversized or invalid bitmap (${bitmap.width}x${bitmap.height}, ${bytes}B)")
            return false
        }
        return true
    }

    private fun cacheBitmap(key: String, bitmap: Bitmap) {
        synchronized(memoryCache) {
            memoryCache.put(key, bitmap)
        }
    }

    private fun isSourceAccessible(context: Context, source: String): Boolean {
        return if (source.startsWith("content://")) {
            isUriAccessible(context, source)
        } else {
            val path = if (source.startsWith("file://")) source.removePrefix("file://") else source
            val f = File(path)
            f.exists() && f.canRead() && f.length() > 0L
        }
    }

    private fun isUriAccessible(context: Context, uriStr: String): Boolean {
        return try {
            context.contentResolver.openAssetFileDescriptor(Uri.parse(uriStr), "r")?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun pruneDiskCacheIfNeeded(dir: File, newBytes: Long) {
        try {
            val files = dir.listFiles() ?: return
            var totalBytes = files.sumOf { it.length() }
            if (totalBytes + newBytes > MAX_DISK_CACHE_BYTES) {
                val sorted = files.sortedBy { it.lastModified() }
                for (file in sorted) {
                    val len = file.length()
                    if (file.delete()) {
                        totalBytes -= len
                        if (totalBytes + newBytes <= MAX_DISK_CACHE_BYTES * 0.8) break
                    }
                }
            }
        } catch (_: Exception) {}
    }

    @Suppress("DEPRECATION")
    fun onTrimMemory(level: Int) {
        synchronized(memoryCache) {
            when {
                level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                    memoryCache.evictAll()
                }
                level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                    level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                    memoryCache.trimToSize(maxMemoryBytes / 3)
                }
                level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> {
                    memoryCache.trimToSize(maxMemoryBytes / 2)
                }
            }
        }
    }

    fun clearMemoryCache() {
        synchronized(memoryCache) {
            memoryCache.evictAll()
        }
        metadataCache.evictAll()
        resolvedTrackCache.clear()
        sharedImageLoader?.memoryCache?.clear()
    }
}

/**
 * Stage 5 + Stage 6 Compose Renderer:
 * Memory-efficient Coil rendering pipeline with exact downsampled target size and automatic
 * fallback to multi-decoder + lower-resolution decoding and track cover re-extraction.
 */
@Composable
fun CinencciArtworkImage(
    artworkUri: String?,
    artworkDrawable: String? = null,
    track: Track? = null,
    targetSizePx: Int = 384,
    rawArtworkEnabled: Boolean = false,
    contentDescription: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
    modifier: Modifier = Modifier,
    placeholder: @Composable () -> Unit = {}
) {
    val context = LocalContext.current
    val rawReport = remember(rawArtworkEnabled) {
        if (rawArtworkEnabled) RawArtworkCapabilityEvaluator.evaluate(context) else null
    }
    val useRaw = rawArtworkEnabled && rawReport?.isSupported == true
    val effectiveTargetPx = remember(targetSizePx, useRaw, rawReport) {
        if (useRaw) maxOf(targetSizePx, rawReport!!.maxRecommendedPx) else targetSizePx
    }

    val preferHighQualityConfig = useRaw || effectiveTargetPx >= 600
    val preferDisplay1080Source = !useRaw && effectiveTargetPx >= 600 &&
        !artworkUri.isNullOrBlank() && artworkUri.substringAfterLast('/').startsWith("thumb_")

    var resolvedSource by remember(artworkUri, track?.id, track?.uri, track?.filePath, useRaw, effectiveTargetPx) {
        mutableStateOf(
            if ((useRaw || preferDisplay1080Source) && track != null) null
            else artworkUri?.takeIf { it.isNotBlank() }
        )
    }
    var fallbackBitmap by remember(artworkUri, track?.id, effectiveTargetPx, useRaw) {
        mutableStateOf<ImageBitmap?>(null)
    }
    var coilFailed by remember(resolvedSource, effectiveTargetPx, useRaw) { mutableStateOf(false) }

    // Rescue missing artwork (sibling album art, embedded tag, MediaStore) or upgrade to 1080px / raw source
    LaunchedEffect(artworkUri, track?.id, track?.uri, track?.filePath, useRaw, effectiveTargetPx) {
        if (track != null && (resolvedSource == null || useRaw || preferDisplay1080Source)) {
            resolvedSource = ArtworkManager.resolveArtworkSourceForTrack(
                context = context,
                track = track,
                rawArtworkEnabled = useRaw,
                targetSizePx = effectiveTargetPx
            ) ?: artworkUri?.takeIf { it.isNotBlank() }
        }
    }

    val imageData: Any? = remember(resolvedSource) {
        val src = resolvedSource ?: return@remember null
        when {
            src.startsWith("content://") -> Uri.parse(src)
            src.startsWith("file://") -> File(src.removePrefix("file://"))
            else -> File(src)
        }
    }

    val imageLoader = remember(context) { ArtworkManager.getOrCreateImageLoader(context) }
    val imageRequest = remember(imageData, effectiveTargetPx, preferHighQualityConfig) {
        if (imageData == null) null
        else ImageRequest.Builder(context)
            .data(imageData)
            .size(effectiveTargetPx.coerceAtLeast(64), effectiveTargetPx.coerceAtLeast(64))
            .scale(Scale.FIT)
            .allowRgb565(!preferHighQualityConfig)
            .bitmapConfig(if (preferHighQualityConfig) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565)
            .allowHardware(false)
            .build()
    }

    val coilPainter = if (imageRequest != null) {
        rememberAsyncImagePainter(model = imageRequest, imageLoader = imageLoader)
    } else null

    val coilState = coilPainter?.state

    // Stage 6 automatic fallback when Coil fails or image needs multi-decoder / lower-res rescue
    LaunchedEffect(coilState, resolvedSource, track?.id, effectiveTargetPx, useRaw) {
        if (coilState is AsyncImagePainter.State.Error) {
            coilFailed = true
            val bmp = ArtworkManager.loadSampledBitmap(
                context = context,
                source = resolvedSource,
                targetWidth = effectiveTargetPx,
                targetHeight = effectiveTargetPx,
                trackFallback = track,
                rawArtworkEnabled = useRaw
            )
            fallbackBitmap = bmp?.asImageBitmap()
        } else if (coilState is AsyncImagePainter.State.Success) {
            coilFailed = false
            fallbackBitmap = null
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        val fb = fallbackBitmap
        if (fb != null) {
            Image(
                bitmap = fb,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
        } else if (coilPainter != null && !coilFailed) {
            Image(
                painter = coilPainter,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
            if (coilState is AsyncImagePainter.State.Loading || coilState is AsyncImagePainter.State.Empty) {
                placeholder()
            }
        } else {
            val drawableId = remember(artworkDrawable) {
                if (!artworkDrawable.isNullOrEmpty()) {
                    context.resources.getIdentifier(artworkDrawable, "drawable", context.packageName)
                } else 0
            }
            if (drawableId != 0) {
                Image(
                    painter = painterResource(id = drawableId),
                    contentDescription = contentDescription,
                    contentScale = contentScale,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                placeholder()
            }
        }
    }
}

/**
 * Compose helper to asynchronously load memory-optimized artwork without main-thread jank.
 */
@Composable
fun rememberArtworkImageBitmap(
    artworkUri: String?,
    targetWidth: Int = 320,
    targetHeight: Int = 320
): ImageBitmap? {
    val context = LocalContext.current
    val bitmapState = remember(artworkUri, targetWidth, targetHeight) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(artworkUri, targetWidth, targetHeight) {
        if (!artworkUri.isNullOrEmpty()) {
            val bmp = ArtworkManager.loadSampledBitmap(context, artworkUri, targetWidth, targetHeight)
            bitmapState.value = bmp?.asImageBitmap()
        } else {
            bitmapState.value = null
        }
    }

    return bitmapState.value
}
