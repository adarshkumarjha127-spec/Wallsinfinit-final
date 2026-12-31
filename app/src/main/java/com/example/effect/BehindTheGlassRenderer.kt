package com.example.effect

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * "Behind the Glass" renderer — classic 3-figure frosted glass staging adapted from v1
 * with anatomically grounded human silhouettes and realistic downward scratching hand physics.
 */
class BehindTheGlassRenderer(private val previewMode: Boolean = false) {

    private class HumanSilhouette(
        val id: Int,
        var xRatio: Float,
        var shoulderYRatio: Float,
        var depth: Float,
        var targetDepth: Float,
        val baseScale: Float,
        val buildFactor: Float, // subtle body width variance per individual
        var alpha: Float,
        var maxAlpha: Float,
        var driftSpeedX: Float,
        var driftDirection: Float,
        var swayPhase: Float,
        var swaySpeed: Float,
        var breathPhase: Float,
        // Hand/arm state
        var armSide: Int = 1, // 0 = left, 1 = right
        var armRaise: Float = 0f, // 0 = relaxed at side, 1 = on glass
        var handPress: Float = 0f, // 0 = off glass, 1 = pressed flat on glass
        var scratchProgress: Float = 0f, // 0 = top of stroke, 1 = bottom of stroke
        var scratchStartOffsetY: Float = 0f,
        var scratchLength: Float = 0f,
        var scratchDriftX: Float = 0f,
        var scratchCurl: Float = 0f,
        var scratchPassesTotal: Int = 1,
        var scratchPassDone: Int = 0,
        var retractFromScratch: Float = 0f,
        var bodyDrop: Float = 0f,
        var headTilt: Float = 0f,
        var stateTimer: Float = 0f,
        var stateDuration: Float = 2f,
        /**
         * 0 = fading in behind mist
         * 1 = idle standing & subtle breathing/sway
         * 2 = raising arm & placing hand on glass
         * 3 = scratching slowly downward against glass
         * 4 = retracting arm back to side
         * 5 = fading back out into mist
         * 6 = hidden pause before reappearing
         */
        var state: Int = 0,
        var hasLeftTrail: Boolean = false,
        var hasRightTrail: Boolean = false,
        // Last computed fingertip/palm positions (in canvas pixels) for trail emission
        val lastTipX: FloatArray = FloatArray(5),
        val lastTipY: FloatArray = FloatArray(5),
        var lastPalmX: Float = 0f,
        var lastPalmY: Float = 0f,
        var lastHandScale: Float = 1f
    )

    // Pre-allocated scratch trail ring buffer (no per-frame object allocations)
    private val maxTrailPoints = 220
    private val trailX = FloatArray(maxTrailPoints)
    private val trailY = FloatArray(maxTrailPoints)
    private val trailPrevX = FloatArray(maxTrailPoints)
    private val trailPrevY = FloatArray(maxTrailPoints)
    private val trailWidth = FloatArray(maxTrailPoints)
    private val trailAge = FloatArray(maxTrailPoints)
    private val trailMaxAge = FloatArray(maxTrailPoints)
    private val trailAlpha = FloatArray(maxTrailPoints)
    private val trailHasPrev = BooleanArray(maxTrailPoints)
    private var trailWriteIdx = 0
    private val lastEmittedTipX = FloatArray(5)
    private val lastEmittedTipY = FloatArray(5)
    private var prevScratchActive = false
    private var activeScratchOwnerId = -1

    // 3 classic staggered figures
    private val silhouettes = ArrayList<HumanSilhouette>(3)

    // Reusable paths & geometry helpers
    private val bodyPath = Path()
    private val leftArmPath = Path()
    private val rightArmPath = Path()
    private val handPath = Path()
    private val fingerTipLocalX = FloatArray(5)
    private val fingerTipLocalY = FloatArray(5)
    private val fingerBaseX = floatArrayOf(-0.115f, -0.072f, -0.021f, 0.032f, 0.080f)
    private val fingerBaseY = floatArrayOf(-0.075f, -0.185f, -0.198f, -0.185f, -0.162f)
    private val fingerLen = floatArrayOf(0.112f, 0.176f, 0.198f, 0.182f, 0.138f)
    private val fingerWidth = floatArrayOf(0.044f, 0.040f, 0.041f, 0.038f, 0.033f)
    private val fingerRestAngle = floatArrayOf(-0.92f, -0.13f, -0.01f, 0.10f, 0.25f)

    // Reusable paints
    private val backlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val fogOverlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(92, 9, 13, 19)
    }
    private val hazePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val silhouettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(6, 8, 13)
    }
    private val fingerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.rgb(6, 8, 13)
    }
    private val contactPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val frostGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // Cached shaders & transform matrix (rebuilt only when canvas size changes)
    private var cachedWidth = -1f
    private var cachedHeight = -1f
    private val shaderMatrix = Matrix()
    private val backlightShader: RadialGradient = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(
            Color.argb(68, 42, 60, 82),
            Color.argb(34, 22, 34, 46),
            Color.TRANSPARENT
        ),
        floatArrayOf(0f, 0.54f, 1f),
        Shader.TileMode.CLAMP
    )
    private val contactShader: RadialGradient = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(
            Color.argb(215, 225, 240, 255),
            Color.argb(95, 165, 198, 225),
            Color.TRANSPARENT
        ),
        floatArrayOf(0f, 0.45f, 1f),
        Shader.TileMode.CLAMP
    )
    private val fingertipShader: RadialGradient = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(
            Color.argb(190, 220, 236, 250),
            Color.argb(65, 150, 182, 210),
            Color.TRANSPARENT
        ),
        floatArrayOf(0f, 0.5f, 1f),
        Shader.TileMode.CLAMP
    )

    // Blur filters scaled to unit surface size (rebuilt on resize)
    private var farBlur: BlurMaskFilter? = null
    private var midBlur: BlurMaskFilter? = null
    private var nearBlur: BlurMaskFilter? = null
    private var contactBlur: BlurMaskFilter? = null

    private var simTime = 0f
    private var lastIntensity = 1f
    private var rng = Random(System.nanoTime())

    // Reusable IK output holders (avoid Pair/Array allocations)
    private var ikElbowX = 0f
    private var ikElbowY = 0f
    private var ikWristX = 0f
    private var ikWristY = 0f

    init {
        backlightPaint.shader = backlightShader
        contactPaint.shader = contactShader
        initSilhouettes()
    }

    private fun initSilhouettes() {
        silhouettes.clear()
        // Left background figure
        silhouettes.add(
            HumanSilhouette(
                id = 0,
                xRatio = 0.25f,
                shoulderYRatio = 0.59f,
                depth = 0.40f,
                targetDepth = 0.42f,
                baseScale = 0.86f,
                buildFactor = 0.94f,
                alpha = if (previewMode) 0.58f else 0.18f,
                maxAlpha = 0.78f,
                driftSpeedX = 0.004f,
                driftDirection = 1f,
                swayPhase = 0.3f,
                swaySpeed = 0.38f,
                breathPhase = 0f,
                armSide = 0,
                state = 1,
                stateTimer = 0f,
                stateDuration = if (previewMode) 4.2f else randRange(3.2f, 5.5f)
            )
        )
        // Right drifting figure
        silhouettes.add(
            HumanSilhouette(
                id = 1,
                xRatio = 0.75f,
                shoulderYRatio = 0.62f,
                depth = 0.52f,
                targetDepth = 0.54f,
                baseScale = 0.92f,
                buildFactor = 1.04f,
                alpha = if (previewMode) 0.68f else 0.22f,
                maxAlpha = 0.84f,
                driftSpeedX = 0.006f,
                driftDirection = -1f,
                swayPhase = 2.1f,
                swaySpeed = 0.28f,
                breathPhase = 1.7f,
                armSide = 1,
                state = 1,
                stateTimer = 0f,
                stateDuration = if (previewMode) 6.5f else randRange(4.8f, 7.2f)
            )
        )
        // Center primary approach figure
        silhouettes.add(
            HumanSilhouette(
                id = 2,
                xRatio = 0.50f,
                shoulderYRatio = 0.64f,
                depth = if (previewMode) 0.88f else 0.34f,
                targetDepth = 0.92f,
                baseScale = 1.04f,
                buildFactor = 1.00f,
                alpha = if (previewMode) 0.92f else 0.10f,
                maxAlpha = 0.95f,
                driftSpeedX = 0f,
                driftDirection = 1f,
                swayPhase = 4.0f,
                swaySpeed = 0.22f,
                breathPhase = 3.1f,
                armSide = 1,
                armRaise = if (previewMode) 0.55f else 0f,
                handPress = if (previewMode) 0.2f else 0f,
                state = if (previewMode) 2 else 0,
                stateTimer = if (previewMode) 0.9f else 0f,
                stateDuration = if (previewMode) 1.75f else 2.2f
            )
        )
    }

    fun update(dt: Float, speedFactor: Float = 1.0f, intensity: Float = 1.0f) {
        val clampedDt = dt.coerceIn(0f, 0.05f)
        val effSpeed = speedFactor.coerceIn(0.3f, 2.5f)
        val effIntensity = intensity.coerceIn(0.2f, 2.0f)
        lastIntensity = effIntensity
        val dtScaled = clampedDt * effSpeed * (0.7f + 0.3f * effIntensity)
        simTime += dtScaled

        // Age existing frost scratch trails
        for (i in 0 until maxTrailPoints) {
            if (trailMaxAge[i] > 0f) {
                trailAge[i] += clampedDt * (0.85f + 0.15f * effSpeed)
                if (trailAge[i] >= trailMaxAge[i]) {
                    trailMaxAge[i] = 0f
                    trailAlpha[i] = 0f
                }
            }
        }

        val someoneInteracting = silhouettes.any { it.state in 2..4 }
        var interactingNow = someoneInteracting

        for (i in silhouettes.indices) {
            val s = silhouettes[i]
            s.swayPhase += s.swaySpeed * dtScaled
            s.breathPhase += 1.05f * dtScaled
            s.stateTimer += dtScaled

            // Gentle drift for right silhouette when standing/fading
            if (s.id == 1 && (s.state == 0 || s.state == 1)) {
                s.xRatio += s.driftSpeedX * s.driftDirection * dtScaled
                if (s.xRatio < 0.58f) {
                    s.xRatio = 0.58f
                    s.driftDirection = 1f
                } else if (s.xRatio > 0.84f) {
                    s.xRatio = 0.84f
                    s.driftDirection = -1f
                }
            }

            when (s.state) {
                0 -> {
                    // Slow natural fade in behind the frosted pane
                    val rate = if (s.id == 2) 0.28f else 0.22f
                    s.alpha = min(s.maxAlpha, s.alpha + rate * dtScaled)
                    if (s.id == 2) {
                        s.depth = min(s.targetDepth, s.depth + 0.18f * dtScaled)
                    } else {
                        s.depth += (s.targetDepth - s.depth) * min(1f, dtScaled * 0.8f)
                    }
                    s.armRaise = 0f
                    s.handPress = 0f
                    s.scratchProgress = 0f
                    s.bodyDrop += (0f - s.bodyDrop) * min(1f, dtScaled * 3f)
                    s.headTilt += (0f - s.headTilt) * min(1f, dtScaled * 3f)

                    if (s.alpha >= s.maxAlpha - 0.002f) {
                        s.alpha = s.maxAlpha
                        s.state = 1
                        s.stateTimer = 0f
                        s.stateDuration = when (s.id) {
                            2 -> randRange(1.0f, 2.2f)
                            0 -> randRange(2.4f, 4.6f)
                            else -> randRange(2.8f, 5.2f)
                        }
                    }
                }

                1 -> {
                    // Idle presence behind glass
                    s.armRaise = max(0f, s.armRaise - dtScaled * 1.6f)
                    s.handPress = max(0f, s.handPress - dtScaled * 2.4f)
                    s.bodyDrop += (0f - s.bodyDrop) * min(1f, dtScaled * 3f)
                    s.headTilt += (0f - s.headTilt) * min(1f, dtScaled * 3f)

                    if (s.stateTimer >= s.stateDuration) {
                        if (!interactingNow) {
                            interactingNow = true
                            s.state = 2
                            s.stateTimer = 0f
                            s.stateDuration = randRange(1.45f, 2.05f)
                            s.armSide = if (s.id == 0) {
                                if (rng.nextFloat() < 0.72f) 0 else 1
                            } else if (s.id == 1) {
                                if (rng.nextFloat() < 0.72f) 1 else 0
                            } else {
                                if (rng.nextBoolean()) 1 else 0
                            }
                            s.armRaise = 0f
                            s.handPress = 0f
                            s.scratchProgress = 0f
                            s.scratchStartOffsetY = randRange(-0.08f, 0.14f)
                            s.scratchLength = randRange(0.95f, 1.38f)
                            s.scratchDriftX = randRange(-0.06f, 0.06f)
                            s.scratchCurl = 0f
                            s.scratchPassesTotal = 1
                            s.scratchPassDone = 0
                            s.retractFromScratch = 0f
                            prevScratchActive = false
                            activeScratchOwnerId = s.id
                        } else {
                            // Wait or quietly fade back into mist
                            if (s.id != 2 && rng.nextFloat() < 0.35f) {
                                s.state = 5
                                s.stateTimer = 0f
                            } else {
                                s.stateTimer = 0f
                                s.stateDuration = randRange(1.3f, 2.4f)
                            }
                        }
                    }
                }

                2 -> {
                    // Raise arm smoothly & press palm onto glass
                    val t = (s.stateTimer / s.stateDuration).coerceIn(0f, 1f)
                    val eased = easeInOutCubic(t)
                    s.armRaise = eased
                    // Slight pause at top as palm gently meets glass
                    s.handPress = if (t < 0.62f) 0f else smoothstep(0.62f, 0.98f, t)
                    s.scratchProgress = 0f
                    s.scratchCurl = s.handPress * 0.12f
                    val sideSign = if (s.armSide == 0) -1f else 1f
                    s.headTilt = sideSign * 0.04f * eased
                    s.bodyDrop = -0.025f * eased // subtle upward lean reaching high

                    if (s.id == 2 && s.depth < 0.95f) {
                        s.depth = min(0.95f, s.depth + 0.06f * dtScaled)
                    }

                    if (t >= 1f) {
                        s.state = 3
                        s.stateTimer = 0f
                        s.stateDuration = randRange(1.9f, 2.9f)
                        prevScratchActive = false
                        activeScratchOwnerId = s.id
                    }
                }

                3 -> {
                    // Press & scratch downward with realistic stick-slip friction
                    val rawT = (s.stateTimer / s.stateDuration).coerceIn(0f, 1f)
                    // Subtle stick-slip cadence (glass resistance catches and releases slowly)
                    val slipPulse = sin(rawT * PI.toFloat() * 5.0f) * 0.014f +
                        sin(rawT * PI.toFloat() * 11.0f) * 0.005f
                    val easedDown = (easeInOutQuad(rawT) + slipPulse * sin(rawT * PI.toFloat())).coerceIn(0f, 1f)

                    s.armRaise = 1f
                    s.handPress = 1f - smoothstep(0.88f, 1.0f, rawT) * 0.25f
                    s.scratchProgress = easedDown
                    // Fingers gradually curl slightly under downward drag tension
                    val tension = sin(rawT * PI.toFloat()).coerceIn(0f, 1f)
                    s.scratchCurl = 0.22f + 0.42f * tension + sin(rawT * PI.toFloat() * 7f) * 0.05f
                    // Body follows downward pull subtly
                    s.bodyDrop = -0.025f + 0.13f * easedDown
                    val sideSign = if (s.armSide == 0) -1f else 1f
                    s.headTilt = sideSign * (0.04f + 0.035f * easedDown)

                    if (rawT >= 1f) {
                        s.scratchPassDone++
                        prevScratchActive = false
                        s.retractFromScratch = s.scratchProgress
                        s.state = 4
                        s.stateTimer = 0f
                        s.stateDuration = randRange(1.15f, 1.65f)
                    }
                }

                4 -> {
                    // Lift hand off glass & lower arm naturally back to side
                    val t = (s.stateTimer / s.stateDuration).coerceIn(0f, 1f)
                    val eased = easeInOutCubic(t)
                    s.handPress = (1f - t * 2.8f).coerceIn(0f, 1f)
                    s.armRaise = 1f - eased
                    s.scratchCurl = (1f - t * 2.0f).coerceIn(0f, 1f) * 0.22f
                    s.bodyDrop = (0.105f) * (1f - eased)
                    val sideSign = if (s.armSide == 0) -1f else 1f
                    s.headTilt = sideSign * 0.07f * (1f - eased)

                    if (t >= 1f) {
                        s.armRaise = 0f
                        s.handPress = 0f
                        s.scratchProgress = 0f
                        s.scratchCurl = 0f
                        s.bodyDrop = 0f
                        s.headTilt = 0f
                        prevScratchActive = false
                        if (activeScratchOwnerId == s.id) activeScratchOwnerId = -1
                        s.state = 5
                        s.stateTimer = 0f
                        s.stateDuration = randRange(2.4f, 3.6f)
                    }
                }

                5 -> {
                    // Fade slowly back into the mist
                    val fadeRate = if (s.id == 2) 0.19f else 0.16f
                    s.alpha = max(0f, s.alpha - fadeRate * dtScaled)
                    if (s.id == 2) {
                        s.depth = max(0.32f, s.depth - 0.10f * dtScaled)
                    }
                    if (s.alpha <= 0.004f) {
                        s.alpha = 0f
                        s.armRaise = 0f
                        s.handPress = 0f
                        s.scratchProgress = 0f
                        s.bodyDrop = 0f
                        s.headTilt = 0f
                        s.state = 6
                        s.stateTimer = 0f
                        s.stateDuration = when (s.id) {
                            2 -> randRange(2.0f, 3.6f)
                            0 -> randRange(2.8f, 5.2f)
                            else -> randRange(3.4f, 6.0f)
                        }
                    }
                }

                6 -> {
                    // Hidden pause before emerging at a subtly new spot
                    s.alpha = 0f
                    if (s.stateTimer >= s.stateDuration) {
                        when (s.id) {
                            0 -> {
                                s.xRatio = randRange(0.19f, 0.34f)
                                s.targetDepth = randRange(0.34f, 0.50f)
                                s.depth = s.targetDepth
                            }
                            1 -> {
                                s.xRatio = randRange(0.65f, 0.82f)
                                s.targetDepth = randRange(0.45f, 0.62f)
                                s.depth = s.targetDepth
                            }
                            2 -> {
                                s.xRatio = randRange(0.45f, 0.55f)
                                s.depth = 0.32f
                                s.targetDepth = randRange(0.88f, 0.96f)
                            }
                        }
                        s.state = 0
                        s.stateTimer = 0f
                    }
                }
            }
        }
    }

    fun draw(canvas: Canvas, width: Float, height: Float, dragOffset: Float = 0.5f) {
        if (width <= 1f || height <= 1f) return
        ensureSurfaceResources(width, height)

        // Responsive unit scaled by screen height & aspect so silhouettes look natural
        // in both the small Experience preview and full-screen live wallpaper.
        val unit = min(height * 0.145f, width * 0.255f)
        val clampedDrag = dragOffset.coerceIn(0f, 1f)

        // 1. Dim frosted backlight glow behind glass
        val lightCx = width * 0.5f + (clampedDrag - 0.5f) * -width * 0.08f
        val lightCy = height * 0.38f
        val lightR = max(width, height) * 0.68f
        shaderMatrix.reset()
        shaderMatrix.setScale(lightR, lightR)
        shaderMatrix.postTranslate(lightCx, lightCy)
        backlightShader.setLocalMatrix(shaderMatrix)
        canvas.drawRect(0f, 0f, width, height, backlightPaint)

        // Base dim fog tint
        canvas.drawRect(0f, 0f, width, height, fogOverlayPaint)

        // 2. Draw silhouettes back-to-front by depth (farther figures behind closer ones)
        // Only 3 items: manual simple ordering without allocating sorted lists
        var i0 = 0
        var i1 = 1
        var i2 = 2
        if (silhouettes[i0].depth > silhouettes[i1].depth) { val t = i0; i0 = i1; i1 = t }
        if (silhouettes[i1].depth > silhouettes[i2].depth) { val t = i1; i1 = i2; i2 = t }
        if (silhouettes[i0].depth > silhouettes[i1].depth) { val t = i0; i0 = i1; i1 = t }

        drawSilhouette(canvas, silhouettes[i0], width, height, unit, clampedDrag)
        drawSilhouette(canvas, silhouettes[i1], width, height, unit, clampedDrag)
        drawSilhouette(canvas, silhouettes[i2], width, height, unit, clampedDrag)

        // 3. Draw soft frosted scratch trails left behind fingertips on the glass
        drawScratchTrails(canvas, unit)

        // 4. Subtle drifting frosted haze band across the glass
        val hazeShift = sin(simTime * 0.18f) * width * 0.08f
        canvas.save()
        canvas.translate(hazeShift, 0f)
        hazePaint.alpha = (34 + 12 * sin(simTime * 0.25f)).toInt().coerceIn(20, 48)
        canvas.drawRect(-width * 0.2f, height * 0.22f, width * 1.2f, height * 0.64f, hazePaint)
        canvas.restore()

        // 5. Outer frosted vignette
        canvas.drawRect(0f, 0f, width, height, vignettePaint)
    }

    private fun ensureSurfaceResources(width: Float, height: Float) {
        if (width == cachedWidth && height == cachedHeight) return
        cachedWidth = width
        cachedHeight = height

        val ref = min(width, height)
        try {
            farBlur = BlurMaskFilter(max(2f, ref * 0.048f), BlurMaskFilter.Blur.NORMAL)
            midBlur = BlurMaskFilter(max(1.5f, ref * 0.025f), BlurMaskFilter.Blur.NORMAL)
            nearBlur = BlurMaskFilter(max(1f, ref * 0.011f), BlurMaskFilter.Blur.NORMAL)
            contactBlur = BlurMaskFilter(max(0.8f, ref * 0.0055f), BlurMaskFilter.Blur.NORMAL)
        } catch (_: Exception) {
            farBlur = null
            midBlur = null
            nearBlur = null
            contactBlur = null
        }

        hazePaint.shader = LinearGradient(
            0f, height * 0.22f, width, height * 0.64f,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb(46, 210, 226, 240),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )

        vignettePaint.shader = RadialGradient(
            width * 0.5f, height * 0.48f, max(width, height) * 0.72f,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb(48, 0, 0, 0),
                Color.argb(122, 0, 0, 0)
            ),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private fun drawSilhouette(
        canvas: Canvas,
        s: HumanSilhouette,
        width: Float,
        height: Float,
        unit: Float,
        dragOffset: Float
    ) {
        if (s.alpha <= 0.004f) return

        val depthScale = 0.80f + s.depth * 0.34f
        val curScale = s.baseScale * depthScale
        val u = unit * curScale

        val parallaxX = (1f - s.depth * 0.68f) * -(width * 0.06f) * (dragOffset - 0.5f)
        val swayX = sin(s.swayPhase) * (unit * 0.065f) * (1f - s.depth * 0.45f)
        val breathY = sin(s.breathPhase) * (u * 0.018f)
        val posX = s.xRatio * width + parallaxX + swayX
        val posY = s.shoulderYRatio * height + breathY + s.bodyDrop * u

        // Bottom extension in local units so torso is always grounded cleanly past bottom edge
        val bottomExt = max(3.6f, (height - posY) / u + 0.6f)

        val bf = s.buildFactor
        val shoulderHalfX = 0.76f * bf
        val shoulderJointX = 0.63f * bf
        val shoulderJointY = -0.02f

        // Build anatomical human torso + head
        buildHumanBodyPath(bodyPath, bf, bottomExt, s.headTilt)

        // Compute left & right arm IK targets
        val isLeftActive = s.armSide == 0 && s.armRaise > 0.001f
        val isRightActive = s.armSide == 1 && s.armRaise > 0.001f

        val leftHandPress = if (isLeftActive) s.handPress else 0f
        val rightHandPress = if (isRightActive) s.handPress else 0f
        val leftCurl = if (isLeftActive) s.scratchCurl else 0f
        val rightCurl = if (isRightActive) s.scratchCurl else 0f

        buildArmAndHandLocal(
            armSide = -1f,
            shoulderX = -shoulderJointX,
            shoulderY = shoulderJointY,
            raise = if (isLeftActive) s.armRaise else 0f,
            scratchProgress = if (isLeftActive) s.scratchProgress else 0f,
            scratchStartOffsetY = s.scratchStartOffsetY,
            scratchLength = s.scratchLength,
            scratchDriftX = s.scratchDriftX,
            handCurl = leftCurl,
            handPress = leftHandPress,
            swayBreath = sin(s.breathPhase + 0.5f) * 0.012f,
            targetArmPath = leftArmPath,
            drawHandLater = isLeftActive,
            handOutScale = 1f,
            s = s,
            captureActive = isLeftActive,
            worldPosX = posX,
            worldPosY = posY,
            u = u
        )
        val leftWristX = ikWristX
        val leftWristY = ikWristY
        val leftElbowX = ikElbowX
        val leftElbowY = ikElbowY

        buildArmAndHandLocal(
            armSide = 1f,
            shoulderX = shoulderJointX,
            shoulderY = shoulderJointY,
            raise = if (isRightActive) s.armRaise else 0f,
            scratchProgress = if (isRightActive) s.scratchProgress else 0f,
            scratchStartOffsetY = s.scratchStartOffsetY,
            scratchLength = s.scratchLength,
            scratchDriftX = s.scratchDriftX,
            handCurl = rightCurl,
            handPress = rightHandPress,
            swayBreath = sin(s.breathPhase + 0.8f) * 0.012f,
            targetArmPath = rightArmPath,
            drawHandLater = isRightActive,
            handOutScale = 1f,
            s = s,
            captureActive = isRightActive,
            worldPosX = posX,
            worldPosY = posY,
            u = u
        )
        val rightWristX = ikWristX
        val rightWristY = ikWristY
        val rightElbowX = ikElbowX
        val rightElbowY = ikElbowY

        val baseFilter = when {
            s.depth < 0.44f -> farBlur
            s.depth < 0.72f -> midBlur
            else -> nearBlur
        }
        val outerFilter = if (s.depth < 0.70f) farBlur else midBlur
        val bodyAlpha = (s.alpha * (0.86f + 0.14f * lastIntensity.coerceAtMost(1.2f))).coerceIn(0f, 1f)

        canvas.save()
        canvas.translate(posX, posY)

        // Outer soft misty penumbra (ensures soft feathered silhouette even where BlurMaskFilter is ignored)
        silhouettePaint.maskFilter = outerFilter
        silhouettePaint.color = Color.rgb(4, 6, 11)
        silhouettePaint.alpha = (bodyAlpha * 0.28f * 255).toInt().coerceIn(1, 255)
        canvas.save()
        canvas.scale(u * 1.07f, u * 1.07f)
        canvas.drawPath(bodyPath, silhouettePaint)
        canvas.drawPath(leftArmPath, silhouettePaint)
        canvas.drawPath(rightArmPath, silhouettePaint)
        canvas.restore()

        // Mid diffusion pass
        silhouettePaint.maskFilter = baseFilter
        silhouettePaint.alpha = (bodyAlpha * 0.48f * 255).toInt().coerceIn(1, 255)
        canvas.save()
        canvas.scale(u * 1.03f, u * 1.03f)
        canvas.drawPath(bodyPath, silhouettePaint)
        canvas.drawPath(leftArmPath, silhouettePaint)
        canvas.drawPath(rightArmPath, silhouettePaint)
        canvas.restore()

        // Core dark human silhouette
        silhouettePaint.maskFilter = baseFilter
        silhouettePaint.alpha = (bodyAlpha * 0.90f * 255).toInt().coerceIn(1, 255)
        canvas.save()
        canvas.scale(u, u)
        canvas.drawPath(bodyPath, silhouettePaint)
        if (!isLeftActive) {
            canvas.drawPath(leftArmPath, silhouettePaint)
            drawHumanHand(canvas, -1f, leftWristX, leftWristY, leftElbowX, leftElbowY, 0f, 0.10f, 0f, false, u)
        }
        if (!isRightActive) {
            canvas.drawPath(rightArmPath, silhouettePaint)
            drawHumanHand(canvas, 1f, rightWristX, rightWristY, rightElbowX, rightElbowY, 0f, 0.10f, 0f, false, u)
        }
        canvas.restore()

        // Active reaching/scratching arm & hand appear slightly sharper as they come right against the glass
        if (isLeftActive || isRightActive) {
            val activePress = if (isLeftActive) leftHandPress else rightHandPress
            val activeRaise = s.armRaise
            val activeSide = if (isLeftActive) -1f else 1f
            val aWx = if (isLeftActive) leftWristX else rightWristX
            val aWy = if (isLeftActive) leftWristY else rightWristY
            val aEx = if (isLeftActive) leftElbowX else rightElbowX
            val aEy = if (isLeftActive) leftElbowY else rightElbowY
            val aCurl = if (isLeftActive) leftCurl else rightCurl
            val aArmPath = if (isLeftActive) leftArmPath else rightArmPath

            // Cold condensation halo behind palm when hand nears/presses the glass
            if (activeRaise > 0.25f) {
                val glowStrength = smoothstep(0.25f, 0.95f, activeRaise) * (0.45f + 0.55f * activePress)
                val palmLocalX = s.lastPalmX / u - posX / u
                val palmLocalY = s.lastPalmY / u - posY / u
                val glowPxX = palmLocalX * u
                val glowPxY = palmLocalY * u
                val glowRadius = u * (0.42f + 0.26f * activePress)
                val glowAlpha = (bodyAlpha * glowStrength * 74f).toInt().coerceIn(0, 255)
                if (glowAlpha > 1) {
                    contactPaint.shader = contactShader
                    contactPaint.alpha = glowAlpha
                    shaderMatrix.reset()
                    shaderMatrix.setScale(glowRadius, glowRadius)
                    shaderMatrix.postTranslate(glowPxX, glowPxY)
                    contactShader.setLocalMatrix(shaderMatrix)
                    canvas.drawCircle(glowPxX, glowPxY, glowRadius, contactPaint)
                }
            }

            // Active arm (blends smoothly from misty depth filter to sharper contact filter)
            val sharpFilter = if (activePress > 0.45f) contactBlur else nearBlur
            silhouettePaint.maskFilter = sharpFilter
            silhouettePaint.alpha = (bodyAlpha * (0.86f + 0.14f * activePress) * 255).toInt().coerceIn(1, 255)
            canvas.save()
            canvas.scale(u, u)
            canvas.drawPath(aArmPath, silhouettePaint)

            // Draw realistic human hand on the glass (slightly larger as it nears pane)
            val handScale = 1f + 0.08f * activePress
            drawHumanHand(
                canvas = canvas,
                armSide = activeSide,
                wx = aWx,
                wy = aWy,
                ex = aEx,
                ey = aEy,
                handPress = activePress,
                handCurl = aCurl,
                scratchProgress = s.scratchProgress,
                recordTips = true,
                unit = u,
                handScale = handScale,
                shoulderX = activeSide * shoulderHalfX * 0.85f
            )
            canvas.restore()

            // Convert recorded fingertip local positions to canvas coordinates & emit scratch trails
            for (f in 0 until 5) {
                s.lastTipX[f] = posX + fingerTipLocalX[f] * u
                s.lastTipY[f] = posY + fingerTipLocalY[f] * u
            }

            // Bright faint fingertip pressure points directly on the frosted glass
            if (activePress > 0.15f) {
                val tipHaloAlpha = (bodyAlpha * activePress * 92f).toInt().coerceIn(0, 255)
                if (tipHaloAlpha > 1) {
                    contactPaint.shader = fingertipShader
                    contactPaint.alpha = tipHaloAlpha
                    for (f in 0 until 5) {
                        val tx = fingerTipLocalX[f] * u
                        val ty = fingerTipLocalY[f] * u
                        val tr = u * (0.068f + (if (f == 2) 0.015f else 0f)) * (0.75f + 0.35f * activePress)
                        shaderMatrix.reset()
                        shaderMatrix.setScale(tr, tr)
                        shaderMatrix.postTranslate(tx, ty)
                        fingertipShader.setLocalMatrix(shaderMatrix)
                        canvas.drawCircle(tx, ty, tr, contactPaint)
                    }
                    contactPaint.shader = contactShader
                }
            }

            if (s.state == 3 && activeScratchOwnerId == s.id) {
                emitScratchTrailPoints(s, u, bodyAlpha)
            }
        }

        // Reset mask filter cleanly
        silhouettePaint.maskFilter = null
        canvas.restore()
    }

    /**
     * Anatomically proportioned human head, neck, sloped trapezius, rounded deltoids,
     * subtle ribcage/waist taper, natural hips, extending past the bottom of the screen.
     */
    private fun buildHumanBodyPath(path: Path, bf: Float, bottomExt: Float, headTilt: Float) {
        path.reset()
        path.fillType = Path.FillType.WINDING

        val headCx = sin(headTilt) * 0.16f
        val headCy = -0.78f + (1f - cos(headTilt)) * 0.08f
        val headRx = 0.255f * (0.96f + 0.04f * bf)
        val headTopY = headCy - 0.355f
        val jawY = headCy + 0.32f
        val neckW = 0.165f * bf
        val neckBottomY = -0.255f
        val shOuterX = 0.775f * bf
        val shTopY = -0.10f
        val chestX = 0.56f * bf
        val waistX = 0.455f * bf
        val waistY = 1.24f
        val hipX = 0.545f * bf
        val hipY = 1.98f

        // Right half (top of head → down to bottom right)
        path.moveTo(headCx, headTopY)
        // Cranium to temple/cheek
        path.cubicTo(
            headCx + headRx * 0.72f, headTopY,
            headCx + headRx * 1.04f, headCy - 0.18f,
            headCx + headRx, headCy + 0.01f
        )
        // Cheek to jaw
        path.cubicTo(
            headCx + headRx * 0.96f, headCy + 0.16f,
            headCx + neckW * 1.18f, jawY - 0.03f,
            headCx * 0.45f + neckW, jawY
        )
        // Smooth neck
        path.cubicTo(
            neckW * 0.94f, jawY + 0.07f,
            neckW * 1.08f, neckBottomY - 0.06f,
            neckW * 1.38f, neckBottomY
        )
        // Natural trapezius slope into rounded shoulder cap
        path.cubicTo(
            0.38f * bf, -0.20f,
            0.60f * bf, -0.165f,
            shOuterX, shTopY
        )
        // Deltoid curve rounding softly toward armpit
        path.cubicTo(
            shOuterX + 0.06f * bf, 0.06f,
            0.70f * bf, 0.25f,
            chestX, 0.44f
        )
        // Subtle ribcage down to waist
        path.cubicTo(
            0.50f * bf, 0.72f,
            waistX * 1.01f, 0.98f,
            waistX, waistY
        )
        // Gentle hip flare
        path.cubicTo(
            waistX + 0.02f, 1.50f,
            hipX, 1.72f,
            hipX, hipY
        )
        // Grounded lower body past bottom edge of screen
        path.lineTo(hipX * 1.02f, bottomExt)
        path.lineTo(-hipX * 1.02f, bottomExt)

        // Left half mirrored back up to top of head
        path.lineTo(-hipX, hipY)
        path.cubicTo(
            -hipX, 1.72f,
            -waistX - 0.02f, 1.50f,
            -waistX, waistY
        )
        path.cubicTo(
            -waistX * 1.01f, 0.98f,
            -0.50f * bf, 0.72f,
            -chestX, 0.44f
        )
        path.cubicTo(
            -0.70f * bf, 0.25f,
            -shOuterX - 0.06f * bf, 0.06f,
            -shOuterX, shTopY
        )
        path.cubicTo(
            -0.60f * bf, -0.165f,
            -0.38f * bf, -0.20f,
            -neckW * 1.38f, neckBottomY
        )
        path.cubicTo(
            -neckW * 1.08f, neckBottomY - 0.06f,
            -neckW * 0.94f, jawY + 0.07f,
            headCx * 0.45f - neckW, jawY
        )
        path.cubicTo(
            headCx - neckW * 1.18f, jawY - 0.03f,
            headCx - headRx * 0.96f, headCy + 0.16f,
            headCx - headRx, headCy + 0.01f
        )
        path.cubicTo(
            headCx - headRx * 1.04f, headCy - 0.18f,
            headCx - headRx * 0.72f, headTopY,
            headCx, headTopY
        )
        path.close()
    }

    /**
     * Solves 2-bone analytical IK from shoulder to wrist target so the elbow bends naturally
     * outward and downward like a real human raising their arm to press & scratch glass.
     */
    private fun buildArmAndHandLocal(
        armSide: Float,
        shoulderX: Float,
        shoulderY: Float,
        raise: Float,
        scratchProgress: Float,
        scratchStartOffsetY: Float,
        scratchLength: Float,
        scratchDriftX: Float,
        handCurl: Float,
        handPress: Float,
        swayBreath: Float,
        targetArmPath: Path,
        drawHandLater: Boolean,
        handOutScale: Float,
        s: HumanSilhouette,
        captureActive: Boolean,
        worldPosX: Float,
        worldPosY: Float,
        u: Float
    ) {
        val upperLen = 1.06f
        val forearmLen = 0.98f

        // Resting relaxed wrist beside hip/thigh
        val restWx = armSide * (0.64f * s.buildFactor + 0.02f) + swayBreath * armSide
        val restWy = 1.84f

        // High glass contact wrist target (upper chest/eye level, slightly inward in front of body)
        val highWx = armSide * (0.36f * s.buildFactor + scratchDriftX * 0.4f)
        val highWy = -0.34f + scratchStartOffsetY

        // Bottom of downward scratch stroke (chest/mid-torso height)
        val lowWx = armSide * (0.38f * s.buildFactor + scratchDriftX) + sin(scratchProgress * PI.toFloat() * 3f) * 0.018f * armSide
        val lowWy = highWy + scratchLength

        val targetWx: Float
        val targetWy: Float
        if (s.state == 4 && captureActive) {
            // Smooth arc from bottom of scratch back down to relaxed side
            val fromWx = lerp(highWx, lowWx, s.retractFromScratch)
            val fromWy = lerp(highWy, lowWy, s.retractFromScratch)
            val t = raise // 1 -> 0
            val outArc = sin(t * PI.toFloat()) * 0.24f * armSide
            targetWx = lerp(restWx, fromWx, t) + outArc
            targetWy = lerp(restWy, fromWy, t)
        } else if (scratchProgress > 0f && captureActive) {
            targetWx = lerp(highWx, lowWx, scratchProgress)
            targetWy = lerp(highWy, lowWy, scratchProgress)
        } else {
            // Natural curved swing outward/forward while lifting hand up to glass
            val outArc = sin(raise * PI.toFloat()) * 0.26f * armSide
            targetWx = lerp(restWx, highWx, raise) + outArc
            targetWy = lerp(restWy, highWy, raise)
        }

        // Solve 2-bone IK (elbow bows outward and naturally downward when hand is in front)
        val dx = targetWx - shoulderX
        val dy = targetWy - shoulderY
        val distRaw = sqrt(dx * dx + dy * dy).coerceAtLeast(0.001f)
        val maxReach = (upperLen + forearmLen) * 0.965f
        val minReach = 0.28f
        val dist = distRaw.coerceIn(minReach, maxReach)

        val wx = shoulderX + (dx / distRaw) * dist
        val wy = shoulderY + (dy / distRaw) * dist

        val cosA = ((upperLen * upperLen + dist * dist - forearmLen * forearmLen) / (2f * upperLen * dist))
            .coerceIn(-1f, 1f)
        val sinA = sqrt((1f - cosA * cosA).coerceAtLeast(0f))

        val dirX = (wx - shoulderX) / dist
        val dirY = (wy - shoulderY) / dist
        // Choose outward-and-downward elbow bend so human forearm comes up naturally
        val perp1X = -dirY
        val perp1Y = dirX
        val perp2X = dirY
        val perp2Y = -dirX
        val score1 = perp1X * armSide + perp1Y * 0.55f
        val score2 = perp2X * armSide + perp2Y * 0.55f
        val bx = if (score1 >= score2) perp1X else perp2X
        val by = if (score1 >= score2) perp1Y else perp2Y

        val ex = shoulderX + dirX * (upperLen * cosA) + bx * (upperLen * sinA)
        val ey = shoulderY + dirY * (upperLen * cosA) + by * (upperLen * sinA)

        ikElbowX = ex
        ikElbowY = ey
        ikWristX = wx
        ikWristY = wy

        if (captureActive) {
            // Save palm center world coordinate (used for condensation glow)
            val palmCenterLocalX = wx
            val palmCenterLocalY = wy - 0.14f * raise + 0.08f * (1f - raise)
            s.lastPalmX = worldPosX + palmCenterLocalX * u
            s.lastPalmY = worldPosY + palmCenterLocalY * u
            s.lastHandScale = handOutScale
        }

        // Build smooth flesh-like arm polygon around shoulder -> elbow -> wrist
        val uLen = sqrt((ex - shoulderX) * (ex - shoulderX) + (ey - shoulderY) * (ey - shoulderY)).coerceAtLeast(0.001f)
        val uDx = (ex - shoulderX) / uLen
        val uDy = (ey - shoulderY) / uLen
        val uNx = -uDy
        val uNy = uDx

        val fLen = sqrt((wx - ex) * (wx - ex) + (wy - ey) * (wy - ey)).coerceAtLeast(0.001f)
        val fDx = (wx - ex) / fLen
        val fDy = (wy - ey) / fLen
        val fNx = -fDy
        val fNy = fDx

        // Ensure normals consistently point outward (same side as armSide at rest)
        var bNx = uNx + fNx
        var bNy = uNy + fNy
        val bLen = sqrt(bNx * bNx + bNy * bNy)
        if (bLen > 0.001f) {
            bNx /= bLen
            bNy /= bLen
        } else {
            bNx = uNx
            bNy = uNy
        }

        // Anatomical widths (half-widths)
        val wShoulder = 0.21f * s.buildFactor
        val wMidUpper = 0.17f * s.buildFactor
        val wElbow = 0.14f * s.buildFactor
        val wForearm = 0.132f * s.buildFactor
        val wWrist = 0.092f

        val uMidX = (shoulderX + ex) * 0.5f
        val uMidY = (shoulderY + ey) * 0.5f
        val fMidX = ex + (wx - ex) * 0.38f
        val fMidY = ey + (wy - ey) * 0.38f

        targetArmPath.reset()
        targetArmPath.fillType = Path.FillType.WINDING
        // Rounded shoulder start inset inside torso silhouette
        targetArmPath.moveTo(shoulderX + uNx * wShoulder, shoulderY + uNy * wShoulder)
        targetArmPath.quadTo(
            uMidX + uNx * wMidUpper, uMidY + uNy * wMidUpper,
            ex + bNx * wElbow, ey + bNy * wElbow
        )
        targetArmPath.quadTo(
            fMidX + fNx * wForearm, fMidY + fNy * wForearm,
            wx + fNx * wWrist, wy + fNy * wWrist
        )
        targetArmPath.lineTo(wx - fNx * wWrist, wy - fNy * wWrist)
        targetArmPath.quadTo(
            fMidX - fNx * wForearm, fMidY - fNy * wForearm,
            ex - bNx * wElbow, ey - bNy * wElbow
        )
        targetArmPath.quadTo(
            uMidX - uNx * wMidUpper, uMidY - uNy * wMidUpper,
            shoulderX - uNx * wShoulder, shoulderY - uNy * wShoulder
        )
        targetArmPath.quadTo(
            shoulderX - uDx * wShoulder * 0.9f, shoulderY - uDy * wShoulder * 0.9f,
            shoulderX + uNx * wShoulder, shoulderY + uNy * wShoulder
        )
        targetArmPath.close()

        // Suppress unused param warnings cleanly via readable behavior
        if (!drawHandLater && handPress < 0f && handCurl < 0f) return
    }

    /**
     * Draws a naturally proportioned human hand attached directly to the wrist `(wx, wy)`.
     * Fingers softly curl/foreshorten when dragging downward against the glass.
     */
    private fun drawHumanHand(
        canvas: Canvas,
        armSide: Float,
        wx: Float,
        wy: Float,
        ex: Float,
        ey: Float,
        handPress: Float,
        handCurl: Float,
        scratchProgress: Float,
        recordTips: Boolean,
        unit: Float,
        handScale: Float = 1f,
        shoulderX: Float = armSide * 0.6f
    ) {
        // Compute natural wrist angle:
        // At rest -> points down along forearm; on glass -> points mostly upright with subtle anatomical tilt
        val forearmAngle = atan2(wy - ey, wx - ex) + PI.toFloat() * 0.5f
        val glassAngle = armSide * (0.10f - 0.14f * scratchProgress)
        val angleBlend = smoothstep(0.0f, 0.85f, if (recordTips) 0.55f + 0.45f * handPress else 0f)
        // Shortest-angle interpolation
        var deltaA = glassAngle - forearmAngle
        while (deltaA > PI.toFloat()) deltaA -= 2f * PI.toFloat()
        while (deltaA < -PI.toFloat()) deltaA += 2f * PI.toFloat()
        val handAngle = forearmAngle + deltaA * angleBlend

        val cosH = cos(handAngle)
        val sinH = sin(handAngle)
        // Mirror horizontally for left vs right hand so thumb always sits medially (toward center/body)
        val mirrorX = if (armSide < 0f) -1f else 1f
        val sx = mirrorX * handScale
        val sy = handScale

        // Slight flattening/spread of palm when pressed gently against the glass
        val spread = 1f + 0.12f * handPress
        val curlForeshorten = (1f - 0.28f * handCurl).coerceIn(0.65f, 1.0f)

        // Build anatomical palm outline in local hand coordinates (wrist at 0,0, fingers pointing -Y)
        handPath.reset()
        handPath.fillType = Path.FillType.WINDING
        handPath.moveTo(-0.088f, 0.01f)
        // Thumb-side heel (thenar eminence)
        handPath.cubicTo(-0.128f, -0.025f, -0.142f, -0.095f, -0.118f, -0.165f)
        // Knuckle ridge across palm
        handPath.cubicTo(-0.085f, -0.205f, 0.048f, -0.210f, 0.102f, -0.168f)
        // Pinky side back to wrist
        handPath.cubicTo(0.118f, -0.115f, 0.108f, -0.045f, 0.084f, 0.01f)
        handPath.close()

        canvas.save()
        canvas.translate(wx, wy)
        canvas.rotate(handAngle * (180f / PI.toFloat()))
        canvas.scale(sx, sy)
        canvas.drawPath(handPath, silhouettePaint)

        // Rounded natural fingers (no spiky monster claws)
        fingerStrokePaint.maskFilter = silhouettePaint.maskFilter
        fingerStrokePaint.color = silhouettePaint.color
        fingerStrokePaint.alpha = silhouettePaint.alpha

        for (f in 0 until 5) {
            val bx = fingerBaseX[f] * (if (f == 0) 1f else spread)
            val by = fingerBaseY[f]
            val baseAngle = fingerRestAngle[f] * (if (f == 0) 0.92f else 0.72f + 0.45f * handPress)
            val len = fingerLen[f] * (if (f == 0) (1f - 0.12f * handCurl) else curlForeshorten)
            // Subtle organic curl drift as hand drags downward
            val curlWave = sin(scratchProgress * PI.toFloat() * 4f + f * 0.65f) * 0.03f * handPress
            val fAng = baseAngle + curlWave

            val midX = bx + sin(fAng) * len * 0.54f
            val midY = by - cos(fAng) * len * 0.54f
            val tipX = bx + sin(fAng * 0.92f) * len
            val tipY = by - cos(fAng * 0.92f) * len

            // Softly draw finger segments with round caps (proximal + distal slightly tapered)
            fingerStrokePaint.strokeWidth = fingerWidth[f] * 1.05f
            canvas.drawLine(bx, by, midX, midY, fingerStrokePaint)
            fingerStrokePaint.strokeWidth = fingerWidth[f] * 0.86f
            canvas.drawLine(midX, midY, tipX, tipY, fingerStrokePaint)

            if (recordTips) {
                // Transform fingertip back to silhouette-local coordinates for trail & glow matching
                val lx = tipX * sx
                val ly = tipY * sy
                fingerTipLocalX[f] = wx + (lx * cosH - ly * sinH)
                fingerTipLocalY[f] = wy + (lx * sinH + ly * cosH)
            }
        }
        canvas.restore()

        // Suppress unused parameter lint cleanly
        if (unit < 0f && shoulderX == 0f) return
    }

    private fun emitScratchTrailPoints(s: HumanSilhouette, unit: Float, bodyAlpha: Float) {
        for (f in 0 until 5) {
            // Thumb leaves softer shorter smudge, fingers leave subtle crisp parallel frost streaks
            val tx = s.lastTipX[f]
            val ty = s.lastTipY[f]
            if (prevScratchActive) {
                val px = lastEmittedTipX[f]
                val py = lastEmittedTipY[f]
                val dx = tx - px
                val dy = ty - py
                val stepDist = sqrt(dx * dx + dy * dy)
                // Only record segments while hand is genuinely dragging downward
                if (stepDist >= unit * 0.012f && dy > -unit * 0.004f) {
                    val idx = trailWriteIdx
                    trailPrevX[idx] = px
                    trailPrevY[idx] = py
                    trailX[idx] = tx
                    trailY[idx] = ty
                    trailHasPrev[idx] = true
                    val baseW = unit * (if (f == 0) 0.022f else 0.016f)
                    trailWidth[idx] = baseW * randRange(0.85f, 1.25f)
                    trailAge[idx] = 0f
                    trailMaxAge[idx] = randRange(3.6f, 5.4f)
                    // Slight natural flicker in condensation opacity due to stick-slip pressure
                    val pressure = 0.65f + 0.35f * sin(s.scratchProgress * PI.toFloat()).coerceIn(0f, 1f)
                    trailAlpha[idx] = (if (f == 0) 0.42f else 0.68f) * pressure * bodyAlpha * (0.75f + 0.25f * lastIntensity.coerceAtMost(1.2f))
                    trailWriteIdx = (trailWriteIdx + 1) % maxTrailPoints
                    lastEmittedTipX[f] = tx
                    lastEmittedTipY[f] = ty
                }
            } else {
                lastEmittedTipX[f] = tx
                lastEmittedTipY[f] = ty
            }
        }
        prevScratchActive = true
    }

    private fun drawScratchTrails(canvas: Canvas, unit: Float) {
        val softWBoost = unit * 0.018f
        for (i in 0 until maxTrailPoints) {
            val maxA = trailMaxAge[i]
            if (maxA <= 0f || !trailHasPrev[i]) continue
            val life = (1f - trailAge[i] / maxA).coerceIn(0f, 1f)
            // Soft cubic fade out so scratches gently dissolve back into the fog
            val fade = life * life * (1.4f - 0.4f * life)
            val a = (trailAlpha[i] * fade * 88f).toInt().coerceIn(0, 255)
            if (a <= 1) continue

            val px = trailPrevX[i]
            val py = trailPrevY[i]
            val x = trailX[i]
            val y = trailY[i]

            // Subtle outer frosted mist halo around scratch
            frostGlowPaint.color = Color.argb((a * 0.42f).toInt(), 190, 215, 236)
            frostGlowPaint.strokeWidth = trailWidth[i] * 2.2f + softWBoost
            canvas.drawLine(px, py, x, y, frostGlowPaint)

            // Inner cool wiped/scratched line in the condensation
            trailPaint.color = Color.argb(a, 224, 238, 250)
            trailPaint.strokeWidth = trailWidth[i]
            canvas.drawLine(px, py, x, y, trailPaint)
        }
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun easeInOutCubic(t: Float): Float =
        if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).let { it * it * it } / 2f

    private fun easeInOutQuad(t: Float): Float =
        if (t < 0.5f) 2f * t * t else 1f - (-2f * t + 2f).let { it * it } / 2f

    private fun randRange(minVal: Float, maxVal: Float): Float =
        minVal + rng.nextFloat() * (maxVal - minVal)
}
