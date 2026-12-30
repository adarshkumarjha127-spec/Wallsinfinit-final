package com.example.ui.components

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.data.Wallpaper
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Intelligent bitmap cache & resolution scaler so oversized images (e.g. 4K+)
 * are decoded to display-appropriate dimensions rather than exhausting RAM/GPU.
 *
 * Discover gallery thumbnails use a dedicated RGB_565 ImageBitmap LRU cache
 * (~388 KB per 360x540 card — ~4.5x smaller than ARGB_8888) so dozens of cards
 * stay pinned in memory with zero scroll eviction, while actual rotating wallpapers
 * remain untouched at full original quality.
 */
object WallpaperBitmapCache {
    private const val THUMB_W = 360
    private const val THUMB_H = 540

    private val maxCacheBytes: Int = run {
        val maxMemKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        (maxMemKb / 10).coerceIn(8 * 1024, 32 * 1024)
    }

    private val maxThumbCacheKb: Int = run {
        val maxMemKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        (maxMemKb / 8).coerceIn(10 * 1024, 24 * 1024)
    }

    private val memoryCache = object : LruCache<String, Bitmap>(maxCacheBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    private val thumbnailImageCache = object : LruCache<String, Pair<Bitmap, ImageBitmap>>(maxThumbCacheKb) {
        override fun sizeOf(key: String, value: Pair<Bitmap, ImageBitmap>): Int {
            return (value.first.byteCount / 1024).coerceAtLeast(1)
        }
    }

    var lastSourceWidth by mutableIntStateOf(0)
        private set
    var lastSourceHeight by mutableIntStateOf(0)
        private set
    var lastDecodedWidth by mutableIntStateOf(0)
        private set
    var lastDecodedHeight by mutableIntStateOf(0)
        private set
    var downsampledCount by mutableIntStateOf(0)
        private set
    var cacheHits by mutableIntStateOf(0)
        private set
    var lastActiveTitle by mutableStateOf("")
        private set

    fun cacheUsedKb(): Int = memoryCache.size()
    fun cacheMaxKb(): Int = memoryCache.maxSize()

    fun thumbKey(wallpaper: Wallpaper): String =
        "thumb:${wallpaper.id}:${wallpaper.isCustom}:${wallpaper.customUri ?: wallpaper.resourceName}:${THUMB_W}x${THUMB_H}"

    fun getCachedThumbnail(wallpaper: Wallpaper): ImageBitmap? {
        val entry = thumbnailImageCache.get(thumbKey(wallpaper))
        return if (entry != null && !entry.first.isRecycled) {
            cacheHits++
            entry.second
        } else {
            null
        }
    }

    fun putThumbnail(wallpaper: Wallpaper, bitmap: Bitmap): ImageBitmap {
        val imageBmp = bitmap.asImageBitmap()
        if (!bitmap.isRecycled) {
            thumbnailImageCache.put(thumbKey(wallpaper), bitmap to imageBmp)
        }
        return imageBmp
    }

    fun targetBudgetForDisplay(resources: Resources, parallaxFactor: Float = 1.25f): Pair<Int, Int> {
        val dm = resources.displayMetrics
        val displayW = max(1, dm.widthPixels)
        val displayH = max(1, dm.heightPixels)
        // Cap long edge at 2560px so 4K/8K photos don't waste GPU memory on handheld screens
        val rawW = (displayW * parallaxFactor).roundToInt()
        val rawH = (displayH * parallaxFactor).roundToInt()
        val maxLongEdge = 2560
        val longest = max(rawW, rawH)
        return if (longest > maxLongEdge) {
            val scale = maxLongEdge.toFloat() / longest
            Pair((rawW * scale).roundToInt().coerceAtLeast(1), (rawH * scale).roundToInt().coerceAtLeast(1))
        } else {
            Pair(rawW, rawH)
        }
    }

    fun get(key: String): Bitmap? {
        val bmp = memoryCache.get(key)
        return if (bmp != null && !bmp.isRecycled) {
            cacheHits++
            bmp
        } else {
            null
        }
    }

    fun put(key: String, bitmap: Bitmap) {
        if (!bitmap.isRecycled) {
            memoryCache.put(key, bitmap)
        }
    }

    fun recordDecode(title: String, srcW: Int, srcH: Int, dstW: Int, dstH: Int) {
        lastActiveTitle = title
        lastSourceWidth = srcW
        lastSourceHeight = srcH
        lastDecodedWidth = dstW
        lastDecodedHeight = dstH
        if (srcW > dstW || srcH > dstH) {
            downsampledCount++
        }
    }
}

fun calculateInSampleSize(options: BitmapFactory.Options, reqWidth: Int, reqHeight: Int): Int {
    val height = options.outHeight
    val width = options.outWidth
    var inSampleSize = 1

    if (height > reqHeight || width > reqWidth) {
        val halfHeight = height / 2
        val halfWidth = width / 2
        while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
            inSampleSize *= 2
        }
    }
    return inSampleSize
}

fun computeFitSize(srcW: Int, srcH: Int, maxW: Int, maxH: Int): Pair<Int, Int> {
    if (srcW <= 0 || srcH <= 0) return Pair(maxW.coerceAtLeast(1), maxH.coerceAtLeast(1))
    if (srcW <= maxW && srcH <= maxH) return Pair(srcW, srcH)
    val scale = min(maxW.toFloat() / srcW, maxH.toFloat() / srcH)
    return Pair((srcW * scale).roundToInt().coerceAtLeast(1), (srcH * scale).roundToInt().coerceAtLeast(1))
}

fun getCachedThumbnail(wallpaper: Wallpaper): ImageBitmap? =
    WallpaperBitmapCache.getCachedThumbnail(wallpaper)

/**
 * Decodes a lightweight RGB_565 gallery thumbnail strictly for Discover cards
 * (~360x540, ~4.5x smaller than ARGB_8888) and caches the wrapped ImageBitmap.
 * Does NOT affect the original wallpaper file used by the live wallpaper engine.
 */
fun decodeAndCacheThumbnail(
    context: Context,
    wallpaper: Wallpaper,
    maxWidth: Int = 360,
    maxHeight: Int = 540
): ImageBitmap? {
    WallpaperBitmapCache.getCachedThumbnail(wallpaper)?.let { return it }

    val decoded = try {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        if (wallpaper.isCustom && wallpaper.customUri != null) {
            val uri = Uri.parse(wallpaper.customUri)
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            opts.inSampleSize = calculateInSampleSize(opts, maxWidth, maxHeight)
            opts.inJustDecodeBounds = false
            opts.inPreferredConfig = Bitmap.Config.RGB_565
            opts.inDither = true
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        } else {
            val resId = context.resources.getIdentifier(wallpaper.resourceName, "drawable", context.packageName)
            if (resId == 0) return null
            BitmapFactory.decodeResource(context.resources, resId, opts)
            opts.inSampleSize = calculateInSampleSize(opts, maxWidth, maxHeight)
            opts.inJustDecodeBounds = false
            opts.inPreferredConfig = Bitmap.Config.RGB_565
            opts.inDither = true
            BitmapFactory.decodeResource(context.resources, resId, opts)
        }
    } catch (_: Exception) {
        null
    }

    return if (decoded != null && !decoded.isRecycled) {
        WallpaperBitmapCache.putThumbnail(wallpaper, decoded)
    } else {
        null
    }
}

fun getCachedBitmapForDisplay(
    wallpaper: Wallpaper,
    maxWidth: Int,
    maxHeight: Int
): Bitmap? {
    val cacheKey = "${wallpaper.id}:${wallpaper.isCustom}:${wallpaper.customUri ?: wallpaper.resourceName}:${maxWidth}x${maxHeight}"
    return WallpaperBitmapCache.get(cacheKey)
}

fun decodeScaledBitmapForDisplay(
    context: Context,
    wallpaper: Wallpaper,
    maxWidth: Int,
    maxHeight: Int,
    recordTelemetry: Boolean = false
): Bitmap? {
    val cacheKey = "${wallpaper.id}:${wallpaper.isCustom}:${wallpaper.customUri ?: wallpaper.resourceName}:${maxWidth}x${maxHeight}"
    WallpaperBitmapCache.get(cacheKey)?.let { cached ->
        if (recordTelemetry) {
            WallpaperBitmapCache.recordDecode(wallpaper.title, cached.width, cached.height, cached.width, cached.height)
        }
        return cached
    }

    var srcW = 0
    var srcH = 0
    val decoded = try {
        if (wallpaper.isCustom && wallpaper.customUri != null) {
            val uri = Uri.parse(wallpaper.customUri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    srcW = info.size.width
                    srcH = info.size.height
                    val (dstW, dstH) = computeFitSize(srcW, srcH, maxWidth, maxHeight)
                    decoder.setTargetSize(dstW, dstH)
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                srcW = bounds.outWidth
                srcH = bounds.outHeight
                bounds.inSampleSize = calculateInSampleSize(bounds, maxWidth, maxHeight)
                bounds.inJustDecodeBounds = false
                bounds.inPreferredConfig = Bitmap.Config.ARGB_8888
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            }
        } else {
            val resId = context.resources.getIdentifier(wallpaper.resourceName, "drawable", context.packageName)
            if (resId == 0) return null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.resources, resId)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    srcW = info.size.width
                    srcH = info.size.height
                    val (dstW, dstH) = computeFitSize(srcW, srcH, maxWidth, maxHeight)
                    decoder.setTargetSize(dstW, dstH)
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeResource(context.resources, resId, bounds)
                srcW = bounds.outWidth
                srcH = bounds.outHeight
                bounds.inSampleSize = calculateInSampleSize(bounds, maxWidth, maxHeight)
                bounds.inJustDecodeBounds = false
                bounds.inPreferredConfig = Bitmap.Config.ARGB_8888
                BitmapFactory.decodeResource(context.resources, resId, bounds)
            }
        }
    } catch (_: Exception) {
        null
    }

    if (decoded != null) {
        if (recordTelemetry) {
            WallpaperBitmapCache.recordDecode(
                title = wallpaper.title,
                srcW = if (srcW > 0) srcW else decoded.width,
                srcH = if (srcH > 0) srcH else decoded.height,
                dstW = decoded.width,
                dstH = decoded.height
            )
        }
        WallpaperBitmapCache.put(cacheKey, decoded)
    }
    return decoded
}

fun decodeSampledBitmapFromUri(context: Context, uri: Uri, reqWidth: Int, reqHeight: Int): Bitmap? {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.setTargetSize(reqWidth.coerceAtLeast(1), reqHeight.coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            options.inSampleSize = calculateInSampleSize(options, reqWidth, reqHeight)
            options.inJustDecodeBounds = false
            options.inPreferredConfig = Bitmap.Config.ARGB_8888
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        }
    } catch (_: Exception) {
        null
    }
}

fun decodeSampledBitmapFromResource(resources: Resources, resId: Int, reqWidth: Int, reqHeight: Int): Bitmap? {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(resources, resId)
            ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.setTargetSize(reqWidth.coerceAtLeast(1), reqHeight.coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(resources, resId, options)
            options.inSampleSize = calculateInSampleSize(options, reqWidth, reqHeight)
            options.inJustDecodeBounds = false
            options.inPreferredConfig = Bitmap.Config.ARGB_8888
            BitmapFactory.decodeResource(resources, resId, options)
        }
    } catch (_: Exception) {
        null
    }
}
