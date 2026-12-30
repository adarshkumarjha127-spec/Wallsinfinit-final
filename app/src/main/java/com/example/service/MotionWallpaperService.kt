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
        private val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            strokeWidth = 1.0f
        }
        private val dropPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
        }
        private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
        }
        private val causticPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
        }
        private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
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

        // Silent Rain variables
        private val rainStreaks = mutableListOf<SilentRainStreak>()
        private val glassDroplets = mutableListOf<GlassDroplet>()
        private var targetRainAngle = 12f
        private var currentRainAngle = 12f
        private var lastRainAngleShiftTime = 0L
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

        // Behind the Glass variables
        private val behindTheGlassSilhouettes = mutableListOf<BehindTheGlassSilhouette>()
        private val behindGlassSilhouettePath = android.graphics.Path()
        private val behindGlassSilhouetteBodyPath = android.graphics.Path()
        private val behindGlassSilhouetteLeftArmPath = android.graphics.Path()
        private val behindGlassSilhouetteRightArmPath = android.graphics.Path()
        private val behindGlassContactPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val behindGlassArmUpPath = android.graphics.Path()
        private val behindGlassHandPath = android.graphics.Path()
        private val behindGlassTransformedPath = android.graphics.Path()
        private val behindGlassDrawMatrix = android.graphics.Matrix()
        private val behindGlassSilhouettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = android.graphics.Color.rgb(6, 8, 14)
        }
        private val behindGlassBacklightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val behindGlassFogOverlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = android.graphics.Color.argb(85, 10, 14, 20)
        }
        private val behindGlassHazePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val behindGlassHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val behindGlassVignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private var behindGlassFarBlur: android.graphics.BlurMaskFilter? = null
        private var behindGlassMidBlur: android.graphics.BlurMaskFilter? = null
        private var behindGlassNearBlur: android.graphics.BlurMaskFilter? = null
        private var behindGlassHandBlur: android.graphics.BlurMaskFilter? = null
        private var behindGlassHaloBlur: android.graphics.BlurMaskFilter? = null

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

            rainStreaks.clear()
            glassDroplets.clear()
            sakuraPetals.clear()
            autumnLeaves.clear()
            behindTheGlassSilhouettes.clear()
            behindGlassSilhouettePath.reset()
            behindGlassSilhouetteBodyPath.reset()
            behindGlassSilhouetteLeftArmPath.reset()
            behindGlassSilhouetteRightArmPath.reset()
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
            rainStreaks.clear()
            glassDroplets.clear()
            sakuraPetals.clear()
            autumnLeaves.clear()
            if (width <= 0 || height <= 0) return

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
            currentRainAngle = 12f
            targetRainAngle = 12f
            lastRainAngleShiftTime = System.currentTimeMillis()
            
            // Background Layer (base density: 80)
            val rainBgCount = (80 * effectDensity).roundToInt().coerceIn(40, 180)
            for (i in 0 until rainBgCount) {
                rainStreaks.add(createRainStreak(width.toFloat(), height.toFloat(), 0, true))
            }
            // Middle Layer (base density: 40)
            val rainMidCount = (40 * effectDensity).roundToInt().coerceIn(20, 90)
            for (i in 0 until rainMidCount) {
                rainStreaks.add(createRainStreak(width.toFloat(), height.toFloat(), 1, true))
            }
            // Foreground Layer (base density: 15)
            val rainFgCount = (15 * effectDensity).roundToInt().coerceIn(8, 35)
            for (i in 0 until rainFgCount) {
                rainStreaks.add(createRainStreak(width.toFloat(), height.toFloat(), 2, true))
            }
            initializeBehindTheGlass(width, height)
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
                0 -> { // Background
                    speed = 220f + (Math.random() * 80f).toFloat() // dp/sec
                    length = 15f + (Math.random() * 15f).toFloat() // dp
                    strokeW = 0.5f + (Math.random() * 0.4f).toFloat() // dp
                    alpha = 0.05f + (Math.random() * 0.07f).toFloat()
                }
                1 -> { // Middle
                    speed = 450f + (Math.random() * 120f).toFloat() // dp/sec
                    length = 30f + (Math.random() * 15f).toFloat() // dp
                    strokeW = 0.8f + (Math.random() * 0.4f).toFloat() // dp
                    alpha = 0.12f + (Math.random() * 0.08f).toFloat()
                }
                else -> { // Foreground
                    speed = 800f + (Math.random() * 200f).toFloat() // dp/sec
                    length = 55f + (Math.random() * 25f).toFloat() // dp
                    strokeW = 1.4f + (Math.random() * 0.5f).toFloat() // dp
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
                            val effectiveSpeedFactor = speedFactor * intensity
                            val dtSeconds = dt * effectiveSpeedFactor

                            // --- 1. Rain Direction / gradual wind shift ---
                            val currentTime = System.currentTimeMillis()
                            if (currentTime - lastRainAngleShiftTime > (15000 + (Math.random() * 5000)).toLong()) {
                                lastRainAngleShiftTime = currentTime
                                val shift = 3f + (Math.random() * 2f).toFloat()
                                val sign = if (Math.random() < 0.5) -1f else 1f
                                targetRainAngle = (currentRainAngle + sign * shift).coerceIn(8f, 16f) // Keep angle bounded elegantly between 8 and 16 degrees
                            }
                            
                            val angleDiff = targetRainAngle - currentRainAngle
                            if (Math.abs(angleDiff) > 0.01f) {
                                val step = 0.15f * dtSeconds * effectiveSpeedFactor
                                currentRainAngle += angleDiff.coerceIn(-step, step)
                            }
                            
                            val angleRad = Math.toRadians(currentRainAngle.toDouble()).toFloat()
                            val cosAngle = Math.cos(angleRad.toDouble()).toFloat()
                            val sinAngle = Math.sin(angleRad.toDouble()).toFloat()

                            // --- 2. Update and draw rain streaks (grouped by layers: background, middle, foreground) ---
                            for (streak in rainStreaks) {
                                // Calculate individual movement
                                val moveY = streak.speedY * dtSeconds * density * effectiveSpeedFactor * streak.speedMultiplier
                                val moveX = moveY * (sinAngle / cosAngle) // relative to angle
                                
                                streak.y += moveY
                                streak.x += moveX

                                // Recycle off-screen drops
                                if (streak.y > screenHeight + 50f || streak.x > screenWidth + 100f || streak.x < -100f) {
                                    streak.y = -50f - (Math.random() * 40f).toFloat()
                                    streak.x = (Math.random() * (screenWidth + 200f)).toFloat() - 100f
                                }

                                // Glistening/Catching light logic: occasionally streaks catch light briefly
                                val lightGlow = Math.sin((animTime * 1.5f * intensity + streak.x * 0.012f + streak.y * 0.006f).toDouble()).toFloat()
                                val shimmer = if (lightGlow > 0.85f) (lightGlow - 0.85f) * 0.5f * streak.baseAlpha else 0f
                                streak.currentAlpha = (streak.baseAlpha + shimmer).coerceIn(0f, 1f)

                                // Layered parallax slide
                                val rainParallaxX = when (streak.layer) {
                                    0 -> -10f * density * (smoothXOffset - 0.5f)
                                    1 -> 10f * density * (smoothXOffset - 0.5f)
                                    else -> 28f * density * (smoothXOffset - 0.5f)
                                }

                                // Draw rain streak
                                streakPaint.strokeWidth = streak.strokeW * density
                                streakPaint.color = android.graphics.Color.WHITE
                                streakPaint.alpha = (streak.currentAlpha * 255).toInt().coerceIn(0, 255)

                                val lengthPx = streak.length * density
                                val drawX = streak.x + rainParallaxX
                                val endX = drawX - sinAngle * lengthPx
                                val endY = streak.y - cosAngle * lengthPx
                                canvas.drawLine(drawX, streak.y, endX, endY, streakPaint)
                            }

                            // --- 3. Glass Droplets (Rare attached water droplets sliding down virtual glass) ---
                            val effectDensity = (currentSettings?.effectDensity ?: 1.0f).coerceIn(0.5f, 2.0f)
                            val maxDroplets = (6 * intensity * effectDensity).roundToInt().coerceIn(2, 18)
                            if (glassDroplets.size < maxDroplets && Math.random() < 0.003 * effectiveSpeedFactor * timeScale * effectDensity) {
                                val gdX = (Math.random() * screenWidth).toFloat()
                                val gdY = -50f - (Math.random() * 50f).toFloat()
                                val radius = 4f + (Math.random() * 5f).toFloat() // dp
                                val speedY = (12f + (Math.random() * 18f).toFloat()) * intensity // slide speed in dp/sec
                                val maxRadius = radius * 1.5f
                                glassDroplets.add(
                                    GlassDroplet(
                                        x = gdX,
                                        y = gdY,
                                        speedY = speedY,
                                        radius = radius,
                                        maxRadius = maxRadius,
                                        slideDelay = System.currentTimeMillis() + ((1000..3500).random().toLong() / intensity).toLong(),
                                        alpha = 0.3f + (Math.random() * 0.2f).toFloat()
                                    )
                                )
                            }

                            val iterator = glassDroplets.iterator()
                            val dropletParallaxX = 35f * density * (smoothXOffset - 0.5f)
                            while (iterator.hasNext()) {
                                val gd = iterator.next()
                                if (gd.isMerged) {
                                    iterator.remove()
                                    continue
                                }

                                // Movement & Merge physics
                                if (currentTime > gd.slideDelay) {
                                    val moveY = gd.speedY * dtSeconds * density * effectiveSpeedFactor
                                    gd.y += moveY

                                    // Add to trail for trace look
                                    if (Math.random() < 0.22) {
                                        gd.trailPoints.add(Pair(gd.x, gd.y))
                                        if (gd.trailPoints.size > 12) {
                                            gd.trailPoints.removeAt(0)
                                        }
                                    }

                                    // Merge check with other active droplets
                                    for (other in glassDroplets) {
                                        if (other !== gd && !other.isMerged) {
                                            val dx = gd.x - other.x
                                            val dy = gd.y - other.y
                                            val dist = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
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

                                // Remove if slid off screen
                                if (gd.y > screenHeight + 50f) {
                                    iterator.remove()
                                    continue
                                }

                                val rPx = gd.radius * density
                                val drawGdx = gd.x + dropletParallaxX

                                // Draw translucent trail
                                if (gd.trailPoints.isNotEmpty()) {
                                    trailPaint.strokeWidth = rPx * 0.35f
                                    for (j in 0 until gd.trailPoints.size - 1) {
                                        val p1 = gd.trailPoints[j]
                                        val p2 = gd.trailPoints[j + 1]
                                        val alphaRatio = (j.toFloat() / gd.trailPoints.size)
                                        trailPaint.alpha = (gd.alpha * 0.08f * alphaRatio * 255).toInt().coerceIn(0, 255)
                                        canvas.drawLine(p1.first + dropletParallaxX, p1.second, p2.first + dropletParallaxX, p2.second, trailPaint)
                                    }
                                }

                                // Draw Glass Droplet structures:
                                // 1. Dark refraction shadow bottom-right
                                shadowPaint.alpha = (gd.alpha * 0.28f * 255).toInt().coerceIn(0, 255)
                                canvas.drawCircle(drawGdx + 1.2f * density, gd.y + 1.2f * density, rPx, shadowPaint)

                                // 2. Translucent droplet body
                                dropPaint.reset()
                                dropPaint.isAntiAlias = true
                                dropPaint.color = android.graphics.Color.WHITE
                                dropPaint.alpha = (gd.alpha * 0.12f * 255).toInt().coerceIn(0, 255)
                                canvas.drawCircle(drawGdx, gd.y, rPx, dropPaint)

                                // 3. White specular caustic glow bottom-right (refracted focus)
                                causticPaint.alpha = (gd.alpha * 0.18f * 255).toInt().coerceIn(0, 255)
                                canvas.drawCircle(drawGdx + rPx * 0.20f, gd.y + rPx * 0.20f, rPx * 0.55f, causticPaint)

                                // 4. White specular reflection highlight top-left (crisp gloss)
                                highlightPaint.alpha = (gd.alpha * 0.75f * 255).toInt().coerceIn(0, 255)
                                canvas.drawCircle(drawGdx - rPx * 0.32f, gd.y - rPx * 0.32f, rPx * 0.24f, highlightPaint)
                            }
                        }
                        "behind_the_glass" -> {
                            updateBehindTheGlass(canvas.width, canvas.height, speedFactor, dt, timeScale)
                            renderBehindTheGlass(canvas, speedFactor, dt)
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
            }
        }

        private fun initializeBehindTheGlass(width: Int, height: Int) {
            behindTheGlassSilhouettes.clear()
            val density = resources.displayMetrics.density
            
            try {
                behindGlassFarBlur = android.graphics.BlurMaskFilter(24f * density, android.graphics.BlurMaskFilter.Blur.NORMAL)
                behindGlassMidBlur = android.graphics.BlurMaskFilter(12f * density, android.graphics.BlurMaskFilter.Blur.NORMAL)
                behindGlassNearBlur = android.graphics.BlurMaskFilter(5f * density, android.graphics.BlurMaskFilter.Blur.NORMAL)
                behindGlassHandBlur = android.graphics.BlurMaskFilter(2.5f * density, android.graphics.BlurMaskFilter.Blur.NORMAL)
                behindGlassHaloBlur = android.graphics.BlurMaskFilter(18f * density, android.graphics.BlurMaskFilter.Blur.NORMAL)
            } catch (e: Exception) {}

            buildBehindGlassSilhouettePath(behindGlassSilhouettePath, density, 0f, 0f)

            val currentTime = System.currentTimeMillis()

            // Figure 0: Left Silhouette (fades in/out, places hands randomly, fades to nothing slowly)
            behindTheGlassSilhouettes.add(
                BehindTheGlassSilhouette(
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
                    leftArmProgress = 0f,
                    rightArmProgress = 0f,
                    handReachProgress = 0f,
                    targetHandReach = 0f,
                    armSide = 0,
                    nextActionTime = currentTime + 3500L,
                    state = 1
                )
            )

            // Figure 1: Right Silhouette (fades in/out, drifts, places hands randomly, fades to nothing slowly)
            behindTheGlassSilhouettes.add(
                BehindTheGlassSilhouette(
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
                    leftArmProgress = 0f,
                    rightArmProgress = 0f,
                    handReachProgress = 0f,
                    targetHandReach = 0f,
                    armSide = 1,
                    nextActionTime = currentTime + 6500L,
                    state = 1
                )
            )

            // Figure 2: Center Approach Figure (emerges, approaches, places hands, then slowly fades out to nothing)
            behindTheGlassSilhouettes.add(
                BehindTheGlassSilhouette(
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
                    leftArmProgress = 0f,
                    rightArmProgress = 0f,
                    handReachProgress = 0f,
                    targetHandReach = 0f,
                    armSide = 1,
                    nextActionTime = currentTime + 2200L,
                    state = 0
                )
            )
        }

        private fun buildBehindGlassSilhouettePath(
            targetPath: android.graphics.Path,
            density: Float,
            leftArmProgress: Float,
            rightArmProgress: Float
        ) {
            val pL = leftArmProgress.coerceIn(0f, 1f)
            val pR = rightArmProgress.coerceIn(0f, 1f)
            targetPath.reset()
            targetPath.fillType = android.graphics.Path.FillType.WINDING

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

            // 1. BASE BODY CONTOUR (Head, Neck, Shoulders, Torso, Hips) - Clockwise winding
            behindGlassSilhouetteBodyPath.reset()
            behindGlassSilhouetteBodyPath.apply {
                moveTo(0f, headTopY)
                // Right cranium down to jaw
                cubicTo(headRx * 0.8f, headTopY, headRx, headTopY + 25f * density, headRx, headTopY + 38f * density)
                cubicTo(headRx, headBottomY - 8f * density, neckW * 1.2f, headBottomY - 2f * density, neckW, headBottomY)
                // Right trapezius down to right shoulder base
                cubicTo(neckW, trapStartY, headRx * 1.5f, trapEndY - 8f * density, 50f * density, trapEndY)
                // Right deltoid shoulder cap
                cubicTo(65f * density, -44f * density, 72f * density, -35f * density, 72f * density, -20f * density)
                // Right armpit / flank down to waist
                cubicTo(50f * density, 0f, 36f * density, 20f * density, waistX, waistY)
                // Right hip down to base
                cubicTo(waistX - 1f * density, 85f * density, hipX - 2f * density, 115f * density, hipX, torsoBottomY)
                // Torso bottom line
                lineTo(-hipX, torsoBottomY)
                // Left hip up to waist
                cubicTo(-hipX + 2f * density, 115f * density, -waistX + 1f * density, 85f * density, -waistX, waistY)
                // Left flank up to armpit / shoulder
                cubicTo(-36f * density, 20f * density, -50f * density, 0f, -72f * density, -20f * density)
                // Left deltoid shoulder cap
                cubicTo(-72f * density, -35f * density, -65f * density, -44f * density, -50f * density, trapEndY)
                // Left trapezius up to neck
                cubicTo(-headRx * 1.5f, trapEndY - 8f * density, -neckW, trapStartY, -neckW, headBottomY)
                // Left neck and cranium up to top
                cubicTo(-neckW * 1.2f, headBottomY - 2f * density, -headRx, headBottomY - 8f * density, -headRx, headTopY + 38f * density)
                cubicTo(-headRx, headTopY + 25f * density, -headRx * 0.8f, headTopY, 0f, headTopY)
                close()
            }
            targetPath.addPath(behindGlassSilhouetteBodyPath)

            // 2. LEFT ARM CONTOUR - Clockwise winding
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

            behindGlassSilhouetteLeftArmPath.reset()
            behindGlassSilhouetteLeftArmPath.apply {
                moveTo(-lShoulderTipX, lShoulderTipY)
                // Outer upper arm to elbow
                cubicTo(-lShoulderTipX - 4f * density, lShoulderTipY + 15f * density, -lOuterElbowX - 2f * density, lOuterElbowY - 20f * density * (1f - pL * 0.3f), -lOuterElbowX, lOuterElbowY)
                // Outer forearm to wrist
                cubicTo(-lOuterElbowX - 2f * density, lOuterElbowY + 30f * density * (1f - pL), -lOuterWristX - 2f * density, lOuterWristY + 25f * density * (1f - pL), -lOuterWristX, lOuterWristY)

                if (pL <= 0.05f) {
                    // Relaxed wrist bottom
                    lineTo(-lInnerWristX, lInnerWristY)
                } else {
                    // Left Hand with Long, Slender, Articulated Sharp Human-like Fingers
                    val s = pL * density
                    val px = -lInnerWristX
                    val py = lInnerWristY

                    // Thumb (abducted, articulated, tapered sharp tip)
                    cubicTo(px + 10f * s, py - 6f * s, px + 22f * s, py - 18f * s, px + 26f * s, py - 26f * s)
                    cubicTo(px + 28f * s, py - 32f * s, px + 23f * s, py - 36f * s, px + 20f * s, py - 36f * s) // Sharp tip
                    cubicTo(px + 14f * s, py - 30f * s, px + 10f * s, py - 22f * s, px + 6f * s, py - 14f * s)  // Webbing valley to index

                    // Index finger (long, slender, sharp tip)
                    cubicTo(px + 5f * s, py - 24f * s, px + 6f * s, py - 44f * s, px + 3f * s, py - 64f * s)
                    cubicTo(px + 1f * s, py - 66f * s, px - 1f * s, py - 66f * s, px - 2f * s, py - 64f * s) // Sharp tip
                    cubicTo(px - 4f * s, py - 44f * s, px - 4f * s, py - 26f * s, px - 5f * s, py - 20f * s)  // Webbing valley to middle

                    // Middle finger (longest, human proportions, delicate sharp tip)
                    cubicTo(px - 6f * s, py - 26f * s, px - 9f * s, py - 52f * s, px - 12f * s, py - 75f * s)
                    cubicTo(px - 14f * s, py - 77f * s, px - 16f * s, py - 77f * s, px - 17f * s, py - 75f * s) // Sharp tip
                    cubicTo(px - 19f * s, py - 52f * s, px - 18f * s, py - 28f * s, px - 19f * s, py - 22f * s) // Webbing valley to ring

                    // Ring finger (long slender finger, sharp tip)
                    cubicTo(px - 20f * s, py - 26f * s, px - 25f * s, py - 46f * s, px - 29f * s, py - 68f * s)
                    cubicTo(px - 31f * s, py - 70f * s, px - 33f * s, py - 70f * s, px - 34f * s, py - 68f * s) // Sharp tip
                    cubicTo(px - 34f * s, py - 46f * s, px - 32f * s, py - 26f * s, px - 31f * s, py - 20f * s) // Webbing valley to pinky

                    // Pinky finger (slender, sharp tip)
                    cubicTo(px - 32f * s, py - 22f * s, px - 38f * s, py - 38f * s, px - 43f * s, py - 54f * s)
                    cubicTo(px - 45f * s, py - 55f * s, px - 46f * s, py - 53f * s, px - 46f * s, py - 50f * s) // Sharp tip
                    cubicTo(px - 44f * s, py - 36f * s, px - 40f * s, py - 20f * s, -lOuterWristX, lOuterWristY) // Connects to outer wrist
                }

                // Inner forearm: wrist to elbow
                cubicTo(-lInnerWristX - 2f * density, lInnerWristY + 20f * density * (1f - pL), -lInnerElbowX - 2f * density, lInnerElbowY + 35f * density * (1f - pL), -lInnerElbowX, lInnerElbowY)
                // Inner upper arm: elbow to armpit
                cubicTo(-lInnerElbowX + 4f * density, lInnerElbowY - 15f * density * pL, -lArmpitX - 8f * density, lArmpitY + 20f * density * (1f - pL * 0.5f), -lArmpitX, lArmpitY)
                // Flank/axilla up to shoulder tip
                cubicTo(-lArmpitX, lArmpitY - 10f * density, -lShoulderTipX + 8f * density, lShoulderTipY + 8f * density, -lShoulderTipX, lShoulderTipY)
                close()
            }
            targetPath.addPath(behindGlassSilhouetteLeftArmPath)

            // 3. RIGHT ARM CONTOUR - Clockwise winding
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

            behindGlassSilhouetteRightArmPath.reset()
            behindGlassSilhouetteRightArmPath.apply {
                moveTo(rShoulderTipX, rShoulderTipY)
                // Axilla / armpit down from shoulder
                cubicTo(rShoulderTipX - 8f * density, rShoulderTipY + 8f * density, rArmpitX, rArmpitY - 10f * density, rArmpitX, rArmpitY)
                // Inner upper arm: armpit to inner elbow
                cubicTo(rArmpitX + 8f * density, rArmpitY + 20f * density * (1f - pR * 0.5f), rInnerElbowX - 4f * density, rInnerElbowY - 15f * density * pR, rInnerElbowX, rInnerElbowY)
                // Inner forearm: inner elbow to inner wrist
                cubicTo(rInnerElbowX - 2f * density, rInnerElbowY + 35f * density * (1f - pR), rInnerWristX - 2f * density, rInnerWristY + 20f * density * (1f - pR), rInnerWristX, rInnerWristY)

                if (pR <= 0.05f) {
                    // Relaxed wrist bottom
                    lineTo(rOuterWristX, rOuterWristY)
                } else {
                    // Right Hand with Long, Slender, Articulated Sharp Human-like Fingers
                    val s = pR * density
                    val px = rInnerWristX
                    val py = rInnerWristY

                    // Thumb (abducted, articulated, tapered sharp tip)
                    cubicTo(px - 10f * s, py - 6f * s, px - 22f * s, py - 18f * s, px - 26f * s, py - 26f * s)
                    cubicTo(px - 28f * s, py - 32f * s, px - 23f * s, py - 36f * s, px - 20f * s, py - 36f * s) // Sharp tip
                    cubicTo(px - 14f * s, py - 30f * s, px - 10f * s, py - 22f * s, px - 6f * s, py - 14f * s)  // Webbing valley to index

                    // Index finger (long, slender, sharp tip)
                    cubicTo(px - 5f * s, py - 24f * s, px - 6f * s, py - 44f * s, px - 3f * s, py - 64f * s)
                    cubicTo(px - 1f * s, py - 66f * s, px + 1f * s, py - 66f * s, px + 2f * s, py - 64f * s) // Sharp tip
                    cubicTo(px + 4f * s, py - 44f * s, px + 4f * s, py - 26f * s, px + 5f * s, py - 20f * s)  // Webbing valley to middle

                    // Middle finger (longest, human proportions, delicate sharp tip)
                    cubicTo(px + 6f * s, py - 26f * s, px + 9f * s, py - 52f * s, px + 12f * s, py - 75f * s)
                    cubicTo(px + 14f * s, py - 77f * s, px + 16f * s, py - 77f * s, px + 17f * s, py - 75f * s) // Sharp tip
                    cubicTo(px + 19f * s, py - 52f * s, px + 18f * s, py - 28f * s, px + 19f * s, py - 22f * s) // Webbing valley to ring

                    // Ring finger (long slender finger, sharp tip)
                    cubicTo(px + 20f * s, py - 26f * s, px + 25f * s, py - 46f * s, px + 29f * s, py - 68f * s)
                    cubicTo(px + 31f * s, py - 70f * s, px + 33f * s, py - 70f * s, px + 34f * s, py - 68f * s) // Sharp tip
                    cubicTo(px + 34f * s, py - 46f * s, px + 32f * s, py - 26f * s, px + 31f * s, py - 20f * s) // Webbing valley to pinky

                    // Pinky finger (slender, sharp tip)
                    cubicTo(px + 32f * s, py - 22f * s, px + 38f * s, py - 38f * s, px + 43f * s, py - 54f * s)
                    cubicTo(px + 45f * s, py - 55f * s, px + 46f * s, py - 53f * s, px + 46f * s, py - 50f * s) // Sharp tip
                    cubicTo(px + 44f * s, py - 36f * s, px + 40f * s, py - 20f * s, rOuterWristX, rOuterWristY) // Connects to outer wrist
                }

                // Outer forearm: outer wrist to outer elbow
                cubicTo(rOuterWristX + 2f * density, rOuterWristY + 25f * density * (1f - pR), rOuterElbowX - 2f * density, rOuterElbowY + 30f * density * (1f - pR), rOuterElbowX, rOuterElbowY)
                // Outer upper arm: outer elbow to shoulder tip
                cubicTo(rOuterElbowX + 2f * density, rOuterElbowY - 20f * density * (1f - pR * 0.3f), rShoulderTipX + 4f * density, rShoulderTipY + 15f * density, rShoulderTipX, rShoulderTipY)
                close()
            }
            targetPath.addPath(behindGlassSilhouetteRightArmPath)
        }

        private fun updateBehindTheGlass(width: Int, height: Int, speedFactor: Float, dt: Float, timeScale: Float) {
            val intensity = currentSettings?.motionIntensity ?: 1.0f
            val dtSeconds = dt * speedFactor * intensity
            val currentTime = System.currentTimeMillis()

            // Check if any character is currently raising hand, touching glass, or retracting hand
            val isAnyoneInteracting = behindTheGlassSilhouettes.any { it.state in 2..4 }

            for (s in behindTheGlassSilhouettes) {
                // Natural breathing / posture sway
                s.swayPhase += s.swaySpeed * dtSeconds

                when (s.state) {
                    0 -> {
                        // 0: EMERGE / FADE IN SLOWLY
                        s.alpha += 0.30f * dtSeconds
                        if (s.id == 2) {
                            s.depth = (s.depth + 0.20f * dtSeconds).coerceAtMost(0.92f)
                        }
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
                        // 1: IDLE / DRIFT IN BACKGROUND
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
                            // MUTUAL EXCLUSION: Only ONE character can place hand on glass at a time!
                            if (!isAnyoneInteracting) {
                                // Begin raising hand(s) to interact
                                s.state = 2
                                s.handReachProgress = 0f
                                s.armSide = when (s.id) {
                                    0 -> if (Math.random() < 0.65) 0 else 2 // Left figure prefers left or both
                                    1 -> if (Math.random() < 0.65) 1 else 2 // Right figure prefers right or both
                                    else -> (0..2).random()                 // Center figure chooses left, right, or both
                                }
                            } else {
                                // Another character is interacting right now.
                                // Background figures can ambiently fade out and reappear elsewhere!
                                if (Math.random() < 0.35 && s.id != 2) {
                                    s.state = 5 // Begin slow fade out
                                } else {
                                    s.nextActionTime = currentTime + 1500L
                                }
                            }
                        }
                    }
                    2 -> {
                        // 2: RAISING HAND(S) TO PLACE ON GLASS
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
                            val lingerDuration = when (s.id) {
                                2 -> (3000..4500).random().toLong()
                                else -> (2000..3800).random().toLong()
                            }
                            s.nextActionTime = currentTime + lingerDuration
                        }
                    }
                    3 -> {
                        // 3: TOUCHING GLASS BARRIER LINGER
                        s.handReachProgress = 1.0f
                        when (s.armSide) {
                            0 -> { s.leftArmProgress = 1f; s.rightArmProgress = 0f }
                            1 -> { s.rightArmProgress = 1f; s.leftArmProgress = 0f }
                            else -> { s.leftArmProgress = 1f; s.rightArmProgress = 1f }
                        }
                        if (currentTime >= s.nextActionTime) {
                            // MUST RETRACT HAND FIRST BEFORE FADING AWAY
                            s.state = 4
                        }
                    }
                    4 -> {
                        // 4: RETRACTING HAND(S) BACK DOWN BEFORE FADING AWAY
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
                            // Once hand is safely lowered, start slow fade out to nothing
                            s.state = 5
                        }
                    }
                    5 -> {
                        // 5: SLOW FADE OUT TO NOTHING (Dissipates into deep fog over ~5-6 seconds)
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
                        // 6: HIDDEN IN THE VOID COOLDOWN (ALPHA = 0)
                        s.alpha = 0f
                        if (currentTime >= s.nextActionTime) {
                            // Reset position & depth and begin fading in anew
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

        private fun renderBehindTheGlass(canvas: Canvas, speedFactor: Float, dt: Float) {
            val screenWidth = canvas.width.toFloat()
            val screenHeight = canvas.height.toFloat()
            val density = resources.displayMetrics.density

            // 1. Ambient Diffuse Backlighting Gradient
            val lightCx = screenWidth * 0.5f + (smoothXOffset - 0.5f) * -35f * density
            val lightCy = screenHeight * 0.40f
            val lightRadius = screenWidth * 0.85f
            val backlightShader = android.graphics.RadialGradient(
                lightCx, lightCy, lightRadius,
                intArrayOf(
                    android.graphics.Color.argb(65, 36, 52, 71),
                    android.graphics.Color.argb(30, 21, 32, 43),
                    android.graphics.Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.55f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
            behindGlassBacklightPaint.shader = backlightShader
            canvas.drawRect(0f, 0f, screenWidth, screenHeight, behindGlassBacklightPaint)

            // 2. Physical Frosted Glass Base Tint
            canvas.drawRect(0f, 0f, screenWidth, screenHeight, behindGlassFogOverlayPaint)

            // 3. Render Silhouettes (ordered by depth)
            for (s in behindTheGlassSilhouettes) {
                if (s.alpha <= 0.005f) continue

                val parallaxX = (1f - s.depth * 0.7f) * -25f * density * (smoothXOffset - 0.5f)
                val swayX = Math.sin(s.swayPhase.toDouble()).toFloat() * 6f * density * (1f - s.depth * 0.5f)
                val posX = s.xRatio * screenWidth + parallaxX + swayX
                val posY = s.yRatio * screenHeight

                val curScale = (s.scale * (0.80f + s.depth * 0.35f))

                // Configure blur filter according to distance
                val filter = when {
                    s.depth < 0.40f -> behindGlassFarBlur
                    s.depth < 0.70f -> behindGlassMidBlur
                    else -> behindGlassNearBlur
                }
                try {
                    behindGlassSilhouettePaint.maskFilter = filter
                } catch (e: Exception) {}

                canvas.save()
                canvas.translate(posX, posY)

                // Build the single continuous anatomical silhouette with left/right arm positions
                buildBehindGlassSilhouettePath(behindGlassSilhouettePath, density, s.leftArmProgress, s.rightArmProgress)

                // 1. Outer Soft Smoky Penumbra (Diffusion Layer matching reference image)
                try {
                    behindGlassSilhouettePaint.maskFilter = when {
                        s.depth < 0.40f -> behindGlassFarBlur
                        s.depth < 0.70f -> behindGlassFarBlur
                        else -> behindGlassMidBlur
                    }
                } catch (e: Exception) {}
                behindGlassSilhouettePaint.color = android.graphics.Color.BLACK
                behindGlassSilhouettePaint.alpha = ((s.alpha * 0.50f) * 255).toInt().coerceIn(1, 255)
                canvas.save()
                canvas.scale(curScale * 1.03f, curScale * 1.03f)
                canvas.drawPath(behindGlassSilhouettePath, behindGlassSilhouettePaint)
                canvas.restore()

                // 2. Deep Core Shadow Silhouette (High contrast pitch-black, easy to see)
                try {
                    behindGlassSilhouettePaint.maskFilter = filter
                } catch (e: Exception) {}
                behindGlassSilhouettePaint.color = android.graphics.Color.BLACK
                behindGlassSilhouettePaint.alpha = (s.alpha * 255).toInt().coerceIn(1, 255)
                canvas.save()
                canvas.scale(curScale, curScale)
                canvas.drawPath(behindGlassSilhouettePath, behindGlassSilhouettePaint)
                canvas.restore()

                // 3. Glass Contact Condensation Bloom (Thermal moisture halo when fingers touch the cold glass barrier)
                if (s.leftArmProgress > 0.05f) {
                    val contactAlpha = (s.alpha * s.leftArmProgress * 45).toInt().coerceIn(0, 255)
                    if (contactAlpha > 0) {
                        val contactX = -(54f + 15f) * density * curScale
                        val contactY = (135f - 255f * s.leftArmProgress - 35f) * density * curScale
                        val contactRadius = 55f * density * curScale * s.leftArmProgress
                        behindGlassContactPaint.shader = android.graphics.RadialGradient(
                            contactX, contactY, contactRadius,
                            intArrayOf(
                                android.graphics.Color.argb(contactAlpha, 230, 245, 255),
                                android.graphics.Color.argb(contactAlpha / 2, 180, 210, 235),
                                android.graphics.Color.TRANSPARENT
                            ),
                            floatArrayOf(0f, 0.45f, 1f),
                            android.graphics.Shader.TileMode.CLAMP
                        )
                        canvas.drawCircle(contactX, contactY, contactRadius, behindGlassContactPaint)
                    }
                }
                if (s.rightArmProgress > 0.05f) {
                    val contactAlpha = (s.alpha * s.rightArmProgress * 45).toInt().coerceIn(0, 255)
                    if (contactAlpha > 0) {
                        val contactX = (54f + 15f) * density * curScale
                        val contactY = (135f - 255f * s.rightArmProgress - 35f) * density * curScale
                        val contactRadius = 55f * density * curScale * s.rightArmProgress
                        behindGlassContactPaint.shader = android.graphics.RadialGradient(
                            contactX, contactY, contactRadius,
                            intArrayOf(
                                android.graphics.Color.argb(contactAlpha, 230, 245, 255),
                                android.graphics.Color.argb(contactAlpha / 2, 180, 210, 235),
                                android.graphics.Color.TRANSPARENT
                            ),
                            floatArrayOf(0f, 0.45f, 1f),
                            android.graphics.Shader.TileMode.CLAMP
                        )
                        canvas.drawCircle(contactX, contactY, contactRadius, behindGlassContactPaint)
                    }
                }

                canvas.restore()
            }

            // 4. Foreground Ambient Drifting Haze
            val hazeAlpha = (0.12f * 255).toInt()
            behindGlassHazePaint.alpha = hazeAlpha
            val hazeShader = android.graphics.LinearGradient(
                0f, screenHeight * 0.25f, screenWidth, screenHeight * 0.60f,
                intArrayOf(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.argb(35, 255, 255, 255),
                    android.graphics.Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.5f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
            behindGlassHazePaint.shader = hazeShader
            canvas.drawRect(0f, screenHeight * 0.25f, screenWidth, screenHeight * 0.60f, behindGlassHazePaint)

            // 5. Frosted Border Vignette
            val vignetteShader = android.graphics.RadialGradient(
                screenWidth * 0.5f, screenHeight * 0.5f, screenWidth * 0.90f,
                intArrayOf(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.argb(45, 0, 0, 0),
                    android.graphics.Color.argb(110, 0, 0, 0)
                ),
                floatArrayOf(0f, 0.6f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
            behindGlassVignettePaint.shader = vignetteShader
            canvas.drawRect(0f, 0f, screenWidth, screenHeight, behindGlassVignettePaint)
        }
    }

    data class SilentRainStreak(
        var x: Float,
        var y: Float,
        val layer: Int, // 0 = Background, 1 = Middle, 2 = Foreground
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

    data class BehindTheGlassSilhouette(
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
        var state: Int = 0 // 0 = Emerge/Fade In, 1 = Idle/Drift, 2 = Raise Hand, 3 = Linger on Glass, 4 = Slow Fade Out to Nothing, 5 = Hidden Cooldown
    )
}
