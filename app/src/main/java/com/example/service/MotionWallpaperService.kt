package com.example.service

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.BatteryManager
import android.os.Bundle
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import com.example.data.AppSettings
import com.example.data.Wallpaper
import com.example.data.WallpaperDatabase
import com.example.data.WallpaperRepository
import com.example.effect.BehindTheGlassRenderer
import com.example.effect.SilentRainRenderer
import com.example.widget.ClockWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

import com.example.ui.components.WallpaperBitmapCache
import com.example.ui.components.decodeScaledBitmapForDisplay
import java.util.concurrent.atomic.AtomicInteger

class MotionWallpaperService : WallpaperService() {

    companion object {
        private val activeEngineCount = AtomicInteger(0)

        @Volatile
        var isEngineBound: Boolean = false
            private set

        @Volatile
        var lastFrameDrawMs: Float = -1f
            private set
    }

    private val database by lazy { WallpaperDatabase.getDatabase(this) }
    private val repository by lazy { WallpaperRepository(database.wallpaperDao()) }

    override fun onCreateEngine(): Engine {
        return MotionEngine()
    }

    inner class MotionEngine : Engine() {
        private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        
        // Pre-allocated Paint, Matrix, and Rect objects to completely eliminate GC stutter/creakiness
        private val frostPaint = Paint().apply {
            color = android.graphics.Color.argb(85, 10, 14, 22) // cinematic frosted overlay
            style = Paint.Style.FILL
        }
        private val sakuraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val sakuraShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = android.graphics.Color.BLACK
        }
        private val localMatrix = android.graphics.Matrix()
        private val srcRect = Rect()
        private val dstRect = RectF()

        // Reusable effect transformation objects to avoid allocations in draw loop
        private val sakuraDrawMatrix = android.graphics.Matrix()
        private val sakuraTransformedPath = android.graphics.Path()
        private val autumnDrawMatrix = android.graphics.Matrix()
        private val autumnTransformedPath = android.graphics.Path()
        private val brightnessColorMatrix = android.graphics.ColorMatrix()
        private val colorMatrixArray = FloatArray(20)
        private var lastAppliedBrightness = Float.NaN

        private var currentBitmap: Bitmap? = null
        private var currentWallpaper: Wallpaper? = null
        private var currentSettings: AppSettings? = null

        private var xOffset = 0.5f
        private var yOffset = 0.5f
        private var smoothXOffset = 0.5f
        private var smoothYOffset = 0.5f
        private var targetXOffset = 0.5f
        private var targetYOffset = 0.5f

        // Smooth responsive zoom transitions (Type 2 animation)
        private var smoothZoom = 1.0f
        private var targetZoom = 1.0f
        private var isEntranceTransitionActive = false
        private var entranceTransitionTime = 0f
        private val ENTRANCE_START_ZOOM = 1.20f
        private var lastCycleTime = 0L

        private var animTime = 0.0f
        private var lastBatteryPercent = 100
        private var isBatteryLow = false
        private var isVisible = false
        private var isKeyguardLocked = false

        // Frame timing & direct Choreographer callback for zero-overhead VSYNC sync
        private var lastFrameTimeNanos = 0L
        private var lastDrawnFrameNanos = 0L
        private var isFrameCallbackScheduled = false
        private val frameCallback = object : android.view.Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                isFrameCallbackScheduled = false
                if (!isVisible) return

                val targetFps = (currentSettings?.targetFps ?: 60).coerceIn(15, 120)
                val minFrameIntervalNanos = 1_000_000_000L / targetFps
                // Allow slight VSYNC jitter (1.5ms) so e.g. 59.9Hz displays don't halve a 60 FPS cap
                val jitterToleranceNanos = 1_500_000L
                val shouldDraw = lastDrawnFrameNanos == 0L ||
                    (frameTimeNanos - lastDrawnFrameNanos) >= (minFrameIntervalNanos - jitterToleranceNanos)

                if (shouldDraw) {
                    lastDrawnFrameNanos = frameTimeNanos
                    drawFrame(frameTimeNanos)
                }

                if (isVisible && isAnimationActive()) {
                    scheduleNextFrame()
                }
            }
        }

        private var loadingJob: Job? = null

        private var rainShader: android.graphics.BitmapShader? = null
        
        // Sakura variables
        private val sakuraPetals = mutableListOf<SakuraPetal>()
        private val sakuraPaths = mutableListOf<android.graphics.Path>()
        private var targetWindX = 0.2f
        private var currentWindX = 0.2f
        private var lastWindShiftTime = 0L
        private val sakuraColors = listOf(
            android.graphics.Color.rgb(255, 218, 230), // pale pink
            android.graphics.Color.rgb(255, 245, 247), // soft white
            android.graphics.Color.rgb(255, 182, 193)  // light blush
        )

        // Autumn Waltz variables
        private val autumnLeaves = mutableListOf<AutumnLeaf>()
        private val autumnPaths = mutableListOf<android.graphics.Path>()
        private val autumnPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
        private val autumnShadowPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
            color = android.graphics.Color.BLACK
        }

        // Behind the Glass (classic silhouette modified with realistic human proportions & downward scratch)
        private val behindTheGlassRenderer = BehindTheGlassRenderer(previewMode = false)
        private val silentRainRenderer = SilentRainRenderer()

        private val batterySaverBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(175, 239, 83, 80)
            style = Paint.Style.FILL
        }
        private val batterySaverTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 34f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }

        private fun updateBatteryLowState(): Boolean {
            val previousStatus = isBatteryLow
            val settings = currentSettings
            isBatteryLow = if (settings != null && settings.batterySavingEnabled) {
                lastBatteryPercent <= settings.batteryStopPercent
            } else {
                false
            }
            return previousStatus != isBatteryLow
        }

        private val batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    lastBatteryPercent = if (level >= 0 && scale > 0) (level * 100) / scale else 100

                    if (updateBatteryLowState() && isVisible) {
                        toggleAnimationLoop()
                    }
                }
            }
        }

        private var cachedKeyguardManager: KeyguardManager? = null

        private val unlockReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        isKeyguardLocked = true
                        handleScreenSleep()
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        refreshKeyguardState()
                        handleScreenAwake()
                    }
                    Intent.ACTION_USER_PRESENT -> {
                        isKeyguardLocked = false
                        toggleAnimationLoop()
                    }
                }
            }
        }

        private fun refreshKeyguardState(): Boolean {
            try {
                if (cachedKeyguardManager == null) {
                    cachedKeyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                }
                isKeyguardLocked = cachedKeyguardManager?.isKeyguardLocked == true
            } catch (e: Exception) {
                isKeyguardLocked = false
            }
            return isKeyguardLocked
        }

        private fun getActiveAnimationType(): String {
            refreshKeyguardState()
            return if (isKeyguardLocked) {
                currentSettings?.lockAnimationType ?: "sakura"
            } else {
                currentSettings?.animationType ?: "parallax"
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder?) {
            super.onCreate(surfaceHolder)
            isEngineBound = activeEngineCount.incrementAndGet() > 0
            refreshKeyguardState()

            // Register background battery monitoring and unlock/awake cycle checks
            registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val unlockFilter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            registerReceiver(unlockReceiver, unlockFilter)

            // Start observing Settings and Wallpaper changes reactively
            scope.launch {
                repository.settings.collectLatest { settings ->
                    if (settings == null) return@collectLatest
                    
                    val oldSettings = currentSettings
                    currentSettings = settings
                    updateBatteryLowState()

                    // If active wallpaper changed or is first load
                    if (oldSettings?.activeWallpaperId != settings.activeWallpaperId || currentWallpaper == null) {
                        loadWallpaper(settings.activeWallpaperId)
                    } else {
                        // Re-seed particle pools immediately when effect density changes
                        if (oldSettings?.effectDensity != settings.effectDensity) {
                            val currentFrame = this@MotionEngine.surfaceHolder.surfaceFrame
                            if (currentFrame != null) {
                                initializeParticles(currentFrame.width(), currentFrame.height())
                            }
                        }
                        // Settings only updated (e.g., animation type, speed, FPS, battery threshold, etc.)
                        toggleAnimationLoop()
                    }
                }
            }

            scope.launch {
                repository.allWallpapers.collectLatest { wallpapers ->
                    val activeId = currentSettings?.activeWallpaperId ?: return@collectLatest
                    val activeWp = wallpapers.find { it.id == activeId }
                    if (activeWp != null) {
                        val oldHomeBrightness = currentWallpaper?.homeBrightness ?: 0f
                        val oldLockBrightness = currentWallpaper?.lockBrightness ?: 0f
                        if (
                            currentWallpaper == null ||
                            currentWallpaper?.id != activeWp.id ||
                            oldHomeBrightness != activeWp.homeBrightness ||
                            oldLockBrightness != activeWp.lockBrightness
                        ) {
                            currentWallpaper = activeWp
                            drawFrame(System.nanoTime()) // Redraw immediately with the updated brightness
                        }
                    }
                }
            }
        }

        override fun onDestroy() {
            super.onDestroy()
            stopAnimationLoop()
            scope.cancel()
            loadingJob?.cancel()
            try {
                unregisterReceiver(batteryReceiver)
                unregisterReceiver(unlockReceiver)
            } catch (e: Exception) {
                // Ignore if not registered
            }
            currentBitmap = null
            rainShader = null
            cachedKeyguardManager = null
            isEngineBound = activeEngineCount.decrementAndGet().coerceAtLeast(0) > 0
            if (!isEngineBound) {
                lastFrameDrawMs = -1f
            }

            silentRainRenderer.initialize(0f, 0f)
            sakuraPetals.clear()
            autumnLeaves.clear()
        }

        override fun onZoomChanged(zoom: Float) {
            super.onZoomChanged(zoom)
            if (currentSettings?.entranceZoomEnabled == true) {
                // Map launcher zoom (0.0 to 1.0) beautifully: normal scale (1.0) on home screen, zooming in slightly on app drawer (1.08)
                targetZoom = 1.0f + zoom * 0.08f
                toggleAnimationLoop()
            }
        }

        private fun triggerEntranceTransition() {
            if (currentSettings?.entranceZoomEnabled == true) {
                // Dynamic premium zoom entrance on unlock/wake that finishes in 0.7s (first 0.5s normal speed, last 0.2s 20% slower)
                smoothZoom = ENTRANCE_START_ZOOM
                targetZoom = 1.0f
                entranceTransitionTime = 0f
                isEntranceTransitionActive = true
            } else {
                smoothZoom = 1.0f
                targetZoom = 1.0f
                isEntranceTransitionActive = false
            }
            toggleAnimationLoop()
        }

        private fun handleScreenSleep() {
            val now = System.currentTimeMillis()
            if (now - lastCycleTime > 500L) { // Debounce to prevent rapid double-triggering
                lastCycleTime = now
                scope.launch(Dispatchers.IO) {
                    val settings = repository.getSettingsDirect()
                    if (settings != null && settings.changeInterval == "unlock") {
                        repository.cycleToNextWallpaper()
                    }
                }
            }
        }

        private fun handleScreenAwake() {
            // Screen turned on, refresh keyguard state and schedule frame immediately
            refreshKeyguardState()
            toggleAnimationLoop()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            isVisible = visible
            if (visible) {
                refreshKeyguardState()
                lastFrameTimeNanos = 0L // reset frame timer baseline
                lastDrawnFrameNanos = 0L
                triggerEntranceTransition()
                
                // Screen is visible, let's check timer-based interval elapsed
                checkIntervalElapsed()
            } else {
                // Screen is off or another app is open, stop the loop 100% to consume 0% power
                stopAnimationLoop()
            }
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int
        ) {
            super.onOffsetsChanged(xOffset, yOffset, xOffsetStep, yOffsetStep, xPixelOffset, yPixelOffset)
            this.targetXOffset = xOffset
            this.targetYOffset = yOffset
            
            val type = getActiveAnimationType()
            // If battery is low or rendering static, we bypass lerp and update/draw immediately
            if (isVisible && (type == "none" || isBatteryLow)) {
                this.smoothXOffset = xOffset
                this.smoothYOffset = yOffset
                drawFrame(System.nanoTime())
            } else if (isVisible) {
                // Motion input changed, ensure the render loop is active to smoothly track immediately
                scheduleNextFrame()
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder?, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            initializeParticles(width, height)
            drawFrame(System.nanoTime())
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder?) {
            super.onSurfaceDestroyed(holder)
            stopAnimationLoop()
        }

        private fun checkIntervalElapsed() {
            scope.launch(Dispatchers.IO) {
                val settings = repository.getSettingsDirect() ?: return@launch
                if (settings.changeInterval == "manual" || settings.changeInterval == "unlock") return@launch

                val intervalMs = when (settings.changeInterval) {
                    "1h" -> 3600_000L
                    "5h" -> 18000_000L
                    "12h" -> 43200_000L
                    "24h" -> 86400_000L
                    else -> 3600_000L
                }

                val now = System.currentTimeMillis()
                if (now - settings.lastChangeTime >= intervalMs) {
                    repository.cycleToNextWallpaper()
                }
            }
        }

        private fun loadWallpaper(id: Int) {
            loadingJob?.cancel()
            loadingJob = scope.launch(Dispatchers.IO) {
                val wp = repository.getWallpaperById(id) ?: return@launch

                // Intelligently scale oversized images (e.g. 4K+) to display parallax budget & reuse LruCache
                val (budgetW, budgetH) = WallpaperBitmapCache.targetBudgetForDisplay(resources)
                val decoded = decodeScaledBitmapForDisplay(
                    context = this@MotionWallpaperService,
                    wallpaper = wp,
                    maxWidth = budgetW,
                    maxHeight = budgetH,
                    recordTelemetry = true
                )

                withContext(Dispatchers.Main) {
                    if (decoded != null && !decoded.isRecycled) {
                        // Do not recycle old bitmap here because it is managed by WallpaperBitmapCache
                        currentBitmap = decoded
                        currentWallpaper = wp
                        ClockWidgetProvider.triggerUpdate(applicationContext)

                        // Create high-performance BitmapShader for optical rain-on-glass refraction
                        rainShader = android.graphics.BitmapShader(
                            decoded,
                            android.graphics.Shader.TileMode.CLAMP,
                            android.graphics.Shader.TileMode.CLAMP
                        )

                        val currentFrame = surfaceHolder.surfaceFrame
                        initializeParticles(currentFrame.width(), currentFrame.height())

                        toggleAnimationLoop()
                    }
                }
            }
        }

        private fun isAnimationActive(): Boolean {
            if (!isVisible) return false
            val type = getActiveAnimationType()
            val isZooming = currentSettings?.entranceZoomEnabled == true && (isEntranceTransitionActive || Math.abs(smoothZoom - targetZoom) > 0.0005f)
            val isParallaxTransitioning = Math.abs(targetXOffset - smoothXOffset) > 0.0005f || Math.abs(targetYOffset - smoothYOffset) > 0.0005f
            if (isBatteryLow) return isZooming || isParallaxTransitioning
            return type != "none" || isZooming || isParallaxTransitioning
        }

        private fun scheduleNextFrame() {
            if (!isVisible) return
            if (!isFrameCallbackScheduled) {
                isFrameCallbackScheduled = true
                android.view.Choreographer.getInstance().postFrameCallback(frameCallback)
            }
        }

        private fun toggleAnimationLoop() {
            if (!isVisible) {
                stopAnimationLoop()
                return
            }

            if (!isAnimationActive()) {
                stopAnimationLoop()
                drawFrame(System.nanoTime())
                return
            }

            scheduleNextFrame()
        }

        private fun stopAnimationLoop() {
            if (isFrameCallbackScheduled) {
                android.view.Choreographer.getInstance().removeFrameCallback(frameCallback)
                isFrameCallbackScheduled = false
            }
            lastFrameTimeNanos = 0L
            lastDrawnFrameNanos = 0L
        }

        private fun initializeParticles(width: Int, height: Int) {
            sakuraPetals.clear()
            autumnLeaves.clear()
            if (width <= 0 || height <= 0) {
                silentRainRenderer.initialize(0f, 0f)
                return
            }

            // Initialize Sakura paths & petals
            val density = resources.displayMetrics.density
            val effectDensity = (currentSettings?.effectDensity ?: 1.0f).coerceIn(0.5f, 2.0f)
            initializeSakuraPaths()
            
            // Initialize Autumn paths & leaves
            initializeAutumnPaths()
            val autumnCount = (6 * effectDensity).roundToInt().coerceIn(3, 18)
            for (i in 0 until autumnCount) {
                autumnLeaves.add(createAutumnLeaf(width.toFloat(), height.toFloat(), true))
            }
            
            // Background Layer (base: 12 petals)
            val sakuraBgCount = (12 * effectDensity).roundToInt().coerceIn(6, 30)
            for (i in 0 until sakuraBgCount) {
                sakuraPetals.add(createRandomSakuraPetal(width, height, density, 0, true))
            }
            // Middle Layer (base: 15 petals)
            val sakuraMidCount = (15 * effectDensity).roundToInt().coerceIn(7, 36)
            for (i in 0 until sakuraMidCount) {
                sakuraPetals.add(createRandomSakuraPetal(width, height, density, 1, true))
            }
            // Foreground Layer (base: 8 petals)
            val sakuraFgCount = (8 * effectDensity).roundToInt().coerceIn(4, 20)
            for (i in 0 until sakuraFgCount) {
                sakuraPetals.add(createRandomSakuraPetal(width, height, density, 2, true))
            }

            // Initialize Silent Rain
            silentRainRenderer.initialize(width.toFloat(), height.toFloat(), effectDensity)
        }

        private fun initializeSakuraPaths() {
            if (sakuraPaths.isNotEmpty()) return
            for (type in 0 until 5) {
                val path = android.graphics.Path()
                when (type) {
                    0 -> { // Classic notched petal
                        path.moveTo(0f, 1f)
                        path.cubicTo(-0.8f, 0.6f, -1.0f, -0.2f, -0.4f, -0.8f)
                        path.lineTo(0f, -0.5f)
                        path.lineTo(0.4f, -0.8f)
                        path.cubicTo(1.0f, -0.2f, 0.8f, 0.6f, 0f, 1f)
                    }
                    1 -> { // Oval petal with pointed base
                        path.moveTo(0f, 1f)
                        path.cubicTo(-0.7f, 0.5f, -0.7f, -0.7f, 0f, -1f)
                        path.cubicTo(0.7f, -0.7f, 0.7f, 0.5f, 0f, 1f)
                    }
                    2 -> { // Folded/asymmetric petal
                        path.moveTo(0f, 1f)
                        path.cubicTo(-0.9f, 0.4f, -0.6f, -0.8f, -0.1f, -0.9f)
                        path.lineTo(0f, -0.6f)
                        path.lineTo(0.2f, -0.9f)
                        path.cubicTo(0.7f, -0.7f, 0.8f, 0.5f, 0f, 1f)
                    }
                    3 -> { // Heart-shaped petal
                        path.moveTo(0f, 0.8f)
                        path.cubicTo(-0.9f, 0.3f, -0.9f, -0.9f, 0f, -0.4f)
                        path.cubicTo(0.9f, -0.9f, 0.9f, 0.3f, 0f, 0.8f)
                    }
                    else -> { // Teardrop petal
                        path.moveTo(0f, 1f)
                        path.cubicTo(-0.6f, 0.6f, -0.6f, -0.4f, 0f, -1f)
                        path.cubicTo(0.6f, -0.4f, 0.6f, 0.6f, 0f, 1f)
                    }
                }
                path.close()
                sakuraPaths.add(path)
            }
        }

        private fun createRandomSakuraPetal(width: Int, height: Int, density: Float, layer: Int, randomizeY: Boolean): SakuraPetal {
            val sizeDp = when (layer) {
                0 -> (8..13).random().toFloat()
                1 -> (14..21).random().toFloat()
                else -> (24..34).random().toFloat()
            }
            val sizePx = sizeDp * density
            val color = sakuraColors.random()
            val baseAlpha = when (layer) {
                0 -> (30..55).random().toFloat() / 100f
                1 -> (70..88).random().toFloat() / 100f
                else -> (85..95).random().toFloat() / 100f
            }
            val speedY = when (layer) {
                0 -> (8..14).random().toFloat() / 10f
                1 -> (15..24).random().toFloat() / 10f
                else -> (25..36).random().toFloat() / 10f
            }
            val shapeType = (0..4).random()
            val x = (0..width).random().toFloat()
            val y = if (randomizeY) (0..height).random().toFloat() else -50f - (0..150).random().toFloat()
            
            return SakuraPetal(
                x = x,
                y = y,
                layer = layer,
                size = sizePx,
                shapeType = shapeType,
                color = color,
                alpha = baseAlpha,
                angle = (0..360).random().toFloat(),
                rotationSpeed = ((-25..25).random().toFloat() / 10f),
                speedY = speedY,
                oscillationPhase = (0..360).random().toFloat(),
                oscillationSpeed = (1..4).random().toFloat() / 100f,
                oscillationAmplitude = (8..22).random().toFloat() / 10f * density,
                tumblePhase = 0f,
                tumbleSpeed = (4..8).random().toFloat() / 100f,
                isTumbling = false
            )
        }

        private fun updateWind(dt: Float) {
            val now = System.currentTimeMillis()
            if (now - lastWindShiftTime > (8000..15000).random()) {
                // Shift target wind gradually
                targetWindX = (-5..8).random().toFloat() / 10f // gentle breeze left to right
                lastWindShiftTime = now
            }
        }

        private fun updateSakuraPetals(width: Int, height: Int, speedFactor: Float, dt: Float, timeScale: Float) {
            updateWind(dt)
            
            val density = resources.displayMetrics.density
            val intensity = currentSettings?.motionIntensity ?: 1.0f
            val pct = ((intensity - 0.5f) / 1.5f).coerceIn(0f, 1f)
            val speedMultiplier = 0.7f + pct * 0.5f
            val effectiveSpeedFactor = speedFactor * speedMultiplier * timeScale
            val windDecay = (1.0f - kotlin.math.exp(-1.5f * dt).toFloat()).coerceIn(0f, 1f)
            currentWindX += (targetWindX - currentWindX) * windDecay

            for (p in sakuraPetals) {
                p.oscillationPhase += p.oscillationSpeed * effectiveSpeedFactor
                
                if (p.isTumbling) {
                    p.tumblePhase += p.tumbleSpeed * effectiveSpeedFactor
                    if (p.tumblePhase > Math.PI * 2) {
                        p.tumblePhase = 0f
                        p.isTumbling = false
                    }
                } else {
                    if (Math.random() < 0.002 * effectiveSpeedFactor) {
                        p.isTumbling = true
                        p.tumblePhase = 0f
                    }
                }

                val driftX = Math.sin(p.oscillationPhase.toDouble()).toFloat() * p.oscillationAmplitude
                val tumbleY = if (p.isTumbling) Math.abs(Math.sin(p.tumblePhase.toDouble()).toFloat()) * (1.5f * density) else 0f
                val tumbleRot = if (p.isTumbling) Math.sin(p.tumblePhase.toDouble()).toFloat() * 1.2f else 0f

                // Physics motion
                p.y += (p.speedY + tumbleY) * effectiveSpeedFactor
                p.x += (currentWindX + driftX) * effectiveSpeedFactor

                // Rotation
                p.angle += (p.rotationSpeed + tumbleRot) * effectiveSpeedFactor

                // Wrap-around respawn
                if (p.y > height + 60) {
                    val newPetal = createRandomSakuraPetal(width, height, density, p.layer, false)
                    p.x = newPetal.x
                    p.y = newPetal.y
                    p.angle = newPetal.angle
                    p.rotationSpeed = newPetal.rotationSpeed
                    p.speedY = newPetal.speedY
                    p.oscillationPhase = newPetal.oscillationPhase
                    p.isTumbling = false
                }
                if (p.x < -100) {
                    p.x = width.toFloat() + 50
                } else if (p.x > width + 100) {
                    p.x = -50f
                }
            }
        }

        private fun initializeAutumnPaths() {
            if (autumnPaths.isNotEmpty()) return
            
            // 0: Maple leaf shape with central and side lobes
            val maple = android.graphics.Path().apply {
                moveTo(0f, 1f)
                lineTo(0f, 0.6f)
                cubicTo(-0.3f, 0.5f, -0.5f, 0.4f, -0.4f, 0.1f)
                lineTo(-0.7f, 0.2f)
                lineTo(-0.5f, -0.1f)
                lineTo(-0.9f, -0.2f)
                lineTo(-0.5f, -0.4f)
                lineTo(-0.7f, -0.6f)
                lineTo(-0.2f, -0.5f)
                lineTo(0f, -0.9f)
                lineTo(0.2f, -0.5f)
                lineTo(0.7f, -0.6f)
                lineTo(0.5f, -0.4f)
                lineTo(0.9f, -0.2f)
                lineTo(0.5f, -0.1f)
                lineTo(0.7f, 0.2f)
                lineTo(0.4f, 0.1f)
                cubicTo(0.5f, 0.4f, 0.3f, 0.5f, 0f, 0.6f)
                close()
            }
            autumnPaths.add(maple)

            // 1: Oval leaf shape with slightly pointed tip and base
            val oval = android.graphics.Path().apply {
                moveTo(0f, 1f)
                cubicTo(-0.6f, 0.5f, -0.6f, -0.5f, 0f, -1f)
                cubicTo(0.6f, -0.5f, 0.6f, 0.5f, 0f, 1f)
                close()
            }
            autumnPaths.add(oval)
        }

        private fun createAutumnLeaf(width: Float, height: Float, randomizeY: Boolean): AutumnLeaf {
            val leaf = AutumnLeaf(
                x = 0f, y = 0f, size = 0f, speedX = 0f, speedY = 0f,
                angle = 0f, rotationSpeed = 0f, color = 0, shapeType = 0, alpha = 0f,
                pathOffset = 0f, pathFreq = 0f, swayPhase = 0f, nextSwirlTime = 0L
            )
            resetAutumnLeaf(leaf, width, height, randomizeY)
            return leaf
        }

        private fun resetAutumnLeaf(leaf: AutumnLeaf, width: Float, height: Float, randomizeY: Boolean) {
            val density = resources.displayMetrics.density
            
            leaf.size = (14f + (Math.random() * 12f).toFloat()) * density
            
            leaf.y = if (randomizeY) {
                (Math.random() * (height + 100f)).toFloat() - 50f
            } else {
                -50f * density
            }
            
            val spawnType = (0..2).random()
            leaf.x = when (spawnType) {
                0 -> (Math.random() * width).toFloat()
                1 -> -30f * density
                else -> width + 30f * density
            }
            
            if (spawnType == 1) {
                leaf.speedX = (0.4f + Math.random() * 0.6f).toFloat() * density
                leaf.y = (Math.random() * (height * 0.3f)).toFloat() - 30f * density
            } else if (spawnType == 2) {
                leaf.speedX = (-0.4f - Math.random() * 0.6f).toFloat() * density
                leaf.y = (Math.random() * (height * 0.3f)).toFloat() - 30f * density
            } else {
                leaf.speedX = ((Math.random() - 0.5) * 0.4).toFloat() * density
            }
            
            leaf.speedY = (0.5f + Math.random() * 0.5f).toFloat() * density
            leaf.angle = (Math.random() * 360).toFloat()
            leaf.rotationSpeed = ((Math.random() - 0.5) * 1.5).toFloat()
            
            leaf.shapeType = if (Math.random() < 0.4) 0 else 1
            
            val colors = listOf(
                0xFFE5A93B.toInt(), // Amber
                0xFFF4D03F.toInt(), // Golden Yellow
                0xFFD35400.toInt(), // Burnt Orange
                0xFF922B21.toInt(), // Deep Red
                0xFF6E8B3D.toInt()  // Olive Green
            )
            leaf.color = colors.random()
            leaf.alpha = 0.60f + (Math.random() * 0.25f).toFloat()
            
            leaf.pathOffset = (Math.random() * Math.PI * 2).toFloat()
            leaf.pathFreq = (0.002f + Math.random() * 0.003f).toFloat()
            leaf.swayPhase = (Math.random() * Math.PI * 2).toFloat()
            
            leaf.nextSwirlTime = System.currentTimeMillis() + (8000..15000).random().toLong()
            leaf.isSwirling = false
        }

        private fun updateAutumnLeaves(width: Int, height: Int, speedFactor: Float, timeScale: Float) {
            val density = resources.displayMetrics.density
            val intensity = currentSettings?.motionIntensity ?: 1.0f
            val effectiveSpeedFactor = speedFactor * intensity * timeScale

            if (autumnLeaves.isEmpty()) {
                val effectDensity = (currentSettings?.effectDensity ?: 1.0f).coerceIn(0.5f, 2.0f)
                val autumnCount = (6 * effectDensity).roundToInt().coerceIn(3, 18)
                for (i in 0 until autumnCount) {
                    autumnLeaves.add(createAutumnLeaf(width.toFloat(), height.toFloat(), true))
                }
            }

            val currentTime = System.currentTimeMillis()

            for (leaf in autumnLeaves) {
                if (!leaf.isSwirling && currentTime > leaf.nextSwirlTime) {
                    leaf.isSwirling = true
                    leaf.swirlAngle = 0f
                    leaf.swirlCenterX = leaf.x
                    leaf.swirlCenterY = leaf.y
                    leaf.swirlSpeed = (2.0 * Math.PI / 120.0).toFloat() * effectiveSpeedFactor
                    leaf.swirlRadius = (20f + (Math.random() * 15f).toFloat()) * density
                    leaf.nextSwirlTime = currentTime + (8000..15000).random().toLong()
                }

                if (leaf.isSwirling) {
                    leaf.swirlAngle += leaf.swirlSpeed
                    if (leaf.swirlAngle >= Math.PI * 2) {
                        leaf.isSwirling = false
                        leaf.nextSwirlTime = currentTime + (8000..15000).random().toLong()
                    } else {
                        val swirlOffset = kotlin.math.sin(leaf.swirlAngle) * leaf.swirlRadius
                        val fallOffset = (leaf.swirlAngle / (Math.PI.toFloat() * 2f)) * 30f * density
                        
                        leaf.swirlCenterX += leaf.speedX * effectiveSpeedFactor
                        leaf.swirlCenterY += leaf.speedY * effectiveSpeedFactor
                        
                        leaf.x = leaf.swirlCenterX + kotlin.math.cos(leaf.swirlAngle) * leaf.swirlRadius
                        leaf.y = leaf.swirlCenterY + swirlOffset + fallOffset
                    }
                    leaf.angle += leaf.rotationSpeed * 2.5f * effectiveSpeedFactor
                } else {
                    leaf.swayPhase += 0.01f * effectiveSpeedFactor
                    leaf.y += leaf.speedY * effectiveSpeedFactor
                    leaf.x += leaf.speedX * effectiveSpeedFactor
                }

                leaf.angle += leaf.rotationSpeed * effectiveSpeedFactor

                if (leaf.y > height + 60f * density || leaf.x < -60f * density || leaf.x > width + 60f * density) {
                    resetAutumnLeaf(leaf, width.toFloat(), height.toFloat(), false)
                }
            }
        }

        private fun drawFrame(frameTimeNanos: Long = 0L) {
            val holder = surfaceHolder
            val canvas = try {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    holder.lockHardwareCanvas()
                } else {
                    holder.lockCanvas()
                }
            } catch (e: Exception) {
                try {
                    holder.lockCanvas()
                } catch (e2: Exception) {
                    null
                }
            } ?: return

            val drawStartNanos = System.nanoTime()
            try {
                val bitmap = currentBitmap
                if (bitmap == null || bitmap.isRecycled) {
                    canvas.drawColor(android.graphics.Color.parseColor("#12131C"))
                    return
                }

                val screenWidth = canvas.width.toFloat()
                val screenHeight = canvas.height.toFloat()

                if (screenWidth <= 0 || screenHeight <= 0) return

                val bmpWidth = bitmap.width.toFloat()
                val bmpHeight = bitmap.height.toFloat()

                val type = getActiveAnimationType()
                val speedFactor = currentSettings?.animationSpeed ?: 1.0f

                // Frame-rate independent delta time calculation (clamped to avoid spiral of death or jumps)
                val nowNanos = if (frameTimeNanos > 0L) frameTimeNanos else System.nanoTime()
                val dt = if (lastFrameTimeNanos > 0L) {
                    ((nowNanos - lastFrameTimeNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                } else {
                    1f / 60f
                }
                lastFrameTimeNanos = nowNanos
                val timeScale = dt * 60f

                // Time-based smooth exponential offset decay (60Hz/90Hz/120Hz frame-rate independent, responsive & smooth)
                val offsetDecay = (1.0f - kotlin.math.exp(-24.0f * dt).toFloat()).coerceIn(0f, 1f)
                if (Math.abs(targetXOffset - smoothXOffset) < 0.0001f) {
                    smoothXOffset = targetXOffset
                } else {
                    smoothXOffset += (targetXOffset - smoothXOffset) * offsetDecay
                }
                if (Math.abs(targetYOffset - smoothYOffset) < 0.0001f) {
                    smoothYOffset = targetYOffset
                } else {
                    smoothYOffset += (targetYOffset - smoothYOffset) * offsetDecay
                }

                // Smoothly interpolate the zoom factor (Entrance Zoom: 0.7s total, 0.5s normal, 0.2s 20% slower)
                if (currentSettings?.entranceZoomEnabled == true) {
                    val speedMultiplier = currentSettings?.animationSpeed ?: 1.0f
                    if (isEntranceTransitionActive) {
                        entranceTransitionTime += dt * speedMultiplier
                        val totalDuration = 0.7f
                        val phase1Duration = 0.5f
                        val phase2Duration = 0.2f
                        
                        // Total motion weight with phase2 at 0.8x (20% slower):
                        // phase1: weight = 0.5 * 1.0 = 0.5
                        // phase2: weight = 0.2 * 0.8 = 0.16
                        // totalWeight = 0.66
                        val totalWeight = phase1Duration + phase2Duration * 0.8f
                        val currentWeight = if (entranceTransitionTime < phase1Duration) {
                            entranceTransitionTime
                        } else {
                            phase1Duration + (entranceTransitionTime - phase1Duration) * 0.8f
                        }
                        val progress = (currentWeight / totalWeight).coerceIn(0f, 1f)
                        smoothZoom = ENTRANCE_START_ZOOM + (targetZoom - ENTRANCE_START_ZOOM) * progress
                        
                        if (entranceTransitionTime >= totalDuration) {
                            isEntranceTransitionActive = false
                            smoothZoom = targetZoom
                        }
                    } else {
                        // Interactive launcher zoom tracking
                        val zoomRate = 6.0f * speedMultiplier
                        val zoomDecay = (1.0f - kotlin.math.exp(-zoomRate * dt).toFloat()).coerceIn(0f, 1f)
                        smoothZoom += (targetZoom - smoothZoom) * zoomDecay
                        if (Math.abs(smoothZoom - targetZoom) < 0.0002f) {
                            smoothZoom = targetZoom
                        }
                    }
                } else {
                    smoothZoom = 1.0f
                    targetZoom = 1.0f
                    isEntranceTransitionActive = false
                }

                // Adaptive scale & crop optimization
                val scaleX = screenWidth / bmpWidth
                val scaleY = screenHeight / bmpHeight
                val baseScale = Math.max(scaleX, scaleY)

                val finalScale = when (type) {
                    "pulse" -> {
                        // Pulse needs padding in both directions
                        val targetScaleX = (screenWidth * 1.12f) / bmpWidth
                        val targetScaleY = (screenHeight * 1.12f) / bmpHeight
                        Math.max(baseScale, Math.max(targetScaleX, targetScaleY))
                    }
                    else -> {
                        // Parallax, Rain, Sakura, Autumn, None do not need vertical motion.
                        // Scale vertically only as much as needed to cover the screen height (scaleY).
                        // Ensure at least 15% padding horizontally for scroll panning (targetScaleX).
                        val targetScaleX = (screenWidth * 1.15f) / bmpWidth
                        Math.max(scaleY, targetScaleX)
                    }
                }

                var drawWidth = bmpWidth * finalScale
                var drawHeight = bmpHeight * finalScale

                var maxOffsetX = (drawWidth - screenWidth) / 2f
                var maxOffsetY = (drawHeight - screenHeight) / 2f

                var dx = -maxOffsetX
                var dy = -maxOffsetY

                if (!isBatteryLow) {
                    when (type) {
                        "parallax" -> {
                            val px = (smoothXOffset - 0.5f) * 2f
                            dx = -maxOffsetX + (px * maxOffsetX * 0.9f) // wide and smooth horizontal pan
                            
                            val py = (smoothYOffset - 0.5f) * 2f
                            // Only apply a tiny damp vertical adjustment for secondary depth if any padding exists
                            if (maxOffsetY > 1f) {
                                dy = -maxOffsetY + (py * maxOffsetY * 0.15f)
                            } else {
                                dy = -maxOffsetY
                            }
                        }
                        "pulse" -> {
                            val intensity = currentSettings?.motionIntensity ?: 1.0f
                            animTime += 0.72f * speedFactor * intensity * dt
                            val pulseScale = 1.0f + Math.sin(animTime.toDouble()).toFloat() * 0.035f * intensity
                            drawWidth *= pulseScale
                            drawHeight *= pulseScale
                            dx = (screenWidth - drawWidth) / 2f
                            dy = (screenHeight - drawHeight) / 2f
                        }
                        "sakura" -> {
                            animTime += 0.12f * speedFactor * dt
                            val driftX = Math.sin(animTime.toDouble()).toFloat()
                            dx = -maxOffsetX + (driftX * maxOffsetX * 0.2f)
                        }
                        "rain" -> {
                            animTime += 0.12f * speedFactor * dt
                            val driftX = Math.cos(animTime.toDouble()).toFloat()
                            dx = -maxOffsetX + (driftX * maxOffsetX * 0.15f)
                        }
                        "behind_the_glass" -> {
                            animTime += 0.08f * speedFactor * dt
                            val driftX = Math.sin(animTime.toDouble()).toFloat() * 0.06f
                            val px = (smoothXOffset - 0.5f) * 2f + driftX
                            dx = -maxOffsetX + (px * maxOffsetX * 0.4f)
                        }
                    }
                }

                // Apply entrance zoom centered
                val finalDrawWidth = drawWidth * smoothZoom
                val finalDrawHeight = drawHeight * smoothZoom
                val zoomDiffX = (finalDrawWidth - drawWidth) / 2f
                val zoomDiffY = (finalDrawHeight - drawHeight) / 2f
                dx -= zoomDiffX
                dy -= zoomDiffY

                // Render wallpaper bitmap using pre-allocated rects
                srcRect.set(0, 0, bitmap.width, bitmap.height)
                dstRect.set(dx, dy, dx + finalDrawWidth, dy + finalDrawHeight)

                // Apply brightness adjustment (GPU Color Matrix Filter) without per-frame allocations
                val brightnessVal = if (isKeyguardLocked) (currentWallpaper?.lockBrightness ?: 0f) else (currentWallpaper?.homeBrightness ?: 0f)
                if (brightnessVal != 0f) {
                    if (brightnessVal != lastAppliedBrightness) {
                        lastAppliedBrightness = brightnessVal
                        val colorOffset = brightnessVal * 255f
                        colorMatrixArray[0] = 1f; colorMatrixArray[1] = 0f; colorMatrixArray[2] = 0f; colorMatrixArray[3] = 0f; colorMatrixArray[4] = colorOffset
                        colorMatrixArray[5] = 0f; colorMatrixArray[6] = 1f; colorMatrixArray[7] = 0f; colorMatrixArray[8] = 0f; colorMatrixArray[9] = colorOffset
                        colorMatrixArray[10] = 0f; colorMatrixArray[11] = 0f; colorMatrixArray[12] = 1f; colorMatrixArray[13] = 0f; colorMatrixArray[14] = colorOffset
                        colorMatrixArray[15] = 0f; colorMatrixArray[16] = 0f; colorMatrixArray[17] = 0f; colorMatrixArray[18] = 1f; colorMatrixArray[19] = 0f
                        brightnessColorMatrix.set(colorMatrixArray)
                        paint.colorFilter = android.graphics.ColorMatrixColorFilter(brightnessColorMatrix)
                    }
                } else {
                    lastAppliedBrightness = 0f
                    paint.colorFilter = null
                }

                canvas.drawBitmap(bitmap, srcRect, dstRect, paint)

                // Render custom effects based on theme & battery health
                if (!isBatteryLow) {
                    when (type) {
                        "sakura" -> {
                            updateSakuraPetals(canvas.width, canvas.height, speedFactor, dt, timeScale)
                            
                            val density = resources.displayMetrics.density

                            for (p in sakuraPetals) {
                                val parallaxX = when (p.layer) {
                                    0 -> -15f * density * (smoothXOffset - 0.5f)
                                    1 -> 0f
                                    else -> 30f * density * (smoothXOffset - 0.5f)
                                }
                                val parallaxY = when (p.layer) {
                                    0 -> -8f * density * (smoothYOffset - 0.5f)
                                    1 -> 0f
                                    else -> 15f * density * (smoothYOffset - 0.5f)
                                }
                                val finalDrawX = p.x + parallaxX
                                val finalDrawY = p.y + parallaxY

                                val path = sakuraPaths.getOrNull(p.shapeType) ?: continue

                                // 1. Subtle soft shadow for middle and foreground layers
                                if (p.layer > 0) {
                                    sakuraDrawMatrix.reset()
                                    sakuraDrawMatrix.postScale(p.size, p.size)
                                    sakuraDrawMatrix.postRotate(p.angle)
                                    // Offset shadow slightly down and right
                                    sakuraDrawMatrix.postTranslate(finalDrawX + 2.5f * density, finalDrawY + 2.5f * density)
                                    
                                    sakuraTransformedPath.reset()
                                    path.transform(sakuraDrawMatrix, sakuraTransformedPath)
                                    
                                    // Subtle translucent shadow
                                    sakuraShadowPaint.alpha = (p.alpha * 15).toInt()
                                    canvas.drawPath(sakuraTransformedPath, sakuraShadowPaint)
                                }

                                // 2. Main petal
                                sakuraDrawMatrix.reset()
                                sakuraDrawMatrix.postScale(p.size, p.size)
                                sakuraDrawMatrix.postRotate(p.angle)
                                sakuraDrawMatrix.postTranslate(finalDrawX, finalDrawY)

                                sakuraTransformedPath.reset()
                                path.transform(sakuraDrawMatrix, sakuraTransformedPath)

                                sakuraPaint.color = p.color
                                sakuraPaint.alpha = (p.alpha * 255).toInt()
                                canvas.drawPath(sakuraTransformedPath, sakuraPaint)
                            }
                        }
                        "autumn" -> {
                            updateAutumnLeaves(canvas.width, canvas.height, speedFactor, timeScale)
                            
                            val density = resources.displayMetrics.density

                            for (leaf in autumnLeaves) {
                                val path = autumnPaths.getOrNull(leaf.shapeType) ?: continue
                                
                                // Calculate position with curves and sways
                                var drawX = leaf.x
                                var drawY = leaf.y
                                if (!leaf.isSwirling) {
                                    val curveOffset = kotlin.math.sin(leaf.y * leaf.pathFreq + leaf.pathOffset) * 25f * density
                                    val windSway = kotlin.math.sin(leaf.swayPhase) * 12f * density
                                    drawX += curveOffset + windSway
                                }

                                // Apply layered depth parallax
                                val leafParallaxX = (leaf.size / (35f * density)).coerceIn(0.5f, 1.5f) * 25f * density * (smoothXOffset - 0.5f)
                                val leafParallaxY = (leaf.size / (35f * density)).coerceIn(0.5f, 1.5f) * 12f * density * (smoothYOffset - 0.5f)
                                drawX += leafParallaxX
                                drawY += leafParallaxY

                                // 1. Draw soft translucent shadow for depth
                                autumnDrawMatrix.reset()
                                autumnDrawMatrix.postScale(leaf.size, leaf.size)
                                autumnDrawMatrix.postRotate(leaf.angle)
                                autumnDrawMatrix.postTranslate(drawX + 3f * density, drawY + 3f * density)
                                
                                autumnTransformedPath.reset()
                                path.transform(autumnDrawMatrix, autumnTransformedPath)
                                
                                autumnShadowPaint.alpha = (leaf.alpha * 18).toInt()
                                canvas.drawPath(autumnTransformedPath, autumnShadowPaint)

                                // 2. Draw the leaf itself
                                autumnDrawMatrix.reset()
                                autumnDrawMatrix.postScale(leaf.size, leaf.size)
                                autumnDrawMatrix.postRotate(leaf.angle)
                                autumnDrawMatrix.postTranslate(drawX, drawY)

                                autumnTransformedPath.reset()
                                path.transform(autumnDrawMatrix, autumnTransformedPath)

                                autumnPaint.color = leaf.color
                                autumnPaint.alpha = (leaf.alpha * 255).toInt()
                                canvas.drawPath(autumnTransformedPath, autumnPaint)
                            }
                        }
                        "rain" -> {
                            val density = resources.displayMetrics.density
                            val intensity = currentSettings?.motionIntensity ?: 1.0f
                            val effectDensity = (currentSettings?.effectDensity ?: 1.0f).coerceIn(0.5f, 2.0f)
                            silentRainRenderer.update(
                                screenWidth = screenWidth,
                                screenHeight = screenHeight,
                                density = density,
                                dt = dt,
                                speedFactor = speedFactor,
                                intensity = intensity,
                                effectDensity = effectDensity,
                                animTime = animTime
                            )
                            silentRainRenderer.draw(
                                canvas = canvas,
                                density = density,
                                smoothXOffset = smoothXOffset
                            )
                        }
                        "behind_the_glass" -> {
                            val intensity = currentSettings?.motionIntensity ?: 1.0f
                            behindTheGlassRenderer.update(dt = dt, speedFactor = speedFactor, intensity = intensity)
                            behindTheGlassRenderer.draw(canvas, screenWidth, screenHeight, smoothXOffset)
                        }
                    }
                }

                // Battery Saver Warning banner (semi-transparent red overlay at bottom)
                if (isBatteryLow && currentSettings?.batterySavingEnabled == true) {
                    val badgeW = 500f
                    val badgeH = 70f
                    val rx = (screenWidth - badgeW) / 2f
                    val ry = screenHeight - 160f

                    canvas.drawRoundRect(rx, ry, rx + badgeW, ry + badgeH, 35f, 35f, batterySaverBadgePaint)
                    canvas.drawText("Battery Saver: Animation Paused", screenWidth / 2f, ry + 46f, batterySaverTextPaint)
                }

            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                try {
                    holder.unlockCanvasAndPost(canvas)
                } catch (e: Exception) {
                    // Ignore
                }
                lastFrameDrawMs = (System.nanoTime() - drawStartNanos) / 1_000_000f
            }
        }

    }

    data class SakuraPetal(
        var x: Float,
        var y: Float,
        val layer: Int, // 0 = Background, 1 = Middle, 2 = Foreground
        val size: Float,
        val shapeType: Int,
        val color: Int,
        val alpha: Float,
        var angle: Float,
        var rotationSpeed: Float,
        var speedY: Float,
        var oscillationPhase: Float,
        val oscillationSpeed: Float,
        val oscillationAmplitude: Float,
        var tumblePhase: Float = 0f,
        val tumbleSpeed: Float = 0f,
        var isTumbling: Boolean = false
    )

    data class AutumnLeaf(
        var x: Float,
        var y: Float,
        var size: Float,
        var speedX: Float,
        var speedY: Float,
        var angle: Float,
        var rotationSpeed: Float,
        var color: Int,
        var shapeType: Int, // 0 = maple, 1 = oval
        var alpha: Float,
        var pathOffset: Float,
        var pathFreq: Float,
        var swayPhase: Float,
        var nextSwirlTime: Long,
        var isSwirling: Boolean = false,
        var swirlAngle: Float = 0f,
        var swirlSpeed: Float = 0f,
        var swirlRadius: Float = 0f,
        var swirlCenterX: Float = 0f,
        var swirlCenterY: Float = 0f
    )
}
