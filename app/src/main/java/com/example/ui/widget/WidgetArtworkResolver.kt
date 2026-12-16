package com.example.ui.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.content.ContextCompat
import com.example.audio.radio.RadioCompatibilityValidator
import com.example.data.art.ArtworkManager
import com.example.data.model.Track
import com.example.ui.theme.materialyou.CinencciWidgetKind
import com.example.ui.theme.materialyou.SingleWidgetConfig
import com.example.ui.theme.materialyou.WidgetArtworkFitMode
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

data class WidgetDisplayProfile(
    val density: Float,
    val densityDpi: Int,
    val screenWidthPx: Int,
    val screenHeightPx: Int,
    val isLandscape: Boolean
)

data class WidgetArtworkGeometry(
    val kind: CinencciWidgetKind,
    val containerWidthDp: Float,
    val containerHeightDp: Float,
    val artSideDp: Float,
    val targetResolutionPx: Int,
    val fitMode: WidgetArtworkFitMode,
    val cornerRadiusDp: Float,
    val isCircle: Boolean
) {
    val styleSignature: String
        get() = "${fitMode.name}_${if (isCircle) "circle" else "sq"}_r${cornerRadiusDp.roundToInt()}"
}

data class ResolvedWidgetArtwork(
    val geometry: WidgetArtworkGeometry,
    val inlineBitmap: Bitmap,
    val actualWidthPx: Int,
    val actualHeightPx: Int
)

internal object WidgetArtworkResolver {

    // 512 KB cap safely fits ~352x352 ARGB_8888 (495 KB) inside a 1 MB Binder parcel with headroom.
    const val WIDGET_MAX_IPC_BYTES = 524_288
    const val WIDGET_FALLBACK_MAX_PX = 256
    const val ABS_MAX_ADAPTIVE_PX = 352
    private const val REDUCED_DETAIL_MAX_PX = 224
    private const val MAX_REMOTE_IMAGE_BYTES = 262_144
    private const val REMOTE_CACHE_TTL_MS = 24L * 60L * 60L * 1000L

    private val remoteImageClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun captureDisplayProfile(context: Context): WidgetDisplayProfile {
        val dm = context.resources.displayMetrics
        val cfg = context.resources.configuration
        return WidgetDisplayProfile(
            density = dm.density.coerceIn(0.75f, 4.5f),
            densityDpi = dm.densityDpi.coerceAtLeast(120),
            screenWidthPx = dm.widthPixels.coerceAtLeast(320),
            screenHeightPx = dm.heightPixels.coerceAtLeast(320),
            isLandscape = cfg.orientation == Configuration.ORIENTATION_LANDSCAPE
        )
    }

    fun resolveGeometry(
        context: Context,
        spec: WidgetVariantSpec,
        appWidgetOptions: Bundle?,
        widgetCfg: SingleWidgetConfig?
    ): WidgetArtworkGeometry {
        val display = captureDisplayProfile(context)
        val (defW, defH) = defaultWidgetDimensionsDp(spec.kind)

        val minW = appWidgetOptions?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
        val maxW = appWidgetOptions?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0) ?: 0
        val minH = appWidgetOptions?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
        val maxH = appWidgetOptions?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0

        val availW = if (display.isLandscape) {
            when {
                maxW > 0 -> maxW.toFloat()
                minW > 0 -> minW.toFloat()
                else -> defW
            }
        } else {
            when {
                minW > 0 -> minW.toFloat()
                maxW > 0 -> maxW.toFloat()
                else -> defW
            }
        }.coerceIn(96f, 900f)

        val availH = if (display.isLandscape) {
            when {
                minH > 0 -> minH.toFloat()
                maxH > 0 -> maxH.toFloat()
                else -> defH
            }
        } else {
            when {
                maxH > 0 -> maxH.toFloat()
                minH > 0 -> minH.toFloat()
                else -> defH
            }
        }.coerceIn(44f, 900f)

        val scale = (widgetCfg?.artworkSizeScale ?: 1.0f).coerceIn(0.70f, 1.30f)

        val artSideDp = when (spec.kind) {
            CinencciWidgetKind.COMPACT -> {
                val maxByW = (availW - 172f).coerceAtLeast(32f)
                val maxByH = (availH - 14f).coerceAtLeast(32f)
                minOf(42f * scale, maxByW, maxByH).coerceIn(32f, 64f)
            }
            CinencciWidgetKind.GLASS, CinencciWidgetKind.FROST -> {
                val maxByW = (availW - 152f).coerceAtLeast(48f)
                val maxByH = (availH - 70f).coerceAtLeast(48f)
                minOf(64f * scale, maxByW, maxByH).coerceIn(48f, 112f)
            }
            CinencciWidgetKind.STUDIO -> {
                val maxByW = (availW - 32f).coerceAtLeast(88f)
                val maxByH = (availH - 110f).coerceAtLeast(88f)
                minOf(maxByW, maxByH * scale).coerceIn(88f, 440f)
            }
            CinencciWidgetKind.COVER -> {
                val rawSide = minOf(availW, availH)
                (rawSide * scale.coerceAtMost(1.0f)).coerceIn(96f, 480f)
            }
        }

        val maxScreenCapPx = minOf(
            maxOf(display.screenWidthPx, display.screenHeightPx),
            ABS_MAX_ADAPTIVE_PX
        ).coerceAtLeast(160)

        val rawDesiredPx = (artSideDp * display.density).roundToInt()
        val highDetailAllowed = widgetCfg?.hd1080pArtwork ?: true
        val effectiveCapPx = if (highDetailAllowed) maxScreenCapPx else minOf(maxScreenCapPx, REDUCED_DETAIL_MAX_PX)
        val clampedPx = rawDesiredPx.coerceIn(48, effectiveCapPx)
        // Quantize to 16px buckets so smooth launcher drags share decoded assets cleanly
        val quantizedPx = (((clampedPx + 8) / 16) * 16).coerceIn(48, effectiveCapPx)

        val defaultRadius = when (spec.kind) {
            CinencciWidgetKind.COMPACT -> 12f
            CinencciWidgetKind.COVER -> 24f
            else -> 16f
        }
        val cornerDp = (widgetCfg?.artworkCornerRadiusDp ?: defaultRadius).coerceIn(0f, 28f)
        val isCircle = widgetCfg?.artworkCircle == true && spec.kind != CinencciWidgetKind.COVER
        val fitMode = widgetCfg?.artworkFitMode ?: WidgetArtworkFitMode.CROP

        return WidgetArtworkGeometry(
            kind = spec.kind,
            containerWidthDp = availW,
            containerHeightDp = availH,
            artSideDp = artSideDp,
            targetResolutionPx = quantizedPx,
            fitMode = fitMode,
            cornerRadiusDp = cornerDp,
            isCircle = isCircle
        )
    }

    fun defaultWidgetDimensionsDp(kind: CinencciWidgetKind): Pair<Float, Float> = when (kind) {
        CinencciWidgetKind.COMPACT -> 250f to 56f
        CinencciWidgetKind.GLASS -> 260f to 124f
        CinencciWidgetKind.FROST -> 260f to 124f
        CinencciWidgetKind.COVER -> 160f to 160f
        CinencciWidgetKind.STUDIO -> 280f to 220f
    }

    fun renderAdaptiveArtwork(
        context: Context,
        artKey: String,
        artworkUri: String?,
        artworkDrawable: String?,
        trackFallback: Track?,
        geometry: WidgetArtworkGeometry
    ): ResolvedWidgetArtwork? {
        if (artKey.isBlank()) return null

        val targetPx = geometry.targetResolutionPx.coerceIn(48, ABS_MAX_ADAPTIVE_PX)
        val decodedResult = loadSourceBoundedWithoutUpscaling(
            context = context,
            artworkUri = artworkUri,
            artworkDrawable = artworkDrawable,
            trackFallback = trackFallback,
            maxTargetPx = targetPx
        ) ?: return null

        val sourceBmp = decodedResult.first
        val ownsSourceBmp = decodedResult.second

        val formattedSquare = formatSquareArtworkBitmap(
            source = sourceBmp,
            targetMaxPx = targetPx,
            geometry = geometry
        )
        if (ownsSourceBmp && formattedSquare !== sourceBmp && !sourceBmp.isRecycled) {
            sourceBmp.recycle()
        }

        val ownsFormatted = formattedSquare !== sourceBmp || ownsSourceBmp
        val actualW = formattedSquare.width.coerceAtLeast(1)
        val actualH = formattedSquare.height.coerceAtLeast(1)

        val inlineBmp = createBoundedArgb8888Bitmap(
            source = formattedSquare,
            maxPx = targetPx
        )

        if (ownsFormatted && !formattedSquare.isRecycled) {
            formattedSquare.recycle()
        }

        if (inlineBmp == null) return null
        return ResolvedWidgetArtwork(
            geometry = geometry,
            inlineBitmap = inlineBmp,
            actualWidthPx = actualW,
            actualHeightPx = actualH
        )
    }

    /**
     * Bounded synchronous download + disk cache for remote station favicons (`http://` / `https://`),
     * respecting Android NetworkSecurityPolicy cleartext rules and strict TLS validation.
     */
    fun loadRemoteImageBoundedToDisk(
        context: Context,
        imageUrl: String?
    ): String? {
        val raw = imageUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val lower = raw.lowercase()
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return null

        val parsedUri = try { Uri.parse(raw) } catch (_: Throwable) { null } ?: return null
        val scheme = parsedUri.scheme?.lowercase() ?: return null
        val host = parsedUri.host?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (scheme == "http" && !RadioCompatibilityValidator.defaultCleartextPolicyCheck(host)) {
            return null
        }

        val artDir = File(context.cacheDir, "artwork").apply { mkdirs() }
        val hash = sha256Hex(raw).take(24)
        val cacheFile = File(artDir, "radio_$hash.img")
        if (cacheFile.exists() && cacheFile.length() > 0L) {
            val age = System.currentTimeMillis() - cacheFile.lastModified()
            if (age in 0L..REMOTE_CACHE_TTL_MS) {
                return cacheFile.absolutePath
            }
        }

        return try {
            val req = Request.Builder()
                .url(raw)
                .header("User-Agent", "CinencciAudioPlayer/1.13.0")
                .header("Accept", "image/*")
                .get()
                .build()
            remoteImageClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val ct = resp.header("Content-Type")?.lowercase().orEmpty()
                if (ct.contains("text/html") || ct.contains("application/json")) return@use null
                val body = resp.body ?: return@use null
                val bytes = body.byteStream().use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (total < MAX_REMOTE_IMAGE_BYTES) {
                        val read = input.read(buf, 0, minOf(buf.size, MAX_REMOTE_IMAGE_BYTES - total))
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        total += read
                    }
                    out.toByteArray()
                }
                if (bytes.isEmpty()) return@use null

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@use null

                val tmpFile = File(artDir, "radio_$hash.tmp")
                tmpFile.writeBytes(bytes)
                if (tmpFile.renameTo(cacheFile)) {
                    cacheFile.absolutePath
                } else {
                    cacheFile.writeBytes(bytes)
                    tmpFile.delete()
                    cacheFile.absolutePath
                }
            }
        } catch (_: Throwable) {
            if (cacheFile.exists() && cacheFile.length() > 0L) cacheFile.absolutePath else null
        }
    }

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Loads and samples artwork in true 32-bit ARGB_8888 color, never upscaling local files and
     * supporting both remote radio station artwork URLs and VectorDrawable emblems.
     */
    private fun loadSourceBoundedWithoutUpscaling(
        context: Context,
        artworkUri: String?,
        artworkDrawable: String?,
        trackFallback: Track?,
        maxTargetPx: Int
    ): Pair<Bitmap, Boolean>? {
        val remoteLocalPath = loadRemoteImageBoundedToDisk(context, artworkUri)
        if (!remoteLocalPath.isNullOrBlank()) {
            val remoteBmp = decodeLocalFileTrueColor(remoteLocalPath, maxTargetPx)
            if (remoteBmp != null) {
                return remoteBmp to true
            }
        }

        val preferredSource = resolveHighestQualitySource(context, artworkUri, trackFallback)

        if (!preferredSource.isNullOrBlank()) {
            val directLocal = decodeLocalFileTrueColor(preferredSource, maxTargetPx)
            if (directLocal != null) {
                return directLocal to true
            }
        }

        if (!artworkUri.isNullOrBlank() && artworkUri != preferredSource) {
            val directOrig = decodeLocalFileTrueColor(artworkUri, maxTargetPx)
            if (directOrig != null) {
                return directOrig to true
            }
        }

        val fallbackSource = preferredSource ?: artworkUri
        val resolvedFromManager = if ((!fallbackSource.isNullOrBlank() &&
                !fallbackSource.startsWith("http://", ignoreCase = true) &&
                !fallbackSource.startsWith("https://", ignoreCase = true)) || trackFallback != null
        ) {
            val decodeHintPx = maxOf(maxTargetPx * 2, 640)
            ArtworkManager.loadSampledBitmapBlocking(
                context = context,
                source = fallbackSource,
                targetWidth = decodeHintPx,
                targetHeight = decodeHintPx,
                trackFallback = trackFallback
            )
        } else {
            null
        }
        if (resolvedFromManager != null && !resolvedFromManager.isRecycled &&
            resolvedFromManager.width > 0 && resolvedFromManager.height > 0
        ) {
            return resolvedFromManager to false
        }

        val drawableBmp = decodeBoundedDrawableBitmap(
            context = context,
            artworkDrawable = artworkDrawable,
            maxPx = maxTargetPx,
            config = Bitmap.Config.ARGB_8888
        ) ?: return null
        return drawableBmp to true
    }

    private fun resolveHighestQualitySource(
        context: Context,
        artworkUri: String?,
        trackFallback: Track?
    ): String? {
        val isThumbUri = !artworkUri.isNullOrBlank() &&
            artworkUri.substringAfterLast('/').startsWith("thumb_")
        if (isThumbUri && trackFallback != null) {
            if (trackFallback.signatureHash.isNotBlank()) {
                ArtworkManager.findReusableDisplayArtwork1080(context, trackFallback.signatureHash)?.let {
                    return it
                }
            }
            val resolved1080 = try {
                ArtworkManager.resolveArtworkSourceForTrackSync(
                    context = context,
                    track = trackFallback,
                    rawArtworkEnabled = false,
                    targetSizePx = ArtworkManager.NOW_PLAYING_DISPLAY_MAX_PX
                )
            } catch (_: Throwable) {
                null
            }
            if (!resolved1080.isNullOrBlank()) return resolved1080
        }
        return artworkUri
    }

    internal fun decodeLocalFileTrueColor(source: String?, maxTargetPx: Int): Bitmap? {
        if (source.isNullOrBlank()) return null
        val path = when {
            source.startsWith("file://") -> source.removePrefix("file://")
            source.startsWith("content://") -> return null
            source.startsWith("http://", ignoreCase = true) || source.startsWith("https://", ignoreCase = true) -> return null
            else -> source
        }
        val f = File(path)
        if (!f.exists() || !f.canRead() || f.length() == 0L) return null

        val decodeCeil = (maxTargetPx * 2).coerceIn(maxTargetPx, 768)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val imgSource = ImageDecoder.createSource(f)
                val decoded = ImageDecoder.decodeBitmap(imgSource) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_DEFAULT
                    val rawW = info.size.width
                    val rawH = info.size.height
                    if (rawW > decodeCeil || rawH > decodeCeil) {
                        val ratio = minOf(
                            decodeCeil.toFloat() / rawW.coerceAtLeast(1),
                            decodeCeil.toFloat() / rawH.coerceAtLeast(1)
                        )
                        val outW = (rawW * ratio).roundToInt().coerceAtLeast(1)
                        val outH = (rawH * ratio).roundToInt().coerceAtLeast(1)
                        decoder.setTargetSize(outW, outH)
                    }
                }
                if (ArtworkManager.validateBitmap(decoded)) return decoded
            } catch (_: Throwable) {
            }
        }

        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            var sample = 1
            while ((srcW / (sample * 2)) >= maxTargetPx && (srcH / (sample * 2)) >= maxTargetPx) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inMutable = false
            }
            val bmp = BitmapFactory.decodeFile(path, opts)
            if (ArtworkManager.validateBitmap(bmp)) bmp else null
        } catch (_: Throwable) {
            null
        }
    }

    fun decodeBoundedDrawableBitmap(
        context: Context,
        artworkDrawable: String?,
        maxPx: Int = WIDGET_FALLBACK_MAX_PX,
        config: Bitmap.Config = Bitmap.Config.ARGB_8888
    ): Bitmap? {
        if (artworkDrawable.isNullOrBlank()) return null
        val resId = context.resources.getIdentifier(artworkDrawable, "drawable", context.packageName)
        if (resId == 0) return null
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(context.resources, resId, bounds)
            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                var sample = 1
                while ((bounds.outWidth / (sample * 2)) >= maxPx &&
                    (bounds.outHeight / (sample * 2)) >= maxPx
                ) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = config
                }
                val bmp = BitmapFactory.decodeResource(context.resources, resId, opts)
                if (ArtworkManager.validateBitmap(bmp)) return bmp
            }
        } catch (_: Throwable) {
        }

        // Fallback for VectorDrawable / LayerDrawable XML resources (e.g. ic_cinencci_splash_logo)
        return try {
            val drawable = ContextCompat.getDrawable(context, resId) ?: return null
            val side = maxPx.coerceIn(48, ABS_MAX_ADAPTIVE_PX)
            val w = drawable.intrinsicWidth.takeIf { it in 1..side } ?: side
            val h = drawable.intrinsicHeight.takeIf { it in 1..side } ?: side
            val targetSide = maxOf(w, h).coerceIn(48, side)
            val outBmp = Bitmap.createBitmap(targetSide, targetSide, config)
            val canvas = Canvas(outBmp)
            drawable.setBounds(0, 0, targetSide, targetSide)
            drawable.draw(canvas)
            if (ArtworkManager.validateBitmap(outBmp)) outBmp else {
                outBmp.recycle()
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    internal fun formatSquareArtworkBitmap(
        source: Bitmap,
        targetMaxPx: Int,
        geometry: WidgetArtworkGeometry
    ): Bitmap {
        val srcW = source.width.coerceAtLeast(1)
        val srcH = source.height.coerceAtLeast(1)

        val outSide = when (geometry.fitMode) {
            WidgetArtworkFitMode.CROP -> minOf(targetMaxPx, minOf(srcW, srcH)).coerceAtLeast(1)
            WidgetArtworkFitMode.FIT -> minOf(targetMaxPx, maxOf(srcW, srcH)).coerceAtLeast(1)
        }

        if (srcW == srcH &&
            srcW == outSide &&
            !geometry.isCircle &&
            geometry.fitMode == WidgetArtworkFitMode.CROP &&
            source.config == Bitmap.Config.ARGB_8888
        ) {
            return source
        }

        val result = Bitmap.createBitmap(outSide, outSide, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

        val drawMatrix = Matrix()
        when (geometry.fitMode) {
            WidgetArtworkFitMode.CROP -> {
                val cropSide = minOf(srcW, srcH)
                val offsetX = (srcW - cropSide) / 2f
                val offsetY = (srcH - cropSide) / 2f
                val scale = outSide.toFloat() / cropSide.toFloat()
                drawMatrix.setTranslate(-offsetX, -offsetY)
                drawMatrix.postScale(scale, scale)
            }
            WidgetArtworkFitMode.FIT -> {
                canvas.drawColor(Color.TRANSPARENT)
                val maxDim = maxOf(srcW, srcH).toFloat()
                val scale = minOf(1f, outSide.toFloat() / maxDim)
                val drawnW = srcW * scale
                val drawnH = srcH * scale
                val dx = (outSide - drawnW) / 2f
                val dy = (outSide - drawnH) / 2f
                drawMatrix.setScale(scale, scale)
                drawMatrix.postTranslate(dx, dy)
            }
        }

        if (geometry.isCircle) {
            val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            shader.setLocalMatrix(drawMatrix)
            paint.shader = shader
            val r = outSide / 2f
            canvas.drawCircle(r, r, r, paint)
        } else {
            canvas.drawBitmap(source, drawMatrix, paint)
        }

        return result
    }

    private fun createBoundedArgb8888Bitmap(source: Bitmap, maxPx: Int): Bitmap? {
        return try {
            val w = source.width.coerceAtLeast(1)
            val h = source.height.coerceAtLeast(1)
            val bounded = if (w > maxPx || h > maxPx) {
                val ratio = minOf(maxPx.toFloat() / w, maxPx.toFloat() / h)
                val dstW = (w * ratio).roundToInt().coerceIn(1, maxPx)
                val dstH = (h * ratio).roundToInt().coerceIn(1, maxPx)
                Bitmap.createScaledBitmap(source, dstW, dstH, true)
            } else {
                source.copy(Bitmap.Config.ARGB_8888, false)
            } ?: return null

            val argb = if (bounded.config != Bitmap.Config.ARGB_8888) {
                val upgraded = bounded.copy(Bitmap.Config.ARGB_8888, false)
                if (upgraded != null) {
                    if (upgraded !== bounded && !bounded.isRecycled) bounded.recycle()
                    upgraded
                } else {
                    bounded
                }
            } else {
                bounded
            }

            if (argb.allocationByteCount > WIDGET_MAX_IPC_BYTES) {
                val shrinkRatio = kotlin.math.sqrt(
                    WIDGET_MAX_IPC_BYTES.toDouble() / argb.allocationByteCount.coerceAtLeast(1)
                ) * 0.96
                val sw = (argb.width * shrinkRatio).toInt().coerceAtLeast(24)
                val sh = (argb.height * shrinkRatio).toInt().coerceAtLeast(24)
                val smaller = Bitmap.createScaledBitmap(argb, sw, sh, true)
                if (smaller !== argb && !argb.isRecycled) argb.recycle()
                if (smaller.allocationByteCount <= WIDGET_MAX_IPC_BYTES) {
                    smaller
                } else {
                    if (!smaller.isRecycled) smaller.recycle()
                    null
                }
            } else {
                argb
            }
        } catch (_: Throwable) {
            null
        }
    }
}
