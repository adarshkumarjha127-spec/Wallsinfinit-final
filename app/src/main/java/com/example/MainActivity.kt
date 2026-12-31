package com.example

import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.Wallpaper
import com.example.ui.WallpaperViewModel
import com.example.ui.components.FloatingGlassBottomBar
import com.example.ui.components.FloatingGlassHeader
import com.example.ui.components.HelloOpeningOverlay
import com.example.ui.components.StudioTab
import com.example.ui.components.decodeAndCacheThumbnail
import com.example.ui.components.decodeScaledBitmapForDisplay
import com.example.ui.components.launchLiveWallpaperPicker
import com.example.ui.components.prewarmWallpaperPalette
import com.example.ui.components.rememberWallpaperPalette
import com.example.ui.feedback.rememberStudioFeedback
import com.example.ui.feedback.warmUpStudioAudio
import com.example.ui.screens.ApplyConfigWindow
import com.example.ui.screens.DiscoverFloatingControls
import com.example.ui.screens.DiscoverScreen
import com.example.ui.screens.EngineScreen
import com.example.ui.screens.ExperienceHeaderToggle
import com.example.ui.screens.ExperiencePreviewState
import com.example.ui.screens.ExperienceScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.StudioAccentBlue
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Target a rock-steady 60 Hz UI refresh (no chasing 90/120 Hz)
        window.attributes = window.attributes.apply {
            preferredRefreshRate = 60f
        }
        setContent {
            MyApplicationTheme {
                WallsInfinitApp()
            }
        }
    }
}

@Composable
private fun WallsInfinitApp(
    viewModel: WallpaperViewModel = viewModel()
) {
    val context = LocalContext.current
    val feedback = rememberStudioFeedback()
    val coroutineScope = rememberCoroutineScope()

    val wallpapers by viewModel.wallpapersState.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()

    val activeWallpaper = remember(wallpapers, settings) {
        wallpapers.firstOrNull { it.id == settings?.activeWallpaperId }
            ?: wallpapers.firstOrNull()
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { StudioTab.entries.size })
    val selectedTab = StudioTab.entries[pagerState.currentPage]
    var isNavBarVisible by remember { mutableStateOf(true) }
    var selectedIds by remember { mutableStateOf(setOf<Int>()) }
    var selectionSeeded by remember { mutableStateOf(false) }

    // Opening handwriting animation & staged startup:
    // Keep heavy Haze/pager composition unmounted while the 3.4s cursive write plays
    // so the animation gets 100% of the GPU/UI thread with zero stutter.
    var showOpeningOverlay by remember { mutableStateOf(true) }
    var mountStudioContent by remember { mutableStateOf(false) }
    var isPrewarmReady by remember { mutableStateOf(false) }

    // Seed initial multi-selection from persisted enabled wallpapers once loaded
    LaunchedEffect(wallpapers) {
        if (!selectionSeeded && wallpapers.isNotEmpty()) {
            val enabled = wallpapers.filter { it.isEnabled }.map { it.id }.toSet()
            selectedIds = enabled
            selectionSeeded = true
        } else if (selectionSeeded) {
            val validIds = wallpapers.map { it.id }.toSet()
            val pruned = selectedIds.intersect(validIds)
            if (pruned.size != selectedIds.size) {
                selectedIds = pruned
            }
        }
    }

    // Gentle low-priority IO pre-warming during the calm 3.4s opening animation:
    // paced with small gaps so decoding thumbnails never spikes CPU/GC during the cursive stroke.
    LaunchedEffect(wallpapers.isNotEmpty()) {
        if (isPrewarmReady) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            warmUpStudioAudio(context)
            if (wallpapers.isNotEmpty()) {
                for (wp in wallpapers) {
                    decodeAndCacheThumbnail(context, wp)
                    prewarmWallpaperPalette(context, wp)
                    yield()
                    delay(24L)
                }
            }
        }
        if (wallpapers.isNotEmpty()) {
            isPrewarmReady = true
        }
    }
    // Hard safety cap matching the brisk ~1.15s cursive opening animation
    LaunchedEffect(Unit) {
        delay(1600L)
        isPrewarmReady = true
    }

    var showApplyWindow by remember { mutableStateOf(false) }
    var isApplying by remember { mutableStateOf(false) }
    var applyError by remember { mutableStateOf<String?>(null) }

    var experiencePreviewState by remember {
        mutableStateOf(
            ExperiencePreviewState(
                wallpaperId = null,
                targetScreen = "home",
                overrideEffectKey = null
            )
        )
    }

    // Always restore bottom nav when switching tabs
    LaunchedEffect(pagerState.currentPage) {
        isNavBarVisible = true
    }

    // Back gesture closes dedicated Apply window first, otherwise returns from secondary tabs to Discover
    BackHandler(enabled = showApplyWindow || selectedTab != StudioTab.Discover) {
        when {
            showApplyWindow && !isApplying -> {
                showApplyWindow = false
                applyError = null
            }
            selectedTab != StudioTab.Discover -> {
                coroutineScope.launch {
                    pagerState.animateScrollToPage(
                        page = StudioTab.Discover.ordinal,
                        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
                    )
                }
            }
        }
    }

    // Zero-permission Photo Picker for adding custom wallpapers from device
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        uris.forEachIndexed { index, uri ->
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Picker provider may only grant transient read access
            }
            val label = "Custom ${wallpapers.count { it.isCustom } + index + 1}"
            viewModel.addCustomWallpaper(title = label, uriString = uri.toString())
        }
        Toast.makeText(
            context,
            if (uris.size == 1) "Added 1 wallpaper" else "Added ${uris.size} wallpapers",
            Toast.LENGTH_SHORT
        ).show()
    }

    // Two clean Haze 1.7.2 states to guarantee zero ancestor/descendant feedback loops:
    // - backdropHazeState: strictly Layer 1 (AmbientWallpaperBackdrop) -> blurred by Engine glass cards
    // - chromeHazeState: Layer 1 (zIndex=0f) + Layer 2 screens (zIndex=1f) -> blurred by floating Header, Bottom Bar, and Discover controls
    val backdropHazeState = rememberHazeState()
    val chromeHazeState = rememberHazeState()

    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomContentPadding = navBarBottom + if (selectedTab == StudioTab.Discover) 160.dp else 102.dp

    val navScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val dy = available.y
                if (dy < -8f && isNavBarVisible) {
                    // User scrolls up to view more further down -> vanish bottom nav completely below screen
                    isNavBarVisible = false
                } else if (dy > 8f && !isNavBarVisible) {
                    // User scrolls down -> bring bottom nav back
                    isNavBarVisible = true
                }
                return Offset.Zero
            }
        }
    }

    val selectedWallpapers = remember(wallpapers, selectedIds) {
        wallpapers.filter { it.id in selectedIds }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
    ) {
        val headerHeight = maxHeight / 7f
        val topContentPadding = headerHeight + 8.dp

        if (mountStudioContent) {
            // Layer 1: Static 3-light palette backdrop behind all glass surfaces (zero continuous Haze invalidation)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(state = backdropHazeState, zIndex = 0f)
                    .hazeSource(state = chromeHazeState, zIndex = 0f)
            ) {
                AmbientStudioBackdrop(activeWallpaper = activeWallpaper)
            }

            // Layer 2: Active screen content (sits behind floating glass header & bottom nav)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(navScrollConnection)
                    .hazeSource(state = chromeHazeState, zIndex = 1f)
            ) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                when (StudioTab.entries[page]) {
                    StudioTab.Discover -> {
                        DiscoverScreen(
                            wallpapers = wallpapers,
                            selectedIds = selectedIds,
                            activeWallpaperId = settings?.activeWallpaperId,
                            topContentPadding = topContentPadding,
                            bottomContentPadding = bottomContentPadding,
                            onToggleSelection = { wp ->
                                selectedIds = if (wp.id in selectedIds) {
                                    selectedIds - wp.id
                                } else {
                                    selectedIds + wp.id
                                }
                            },
                            onToggleFavorite = { wp ->
                                viewModel.toggleWallpaperFavorite(wp.id)
                            },
                            onDeleteWallpaper = { wp ->
                                selectedIds = selectedIds - wp.id
                                viewModel.deleteWallpaper(wp.id)
                            }
                        )
                    }
                    StudioTab.Experience -> {
                        ExperienceScreen(
                            wallpapers = wallpapers,
                            activeWallpaper = activeWallpaper,
                            settings = settings,
                            previewState = experiencePreviewState,
                            onPreviewStateChange = { experiencePreviewState = it },
                            topContentPadding = topContentPadding,
                            bottomContentPadding = bottomContentPadding,
                            isActive = !showOpeningOverlay && selectedTab == StudioTab.Experience
                        )
                    }
                    StudioTab.Engine -> {
                        EngineScreen(
                            settings = settings,
                            wallpapers = wallpapers,
                            hazeState = backdropHazeState,
                            topContentPadding = topContentPadding,
                            bottomContentPadding = bottomContentPadding,
                            onUpdateTargetFps = viewModel::updateTargetFps,
                            onUpdateInterval = viewModel::updateInterval,
                            onUpdateBatterySaver = viewModel::updateBatterySaver,
                            onCycleNow = viewModel::forceCycleWallpaper,
                            isActive = !showOpeningOverlay && selectedTab == StudioTab.Engine
                        )
                    }
                }
            }
        }

        // Layer 3: Seamless frosted-glass top header covering 1/7th of screen (SIBLING of Layer 2 hazeSource!)
        FloatingGlassHeader(
            hazeState = chromeHazeState,
            headerHeight = headerHeight,
            modifier = Modifier.align(Alignment.TopCenter),
            trailing = if (selectedTab == StudioTab.Experience) {
                {
                    ExperienceHeaderToggle(
                        previewState = experiencePreviewState,
                        onPreviewStateChange = { experiencePreviewState = it }
                    )
                }
            } else null
        )

        // Layer 3b: Discover floating `+` and persistent `Apply (N)` controls glide on GPU translationY
        // (zero layout/measure pass during scroll hide/show for buttery scrolling)
        val density = LocalDensity.current
        val maxShiftPx = remember(density) { with(density) { 74.dp.toPx() } }
        val discoverShiftPx by animateFloatAsState(
            targetValue = if (isNavBarVisible) 0f else maxShiftPx,
            animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
            label = "discover_controls_translation"
        )
        AnimatedVisibility(
            visible = selectedTab == StudioTab.Discover && !showApplyWindow,
            enter = fadeIn(tween(180)) + slideInVertically { it / 2 },
            exit = fadeOut(tween(140)) + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .graphicsLayer { translationY = discoverShiftPx }
        ) {
            DiscoverFloatingControls(
                selectedCount = selectedIds.size,
                hazeState = chromeHazeState,
                bottomNavClearance = 92.dp,
                onAddClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onApplyClick = {
                    applyError = null
                    showApplyWindow = true
                }
            )
        }

        // Layer 3c: Unified floating glass navigation pill (vanishes below screen when scrolling up)
        AnimatedVisibility(
            visible = isNavBarVisible && !showApplyWindow,
            enter = slideInVertically(
                animationSpec = tween(260, easing = FastOutSlowInEasing),
                initialOffsetY = { it + it / 2 }
            ),
            exit = slideOutVertically(
                animationSpec = tween(240, easing = FastOutSlowInEasing),
                targetOffsetY = { it + it / 2 }
            ),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            FloatingGlassBottomBar(
                selectedTab = selectedTab,
                onTabSelected = { target ->
                    isNavBarVisible = true
                    coroutineScope.launch {
                        pagerState.animateScrollToPage(
                            page = target.ordinal,
                            animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing)
                        )
                    }
                },
                hazeState = chromeHazeState
            )
        }

        // Layer 4: Frosted-glass Apply configuration window blurring the underlying screen
        AnimatedVisibility(
            visible = showApplyWindow,
            enter = fadeIn(tween(200)) + scaleIn(tween(220, easing = FastOutSlowInEasing), initialScale = 0.94f),
            exit = fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.96f)
        ) {
            ApplyConfigWindow(
                selectedWallpapers = selectedWallpapers,
                settings = settings,
                isApplying = isApplying,
                errorMessage = applyError,
                backgroundHazeState = chromeHazeState,
                onDismiss = {
                    if (!isApplying) {
                        showApplyWindow = false
                        applyError = null
                    }
                },
                onIntervalChanged = viewModel::updateInterval,
                onConfirmApply = { homeAnim, lockAnim, zoomEnabled, homeB, lockB, speed, intensity, rotationInterval, density ->
                    if (isApplying || selectedWallpapers.isEmpty()) return@ApplyConfigWindow
                    isApplying = true
                    applyError = null
                    coroutineScope.launch {
                        val targetActiveId = activeWallpaper?.id?.takeIf { it in selectedIds }
                            ?: selectedWallpapers.first().id
                        val saved = try {
                            viewModel.applyConfiguration(
                                selectedIds = selectedIds,
                                activeId = targetActiveId,
                                homeAnimation = homeAnim,
                                lockAnimation = lockAnim,
                                entranceZoomEnabled = zoomEnabled,
                                homeBrightness = homeB,
                                lockBrightness = lockB,
                                animationSpeed = speed,
                                motionIntensity = intensity,
                                changeInterval = rotationInterval,
                                effectDensity = density
                            )
                        } catch (e: Exception) {
                            applyError = e.localizedMessage ?: "Failed to save configuration"
                            false
                        }
                        isApplying = false
                        if (saved) {
                            feedback.playWallpaperApplied()
                            showApplyWindow = false
                            // Immediately launch system live wallpaper picker — zero artificial delays
                            launchLiveWallpaperPicker(context)
                        } else if (applyError == null) {
                            applyError = "Settings are still initializing. Please try again."
                        }
                    }
                }
            )
        }

        }

        // Layer 5: Apple "hello"-inspired dark handwriting opening animation (non-AMOLED safe)
        if (showOpeningOverlay) {
            HelloOpeningOverlay(
                isPrewarmReady = isPrewarmReady,
                onReadyToReveal = { mountStudioContent = true },
                onFinished = {
                    mountStudioContent = true
                    showOpeningOverlay = false
                }
            )
        }
    }
}

/**
 * Calm, static 3-light ambient backdrop driven strictly by the active wallpaper's
 * extracted Expressive, Vibrant, and Material You tones (no continuous animation loop,
 * no per-frame Haze re-blurring). Colors still transition smoothly whenever the user
 * picks a different active wallpaper, and the cached radial gradients refract softly
 * through every frosted glass surface across Discover, Experience, and Engine.
 */
@Composable
private fun AmbientStudioBackdrop(activeWallpaper: Wallpaper?) {
    val palette = rememberWallpaperPalette(activeWallpaper)
    val cExpressive by animateColorAsState(
        targetValue = palette.expressive,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "ambient_expressive"
    )
    val cVibrant by animateColorAsState(
        targetValue = palette.vibrant,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "ambient_vibrant"
    )
    val cMaterialYou by animateColorAsState(
        targetValue = palette.materialYou,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "ambient_material_you"
    )

    Spacer(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E1219))
            .drawWithCache {
                val w = size.width
                val h = size.height

                // Fixed, artistically balanced anchor positions for crisp static refraction
                val p1 = Offset(w * 0.18f, h * 0.18f)
                val r1 = w * 0.90f
                val b1 = Brush.radialGradient(
                    colors = listOf(
                        cExpressive.copy(alpha = 0.44f),
                        cExpressive.copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = p1,
                    radius = r1
                )

                val p2 = Offset(w * 0.86f, h * 0.46f)
                val r2 = w * 0.88f
                val b2 = Brush.radialGradient(
                    colors = listOf(
                        cVibrant.copy(alpha = 0.36f),
                        cVibrant.copy(alpha = 0.11f),
                        Color.Transparent
                    ),
                    center = p2,
                    radius = r2
                )

                val p3 = Offset(w * 0.34f, h * 0.84f)
                val r3 = w * 0.86f
                val b3 = Brush.radialGradient(
                    colors = listOf(
                        cMaterialYou.copy(alpha = 0.30f),
                        cMaterialYou.copy(alpha = 0.09f),
                        Color.Transparent
                    ),
                    center = p3,
                    radius = r3
                )

                onDrawBehind {
                    drawCircle(brush = b1, center = p1, radius = r1)
                    drawCircle(brush = b2, center = p2, radius = r2)
                    drawCircle(brush = b3, center = p3, radius = r3)
                }
            }
    )
}
