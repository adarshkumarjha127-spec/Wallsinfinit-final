package com.example.ui.components

import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.Wallpaper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.min

data class WallpaperPaletteTones(
    val expressive: Color,
    val vibrant: Color,
    val materialYou: Color
)

private val wallpaperPaletteCache = ConcurrentHashMap<String, WallpaperPaletteTones>()

fun defaultFallbackPalette(wp: Wallpaper): WallpaperPaletteTones = when (wp.category) {
    "Space" -> WallpaperPaletteTones(Color(0xFF4F46E5), Color(0xFF38BDF8), Color(0xFFC7D2FE))
    "Nature" -> WallpaperPaletteTones(Color(0xFF059669), Color(0xFFF59E0B), Color(0xFFA7F3D0))
    "AMOLED" -> WallpaperPaletteTones(Color(0xFF334155), Color(0xFF60A5FA), Color(0xFFCBD5E1))
    else -> WallpaperPaletteTones(Color(0xFF9333EA), Color(0xFFF43F5E), Color(0xFFE9D5FF))
}

private fun extractPaletteFromBitmap(bitmap: Bitmap, fallback: WallpaperPaletteTones): WallpaperPaletteTones {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
        return fallback
    }
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return fallback

    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

    val bucketCount = 24
    val bucketWeight = FloatArray(bucketCount)
    val bucketMaxScore = FloatArray(bucketCount)
    val bucketBestHsv = Array(bucketCount) { FloatArray(3) }
    val bucketSatSum = FloatArray(bucketCount)
    val bucketValSum = FloatArray(bucketCount)
    val bucketPxCount = IntArray(bucketCount)
    val hsv = FloatArray(3)

    var chromaticCount = 0
    for (pixel in pixels) {
        if (android.graphics.Color.alpha(pixel) < 128) continue
        android.graphics.Color.colorToHSV(pixel, hsv)
        val hue = hsv[0]
        val sat = hsv[1]
        val value = hsv[2]
        if (value < 0.08f || value > 0.98f || sat < 0.12f) continue

        chromaticCount++
        val bucket = (hue / 15f).toInt().coerceIn(0, bucketCount - 1)
        bucketWeight[bucket] += 0.25f + sat * 0.75f
        bucketSatSum[bucket] += sat
        bucketValSum[bucket] += value
        bucketPxCount[bucket] += 1

        val vibrantScore = sat * sat * (0.4f + 0.6f * value)
        if (vibrantScore > bucketMaxScore[bucket]) {
            bucketMaxScore[bucket] = vibrantScore
            bucketBestHsv[bucket][0] = hue
            bucketBestHsv[bucket][1] = sat
            bucketBestHsv[bucket][2] = value
        }
    }

    if (chromaticCount < 8) {
        return WallpaperPaletteTones(
            expressive = Color(0xFF475569),
            vibrant = Color(0xFF94A3B8),
            materialYou = Color(0xFFE2E8F0)
        )
    }

    var dominantBucket = 0
    for (i in 1 until bucketCount) {
        if (bucketWeight[i] > bucketWeight[dominantBucket]) dominantBucket = i
    }
    val domAvgSat = bucketSatSum[dominantBucket] / bucketPxCount[dominantBucket].coerceAtLeast(1)
    val domAvgVal = bucketValSum[dominantBucket] / bucketPxCount[dominantBucket].coerceAtLeast(1)
    val domHue = bucketBestHsv[dominantBucket][0]

    val expressiveHsv = floatArrayOf(
        domHue,
        domAvgSat.coerceIn(0.55f, 0.85f),
        domAvgVal.coerceIn(0.52f, 0.82f)
    )

    var vibrantBucket = -1
    var bestVibrantScore = -1f
    for (i in 0 until bucketCount) {
        if (bucketPxCount[i] == 0) continue
        val hueDiffRaw = abs(i - dominantBucket)
        val hueDist = min(hueDiffRaw, bucketCount - hueDiffRaw)
        if (hueDist >= 2 && bucketMaxScore[i] > bestVibrantScore) {
            bestVibrantScore = bucketMaxScore[i]
            vibrantBucket = i
        }
    }
    val vibrantHsv = if (vibrantBucket >= 0) {
        floatArrayOf(
            bucketBestHsv[vibrantBucket][0],
            bucketBestHsv[vibrantBucket][1].coerceIn(0.68f, 0.95f),
            bucketBestHsv[vibrantBucket][2].coerceIn(0.76f, 0.96f)
        )
    } else {
        floatArrayOf(
            (domHue + 28f) % 360f,
            (domAvgSat + 0.18f).coerceIn(0.72f, 0.95f),
            0.92f
        )
    }

    val materialYouHsv = floatArrayOf(
        domHue,
        (domAvgSat * 0.42f).coerceIn(0.22f, 0.38f),
        0.92f
    )

    return WallpaperPaletteTones(
        expressive = Color(android.graphics.Color.HSVToColor(expressiveHsv)),
        vibrant = Color(android.graphics.Color.HSVToColor(vibrantHsv)),
        materialYou = Color(android.graphics.Color.HSVToColor(materialYouHsv))
    )
}

/**
 * Extracts and caches a wallpaper's 3-circle palette tones on a background thread
 * during app startup so scrolling cards never run pixel sampling on demand.
 */
fun prewarmWallpaperPalette(context: android.content.Context, wallpaper: Wallpaper) {
    val cacheKey = "${wallpaper.isCustom}:${wallpaper.customUri ?: wallpaper.resourceName}"
    if (wallpaperPaletteCache.containsKey(cacheKey)) return
    val fallback = defaultFallbackPalette(wallpaper)
    val bitmap = try {
        if (wallpaper.isCustom && wallpaper.customUri != null) {
            decodeSampledBitmapFromUri(context, Uri.parse(wallpaper.customUri), 48, 48)
        } else {
            val resId = context.resources.getIdentifier(wallpaper.resourceName, "drawable", context.packageName)
            if (resId != 0) decodeSampledBitmapFromResource(context.resources, resId, 48, 48) else null
        }
    } catch (_: Exception) {
        null
    }
    val extracted = if (bitmap != null) {
        try {
            extractPaletteFromBitmap(bitmap, fallback)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    } else {
        fallback
    }
    wallpaperPaletteCache[cacheKey] = extracted
}

@Composable
fun rememberWallpaperPalette(wallpaper: Wallpaper?): WallpaperPaletteTones {
    val context = LocalContext.current
    val fallback = remember(wallpaper?.id, wallpaper?.category) {
        if (wallpaper != null) defaultFallbackPalette(wallpaper)
        else WallpaperPaletteTones(Color(0xFF334155), Color(0xFF5B9BFF), Color(0xFFDCE7FF))
    }
    val cacheKey = if (wallpaper != null) "${wallpaper.isCustom}:${wallpaper.customUri ?: wallpaper.resourceName}" else "empty"
    var tones by remember(cacheKey) {
        mutableStateOf(wallpaperPaletteCache[cacheKey] ?: fallback)
    }

    LaunchedEffect(cacheKey) {
        if (wallpaper == null) return@LaunchedEffect
        val cached = wallpaperPaletteCache[cacheKey]
        if (cached != null) {
            tones = cached
            return@LaunchedEffect
        }
        val extracted = withContext(Dispatchers.IO) {
            prewarmWallpaperPalette(context, wallpaper)
            wallpaperPaletteCache[cacheKey] ?: fallback
        }
        tones = extracted
    }
    return tones
}

@Composable
fun WallpaperPaletteCircles(
    wallpaper: Wallpaper,
    modifier: Modifier = Modifier,
    circleSize: Dp = 17.dp,
    overlapStep: Dp = 10.5.dp
) {
    val tones = rememberWallpaperPalette(wallpaper)
    Box(
        modifier = modifier
            .width(circleSize + overlapStep * 2)
            .height(circleSize)
            .semantics {
                contentDescription = "Expressive, Vibrant, and Material You color palette"
            }
    ) {
        Box(
            modifier = Modifier
                .size(circleSize)
                .offset(x = 0.dp)
                .clip(CircleShape)
                .background(tones.expressive)
                .border(1.2.dp, Color.Black.copy(alpha = 0.55f), CircleShape)
        )
        Box(
            modifier = Modifier
                .size(circleSize)
                .offset(x = overlapStep)
                .clip(CircleShape)
                .background(tones.vibrant)
                .border(1.2.dp, Color.Black.copy(alpha = 0.55f), CircleShape)
        )
        Box(
            modifier = Modifier
                .size(circleSize)
                .offset(x = overlapStep * 2)
                .clip(CircleShape)
                .background(tones.materialYou)
                .border(1.2.dp, Color.Black.copy(alpha = 0.55f), CircleShape)
        )
    }
}
