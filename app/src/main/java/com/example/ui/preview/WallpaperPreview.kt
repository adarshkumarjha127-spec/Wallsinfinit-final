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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.AppSettings
import com.example.data.Wallpaper
import com.example.rainglass.RainGlassView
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
        val rainIntensity = 15f * (settings?.motionIntensity ?: 1.0f)
        if (currentBmp != null && !currentBmp.isRecycled && currentImageBitmap != null) {
            // Only spin up the continuous OpenGL RainGlassView while Experience is actively visible
            if (type == "rain" && isActive) {
                AndroidView(
                    factory = { ctx ->
                        RainGlassView(ctx).apply {
                            setPhoto(currentBmp)
                            setRainIntensity(rainIntensity)
                        }
                    },
                    update = { view ->
                        if (!currentBmp.isRecycled) {
                            view.setPhoto(currentBmp)
                        }
                        view.setRainIntensity(rainIntensity)
                    },
                    modifier = imgModifier
                )
            } else {
                Image(
                    bitmap = currentImageBitmap,
                    contentDescription = "Wallpaper preview",
                    modifier = imgModifier,
                    contentScale = ContentScale.Crop
                )
            }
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
                "behind_the_glass" -> PreviewBehindTheGlassOverlay(effectiveDragOffset)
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

@Composable
fun PreviewBehindTheGlassOverlay(dragOffset: Float = 0.5f) {
    val infiniteTransition = rememberInfiniteTransition(label = "behind_the_glass_preview")
    val cycleTime by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(11000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "behind_glass_motion"
    )

    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        val lightCenterX = w * 0.5f + (dragOffset - 0.5f) * -35f
        val lightCenterY = h * 0.40f
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0x40243447),
                    Color(0x2015202B),
                    Color.Transparent
                ),
                center = Offset(lightCenterX, lightCenterY),
                radius = w * 0.85f
            )
        )
        drawRect(color = Color(0x550A0E14))

        fun buildDynamicSilhouettePath(leftArmProgress: Float, rightArmProgress: Float): Path {
            val pL = leftArmProgress.coerceIn(0f, 1f)
            val pR = rightArmProgress.coerceIn(0f, 1f)
            return Path().apply {
                fillType = PathFillType.NonZero
                val headTopY = -145f
                val headBottomY = -85f
                val headRx = 20f
                val neckW = 12f
                val trapStartY = -80f
                val trapEndY = -52f
                val waistX = 25f
                val waistY = 60f
                val hipX = 35f
                val torsoBottomY = 140f

                val bodyPath = Path().apply {
                    moveTo(0f, headTopY)
                    cubicTo(headRx * 0.8f, headTopY, headRx, headTopY + 25f, headRx, headTopY + 38f)
                    cubicTo(headRx, headBottomY - 8f, neckW * 1.2f, headBottomY - 2f, neckW, headBottomY)
                    cubicTo(neckW, trapStartY, headRx * 1.5f, trapEndY - 8f, 50f, trapEndY)
                    cubicTo(65f, -44f, 72f, -35f, 72f, -20f)
                    cubicTo(50f, 0f, 36f, 20f, waistX, waistY)
                    cubicTo(waistX - 1f, 85f, hipX - 2f, 115f, hipX, torsoBottomY)
                    lineTo(-hipX, torsoBottomY)
                    cubicTo(-hipX + 2f, 115f, -waistX + 1f, 85f, -waistX, waistY)
                    cubicTo(-36f, 20f, -50f, 0f, -72f, -20f)
                    cubicTo(-72f, -35f, -65f, -44f, -50f, trapEndY)
                    cubicTo(-headRx * 1.5f, trapEndY - 8f, -neckW, trapStartY, -neckW, headBottomY)
                    cubicTo(-neckW * 1.2f, headBottomY - 2f, -headRx, headBottomY - 8f, -headRx, headTopY + 38f)
                    cubicTo(-headRx, headTopY + 25f, -headRx * 0.8f, headTopY, 0f, headTopY)
                    close()
                }
                addPath(bodyPath)

                val lShoulderTipX = 72f - pL * 6f
                val lShoulderTipY = -35f - pL * 12f
                val lOuterElbowX = 76f + pL * 4f
                val lOuterElbowY = 35f - pL * 75f
                val lOuterWristX = 66f - pL * 18f
                val lOuterWristY = 135f - pL * 255f
                val lInnerWristX = 54f - pL * 20f
                val lInnerWristY = 135f - pL * 255f
                val lInnerElbowX = 58f - pL * 8f
                val lInnerElbowY = 35f - pL * 75f
                val lArmpitX = 36f - pL * 4f
                val lArmpitY = -10f - pL * 15f

                val leftArmPath = Path().apply {
                    moveTo(-lShoulderTipX, lShoulderTipY)
                    cubicTo(-lShoulderTipX - 4f, lShoulderTipY + 15f, -lOuterElbowX - 2f, lOuterElbowY - 20f * (1f - pL * 0.3f), -lOuterElbowX, lOuterElbowY)
                    cubicTo(-lOuterElbowX - 2f, lOuterElbowY + 30f * (1f - pL), -lOuterWristX - 2f, lOuterWristY + 25f * (1f - pL), -lOuterWristX, lOuterWristY)
                    if (pL <= 0.05f) {
                        lineTo(-lInnerWristX, lInnerWristY)
                    } else {
                        val s = pL
                        val px = -lInnerWristX
                        val py = lInnerWristY
                        cubicTo(px + 10f * s, py - 6f * s, px + 22f * s, py - 18f * s, px + 26f * s, py - 26f * s)
                        cubicTo(px + 28f * s, py - 32f * s, px + 23f * s, py - 36f * s, px + 20f * s, py - 36f * s)
                        cubicTo(px + 14f * s, py - 30f * s, px + 10f * s, py - 22f * s, px + 6f * s, py - 14f * s)
                        cubicTo(px + 5f * s, py - 24f * s, px + 6f * s, py - 44f * s, px + 3f * s, py - 64f * s)
                        cubicTo(px + 1f * s, py - 66f * s, px - 1f * s, py - 66f * s, px - 2f * s, py - 64f * s)
                        cubicTo(px - 4f * s, py - 44f * s, px - 4f * s, py - 26f * s, px - 5f * s, py - 20f * s)
                        cubicTo(px - 6f * s, py - 26f * s, px - 9f * s, py - 52f * s, px - 12f * s, py - 75f * s)
                        cubicTo(px - 14f * s, py - 77f * s, px - 16f * s, py - 77f * s, px - 17f * s, py - 75f * s)
                        cubicTo(px - 19f * s, py - 52f * s, px - 18f * s, py - 28f * s, px - 19f * s, py - 22f * s)
                        cubicTo(px - 20f * s, py - 26f * s, px - 25f * s, py - 46f * s, px - 29f * s, py - 68f * s)
                        cubicTo(px - 31f * s, py - 70f * s, px - 33f * s, py - 70f * s, px - 34f * s, py - 68f * s)
                        cubicTo(px - 34f * s, py - 46f * s, px - 32f * s, py - 26f * s, px - 31f * s, py - 20f * s)
                        cubicTo(px - 32f * s, py - 22f * s, px - 38f * s, py - 38f * s, px - 43f * s, py - 54f * s)
                        cubicTo(px - 45f * s, py - 55f * s, px - 46f * s, py - 53f * s, px - 46f * s, py - 50f * s)
                        cubicTo(px - 44f * s, py - 36f * s, px - 40f * s, py - 20f * s, -lOuterWristX, lOuterWristY)
                    }
                    cubicTo(-lInnerWristX - 2f, lInnerWristY + 20f * (1f - pL), -lInnerElbowX - 2f, lInnerElbowY + 35f * (1f - pL), -lInnerElbowX, lInnerElbowY)
                    cubicTo(-lInnerElbowX + 4f, lInnerElbowY - 15f * pL, -lArmpitX - 8f, lArmpitY + 20f * (1f - pL * 0.5f), -lArmpitX, lArmpitY)
                    cubicTo(-lArmpitX, lArmpitY - 10f, -lShoulderTipX + 8f, lShoulderTipY + 8f, -lShoulderTipX, lShoulderTipY)
                    close()
                }
                addPath(leftArmPath)

                val rShoulderTipX = 72f - pR * 6f
                val rShoulderTipY = -35f - pR * 12f
                val rOuterElbowX = 76f + pR * 4f
                val rOuterElbowY = 35f - pR * 75f
                val rOuterWristX = 66f - pR * 18f
                val rOuterWristY = 135f - pR * 255f
                val rInnerWristX = 54f - pR * 20f
                val rInnerWristY = 135f - pR * 255f
                val rInnerElbowX = 58f - pR * 8f
                val rInnerElbowY = 35f - pR * 75f
                val rArmpitX = 36f - pR * 4f
                val rArmpitY = -10f - pR * 15f

                val rightArmPath = Path().apply {
                    moveTo(rShoulderTipX, rShoulderTipY)
                    cubicTo(rShoulderTipX - 8f, rShoulderTipY + 8f, rArmpitX, rArmpitY - 10f, rArmpitX, rArmpitY)
                    cubicTo(rArmpitX + 8f, rArmpitY + 20f * (1f - pR * 0.5f), rInnerElbowX - 4f, rInnerElbowY - 15f * pR, rInnerElbowX, rInnerElbowY)
                    cubicTo(rInnerElbowX - 2f, rInnerElbowY + 35f * (1f - pR), rInnerWristX - 2f, rInnerWristY + 20f * (1f - pR), rInnerWristX, rInnerWristY)
                    if (pR <= 0.05f) {
                        lineTo(rOuterWristX, rOuterWristY)
                    } else {
                        val s = pR
                        val px = rInnerWristX
                        val py = rInnerWristY
                        cubicTo(px - 10f * s, py - 6f * s, px - 22f * s, py - 18f * s, px - 26f * s, py - 26f * s)
                        cubicTo(px - 28f * s, py - 32f * s, px - 23f * s, py - 36f * s, px - 20f * s, py - 36f * s)
                        cubicTo(px - 14f * s, py - 30f * s, px - 10f * s, py - 22f * s, px - 6f * s, py - 14f * s)
                        cubicTo(px - 5f * s, py - 24f * s, px - 6f * s, py - 44f * s, px - 3f * s, py - 64f * s)
                        cubicTo(px - 1f * s, py - 66f * s, px + 1f * s, py - 66f * s, px + 2f * s, py - 64f * s)
                        cubicTo(px + 4f * s, py - 44f * s, px + 4f * s, py - 26f * s, px + 5f * s, py - 20f * s)
                        cubicTo(px + 6f * s, py - 26f * s, px + 9f * s, py - 52f * s, px + 12f * s, py - 75f * s)
                        cubicTo(px + 14f * s, py - 77f * s, px + 16f * s, py - 77f * s, px + 17f * s, py - 75f * s)
                        cubicTo(px + 19f * s, py - 52f * s, px + 18f * s, py - 28f * s, px + 19f * s, py - 22f * s)
                        cubicTo(px + 20f * s, py - 26f * s, px + 25f * s, py - 46f * s, px + 29f * s, py - 68f * s)
                        cubicTo(px + 31f * s, py - 70f * s, px + 33f * s, py - 70f * s, px + 34f * s, py - 68f * s)
                        cubicTo(px + 34f * s, py - 46f * s, px + 32f * s, py - 26f * s, px + 31f * s, py - 20f * s)
                        cubicTo(px + 32f * s, py - 22f * s, px + 38f * s, py - 38f * s, px + 43f * s, py - 54f * s)
                        cubicTo(px + 45f * s, py - 55f * s, px + 46f * s, py - 53f * s, px + 46f * s, py - 50f * s)
                        cubicTo(px + 44f * s, py - 36f * s, px + 40f * s, py - 20f * s, rOuterWristX, rOuterWristY)
                    }
                    cubicTo(rOuterWristX + 2f, rOuterWristY + 25f * (1f - pR), rOuterElbowX - 2f, rOuterElbowY + 30f * (1f - pR), rOuterElbowX, rOuterElbowY)
                    cubicTo(rOuterElbowX + 2f, rOuterElbowY - 20f * (1f - pR * 0.3f), rShoulderTipX + 4f, rShoulderTipY + 15f, rShoulderTipX, rShoulderTipY)
                    close()
                }
                addPath(rightArmPath)
            }
        }

        val fig0Cycle = cycleTime % 1.0f
        val fig0Alpha = when {
            fig0Cycle < 0.06f -> (fig0Cycle / 0.06f) * 0.80f
            fig0Cycle < 0.25f -> 0.80f
            fig0Cycle < 0.33f -> 0.80f * (1f - (fig0Cycle - 0.25f) / 0.08f)
            fig0Cycle < 0.65f -> 0f
            fig0Cycle < 0.72f -> ((fig0Cycle - 0.65f) / 0.07f) * 0.45f
            fig0Cycle < 0.85f -> 0.45f
            fig0Cycle < 0.95f -> 0.45f * (1f - (fig0Cycle - 0.85f) / 0.10f)
            else -> 0f
        }
        val fig0HandReach = when {
            fig0Cycle < 0.06f -> 0f
            fig0Cycle < 0.12f -> (fig0Cycle - 0.06f) / 0.06f
            fig0Cycle < 0.20f -> 1.0f
            fig0Cycle < 0.25f -> 1.0f - (fig0Cycle - 0.20f) / 0.05f
            else -> 0f
        }
        if (fig0Alpha > 0.005f) {
            val fig0Path = buildDynamicSilhouettePath(leftArmProgress = fig0HandReach, rightArmProgress = 0f)
            val fig0Sway = sin(cycleTime * 2f * Math.PI.toFloat() * 2f) * 6f
            val fig0X = w * 0.26f + fig0Sway + (dragOffset - 0.5f) * -25f
            val fig0Y = h * 0.62f
            drawContext.canvas.save()
            drawContext.canvas.translate(fig0X, fig0Y)
            drawContext.canvas.save()
            drawContext.canvas.scale(0.80f * 1.04f, 0.80f * 1.04f)
            drawPath(fig0Path, color = Color(0x55000000).copy(alpha = (fig0Alpha * 0.50f).coerceIn(0f, 1f)))
            drawContext.canvas.restore()
            drawContext.canvas.save()
            drawContext.canvas.scale(0.80f, 0.80f)
            drawPath(fig0Path, color = Color(0xFF000000).copy(alpha = fig0Alpha.coerceIn(0f, 1f)))
            drawContext.canvas.restore()
            if (fig0HandReach > 0.05f) {
                val bloomAlpha = (fig0Alpha * fig0HandReach * 0.35f).coerceIn(0f, 1f)
                val bloomX = -(54f + 15f) * 0.80f
                val bloomY = (135f - 255f * fig0HandReach - 35f) * 0.80f
                val bloomRadius = 55f * 0.80f * fig0HandReach
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x70E6F5FF).copy(alpha = bloomAlpha), Color(0x35B4D2EB).copy(alpha = bloomAlpha * 0.6f), Color.Transparent),
                        center = Offset(bloomX, bloomY),
                        radius = bloomRadius
                    ),
                    radius = bloomRadius,
                    center = Offset(bloomX, bloomY)
                )
            }
            drawContext.canvas.restore()
        }

        val fig1Alpha = when {
            fig0Cycle < 0.25f -> 0f
            fig0Cycle < 0.33f -> ((fig0Cycle - 0.25f) / 0.08f) * 0.86f
            fig0Cycle < 0.58f -> 0.86f
            fig0Cycle < 0.66f -> 0.86f * (1f - (fig0Cycle - 0.58f) / 0.08f)
            fig0Cycle < 0.80f -> 0f
            fig0Cycle < 0.88f -> ((fig0Cycle - 0.80f) / 0.08f) * 0.50f
            else -> 0.50f * (1f - (fig0Cycle - 0.88f) / 0.12f)
        }
        val fig1HandReach = when {
            fig0Cycle < 0.39f -> 0f
            fig0Cycle < 0.45f -> (fig0Cycle - 0.39f) / 0.06f
            fig0Cycle < 0.53f -> 1.0f
            fig0Cycle < 0.58f -> 1.0f - (fig0Cycle - 0.53f) / 0.05f
            else -> 0f
        }
        if (fig1Alpha > 0.005f) {
            val fig1Path = buildDynamicSilhouettePath(leftArmProgress = 0f, rightArmProgress = fig1HandReach)
            val fig1Drift = sin(cycleTime * 2f * Math.PI.toFloat() * 0.75f) * (w * 0.08f)
            val fig1X = w * 0.74f + fig1Drift + (dragOffset - 0.5f) * -18f
            val fig1Y = h * 0.66f
            drawContext.canvas.save()
            drawContext.canvas.translate(fig1X, fig1Y)
            drawContext.canvas.save()
            drawContext.canvas.scale(0.90f * 1.04f, 0.90f * 1.04f)
            drawPath(fig1Path, color = Color(0x55000000).copy(alpha = (fig1Alpha * 0.50f).coerceIn(0f, 1f)))
            drawContext.canvas.restore()
            drawContext.canvas.save()
            drawContext.canvas.scale(0.90f, 0.90f)
            drawPath(fig1Path, color = Color(0xFF000000).copy(alpha = fig1Alpha.coerceIn(0f, 1f)))
            drawContext.canvas.restore()
            if (fig1HandReach > 0.05f) {
                val bloomAlpha = (fig1Alpha * fig1HandReach * 0.35f).coerceIn(0f, 1f)
                val bloomX = (54f + 15f) * 0.90f
                val bloomY = (135f - 255f * fig1HandReach - 35f) * 0.90f
                val bloomRadius = 55f * 0.90f * fig1HandReach
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x70E6F5FF).copy(alpha = bloomAlpha), Color(0x35B4D2EB).copy(alpha = bloomAlpha * 0.6f), Color.Transparent),
                        center = Offset(bloomX, bloomY),
                        radius = bloomRadius
                    ),
                    radius = bloomRadius,
                    center = Offset(bloomX, bloomY)
                )
            }
            drawContext.canvas.restore()
        }

        val fig2Approach = when {
            fig0Cycle < 0.66f -> 0f
            fig0Cycle < 0.75f -> (fig0Cycle - 0.66f) / 0.09f
            else -> 1.0f
        }
        val fig2Alpha = when {
            fig0Cycle < 0.66f -> 0f
            fig0Cycle < 0.75f -> ((fig0Cycle - 0.66f) / 0.09f) * 0.96f
            fig0Cycle < 0.92f -> 0.96f
            else -> 0.96f * (1f - (fig0Cycle - 0.92f) / 0.08f)
        }
        val fig2HandReach = when {
            fig0Cycle < 0.75f -> 0f
            fig0Cycle < 0.80f -> (fig0Cycle - 0.75f) / 0.05f
            fig0Cycle < 0.87f -> 1.0f
            fig0Cycle < 0.92f -> 1.0f - (fig0Cycle - 0.87f) / 0.05f
            else -> 0f
        }
        if (fig2Alpha > 0.005f) {
            val fig2Scale = 0.80f + fig2Approach * 0.35f
            val fig2X = w * 0.50f + (dragOffset - 0.5f) * (-10f * (1f - fig2Approach * 0.7f))
            val fig2Y = h * 0.72f
            val activeFig2Path = buildDynamicSilhouettePath(leftArmProgress = 0f, rightArmProgress = fig2HandReach)
            drawContext.canvas.save()
            drawContext.canvas.translate(fig2X, fig2Y)
            drawContext.canvas.save()
            drawContext.canvas.scale(fig2Scale * 1.03f, fig2Scale * 1.03f)
            drawPath(activeFig2Path, color = Color(0x55000000).copy(alpha = (fig2Alpha * 0.50f).coerceIn(0f, 1f)))
            drawContext.canvas.restore()
            drawContext.canvas.save()
            drawContext.canvas.scale(fig2Scale, fig2Scale)
            drawPath(activeFig2Path, color = Color(0xFF000000).copy(alpha = fig2Alpha.coerceIn(0f, 1f)))
            drawContext.canvas.restore()
            if (fig2HandReach > 0.05f) {
                val bloomAlpha = (fig2Alpha * fig2HandReach * 0.40f).coerceIn(0f, 1f)
                val bloomX = (54f + 15f) * fig2Scale
                val bloomY = (135f - 255f * fig2HandReach - 35f) * fig2Scale
                val bloomRadius = 60f * fig2Scale * fig2HandReach
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x80E6F5FF).copy(alpha = bloomAlpha), Color(0x40B4D2EB).copy(alpha = bloomAlpha * 0.6f), Color.Transparent),
                        center = Offset(bloomX, bloomY),
                        radius = bloomRadius
                    ),
                    radius = bloomRadius,
                    center = Offset(bloomX, bloomY)
                )
            }
            drawContext.canvas.restore()
        }

        val hazeProgress = (cycleTime * 1.5f) % 1.0f
        val hazeX = (hazeProgress * 2f - 0.5f) * w
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, Color(0x18FFFFFF), Color.Transparent),
                startX = hazeX - w * 0.6f,
                endX = hazeX + w * 0.8f
            ),
            topLeft = Offset(0f, h * 0.25f),
            size = Size(w, h * 0.35f)
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color.Transparent, Color(0x30000000), Color(0x70000000)),
                center = Offset(w * 0.5f, h * 0.5f),
                radius = w * 0.90f
            )
        )
    }
}
