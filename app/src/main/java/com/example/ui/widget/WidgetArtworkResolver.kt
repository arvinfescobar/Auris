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
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import com.example.data.art.ArtworkManager
import com.example.data.model.Track
import com.example.ui.theme.materialyou.AurisWidgetKind
import com.example.ui.theme.materialyou.SingleWidgetConfig
import com.example.ui.theme.materialyou.WidgetArtworkFitMode
import java.io.File
import kotlin.math.roundToInt

data class WidgetDisplayProfile(
    val density: Float,
    val densityDpi: Int,
    val screenWidthPx: Int,
    val screenHeightPx: Int,
    val isLandscape: Boolean
)

data class WidgetArtworkGeometry(
    val kind: AurisWidgetKind,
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
            AurisWidgetKind.COMPACT -> {
                val maxByW = (availW - 172f).coerceAtLeast(32f)
                val maxByH = (availH - 14f).coerceAtLeast(32f)
                minOf(42f * scale, maxByW, maxByH).coerceIn(32f, 64f)
            }
            AurisWidgetKind.GLASS, AurisWidgetKind.FROST -> {
                val maxByW = (availW - 152f).coerceAtLeast(48f)
                val maxByH = (availH - 70f).coerceAtLeast(48f)
                minOf(64f * scale, maxByW, maxByH).coerceIn(48f, 112f)
            }
            AurisWidgetKind.STUDIO -> {
                val maxByW = (availW - 32f).coerceAtLeast(88f)
                val maxByH = (availH - 110f).coerceAtLeast(88f)
                minOf(maxByW, maxByH * scale).coerceIn(88f, 440f)
            }
            AurisWidgetKind.COVER -> {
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
            AurisWidgetKind.COMPACT -> 12f
            AurisWidgetKind.COVER -> 24f
            else -> 16f
        }
        val cornerDp = (widgetCfg?.artworkCornerRadiusDp ?: defaultRadius).coerceIn(0f, 28f)
        val isCircle = widgetCfg?.artworkCircle == true && spec.kind != AurisWidgetKind.COVER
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

    fun defaultWidgetDimensionsDp(kind: AurisWidgetKind): Pair<Float, Float> = when (kind) {
        AurisWidgetKind.COMPACT -> 250f to 56f
        AurisWidgetKind.GLASS -> 260f to 124f
        AurisWidgetKind.FROST -> 260f to 124f
        AurisWidgetKind.COVER -> 160f to 160f
        AurisWidgetKind.STUDIO -> 280f to 220f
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
     * Loads and samples artwork in true 32-bit ARGB_8888 color (avoiding RGB_565 banding and low-quality
     * thumbnails when cleaner 1080p or original files exist), never upscaling small sources and never
     * mutating original media library files.
     */
    private fun loadSourceBoundedWithoutUpscaling(
        context: Context,
        artworkUri: String?,
        artworkDrawable: String?,
        trackFallback: Track?,
        maxTargetPx: Int
    ): Pair<Bitmap, Boolean>? {
        // Prefer full-precision 1080p / external artwork over lossy 512px JPEG thumbnails when available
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
        val resolvedFromManager = if (!fallbackSource.isNullOrBlank() || trackFallback != null) {
            // Request >= 640px so ArtworkManager avoids its <=512px RGB_565 / LOW_RAM downgrade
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

    private fun decodeLocalFileTrueColor(source: String?, maxTargetPx: Int): Bitmap? {
        if (source.isNullOrBlank()) return null
        val path = when {
            source.startsWith("file://") -> source.removePrefix("file://")
            source.startsWith("content://") -> return null
            else -> source
        }
        val f = File(path)
        if (!f.exists() || !f.canRead() || f.length() == 0L) return null

        // Target ~2x maxTargetPx during decode (without exceeding source) so canvas downscale is crisp & anti-aliased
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
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(context.resources, resId, bounds)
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
            if (ArtworkManager.validateBitmap(bmp)) bmp else null
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Produces a strict 1:1 square true-color ARGB_8888 bitmap bounded to <= min(targetMaxPx, nativeSide)
     * without upscaling. Keeps square edges for framed widgets so XML clipToOutline clips crisply
     * against the 1dp border stroke, or renders a smooth circular mask when selected.
     */
    internal fun formatSquareArtworkBitmap(
        source: Bitmap,
        targetMaxPx: Int,
        geometry: WidgetArtworkGeometry
    ): Bitmap {
        val srcW = source.width.coerceAtLeast(1)
        val srcH = source.height.coerceAtLeast(1)

        // Never upscale past intrinsic dimensions!
        val outSide = when (geometry.fitMode) {
            WidgetArtworkFitMode.CROP -> minOf(targetMaxPx, minOf(srcW, srcH)).coerceAtLeast(1)
            WidgetArtworkFitMode.FIT -> minOf(targetMaxPx, maxOf(srcW, srcH)).coerceAtLeast(1)
        }

        // Fast path: already square, matches size, crop mode, ARGB_8888, and no circular mask needed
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

    /**
     * Produces a crisp 32-bit ARGB_8888 bitmap strictly bounded under WIDGET_MAX_IPC_BYTES
     * for universal RemoteViews.setImageViewBitmap() delivery across all launchers.
     */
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
