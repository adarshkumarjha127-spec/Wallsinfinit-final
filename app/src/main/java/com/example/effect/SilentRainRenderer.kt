package com.example.effect

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.abs

/**
 * Shared 2D Canvas renderer for the "Silent Rain" effect.
 * Used by both [com.example.service.MotionWallpaperService] and the Experience tab preview
 * so the in-app preview matches the live wallpaper.
 */
class SilentRainRenderer {

    private val rainStreaks = mutableListOf<SilentRainStreak>()
    private val glassDroplets = mutableListOf<GlassDroplet>()
    private var targetRainAngle = 12f
    private var currentRainAngle = 12f
    private var lastRainAngleShiftTime = 0L

    private var lastInitWidth = 0f
    private var lastInitHeight = 0f
    private var lastEffectDensity = -1f

    private val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = 1.0f
    }
    private val dropPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
    }
    private val causticPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
    }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    fun initialize(screenWidth: Float, screenHeight: Float, effectDensity: Float = 1.0f) {
        rainStreaks.clear()
        glassDroplets.clear()
        if (screenWidth <= 0f || screenHeight <= 0f) return

        val clampedDensity = effectDensity.coerceIn(0.5f, 2.0f)
        lastInitWidth = screenWidth
        lastInitHeight = screenHeight
        lastEffectDensity = clampedDensity

        currentRainAngle = 12f
        targetRainAngle = 12f
        lastRainAngleShiftTime = System.currentTimeMillis()

        // Background Layer (base density: 80)
        val rainBgCount = (80 * clampedDensity).roundToInt().coerceIn(40, 180)
        for (i in 0 until rainBgCount) {
            rainStreaks.add(createRainStreak(screenWidth, screenHeight, 0, true))
        }
        // Middle Layer (base density: 40)
        val rainMidCount = (40 * clampedDensity).roundToInt().coerceIn(20, 90)
        for (i in 0 until rainMidCount) {
            rainStreaks.add(createRainStreak(screenWidth, screenHeight, 1, true))
        }
        // Foreground Layer (base density: 15)
        val rainFgCount = (15 * clampedDensity).roundToInt().coerceIn(8, 35)
        for (i in 0 until rainFgCount) {
            rainStreaks.add(createRainStreak(screenWidth, screenHeight, 2, true))
        }
    }

    fun update(
        screenWidth: Float,
        screenHeight: Float,
        density: Float,
        dt: Float,
        speedFactor: Float,
        intensity: Float,
        effectDensity: Float,
        animTime: Float
    ) {
        if (screenWidth <= 0f || screenHeight <= 0f) return
        val clampedDensity = effectDensity.coerceIn(0.5f, 2.0f)
        if (rainStreaks.isEmpty() ||
            abs(screenWidth - lastInitWidth) > 1f ||
            abs(screenHeight - lastInitHeight) > 1f ||
            abs(clampedDensity - lastEffectDensity) > 0.01f
        ) {
            initialize(screenWidth, screenHeight, clampedDensity)
        }

        val effectiveSpeedFactor = speedFactor * intensity
        val dtSeconds = dt * effectiveSpeedFactor
        val timeScale = dt * 60f

        // 1. Rain direction / gradual wind shift
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastRainAngleShiftTime > (15000 + (Math.random() * 5000)).toLong()) {
            lastRainAngleShiftTime = currentTime
            val shift = 3f + (Math.random() * 2f).toFloat()
            val sign = if (Math.random() < 0.5) -1f else 1f
            targetRainAngle = (currentRainAngle + sign * shift).coerceIn(8f, 16f)
        }

        val angleDiff = targetRainAngle - currentRainAngle
        if (abs(angleDiff) > 0.01f) {
            val step = 0.15f * dtSeconds * effectiveSpeedFactor
            currentRainAngle += angleDiff.coerceIn(-step, step)
        }

        val angleRad = Math.toRadians(currentRainAngle.toDouble()).toFloat()
        val cosAngle = cos(angleRad.toDouble()).toFloat()
        val sinAngle = sin(angleRad.toDouble()).toFloat()

        // 2. Update rain streaks
        for (streak in rainStreaks) {
            val moveY = streak.speedY * dtSeconds * density * effectiveSpeedFactor * streak.speedMultiplier
            val moveX = moveY * (sinAngle / cosAngle)

            streak.y += moveY
            streak.x += moveX

            if (streak.y > screenHeight + 50f || streak.x > screenWidth + 100f || streak.x < -100f) {
                streak.y = -50f - (Math.random() * 40f).toFloat()
                streak.x = (Math.random() * (screenWidth + 200f)).toFloat() - 100f
            }

            val lightGlow = sin((animTime * 1.5f * intensity + streak.x * 0.012f + streak.y * 0.006f).toDouble()).toFloat()
            val shimmer = if (lightGlow > 0.85f) (lightGlow - 0.85f) * 0.5f * streak.baseAlpha else 0f
            streak.currentAlpha = (streak.baseAlpha + shimmer).coerceIn(0f, 1f)
        }

        // 3. Glass droplets (attached water droplets sliding down virtual glass)
        val maxDroplets = (6 * intensity * clampedDensity).roundToInt().coerceIn(2, 18)
        if (glassDroplets.size < maxDroplets && Math.random() < 0.003 * effectiveSpeedFactor * timeScale * clampedDensity) {
            val gdX = (Math.random() * screenWidth).toFloat()
            val gdY = -50f - (Math.random() * 50f).toFloat()
            val radius = 4f + (Math.random() * 5f).toFloat()
            val speedY = (12f + (Math.random() * 18f).toFloat()) * intensity
            val maxRadius = radius * 1.5f
            glassDroplets.add(
                GlassDroplet(
                    x = gdX,
                    y = gdY,
                    speedY = speedY,
                    radius = radius,
                    maxRadius = maxRadius,
                    slideDelay = currentTime + ((1000..3500).random().toLong() / intensity).toLong(),
                    alpha = 0.3f + (Math.random() * 0.2f).toFloat()
                )
            )
        }

        val iterator = glassDroplets.iterator()
        while (iterator.hasNext()) {
            val gd = iterator.next()
            if (gd.isMerged) {
                iterator.remove()
                continue
            }

            if (currentTime > gd.slideDelay) {
                val moveY = gd.speedY * dtSeconds * density * effectiveSpeedFactor
                gd.y += moveY

                if (Math.random() < 0.22) {
                    gd.trailPoints.add(Pair(gd.x, gd.y))
                    if (gd.trailPoints.size > 12) {
                        gd.trailPoints.removeAt(0)
                    }
                }

                for (other in glassDroplets) {
                    if (other !== gd && !other.isMerged) {
                        val dx = gd.x - other.x
                        val dy = gd.y - other.y
                        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                        val mergeDist = (gd.radius + other.radius) * density * 0.95f
                        if (dist < mergeDist) {
                            if (gd.y > other.y || gd.radius >= other.radius) {
                                other.isMerged = true
                                gd.radius = (gd.radius + other.radius * 0.35f).coerceAtMost(gd.maxRadius)
                                gd.speedY = (gd.speedY + 6f).coerceAtMost(45f)
                            } else {
                                gd.isMerged = true
                                other.radius = (other.radius + gd.radius * 0.35f).coerceAtMost(other.maxRadius)
                                other.speedY = (other.speedY + 6f).coerceAtMost(45f)
                            }
                        }
                    }
                }
            }

            if (gd.y > screenHeight + 50f) {
                iterator.remove()
            }
        }
    }

    fun draw(
        canvas: Canvas,
        density: Float,
        smoothXOffset: Float
    ) {
        val angleRad = Math.toRadians(currentRainAngle.toDouble()).toFloat()
        val cosAngle = cos(angleRad.toDouble()).toFloat()
        val sinAngle = sin(angleRad.toDouble()).toFloat()

        // Draw rain streaks
        for (streak in rainStreaks) {
            val rainParallaxX = when (streak.layer) {
                0 -> -10f * density * (smoothXOffset - 0.5f)
                1 -> 10f * density * (smoothXOffset - 0.5f)
                else -> 28f * density * (smoothXOffset - 0.5f)
            }

            streakPaint.strokeWidth = streak.strokeW * density
            streakPaint.color = Color.WHITE
            streakPaint.alpha = (streak.currentAlpha * 255).toInt().coerceIn(0, 255)

            val lengthPx = streak.length * density
            val drawX = streak.x + rainParallaxX
            val endX = drawX - sinAngle * lengthPx
            val endY = streak.y - cosAngle * lengthPx
            canvas.drawLine(drawX, streak.y, endX, endY, streakPaint)
        }

        // Draw glass droplets
        val dropletParallaxX = 35f * density * (smoothXOffset - 0.5f)
        for (gd in glassDroplets) {
            if (gd.isMerged) continue
            val rPx = gd.radius * density
            val drawGdx = gd.x + dropletParallaxX

            if (gd.trailPoints.isNotEmpty()) {
                trailPaint.strokeWidth = rPx * 0.35f
                for (j in 0 until gd.trailPoints.size - 1) {
                    val p1 = gd.trailPoints[j]
                    val p2 = gd.trailPoints[j + 1]
                    val alphaRatio = j.toFloat() / gd.trailPoints.size
                    trailPaint.alpha = (gd.alpha * 0.08f * alphaRatio * 255).toInt().coerceIn(0, 255)
                    canvas.drawLine(p1.first + dropletParallaxX, p1.second, p2.first + dropletParallaxX, p2.second, trailPaint)
                }
            }

            // 1. Dark refraction shadow bottom-right
            shadowPaint.alpha = (gd.alpha * 0.28f * 255).toInt().coerceIn(0, 255)
            canvas.drawCircle(drawGdx + 1.2f * density, gd.y + 1.2f * density, rPx, shadowPaint)

            // 2. Translucent droplet body
            dropPaint.reset()
            dropPaint.isAntiAlias = true
            dropPaint.color = Color.WHITE
            dropPaint.alpha = (gd.alpha * 0.12f * 255).toInt().coerceIn(0, 255)
            canvas.drawCircle(drawGdx, gd.y, rPx, dropPaint)

            // 3. White specular caustic glow bottom-right
            causticPaint.alpha = (gd.alpha * 0.18f * 255).toInt().coerceIn(0, 255)
            canvas.drawCircle(drawGdx + rPx * 0.20f, gd.y + rPx * 0.20f, rPx * 0.55f, causticPaint)

            // 4. White specular reflection highlight top-left
            highlightPaint.alpha = (gd.alpha * 0.75f * 255).toInt().coerceIn(0, 255)
            canvas.drawCircle(drawGdx - rPx * 0.32f, gd.y - rPx * 0.32f, rPx * 0.24f, highlightPaint)
        }
    }

    private fun createRainStreak(screenWidth: Float, screenHeight: Float, layer: Int, initialYRandom: Boolean): SilentRainStreak {
        val y = if (initialYRandom) {
            (Math.random() * (screenHeight + 100f)).toFloat() - 50f
        } else {
            -100f - (Math.random() * 150f).toFloat()
        }
        val x = (Math.random() * (screenWidth + 200f)).toFloat() - 100f

        val speed: Float
        val length: Float
        val strokeW: Float
        val alpha: Float

        when (layer) {
            0 -> {
                speed = 220f + (Math.random() * 80f).toFloat()
                length = 15f + (Math.random() * 15f).toFloat()
                strokeW = 0.5f + (Math.random() * 0.4f).toFloat()
                alpha = 0.05f + (Math.random() * 0.07f).toFloat()
            }
            1 -> {
                speed = 450f + (Math.random() * 120f).toFloat()
                length = 30f + (Math.random() * 15f).toFloat()
                strokeW = 0.8f + (Math.random() * 0.4f).toFloat()
                alpha = 0.12f + (Math.random() * 0.08f).toFloat()
            }
            else -> {
                speed = 800f + (Math.random() * 200f).toFloat()
                length = 55f + (Math.random() * 25f).toFloat()
                strokeW = 1.4f + (Math.random() * 0.5f).toFloat()
                alpha = 0.20f + (Math.random() * 0.10f).toFloat()
            }
        }

        val speedMultiplier = 0.85f + (Math.random() * 0.3f).toFloat()

        return SilentRainStreak(
            x = x,
            y = y,
            layer = layer,
            speedY = speed,
            length = length,
            strokeW = strokeW,
            baseAlpha = alpha,
            currentAlpha = alpha,
            speedMultiplier = speedMultiplier
        )
    }

    data class SilentRainStreak(
        var x: Float,
        var y: Float,
        val layer: Int,
        var speedY: Float,
        var length: Float,
        var strokeW: Float,
        var baseAlpha: Float,
        var currentAlpha: Float,
        var speedMultiplier: Float
    )

    data class GlassDroplet(
        var x: Float,
        var y: Float,
        var speedY: Float,
        var radius: Float,
        val maxRadius: Float,
        val trailPoints: MutableList<Pair<Float, Float>> = mutableListOf(),
        var slideDelay: Long = 0L,
        var isMerged: Boolean = false,
        var alpha: Float = 0.5f
    )
}
