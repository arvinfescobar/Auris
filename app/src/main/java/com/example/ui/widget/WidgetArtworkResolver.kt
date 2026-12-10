package com.example.ui.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.content.FileProvider
import com.example.data.art.ArtworkManager
import com.example.data.model.Track
import com.example.ui.theme.materialyou.AurisWidgetKind
import com.example.ui.theme.materialyou.SingleWidgetConfig
import com.example.ui.theme.materialyou.WidgetArtworkFitMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min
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
        get() = "${fitMode.name}_${if (isCircle) "circle" else "r${cornerRadiusDp.roundToInt()}"}"
}

data class ResolvedWidgetArtwork(
    val geometry: WidgetArtworkGeometry,
    val uri: Uri?,
    val inlineBitmap: Bitmap?,
    val actualWidthPx: Int,
    val actualHeightPx: Int
)

internal object WidgetArtworkResolver {

    const val WIDGET_MAX_IPC_BYTES = 262_144 // 256 KB Binder IPC cap
    const val WIDGET_FALLBACK_MAX_PX = 288
    private const val WIDGET_ART_DIR = "widget_art"
    private const val ABS_MAX_ADAPTIVE_PX = 1080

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
                val maxByW = (availW - 32f).coerceAtLeast(72f)
                val maxByH = (availH - 162f).coerceAtLeast(72f)
                minOf(maxByW, maxByH * scale, availW - 32f).coerceIn(72f, 440f)
            }
            AurisWidgetKind.COVER -> {
                val rawSide = minOf(availW, availH)
                val fillSide = maxOf(rawSide, minOf(availW, availH))
                (fillSide * scale.coerceAtMost(1.0f)).coerceIn(96f, 480f)
            }
        }

        val maxScreenCapPx = minOf(
            maxOf(display.screenWidthPx, display.screenHeightPx),
            ABS_MAX_ADAPTIVE_PX
        ).coerceAtLeast(160)

        val rawDesiredPx = (artSideDp * display.density).roundToInt()
        val highDetailAllowed = widgetCfg?.hd1080pArtwork ?: true
        val effectiveCapPx = if (highDetailAllowed) maxScreenCapPx else minOf(maxScreenCapPx, WIDGET_FALLBACK_MAX_PX)
        val clampedPx = rawDesiredPx.coerceIn(48, effectiveCapPx)
        // Quantize to 16px buckets so smooth launcher drags share decoded assets cleanly
        val quantizedPx = (((clampedPx + 8) / 16) * 16).coerceIn(48, effectiveCapPx)

        val defaultRadius = when (spec.kind) {
            AurisWidgetKind.COMPACT -> 14f
            AurisWidgetKind.COVER -> 20f
            else -> 12f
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
            geometry = geometry,
            density = captureDisplayProfile(context).density
        )
        if (ownsSourceBmp && formattedSquare !== sourceBmp && !sourceBmp.isRecycled) {
            sourceBmp.recycle()
        }

        val ownsFormatted = formattedSquare !== sourceBmp || ownsSourceBmp
        val actualW = formattedSquare.width.coerceAtLeast(1)
        val actualH = formattedSquare.height.coerceAtLeast(1)

        val uri = persistAdaptiveArtworkFileUri(
            context = context,
            artKey = artKey,
            geometry = geometry,
            bitmap = formattedSquare
        )
        val inlineBmp = createBoundedInlineFallbackBitmap(
            source = formattedSquare,
            maxPx = minOf(targetPx, WIDGET_FALLBACK_MAX_PX)
        )

        if (ownsFormatted && !formattedSquare.isRecycled) {
            formattedSquare.recycle()
        }

        if (uri == null && inlineBmp == null) return null
        return ResolvedWidgetArtwork(
            geometry = geometry,
            uri = uri,
            inlineBitmap = inlineBmp,
            actualWidthPx = actualW,
            actualHeightPx = actualH
        )
    }

    /**
     * Loads and samples artwork strictly honoring `maxTargetPx` and never upscaling small sources.
     * Original media files and tags are only read and never mutated.
     */
    private fun loadSourceBoundedWithoutUpscaling(
        context: Context,
        artworkUri: String?,
        artworkDrawable: String?,
        trackFallback: Track?,
        maxTargetPx: Int
    ): Pair<Bitmap, Boolean>? {
        val resolvedFromManager = if (!artworkUri.isNullOrBlank() || trackFallback != null) {
            // Inspect bounds first if artworkUri is a local file path so our inSampleSize decode respects target resolution
            val directLocal = decodeLocalFileWithInSampleSize(artworkUri, maxTargetPx)
            if (directLocal != null) {
                return directLocal to true
            }
            ArtworkManager.loadSampledBitmapBlocking(
                context = context,
                source = artworkUri,
                targetWidth = maxTargetPx,
                targetHeight = maxTargetPx,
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

    private fun decodeLocalFileWithInSampleSize(source: String?, maxTargetPx: Int): Bitmap? {
        if (source.isNullOrBlank()) return null
        val path = when {
            source.startsWith("file://") -> source.removePrefix("file://")
            source.startsWith("content://") -> return null
            else -> source
        }
        val f = File(path)
        if (!f.exists() || !f.canRead() || f.length() == 0L) return null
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
        config: Bitmap.Config = Bitmap.Config.RGB_565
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
     * Produces a strict 1:1 square bitmap bounded to <= min(targetMaxPx, nativeSide) without upscaling.
     * Supports CENTER_CROP vs FIT_CENTER, plus circular mask or rounded corners.
     */
    internal fun formatSquareArtworkBitmap(
        source: Bitmap,
        targetMaxPx: Int,
        geometry: WidgetArtworkGeometry,
        density: Float
    ): Bitmap {
        val srcW = source.width.coerceAtLeast(1)
        val srcH = source.height.coerceAtLeast(1)

        // Never upscale past intrinsic dimensions!
        val outSide = when (geometry.fitMode) {
            WidgetArtworkFitMode.CROP -> minOf(targetMaxPx, minOf(srcW, srcH)).coerceAtLeast(1)
            WidgetArtworkFitMode.FIT -> minOf(targetMaxPx, maxOf(srcW, srcH)).coerceAtLeast(1)
        }

        val needsRounding = geometry.isCircle || (geometry.cornerRadiusDp > 0.5f && geometry.kind != AurisWidgetKind.COVER)
        val outConfig = if (needsRounding || geometry.fitMode == WidgetArtworkFitMode.FIT || source.hasAlpha()) {
            Bitmap.Config.ARGB_8888
        } else {
            Bitmap.Config.RGB_565
        }

        // Fast path: already square, matches size, crop mode, and no alpha mask needed
        if (srcW == srcH && srcW == outSide && !needsRounding && geometry.fitMode == WidgetArtworkFitMode.CROP) {
            return source
        }

        val result = Bitmap.createBitmap(outSide, outSide, outConfig)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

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

        if (needsRounding) {
            val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            shader.setLocalMatrix(drawMatrix)
            paint.shader = shader
            val rect = RectF(0f, 0f, outSide.toFloat(), outSide.toFloat())
            if (geometry.isCircle) {
                val r = outSide / 2f
                canvas.drawCircle(r, r, r, paint)
            } else {
                val radiusScale = if (geometry.artSideDp > 0f) outSide.toFloat() / geometry.artSideDp else density
                val cornerPx = (geometry.cornerRadiusDp * radiusScale).coerceIn(0f, outSide / 2f)
                canvas.drawRoundRect(rect, cornerPx, cornerPx, paint)
            }
        } else {
            canvas.drawBitmap(source, drawMatrix, paint)
        }

        return result
    }

    private fun createBoundedInlineFallbackBitmap(source: Bitmap, maxPx: Int): Bitmap? {
        return try {
            val w = source.width.coerceAtLeast(1)
            val h = source.height.coerceAtLeast(1)
            val bounded = if (w > maxPx || h > maxPx) {
                val ratio = minOf(maxPx.toFloat() / w, maxPx.toFloat() / h)
                val dstW = (w * ratio).toInt().coerceIn(1, maxPx)
                val dstH = (h * ratio).toInt().coerceIn(1, maxPx)
                Bitmap.createScaledBitmap(source, dstW, dstH, true)
            } else {
                source.copy(source.config ?: Bitmap.Config.ARGB_8888, false)
            } ?: return null

            val candidate = if (!source.hasAlpha() && bounded.config != Bitmap.Config.RGB_565) {
                val rgb565 = bounded.copy(Bitmap.Config.RGB_565, false)
                if (rgb565 != null) {
                    if (rgb565 !== bounded && !bounded.isRecycled) bounded.recycle()
                    rgb565
                } else {
                    bounded
                }
            } else {
                bounded
            }

            if (candidate.allocationByteCount > WIDGET_MAX_IPC_BYTES) {
                val shrinkRatio = kotlin.math.sqrt(WIDGET_MAX_IPC_BYTES.toDouble() / candidate.allocationByteCount.coerceAtLeast(1))
                val sw = (candidate.width * shrinkRatio).toInt().coerceAtLeast(24)
                val sh = (candidate.height * shrinkRatio).toInt().coerceAtLeast(24)
                val smaller = Bitmap.createScaledBitmap(candidate, sw, sh, true)
                if (smaller !== candidate && !candidate.isRecycled) candidate.recycle()
                if (smaller.allocationByteCount <= WIDGET_MAX_IPC_BYTES) smaller else {
                    if (!smaller.isRecycled) smaller.recycle()
                    null
                }
            } else {
                candidate
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun persistAdaptiveArtworkFileUri(
        context: Context,
        artKey: String,
        geometry: WidgetArtworkGeometry,
        bitmap: Bitmap
    ): Uri? {
        return try {
            val dir = File(context.filesDir, WIDGET_ART_DIR).apply { mkdirs() }
            val safeHash = artKey.hashCode().toUInt().toString(16)
            val usePng = bitmap.hasAlpha() || geometry.isCircle || geometry.fitMode == WidgetArtworkFitMode.FIT
            val ext = if (usePng) "png" else "jpg"
            val filePrefix = "cover_${safeHash}_"
            val targetFile = File(
                dir,
                "${filePrefix}${geometry.targetResolutionPx}_${geometry.styleSignature}.$ext"
            )

            // Keep active tiers for the current track; remove files from previous tracks
            dir.listFiles()?.forEach { f ->
                if (!f.name.startsWith(filePrefix) && f.name.startsWith("cover_")) {
                    try { f.delete() } catch (_: Throwable) {}
                }
            }

            FileOutputStream(targetFile).use { out ->
                if (usePng) {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
                } else {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                }
            }

            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                targetFile
            )
            grantLauncherReadPermission(context, contentUri)
            contentUri
        } catch (_: Throwable) {
            null
        }
    }

    private fun grantLauncherReadPermission(context: Context, uri: Uri) {
        try {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = context.packageManager.queryIntentActivities(homeIntent, 0)
            val packages = LinkedHashSet<String>()
            for (info in resolved) {
                val pkg = info.activityInfo?.packageName
                if (!pkg.isNullOrBlank()) packages.add(pkg)
            }
            packages.add("com.android.systemui")
            packages.add("com.google.android.apps.nexuslauncher")
            for (pkg in packages) {
                try {
                    context.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }
    }
}
