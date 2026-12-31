package com.example.effect.legacy

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader

/**
 * Archived v1 "Behind the Glass" live wallpaper implementation.
 *
 * Preserved intact for reference or future restoration. The active effect now uses
 * [com.example.effect.BehindTheGlassRenderer] (haunting v2 revision).
 */
data class LegacyBehindTheGlassSilhouette(
    val id: Int,
    var xRatio: Float,
    var yRatio: Float,
    var depth: Float,
    var targetDepth: Float,
    var scale: Float,
    var alpha: Float,
    var maxAlpha: Float,
    var driftSpeedX: Float,
    var driftDirection: Float,
    var swayPhase: Float,
    var swaySpeed: Float,
    var leftArmProgress: Float = 0f,
    var rightArmProgress: Float = 0f,
    var handReachProgress: Float = 0f,
    var targetHandReach: Float = 0f,
    var armSide: Int = 1, // 0 = left, 1 = right, 2 = both
    var nextActionTime: Long = 0L,
    var state: Int = 0
)

class LegacyBehindTheGlassController {
    private val silhouettes = mutableListOf<LegacyBehindTheGlassSilhouette>()
    private val silhouettePath = Path()
    private val bodyPath = Path()
    private val leftArmPath = Path()
    private val rightArmPath = Path()
    private val contactPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val silhouettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(6, 8, 14)
    }
    private val backlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val fogOverlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(85, 10, 14, 20)
    }
    private val hazePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private var farBlur: BlurMaskFilter? = null
    private var midBlur: BlurMaskFilter? = null
    private var nearBlur: BlurMaskFilter? = null

    fun initialize(density: Float) {
        silhouettes.clear()
        try {
            farBlur = BlurMaskFilter(24f * density, BlurMaskFilter.Blur.NORMAL)
            midBlur = BlurMaskFilter(12f * density, BlurMaskFilter.Blur.NORMAL)
            nearBlur = BlurMaskFilter(5f * density, BlurMaskFilter.Blur.NORMAL)
        } catch (_: Exception) {
        }

        buildSilhouettePath(silhouettePath, density, 0f, 0f)
        val currentTime = System.currentTimeMillis()

        silhouettes.add(
            LegacyBehindTheGlassSilhouette(
                id = 0,
                xRatio = 0.26f,
                yRatio = 0.62f,
                depth = 0.40f,
                targetDepth = 0.40f,
                scale = 0.80f,
                alpha = 0.72f,
                maxAlpha = 0.80f,
                driftSpeedX = 0.004f,
                driftDirection = 1f,
                swayPhase = 0f,
                swaySpeed = 0.35f,
                armSide = 0,
                nextActionTime = currentTime + 3500L,
                state = 1
            )
        )
        silhouettes.add(
            LegacyBehindTheGlassSilhouette(
                id = 1,
                xRatio = 0.74f,
                yRatio = 0.66f,
                depth = 0.52f,
                targetDepth = 0.52f,
                scale = 0.90f,
                alpha = 0.82f,
                maxAlpha = 0.86f,
                driftSpeedX = 0.006f,
                driftDirection = -1f,
                swayPhase = (Math.PI * 0.7).toFloat(),
                swaySpeed = 0.25f,
                armSide = 1,
                nextActionTime = currentTime + 6500L,
                state = 1
            )
        )
        silhouettes.add(
            LegacyBehindTheGlassSilhouette(
                id = 2,
                xRatio = 0.50f,
                yRatio = 0.72f,
                depth = 0.32f,
                targetDepth = 0.92f,
                scale = 1.0f,
                alpha = 0.65f,
                maxAlpha = 0.96f,
                driftSpeedX = 0f,
                driftDirection = 1f,
                swayPhase = (Math.PI * 1.3).toFloat(),
                swaySpeed = 0.20f,
                armSide = 1,
                nextActionTime = currentTime + 2200L,
                state = 0
            )
        )
    }

    fun clear() {
        silhouettes.clear()
        silhouettePath.reset()
        bodyPath.reset()
        leftArmPath.reset()
        rightArmPath.reset()
    }

    private fun buildSilhouettePath(
        targetPath: Path,
        density: Float,
        leftArmProgress: Float,
        rightArmProgress: Float
    ) {
        val pL = leftArmProgress.coerceIn(0f, 1f)
        val pR = rightArmProgress.coerceIn(0f, 1f)
        targetPath.reset()
        targetPath.fillType = Path.FillType.WINDING

        val headTopY = -145f * density
        val headBottomY = -85f * density
        val headRx = 20f * density
        val neckW = 12f * density
        val trapStartY = -80f * density
        val trapEndY = -52f * density
        val waistX = 25f * density
        val waistY = 60f * density
        val hipX = 35f * density
        val torsoBottomY = 140f * density

        bodyPath.reset()
        bodyPath.apply {
            moveTo(0f, headTopY)
            cubicTo(headRx * 0.8f, headTopY, headRx, headTopY + 25f * density, headRx, headTopY + 38f * density)
            cubicTo(headRx, headBottomY - 8f * density, neckW * 1.2f, headBottomY - 2f * density, neckW, headBottomY)
            cubicTo(neckW, trapStartY, headRx * 1.5f, trapEndY - 8f * density, 50f * density, trapEndY)
            cubicTo(65f * density, -44f * density, 72f * density, -35f * density, 72f * density, -20f * density)
            cubicTo(50f * density, 0f, 36f * density, 20f * density, waistX, waistY)
            cubicTo(waistX - 1f * density, 85f * density, hipX - 2f * density, 115f * density, hipX, torsoBottomY)
            lineTo(-hipX, torsoBottomY)
            cubicTo(-hipX + 2f * density, 115f * density, -waistX + 1f * density, 85f * density, -waistX, waistY)
            cubicTo(-36f * density, 20f * density, -50f * density, 0f, -72f * density, -20f * density)
            cubicTo(-72f * density, -35f * density, -65f * density, -44f * density, -50f * density, trapEndY)
            cubicTo(-headRx * 1.5f, trapEndY - 8f * density, -neckW, trapStartY, -neckW, headBottomY)
            cubicTo(-neckW * 1.2f, headBottomY - 2f * density, -headRx, headBottomY - 8f * density, -headRx, headTopY + 38f * density)
            cubicTo(-headRx, headTopY + 25f * density, -headRx * 0.8f, headTopY, 0f, headTopY)
            close()
        }
        targetPath.addPath(bodyPath)

        val lShoulderTipX = (72f - pL * 6f) * density
        val lShoulderTipY = (-35f - pL * 12f) * density
        val lOuterElbowX = (76f + pL * 4f) * density
        val lOuterElbowY = (35f - pL * 75f) * density
        val lOuterWristX = (66f - pL * 18f) * density
        val lOuterWristY = (135f - pL * 255f) * density
        val lInnerWristX = (54f - pL * 20f) * density
        val lInnerWristY = (135f - pL * 255f) * density
        val lInnerElbowX = (58f - pL * 8f) * density
        val lInnerElbowY = (35f - pL * 75f) * density
        val lArmpitX = (36f - pL * 4f) * density
        val lArmpitY = (-10f - pL * 15f) * density

        leftArmPath.reset()
        leftArmPath.apply {
            moveTo(-lShoulderTipX, lShoulderTipY)
            cubicTo(-lShoulderTipX - 4f * density, lShoulderTipY + 15f * density, -lOuterElbowX - 2f * density, lOuterElbowY - 20f * density * (1f - pL * 0.3f), -lOuterElbowX, lOuterElbowY)
            cubicTo(-lOuterElbowX - 2f * density, lOuterElbowY + 30f * density * (1f - pL), -lOuterWristX - 2f * density, lOuterWristY + 25f * density * (1f - pL), -lOuterWristX, lOuterWristY)
            if (pL <= 0.05f) {
                lineTo(-lInnerWristX, lInnerWristY)
            } else {
                val s = pL * density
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
            cubicTo(-lInnerWristX - 2f * density, lInnerWristY + 20f * density * (1f - pL), -lInnerElbowX - 2f * density, lInnerElbowY + 35f * density * (1f - pL), -lInnerElbowX, lInnerElbowY)
            cubicTo(-lInnerElbowX + 4f * density, lInnerElbowY - 15f * density * pL, -lArmpitX - 8f * density, lArmpitY + 20f * density * (1f - pL * 0.5f), -lArmpitX, lArmpitY)
            cubicTo(-lArmpitX, lArmpitY - 10f * density, -lShoulderTipX + 8f * density, lShoulderTipY + 8f * density, -lShoulderTipX, lShoulderTipY)
            close()
        }
        targetPath.addPath(leftArmPath)

        val rShoulderTipX = (72f - pR * 6f) * density
        val rShoulderTipY = (-35f - pR * 12f) * density
        val rOuterElbowX = (76f + pR * 4f) * density
        val rOuterElbowY = (35f - pR * 75f) * density
        val rOuterWristX = (66f - pR * 18f) * density
        val rOuterWristY = (135f - pR * 255f) * density
        val rInnerWristX = (54f - pR * 20f) * density
        val rInnerWristY = (135f - pR * 255f) * density
        val rInnerElbowX = (58f - pR * 8f) * density
        val rInnerElbowY = (35f - pR * 75f) * density
        val rArmpitX = (36f - pR * 4f) * density
        val rArmpitY = (-10f - pR * 15f) * density

        rightArmPath.reset()
        rightArmPath.apply {
            moveTo(rShoulderTipX, rShoulderTipY)
            cubicTo(rShoulderTipX - 8f * density, rShoulderTipY + 8f * density, rArmpitX, rArmpitY - 10f * density, rArmpitX, rArmpitY)
            cubicTo(rArmpitX + 8f * density, rArmpitY + 20f * density * (1f - pR * 0.5f), rInnerElbowX - 4f * density, rInnerElbowY - 15f * density * pR, rInnerElbowX, rInnerElbowY)
            cubicTo(rInnerElbowX - 2f * density, rInnerElbowY + 35f * density * (1f - pR), rInnerWristX - 2f * density, rInnerWristY + 20f * density * (1f - pR), rInnerWristX, rInnerWristY)
            if (pR <= 0.05f) {
                lineTo(rOuterWristX, rOuterWristY)
            } else {
                val s = pR * density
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
            cubicTo(rOuterWristX + 2f * density, rOuterWristY + 25f * density * (1f - pR), rOuterElbowX - 2f * density, rOuterElbowY + 30f * density * (1f - pR), rOuterElbowX, rOuterElbowY)
            cubicTo(rOuterElbowX + 2f * density, rOuterElbowY - 20f * density * (1f - pR * 0.3f), rShoulderTipX + 4f * density, rShoulderTipY + 15f * density, rShoulderTipX, rShoulderTipY)
            close()
        }
        targetPath.addPath(rightArmPath)
    }

    fun update(speedFactor: Float, dt: Float, intensity: Float) {
        val dtSeconds = dt * speedFactor * intensity
        val currentTime = System.currentTimeMillis()
        val isAnyoneInteracting = silhouettes.any { it.state in 2..4 }

        for (s in silhouettes) {
            s.swayPhase += s.swaySpeed * dtSeconds
            when (s.state) {
                0 -> {
                    s.alpha += 0.30f * dtSeconds
                    if (s.id == 2) s.depth = (s.depth + 0.20f * dtSeconds).coerceAtMost(0.92f)
                    if (s.alpha >= s.maxAlpha) {
                        s.alpha = s.maxAlpha
                        s.state = 1
                        val waitDuration = when (s.id) {
                            0 -> (2500..5000).random().toLong()
                            1 -> (3000..6000).random().toLong()
                            else -> (1200..2500).random().toLong()
                        }
                        s.nextActionTime = currentTime + waitDuration
                    }
                }
                1 -> {
                    if (s.id == 1) {
                        s.xRatio += s.driftSpeedX * s.driftDirection * dtSeconds
                        if (s.xRatio < 0.55f) {
                            s.xRatio = 0.55f
                            s.driftDirection = 1f
                        } else if (s.xRatio > 0.86f) {
                            s.xRatio = 0.86f
                            s.driftDirection = -1f
                        }
                    }
                    if (currentTime >= s.nextActionTime) {
                        if (!isAnyoneInteracting) {
                            s.state = 2
                            s.handReachProgress = 0f
                            s.armSide = when (s.id) {
                                0 -> if (Math.random() < 0.65) 0 else 2
                                1 -> if (Math.random() < 0.65) 1 else 2
                                else -> (0..2).random()
                            }
                        } else {
                            if (Math.random() < 0.35 && s.id != 2) s.state = 5
                            else s.nextActionTime = currentTime + 1500L
                        }
                    }
                }
                2 -> {
                    s.handReachProgress += 0.45f * dtSeconds
                    val p = s.handReachProgress.coerceIn(0f, 1f)
                    when (s.armSide) {
                        0 -> { s.leftArmProgress = p; s.rightArmProgress = 0f }
                        1 -> { s.rightArmProgress = p; s.leftArmProgress = 0f }
                        else -> { s.leftArmProgress = p; s.rightArmProgress = p }
                    }
                    if (s.handReachProgress >= 1.0f) {
                        s.handReachProgress = 1.0f
                        s.state = 3
                        val linger = when (s.id) {
                            2 -> (3000..4500).random().toLong()
                            else -> (2000..3800).random().toLong()
                        }
                        s.nextActionTime = currentTime + linger
                    }
                }
                3 -> {
                    s.handReachProgress = 1.0f
                    when (s.armSide) {
                        0 -> { s.leftArmProgress = 1f; s.rightArmProgress = 0f }
                        1 -> { s.rightArmProgress = 1f; s.leftArmProgress = 0f }
                        else -> { s.leftArmProgress = 1f; s.rightArmProgress = 1f }
                    }
                    if (currentTime >= s.nextActionTime) s.state = 4
                }
                4 -> {
                    s.handReachProgress -= 0.50f * dtSeconds
                    val p = s.handReachProgress.coerceIn(0f, 1f)
                    when (s.armSide) {
                        0 -> { s.leftArmProgress = p; s.rightArmProgress = 0f }
                        1 -> { s.rightArmProgress = p; s.leftArmProgress = 0f }
                        else -> { s.leftArmProgress = p; s.rightArmProgress = p }
                    }
                    if (s.handReachProgress <= 0.0f) {
                        s.handReachProgress = 0f
                        s.leftArmProgress = 0f
                        s.rightArmProgress = 0f
                        s.state = 5
                    }
                }
                5 -> {
                    s.alpha -= 0.16f * dtSeconds
                    if (s.alpha <= 0.005f) {
                        s.alpha = 0f
                        s.leftArmProgress = 0f
                        s.rightArmProgress = 0f
                        s.handReachProgress = 0f
                        s.state = 6
                        val hiddenPause = when (s.id) {
                            2 -> (2000..4000).random().toLong()
                            0 -> (3000..6000).random().toLong()
                            else -> (4000..7500).random().toLong()
                        }
                        s.nextActionTime = currentTime + hiddenPause
                    }
                }
                6 -> {
                    s.alpha = 0f
                    if (currentTime >= s.nextActionTime) {
                        when (s.id) {
                            0 -> {
                                s.xRatio = (20..36).random() / 100f
                                s.depth = (32..48).random() / 100f
                            }
                            1 -> {
                                s.xRatio = (64..84).random() / 100f
                                s.depth = (45..60).random() / 100f
                            }
                            2 -> {
                                s.xRatio = (44..56).random() / 100f
                                s.depth = 0.32f
                            }
                        }
                        s.state = 0
                    }
                }
            }
        }
    }

    fun render(canvas: Canvas, density: Float, smoothXOffset: Float) {
        val screenWidth = canvas.width.toFloat()
        val screenHeight = canvas.height.toFloat()

        val lightCx = screenWidth * 0.5f + (smoothXOffset - 0.5f) * -35f * density
        val lightCy = screenHeight * 0.40f
        backlightPaint.shader = RadialGradient(
            lightCx, lightCy, screenWidth * 0.85f,
            intArrayOf(
                Color.argb(65, 36, 52, 71),
                Color.argb(30, 21, 32, 43),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, screenWidth, screenHeight, backlightPaint)
        canvas.drawRect(0f, 0f, screenWidth, screenHeight, fogOverlayPaint)

        for (s in silhouettes) {
            if (s.alpha <= 0.005f) continue
            val parallaxX = (1f - s.depth * 0.7f) * -25f * density * (smoothXOffset - 0.5f)
            val swayX = Math.sin(s.swayPhase.toDouble()).toFloat() * 6f * density * (1f - s.depth * 0.5f)
            val posX = s.xRatio * screenWidth + parallaxX + swayX
            val posY = s.yRatio * screenHeight
            val curScale = s.scale * (0.80f + s.depth * 0.35f)
            val filter = when {
                s.depth < 0.40f -> farBlur
                s.depth < 0.70f -> midBlur
                else -> nearBlur
            }

            canvas.save()
            canvas.translate(posX, posY)
            buildSilhouettePath(silhouettePath, density, s.leftArmProgress, s.rightArmProgress)

            try {
                silhouettePaint.maskFilter = if (s.depth < 0.70f) farBlur else midBlur
            } catch (_: Exception) {
            }
            silhouettePaint.color = Color.BLACK
            silhouettePaint.alpha = (s.alpha * 0.50f * 255).toInt().coerceIn(1, 255)
            canvas.save()
            canvas.scale(curScale * 1.03f, curScale * 1.03f)
            canvas.drawPath(silhouettePath, silhouettePaint)
            canvas.restore()

            try {
                silhouettePaint.maskFilter = filter
            } catch (_: Exception) {
            }
            silhouettePaint.color = Color.BLACK
            silhouettePaint.alpha = (s.alpha * 255).toInt().coerceIn(1, 255)
            canvas.save()
            canvas.scale(curScale, curScale)
            canvas.drawPath(silhouettePath, silhouettePaint)
            canvas.restore()

            if (s.leftArmProgress > 0.05f) {
                val contactAlpha = (s.alpha * s.leftArmProgress * 45).toInt().coerceIn(0, 255)
                if (contactAlpha > 0) {
                    val contactX = -(54f + 15f) * density * curScale
                    val contactY = (135f - 255f * s.leftArmProgress - 35f) * density * curScale
                    val contactRadius = 55f * density * curScale * s.leftArmProgress
                    contactPaint.shader = RadialGradient(
                        contactX, contactY, contactRadius,
                        intArrayOf(
                            Color.argb(contactAlpha, 230, 245, 255),
                            Color.argb(contactAlpha / 2, 180, 210, 235),
                            Color.TRANSPARENT
                        ),
                        floatArrayOf(0f, 0.45f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawCircle(contactX, contactY, contactRadius, contactPaint)
                }
            }
            if (s.rightArmProgress > 0.05f) {
                val contactAlpha = (s.alpha * s.rightArmProgress * 45).toInt().coerceIn(0, 255)
                if (contactAlpha > 0) {
                    val contactX = (54f + 15f) * density * curScale
                    val contactY = (135f - 255f * s.rightArmProgress - 35f) * density * curScale
                    val contactRadius = 55f * density * curScale * s.rightArmProgress
                    contactPaint.shader = RadialGradient(
                        contactX, contactY, contactRadius,
                        intArrayOf(
                            Color.argb(contactAlpha, 230, 245, 255),
                            Color.argb(contactAlpha / 2, 180, 210, 235),
                            Color.TRANSPARENT
                        ),
                        floatArrayOf(0f, 0.45f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawCircle(contactX, contactY, contactRadius, contactPaint)
                }
            }
            canvas.restore()
        }

        hazePaint.alpha = (0.12f * 255).toInt()
        hazePaint.shader = LinearGradient(
            0f, screenHeight * 0.25f, screenWidth, screenHeight * 0.60f,
            intArrayOf(Color.TRANSPARENT, Color.argb(35, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, screenHeight * 0.25f, screenWidth, screenHeight * 0.60f, hazePaint)

        vignettePaint.shader = RadialGradient(
            screenWidth * 0.5f, screenHeight * 0.5f, screenWidth * 0.90f,
            intArrayOf(Color.TRANSPARENT, Color.argb(45, 0, 0, 0), Color.argb(110, 0, 0, 0)),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, screenWidth, screenHeight, vignettePaint)
    }
}
