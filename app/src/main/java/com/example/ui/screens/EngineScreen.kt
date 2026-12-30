package com.example.ui.screens

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.example.data.AppSettings
import com.example.data.Wallpaper
import com.example.service.MotionWallpaperService
import com.example.ui.components.WallpaperBitmapCache
import com.example.ui.feedback.rememberStudioFeedback
import com.example.ui.feedback.springPressScale
import com.example.ui.glass.PureHazeGlassStyle
import com.example.ui.glass.frostedGlass
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianHairline
import com.example.ui.theme.ObsidianSheet
import com.example.ui.theme.StudioAccentBlue
import com.example.ui.theme.StudioAccentSoft
import com.example.ui.theme.StudioStatusAmber
import com.example.ui.theme.StudioStatusEmerald
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.StudioTextTertiary
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun EngineScreen(
    settings: AppSettings?,
    wallpapers: List<Wallpaper>,
    hazeState: HazeState,
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    onUpdateTargetFps: (Int) -> Unit,
    onUpdateInterval: (String) -> Unit,
    onUpdateBatterySaver: (Boolean, Int) -> Unit,
    onCycleNow: () -> Unit,
    isActive: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val feedback = rememberStudioFeedback()
    var showIntegrityDialog by remember { mutableStateOf(false) }
    var showIntervalMenu by remember { mutableStateOf(false) }

    // Real system & memory telemetry
    val targetFps = settings?.targetFps ?: 60
    val frameBudgetMs = remember(targetFps) { 1000f / targetFps.coerceAtLeast(15) }
    val effectDensity = settings?.effectDensity ?: 1.0f
    val batterySavingEnabled = settings?.batterySavingEnabled ?: true
    val batteryStopPercent = settings?.batteryStopPercent ?: 30
    val changeInterval = settings?.changeInterval ?: "1h"

    // Local slider state: keep drags strictly local, persist to Room only when interaction finishes
    var sliderBatteryPercent by remember { mutableIntStateOf(batteryStopPercent) }
    var isDraggingBatterySlider by remember { mutableStateOf(false) }
    LaunchedEffect(batteryStopPercent, isDraggingBatterySlider) {
        if (!isDraggingBatterySlider) {
            sliderBatteryPercent = batteryStopPercent
        }
    }

    var batteryLevel by remember { mutableIntStateOf(100) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var usedHeapMb by remember { mutableIntStateOf(readUsedHeapMb()) }
    var isEngineBound by remember { mutableStateOf(MotionWallpaperService.isEngineBound) }
    var isBatteryUnrestricted by remember(context) { mutableStateOf(false) }

    // Track STARTED state so Engine stops ALL polling & receivers when backgrounded or off-tab
    var isLifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner, isActive, context) {
        val observer = LifecycleEventObserver { _, event ->
            isLifecycleStarted = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (event == Lifecycle.Event.ON_RESUME && isActive) {
                isBatteryUnrestricted = readBatteryUnrestricted(context)
                batteryLevel = readBatteryLevel(context)
                isEngineBound = MotionWallpaperService.isEngineBound
                usedHeapMb = readUsedHeapMb()
                nowMillis = System.currentTimeMillis()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (isActive && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            isBatteryUnrestricted = readBatteryUnrestricted(context)
        }
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Event-driven battery updates strictly while visible on Engine tab (zero polling IPC!)
    DisposableEffect(context, isActive, isLifecycleStarted) {
        if (!isActive || !isLifecycleStarted) {
            return@DisposableEffect onDispose {}
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    if (level >= 0 && scale > 0) {
                        batteryLevel = (level * 100) / scale
                    }
                }
            }
        }
        val sticky = ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        if (sticky != null) {
            val level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0) {
                batteryLevel = (level * 100) / scale
            }
        }
        onDispose {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
                // Already unregistered
            }
        }
    }

    // Lightweight in-process UI ticker strictly while Engine tab is visible AND app is STARTED
    LaunchedEffect(lifecycleOwner, isActive) {
        if (!isActive) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                nowMillis = System.currentTimeMillis()
                usedHeapMb = readUsedHeapMb()
                isEngineBound = MotionWallpaperService.isEngineBound
                delay(1000L)
            }
        }
    }

    val hasSetWallpaperPerm = remember(context) {
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.SET_WALLPAPER) == PackageManager.PERMISSION_GRANTED
    }
    val glEsVersion = remember(context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        am?.deviceConfigurationInfo?.glEsVersion ?: "2.0"
    }
    val supportsGlEs2 = remember(context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        (am?.deviceConfigurationInfo?.reqGlEsVersion ?: 0) >= 0x20000
    }
    val displayBudget = remember(context) {
        WallpaperBitmapCache.targetBudgetForDisplay(context.resources)
    }

    val countdownText = remember(changeInterval, settings?.lastChangeTime, nowMillis) {
        formatRotationCountdown(changeInterval, settings?.lastChangeTime ?: nowMillis, nowMillis)
    }

    val efficiencyScore = remember(targetFps, effectDensity, batterySavingEnabled) {
        val fpsPenalty = when {
            targetFps >= 90 -> 14
            targetFps >= 60 -> 6
            else -> 0
        }
        val densityPenalty = ((effectDensity - 1.0f).coerceAtLeast(0f) * 12f).roundToInt()
        val saverBonus = if (batterySavingEnabled) 4 else 0
        (98 - fpsPenalty - densityPenalty + saverBonus).coerceIn(68, 99)
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
                .testTag("engine_screen_list"),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = topContentPadding,
                bottom = bottomContentPadding
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Live Engine & Performance Status
            item {
                EngineGlassCard(hazeState = hazeState) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(if (isEngineBound) StudioStatusEmerald else StudioStatusAmber)
                            )
                            Text(
                                text = if (isEngineBound) "Engine Active" else "Engine Ready",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = StudioTextPrimary
                            )
                        }
                        Text(
                            text = "${efficiencyScore}% eff.",
                            style = MaterialTheme.typography.labelLarge,
                            color = StudioAccentSoft
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricTile(
                            label = "FRAME BUDGET",
                            value = String.format(Locale.US, "%.1f ms", frameBudgetMs),
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "APP HEAP",
                            value = "$usedHeapMb MB",
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "BATTERY",
                            value = "$batteryLevel%",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 2. Selectable Target FPS
            item {
                EngineGlassCard(hazeState = hazeState) {
                    CardHeader(
                        icon = Icons.Rounded.Speed,
                        title = "Target Frame Rate",
                        trailingText = "$targetFps FPS"
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        listOf(30 to "Calm", 60 to "Balanced", 90 to "Fluid").forEach { (fps, hint) ->
                            val isSelected = targetFps == fps
                            val bg by animateColorAsState(
                                targetValue = if (isSelected) StudioAccentBlue.copy(alpha = 0.24f) else ObsidianElevated.copy(alpha = 0.72f),
                                animationSpec = tween(160),
                                label = "fps_bg"
                            )
                            val border by animateColorAsState(
                                targetValue = if (isSelected) StudioAccentBlue.copy(alpha = 0.85f) else ObsidianHairline,
                                animationSpec = tween(160),
                                label = "fps_border"
                            )
                            val fpsInteraction = remember { MutableInteractionSource() }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 56.dp)
                                    .springPressScale(fpsInteraction, pressedScale = 0.94f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(bg)
                                    .border(1.dp, border, RoundedCornerShape(16.dp))
                                    .clickable(
                                        interactionSource = fpsInteraction,
                                        indication = null
                                    ) {
                                        feedback.playButtonTick()
                                        onUpdateTargetFps(fps)
                                    }
                                    .padding(vertical = 10.dp)
                                    .testTag("engine_fps_$fps"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "$fps",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 18.sp
                                    ),
                                    color = if (isSelected) StudioTextPrimary else StudioTextSecondary
                                )
                                Text(
                                    text = hint,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) StudioAccentSoft else StudioTextTertiary
                                )
                            }
                        }
                    }
                }
            }

            // 3. Smart Resolution & Cache (4K handling)
            item {
                val srcW = WallpaperBitmapCache.lastSourceWidth
                val srcH = WallpaperBitmapCache.lastSourceHeight
                val dstW = WallpaperBitmapCache.lastDecodedWidth
                val dstH = WallpaperBitmapCache.lastDecodedHeight
                val cacheUsedMb = WallpaperBitmapCache.cacheUsedKb() / 1024f
                val cacheMaxMb = WallpaperBitmapCache.cacheMaxKb() / 1024f
                val wasDownsampled = srcW > dstW || srcH > dstH

                EngineGlassCard(hazeState = hazeState) {
                    CardHeader(
                        icon = Icons.Rounded.Memory,
                        title = "Smart Scaling & Cache",
                        trailingText = if (wasDownsampled) "4K Scaled" else "Optimal"
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    InfoLine(
                        label = "Display Decode Budget",
                        value = "${displayBudget.first} × ${displayBudget.second} px"
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    InfoLine(
                        label = "Last Active Decode",
                        value = if (dstW > 0 && dstH > 0) {
                            if (wasDownsampled) "$srcW×$srcH → $dstW×$dstH"
                            else "$dstW × $dstH px"
                        } else {
                            "Awaiting render"
                        }
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    InfoLine(
                        label = "LRU Bitmap Cache",
                        value = String.format(Locale.US, "%.1f / %.0f MB  ·  %d hits", cacheUsedMb, cacheMaxMb, WallpaperBitmapCache.cacheHits)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    InfoLine(
                        label = "Oversized Images Scaled",
                        value = "${WallpaperBitmapCache.downsampledCount}"
                    )
                }
            }

            // 4. Rotation Schedule
            item {
                EngineGlassCard(hazeState = hazeState) {
                    CardHeader(
                        icon = Icons.Rounded.Schedule,
                        title = "Rotation Schedule",
                        trailingText = countdownText
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            val intervalInteraction = remember { MutableInteractionSource() }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .springPressScale(intervalInteraction, pressedScale = 0.96f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(ObsidianElevated.copy(alpha = 0.72f))
                                    .border(1.dp, ObsidianHairline, RoundedCornerShape(14.dp))
                                    .clickable(
                                        interactionSource = intervalInteraction,
                                        indication = null
                                    ) {
                                        feedback.playButtonTick()
                                        showIntervalMenu = true
                                    }
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = intervalLabel(changeInterval),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = StudioTextPrimary
                                )
                                Text(
                                    text = "Change",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StudioAccentSoft
                                )
                            }
                            DropdownMenu(
                                expanded = showIntervalMenu,
                                onDismissRequest = { showIntervalMenu = false },
                                modifier = Modifier
                                    .background(ObsidianSheet)
                                    .border(1.dp, ObsidianHairline, RoundedCornerShape(12.dp))
                            ) {
                                listOf("1h", "5h", "12h", "24h", "unlock", "manual").forEach { key ->
                                    DropdownMenuItem(
                                        text = { Text(intervalLabel(key), color = StudioTextPrimary) },
                                        onClick = {
                                            feedback.playButtonTick()
                                            onUpdateInterval(key)
                                            showIntervalMenu = false
                                        }
                                    )
                                }
                            }
                        }

                        val cycleInteraction = remember { MutableInteractionSource() }
                        Button(
                            onClick = {
                                feedback.playButtonTick()
                                onCycleNow()
                            },
                            interactionSource = cycleInteraction,
                            enabled = wallpapers.any { it.isEnabled },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White.copy(alpha = 0.10f),
                                contentColor = StudioTextPrimary
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .springPressScale(cycleInteraction, pressedScale = 0.94f)
                                .testTag("engine_cycle_now_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Cycle wallpaper now",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Cycle", fontSize = 13.sp)
                        }
                    }
                }
            }

            // 5. Battery Guardian & Effect Density
            item {
                EngineGlassCard(hazeState = hazeState) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BatterySaver,
                                contentDescription = null,
                                tint = if (batterySavingEnabled) StudioAccentSoft else StudioTextTertiary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Battery Guardian",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                                color = StudioTextPrimary
                            )
                        }
                        Switch(
                            checked = batterySavingEnabled,
                            onCheckedChange = {
                                feedback.playButtonTick()
                                onUpdateBatterySaver(it, sliderBatteryPercent)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = StudioAccentBlue,
                                uncheckedThumbColor = StudioTextSecondary,
                                uncheckedTrackColor = Color.White.copy(alpha = 0.08f)
                            ),
                            modifier = Modifier.testTag("engine_battery_guardian_switch")
                        )
                    }

                    if (batterySavingEnabled) {
                        Spacer(modifier = Modifier.height(6.dp))
                        InfoLine(label = "Pause animations below", value = "$sliderBatteryPercent%")
                        Slider(
                            value = sliderBatteryPercent.toFloat().coerceIn(15f, 45f),
                            onValueChange = {
                                isDraggingBatterySlider = true
                                sliderBatteryPercent = it.roundToInt().coerceIn(15, 45)
                            },
                            onValueChangeFinished = {
                                isDraggingBatterySlider = false
                                val finalPercent = sliderBatteryPercent
                                if (finalPercent != batteryStopPercent) {
                                    onUpdateBatterySaver(true, finalPercent)
                                }
                            },
                            valueRange = 15f..45f,
                            colors = SliderDefaults.colors(
                                thumbColor = StudioTextPrimary,
                                activeTrackColor = StudioAccentBlue,
                                inactiveTrackColor = Color.White.copy(alpha = 0.12f)
                            ),
                            modifier = Modifier.testTag("engine_battery_threshold_slider")
                        )
                    }
                }
            }

            // 6. Capabilities & Granted Features
            item {
                EngineGlassCard(hazeState = hazeState) {
                    CardHeader(
                        icon = Icons.Rounded.VerifiedUser,
                        title = "Capabilities",
                        trailingText = "GL ES $glEsVersion"
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    CapabilityRow(
                        label = "Wallpaper Permission",
                        granted = hasSetWallpaperPerm,
                        statusText = if (hasSetWallpaperPerm) "Granted" else "Missing"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    CapabilityRow(
                        label = "Battery Optimization",
                        granted = isBatteryUnrestricted,
                        statusText = if (isBatteryUnrestricted) "Unrestricted" else "Manage",
                        onClick = {
                            feedback.playButtonTick()
                            openBatterySettings(context)
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    CapabilityRow(
                        label = "OpenGL ES Rain Glass",
                        granted = supportsGlEs2,
                        statusText = if (supportsGlEs2) "Available" else "Unavailable"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    CapabilityRow(
                        label = "AGSL Reflective Glass",
                        granted = Build.VERSION.SDK_INT >= 33,
                        statusText = if (Build.VERSION.SDK_INT >= 33) "Shader" else "Fallback"
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    TextButton(
                        onClick = {
                            feedback.playButtonTick()
                            showIntegrityDialog = true
                        },
                        modifier = Modifier
                            .align(Alignment.End)
                            .height(48.dp)
                            .testTag("engine_integrity_button")
                    ) {
                        Text("Run Integrity Check", color = StudioAccentSoft)
                    }
                }
            }
        }
    }

    if (showIntegrityDialog) {
        IntegrityDialog(
            wallpapersCount = wallpapers.size,
            enabledCount = wallpapers.count { it.isEnabled },
            isEngineBound = isEngineBound,
            supportsGlEs2 = supportsGlEs2,
            glEsVersion = glEsVersion,
            isBatteryUnrestricted = isBatteryUnrestricted,
            onDismiss = { showIntegrityDialog = false }
        )
    }
}

@Composable
private fun EngineGlassCard(
    hazeState: HazeState,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .frostedGlass(
                hazeState = hazeState,
                radius = 24.dp,
                style = PureHazeGlassStyle,
                rimWidth = 2.2.dp
            )
            .padding(18.dp)
    ) {
        content()
    }
}

@Composable
private fun CardHeader(
    icon: ImageVector,
    title: String,
    trailingText: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = StudioAccentSoft,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = StudioTextPrimary
            )
        }
        Text(
            text = trailingText,
            style = MaterialTheme.typography.labelMedium,
            color = StudioTextSecondary
        )
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(0.75.dp, ObsidianHairline, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp,
                letterSpacing = 0.7.sp
            ),
            color = StudioTextTertiary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp
            ),
            color = StudioTextPrimary
        )
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = StudioTextSecondary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = StudioTextPrimary
        )
    }
}

@Composable
private fun CapabilityRow(
    label: String,
    granted: Boolean,
    statusText: String,
    onClick: (() -> Unit)? = null
) {
    val rowModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .clip(RoundedCornerShape(14.dp))
        .background(Color.White.copy(alpha = 0.04f))
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .padding(horizontal = 14.dp, vertical = 10.dp)

    Row(
        modifier = rowModifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = StudioTextPrimary
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (granted) StudioStatusEmerald else StudioStatusAmber,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = if (granted) StudioStatusEmerald else StudioStatusAmber
            )
        }
    }
}

@Composable
private fun IntegrityDialog(
    wallpapersCount: Int,
    enabledCount: Int,
    isEngineBound: Boolean,
    supportsGlEs2: Boolean,
    glEsVersion: String,
    isBatteryUnrestricted: Boolean,
    onDismiss: () -> Unit
) {
    val feedback = rememberStudioFeedback()
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = ObsidianSheet,
            shape = RoundedCornerShape(26.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, ObsidianHairline, RoundedCornerShape(26.dp))
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Engine Integrity",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = StudioTextPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                InfoLine("Library Wallpapers", "$wallpapersCount total  ·  $enabledCount selected")
                InfoLine("Live Service", if (isEngineBound) "Bound" else "Idle")
                InfoLine("OpenGL ES", if (supportsGlEs2) "$glEsVersion ready" else "Fallback")
                InfoLine("Battery Policy", if (isBatteryUnrestricted) "Unrestricted" else "System managed")
                InfoLine("Bitmap Cache", "${WallpaperBitmapCache.cacheUsedKb() / 1024} / ${WallpaperBitmapCache.cacheMaxKb() / 1024} MB")
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        feedback.playButtonTick()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StudioAccentBlue,
                        contentColor = ObsidianCanvas
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Done", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private fun intervalLabel(key: String): String = when (key) {
    "1h" -> "Every 1 hour"
    "5h" -> "Every 5 hours"
    "12h" -> "Every 12 hours"
    "24h" -> "Every 24 hours"
    "unlock" -> "On unlock"
    "manual" -> "Manual only"
    else -> "Every 1 hour"
}

private fun formatRotationCountdown(interval: String, lastChangeMs: Long, nowMs: Long): String {
    val periodMs = when (interval) {
        "1h" -> 3_600_000L
        "5h" -> 18_000_000L
        "12h" -> 43_200_000L
        "24h" -> 86_400_000L
        "unlock" -> return "Next unlock"
        "manual" -> return "Manual"
        else -> 3_600_000L
    }
    val remainingSec = (((lastChangeMs + periodMs) - nowMs) / 1000L).coerceAtLeast(0L)
    val h = remainingSec / 3600L
    val m = (remainingSec % 3600L) / 60L
    val s = remainingSec % 60L
    return if (h > 0) String.format(Locale.US, "%dh %02dm", h, m)
    else String.format(Locale.US, "%02dm %02ds", m, s)
}

private fun readBatteryUnrestricted(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    return pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
}

private fun readBatteryLevel(context: Context): Int {
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    return if (level >= 0 && scale > 0) (level * 100) / scale else 100
}

private fun readUsedHeapMb(): Int {
    val rt = Runtime.getRuntime()
    return ((rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)).toInt()
}

private fun openBatterySettings(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        try {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (_: Exception) {
            // No settings handler available on this device profile
        }
    }
}
