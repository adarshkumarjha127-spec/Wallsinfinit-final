package com.example.ui.preview

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.example.data.AppSettings
import com.example.data.Wallpaper
import com.example.effect.BehindTheGlassRenderer
import com.example.effect.SilentRainRenderer
import com.example.ui.components.decodeScaledBitmapForDisplay
import com.example.ui.components.getCachedThumbnail
import com.example.ui.theme.ObsidianElevated
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

@Composable
fun InteractiveWallpaperPreview(
    wallpaper: Wallpaper,
    settings: AppSettings?,
    targetScreen: String = "home",
    overrideAnimationType: String? = null,
    overrideHomeBrightness: Float? = null,
    overrideLockBrightness: Float? = null,
    overrideSpeed: Float? = null,
    externalDragOffset: Float? = null,
    isActive: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var loadedBitmap by remember(wallpaper.id, wallpaper.customUri, wallpaper.resourceName) {
        mutableStateOf<Bitmap?>(null)
    }
    val cachedThumb = remember(wallpaper.id, wallpaper.customUri, wallpaper.resourceName) {
        getCachedThumbnail(wallpaper)
    }

    // Only decode the heavier 720x1280 preview bitmap when the Experience tab is actually opened
    LaunchedEffect(isActive, wallpaper.id, wallpaper.customUri, wallpaper.resourceName) {
        if (!isActive) return@LaunchedEffect
        val bitmap = withContext(Dispatchers.IO) {
            decodeScaledBitmapForDisplay(
                context = context,
                wallpaper = wallpaper,
                maxWidth = 720,
                maxHeight = 1280,
                recordTelemetry = false
            )
        }
        loadedBitmap = bitmap
    }

    val type = overrideAnimationType
        ?: if (targetScreen == "lock") (settings?.lockAnimationType ?: "sakura")
        else (settings?.animationType ?: "parallax")
    val speed = (overrideSpeed ?: settings?.animationSpeed ?: 1.0f).coerceAtLeast(0.1f)

    var dragOffset by remember { mutableFloatStateOf(0.5f) }

    val animTime = if (isActive) {
        val infiniteTransition = rememberInfiniteTransition(label = "preview")
        val t by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 2f * Math.PI.toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = (10000 / speed).toInt().coerceAtLeast(1000),
                    easing = LinearEasing
                ),
                repeatMode = RepeatMode.Restart
            ),
            label = "time"
        )
        t
    } else {
        0f
    }

    val effectiveDragOffset = externalDragOffset ?: dragOffset

    Box(
        modifier = modifier
            .fillMaxSize()
            .let { mod ->
                if (externalDragOffset == null) {
                    mod.pointerInput(Unit) {
                        detectHorizontalDragGestures { _, dragAmount ->
                            dragOffset = (dragOffset - dragAmount / 1000f).coerceIn(0.0f, 1.0f)
                        }
                    }
                } else {
                    mod
                }
            }
    ) {
        val slideX = (effectiveDragOffset - 0.5f) * -35f
        val imgModifier = when (type) {
            "pulse" -> {
                val intensity = settings?.motionIntensity ?: 1.0f
                val s = 1.1f + sin(animTime * intensity) * 0.04f * intensity
                Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        translationX = slideX * 0.4f,
                        scaleX = s,
                        scaleY = s
                    )
            }
            "parallax" -> {
                Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        translationX = slideX,
                        scaleX = 1.15f,
                        scaleY = 1.15f
                    )
            }
            "sakura" -> {
                val dx = sin(animTime * 0.3f) * 10f + slideX * 0.7f
                val dy = cos(animTime * 0.2f) * 8f
                Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        translationX = dx,
                        translationY = dy,
                        scaleX = 1.14f,
                        scaleY = 1.14f
                    )
            }
            "autumn" -> {
                val dx = sin(animTime * 0.3f) * 8f + slideX * 0.7f
                Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        translationX = dx,
                        scaleX = 1.12f,
                        scaleY = 1.12f
                    )
            }
            "behind_the_glass" -> {
                val dx = sin(animTime * 0.08f) * 5f + slideX * 0.45f
                Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        translationX = dx,
                        scaleX = 1.08f,
                        scaleY = 1.08f
                    )
            }
            else -> {
                Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        translationX = slideX * 0.5f,
                        scaleX = 1.05f,
                        scaleY = 1.05f
                    )
            }
        }

        val currentBmp = loadedBitmap
        val currentImageBitmap = remember(currentBmp) {
            currentBmp?.takeIf { !it.isRecycled }?.asImageBitmap()
        }
        if (currentBmp != null && !currentBmp.isRecycled && currentImageBitmap != null) {
            Image(
                bitmap = currentImageBitmap,
                contentDescription = "Wallpaper preview",
                modifier = imgModifier,
                contentScale = ContentScale.Crop
            )
        } else if (cachedThumb != null) {
            Image(
                bitmap = cachedThumb,
                contentDescription = "Wallpaper preview",
                modifier = imgModifier,
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianElevated),
                contentAlignment = Alignment.Center
            ) {
                if (isActive) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        if (isActive) {
            when (type) {
                "sakura" -> PreviewSakuraOverlay(settings, effectiveDragOffset)
                "autumn" -> PreviewAutumnOverlay(settings, effectiveDragOffset)
                "rain" -> PreviewSilentRainOverlay(settings, effectiveDragOffset)
                "behind_the_glass" -> PreviewBehindTheGlassOverlay(settings, effectiveDragOffset)
            }
        }

        val brightnessVal = if (targetScreen == "lock") {
            overrideLockBrightness ?: wallpaper.lockBrightness
        } else {
            overrideHomeBrightness ?: wallpaper.homeBrightness
        }
        if (brightnessVal < 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = (-brightnessVal).coerceIn(0f, 1f)))
            )
        } else if (brightnessVal > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = (brightnessVal * 0.5f).coerceIn(0f, 1f)))
            )
        }
    }
}

@Composable
fun PreviewSakuraOverlay(settings: AppSettings?, dragOffset: Float = 0.5f) {
    val infiniteTransition = rememberInfiniteTransition(label = "sakura_preview")
    val timeFactor by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(8000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sakura_motion"
    )

    val petals = remember {
        List(12) { i ->
            val sizeFactor = 0.6f + (i % 3) * 0.3f
            val speedFactor = 0.8f + (i % 4) * 0.2f
            val xStartRatio = 0.1f + (i * 0.08f) % 0.8f
            val delay = i * 0.083f
            val shapeType = i % 3
            val layer = i % 3
            Triple(xStartRatio, Triple(sizeFactor, speedFactor, delay), Pair(shapeType, layer))
        }
    }

    val petalColor = Color(0xFFFFD1DC)
    val petalShadowColor = Color.Black.copy(alpha = 0.15f)
    val reusablePath = remember { Path() }

    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val intensity = settings?.motionIntensity ?: 1.0f
        val pct = ((intensity - 0.5f) / 1.5f).coerceIn(0f, 1f)
        val speedMultiplier = 0.7f + pct * 0.5f

        petals.forEachIndexed { i, (xStart, params, meta) ->
            val sizeFactor = params.first
            val speedFactor = params.second
            val delay = params.third
            val shapeType = meta.first
            val layer = meta.second

            val progress = ((timeFactor * speedMultiplier) + delay) % 1.0f
            val py = -30f + progress * (h + 60f) * speedFactor
            val windOffset = sin(((timeFactor * speedMultiplier) * 2 * Math.PI.toFloat() * 1.5f) + i) * 20f
            val slideParallax = when (layer) {
                0 -> -15f * (dragOffset - 0.5f)
                1 -> 0f
                else -> 30f * (dragOffset - 0.5f)
            }
            val px = xStart * w + windOffset + slideParallax
            val angle = ((timeFactor * speedMultiplier) * 360f * (1f + (i % 2)) + i * 30f) % 360f
            val baseW = 14f * sizeFactor
            val baseH = 22f * sizeFactor

            drawContext.canvas.save()
            drawContext.canvas.translate(px, py)
            drawContext.canvas.rotate(angle)

            val path = reusablePath
            path.reset()
            when (shapeType) {
                0 -> {
                    path.moveTo(0f, baseH / 2)
                    path.cubicTo(-baseW, -baseH * 0.2f, -baseW / 2, -baseH, 0f, -baseH * 0.6f)
                    path.cubicTo(baseW / 2, -baseH, baseW, -baseH * 0.2f, 0f, baseH / 2)
                }
                1 -> {
                    path.moveTo(0f, baseH / 2)
                    path.cubicTo(-baseW * 0.8f, -baseH * 0.1f, -baseW * 0.7f, -baseH * 0.8f, 0f, -baseH * 0.8f)
                    path.cubicTo(baseW * 0.7f, -baseH * 0.8f, baseW * 0.8f, -baseH * 0.1f, 0f, baseH / 2)
                }
                else -> {
                    path.moveTo(0f, baseH / 2)
                    path.cubicTo(-baseW, -baseH * 0.3f, -baseW * 0.4f, -baseH, -2f, -baseH)
                    path.lineTo(2f, -baseH)
                    path.cubicTo(baseW * 0.4f, -baseH, baseW, -baseH * 0.3f, 0f, baseH / 2)
                }
            }
            path.close()

            drawContext.canvas.save()
            drawContext.canvas.translate(2f, 3f)
            drawPath(path, color = petalShadowColor)
            drawContext.canvas.restore()

            drawPath(path, color = petalColor)
            drawContext.canvas.restore()
        }
    }
}

@Composable
fun PreviewAutumnOverlay(settings: AppSettings?, dragOffset: Float = 0.5f) {
    val infiniteTransition = rememberInfiniteTransition(label = "autumn_preview")
    val timeFactor by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(15000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "autumn_motion"
    )

    val leaves = remember {
        val colors = listOf(
            0xFFE5A93B.toInt(),
            0xFFF4D03F.toInt(),
            0xFFD35400.toInt(),
            0xFF922B21.toInt(),
            0xFF6E8B3D.toInt()
        )
        List(6) { i ->
            PreviewLeaf(
                xStart = 0.1f + Random.nextFloat() * 0.8f,
                sizeFactor = 0.8f + Random.nextFloat() * 0.4f,
                speedY = 0.6f + Random.nextFloat() * 0.4f,
                delay = Random.nextFloat(),
                shapeType = if (Random.nextFloat() < 0.4f) 0 else 1,
                color = colors.random(),
                alpha = 0.65f + Random.nextFloat() * 0.20f,
                layer = i % 3
            )
        }
    }

    val reusableLeafPath = remember { Path() }

    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val density = size.width / 360f
        val intensity = settings?.motionIntensity ?: 1.0f
        val pct = ((intensity - 0.5f) / 1.5f).coerceIn(0f, 1f)
        val speedMultiplier = 0.7f + pct * 0.5f

        leaves.forEachIndexed { i, leaf ->
            val progress = ((timeFactor * speedMultiplier) + leaf.delay) % 1.0f
            var py = -30f + progress * (h + 60f) * leaf.speedY
            var px = leaf.xStart * w

            val leafSlide = when (leaf.layer) {
                0 -> -15f * (dragOffset - 0.5f)
                1 -> 0f
                else -> 28f * (dragOffset - 0.5f)
            }

            val swirlStart = 0.45f
            val swirlEnd = 0.60f
            var localAngle = ((timeFactor * speedMultiplier) * 360f * (0.8f + (i % 2) * 0.4f) + i * 45f) % 360f

            if (progress in swirlStart..swirlEnd) {
                val swirlProgress = (progress - swirlStart) / 0.15f
                val swirlAngle = swirlProgress * 6.2831853f
                val swirlRadius = 25f * density * leaf.sizeFactor
                val swirlOffset = sin(swirlAngle) * swirlRadius
                val fallOffset = swirlProgress * 40f * density
                px += cos(swirlAngle) * swirlRadius + leafSlide
                py += swirlOffset + fallOffset
                localAngle += swirlAngle * 180f / 3.1415927f
            } else {
                val curveOffset = sin(py * 0.005f + i * 1.5f) * 20f * density
                val swayPhase = (timeFactor * speedMultiplier) * 6.2831853f + i
                val windSway = sin(swayPhase) * 10f * density
                px += curveOffset + windSway + leafSlide
            }

            drawContext.canvas.save()
            drawContext.canvas.translate(px, py)
            drawContext.canvas.rotate(localAngle)

            val path = reusableLeafPath
            path.reset()
            if (leaf.shapeType == 0) {
                val baseW = 12f * leaf.sizeFactor * density
                val baseH = 12f * leaf.sizeFactor * density
                path.moveTo(0f, baseH)
                path.lineTo(0f, baseH * 0.6f)
                path.cubicTo(-baseW * 0.3f, baseH * 0.5f, -baseW * 0.5f, baseH * 0.4f, -baseW * 0.4f, baseH * 0.1f)
                path.lineTo(-baseW * 0.7f, baseH * 0.2f)
                path.lineTo(-baseW * 0.5f, -baseH * 0.1f)
                path.lineTo(-baseW * 0.9f, -baseH * 0.2f)
                path.lineTo(-baseW * 0.5f, -baseH * 0.4f)
                path.lineTo(-baseW * 0.7f, -baseH * 0.6f)
                path.lineTo(-baseW * 0.2f, -baseH * 0.5f)
                path.lineTo(0f, -baseH * 0.9f)
                path.lineTo(baseW * 0.2f, -baseH * 0.5f)
                path.lineTo(baseW * 0.7f, -baseH * 0.6f)
                path.lineTo(baseW * 0.5f, -baseH * 0.4f)
                path.lineTo(baseW * 0.9f, -baseH * 0.2f)
                path.lineTo(baseW * 0.5f, -baseH * 0.1f)
                path.lineTo(baseW * 0.7f, baseH * 0.2f)
                path.lineTo(baseW * 0.4f, baseH * 0.1f)
                path.cubicTo(baseW * 0.5f, baseH * 0.4f, baseW * 0.3f, baseH * 0.5f, 0f, baseH * 0.6f)
                path.close()
            } else {
                val baseW = 8f * leaf.sizeFactor * density
                val baseH = 18f * leaf.sizeFactor * density
                path.moveTo(0f, baseH)
                path.cubicTo(-baseW, baseH * 0.5f, -baseW, -baseH * 0.5f, 0f, -baseH)
                path.cubicTo(baseW, -baseH * 0.5f, baseW, baseH * 0.5f, 0f, baseH)
                path.close()
            }

            drawContext.canvas.save()
            drawContext.canvas.translate(2f * density, 3f * density)
            drawPath(path, color = Color.Black.copy(alpha = leaf.alpha * 0.12f))
            drawContext.canvas.restore()

            drawPath(path, color = Color(leaf.color).copy(alpha = leaf.alpha))
            drawContext.canvas.restore()
        }
    }
}

data class PreviewLeaf(
    val xStart: Float,
    val sizeFactor: Float,
    val speedY: Float,
    val delay: Float,
    val shapeType: Int,
    val color: Int,
    val alpha: Float,
    val layer: Int = 1
)

/**
 * Haunting v2 "Behind the Glass" Experience tab preview.
 * Delegates to [BehindTheGlassRenderer] so the preview matches the live wallpaper
 * with zero per-frame allocations. (Legacy v1 preview archived in
 * [com.example.ui.preview.legacy.LegacyPreviewBehindTheGlassOverlay].)
 */
@Composable
fun PreviewBehindTheGlassOverlay(
    settings: AppSettings? = null,
    dragOffset: Float = 0.5f
) {
    val renderer = remember { BehindTheGlassRenderer(previewMode = true) }
    val frameTick = remember { mutableLongStateOf(0L) }
    val speedFactor = settings?.animationSpeed ?: 1.0f
    val intensity = settings?.motionIntensity ?: 1.0f

    LaunchedEffect(renderer, speedFactor, intensity) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nowNanos ->
                val dt = if (lastNanos == 0L) 0.016f else ((nowNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.06f)
                lastNanos = nowNanos
                renderer.update(dt = dt, speedFactor = speedFactor, intensity = intensity)
                frameTick.longValue = nowNanos
            }
        }
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        // Read frameTick inside the draw phase so parent composables do not recompose per frame
        @Suppress("UNUSED_EXPRESSION")
        frameTick.longValue
        drawIntoCanvas { canvas ->
            renderer.draw(
                canvas = canvas.nativeCanvas,
                width = size.width,
                height = size.height,
                dragOffset = dragOffset
            )
        }
    }
}

/**
 * Silent Rain Experience tab preview.
 * Delegates to [SilentRainRenderer] so the preview matches the live 2D Canvas wallpaper.
 */
@Composable
fun PreviewSilentRainOverlay(
    settings: AppSettings? = null,
    dragOffset: Float = 0.5f
) {
    val renderer = remember { SilentRainRenderer() }
    val frameTick = remember { mutableLongStateOf(0L) }
    val density = LocalDensity.current.density
    val speedFactor = settings?.animationSpeed ?: 1.0f
    val intensity = settings?.motionIntensity ?: 1.0f
    val effectDensity = (settings?.effectDensity ?: 1.0f).coerceIn(0.5f, 2.0f)

    var previewWidth by remember { mutableFloatStateOf(0f) }
    var previewHeight by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(renderer, speedFactor, intensity, effectDensity) {
        var lastNanos = 0L
        var animTime = 0f
        while (true) {
            withFrameNanos { nowNanos ->
                val dt = if (lastNanos == 0L) 0.016f else ((nowNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.06f)
                lastNanos = nowNanos
                animTime += 0.12f * speedFactor * dt
                if (previewWidth > 0f && previewHeight > 0f) {
                    renderer.update(
                        screenWidth = previewWidth,
                        screenHeight = previewHeight,
                        density = density,
                        dt = dt,
                        speedFactor = speedFactor,
                        intensity = intensity,
                        effectDensity = effectDensity,
                        animTime = animTime
                    )
                }
                frameTick.longValue = nowNanos
            }
        }
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        previewWidth = size.width
        previewHeight = size.height
        @Suppress("UNUSED_EXPRESSION")
        frameTick.longValue
        drawIntoCanvas { canvas ->
            renderer.draw(
                canvas = canvas.nativeCanvas,
                density = density,
                smoothXOffset = dragOffset
            )
        }
    }
}
