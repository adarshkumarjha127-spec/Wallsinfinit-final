package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AppSettings
import com.example.data.Wallpaper
import com.example.ui.components.availableMotionStyles
import com.example.ui.components.decodeScaledBitmapForDisplay
import com.example.ui.components.styleOptionForKey
import com.example.ui.feedback.rememberStudioFeedback
import com.example.ui.feedback.springPressScale
import com.example.ui.glass.frostedGlass
import com.example.ui.glass.liquidGlassBorder
import com.example.ui.glass.liquidGlassLensOverlay
import com.example.ui.glass.liquidGlassSurface
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianHairline
import com.example.ui.theme.ObsidianSheet
import com.example.ui.theme.StudioAccentBlue
import com.example.ui.theme.StudioAccentSoft
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val rotationOptions = listOf(
    "1h" to "Every 1 hour",
    "5h" to "Every 5 hours",
    "12h" to "Every 12 hours",
    "24h" to "Every 24 hours",
    "unlock" to "On unlock",
    "manual" to "Manual only"
)

private val HighBlurLiquidDropdownStyle = HazeStyle(
    backgroundColor = ObsidianSheet.copy(alpha = 0.68f),
    tints = listOf(HazeTint(ObsidianSheet.copy(alpha = 0.58f))),
    blurRadius = 38.dp,
    noiseFactor = 0.035f
)

private val ApplyWindowFrostedStyle = HazeStyle(
    backgroundColor = ObsidianSheet.copy(alpha = 0.42f),
    tints = listOf(HazeTint(ObsidianSheet.copy(alpha = 0.36f))),
    blurRadius = 26.dp,
    noiseFactor = 0.03f
)

private enum class ActiveApplyDropdown(
    val title: String,
    val testTagPrefix: String
) {
    Lock("Lock Screen Effect", "apply_lock_dropdown"),
    Home("Home Screen Effect", "apply_home_dropdown"),
    Rotation("Wallpaper Rotation", "apply_rotation_dropdown")
}

/**
 * Frosted-glass Apply configuration window floating directly over the app (not a separate page).
 * Blurs the underlying Discover/Studio screen via [backgroundHazeState] while keeping all internal
 * controls and dropdowns styled with LiquidGlass.kt optics.
 */
@Composable
fun ApplyConfigWindow(
    selectedWallpapers: List<Wallpaper>,
    settings: AppSettings?,
    isApplying: Boolean,
    errorMessage: String?,
    backgroundHazeState: HazeState? = null,
    onDismiss: () -> Unit,
    onIntervalChanged: (String) -> Unit,
    onConfirmApply: (
        homeAnimation: String,
        lockAnimation: String,
        entranceZoomEnabled: Boolean,
        homeBrightness: Float,
        lockBrightness: Float,
        animationSpeed: Float,
        motionIntensity: Float,
        rotationInterval: String,
        effectDensity: Float
    ) -> Unit
) {
    val firstSelected = selectedWallpapers.firstOrNull()
    var lockAnimation by remember(settings?.lockAnimationType) {
        mutableStateOf(styleOptionForKey(settings?.lockAnimationType, "sakura").key)
    }
    var homeAnimation by remember(settings?.animationType) {
        mutableStateOf(styleOptionForKey(settings?.animationType, "parallax").key)
    }
    var rotationInterval by remember(settings?.changeInterval) {
        mutableStateOf(settings?.changeInterval ?: "1h")
    }
    var entranceZoom by remember(settings?.entranceZoomEnabled) {
        mutableStateOf(settings?.entranceZoomEnabled ?: true)
    }
    var homeBrightness by remember(firstSelected?.id) {
        mutableFloatStateOf(firstSelected?.homeBrightness ?: 0f)
    }
    var lockBrightness by remember(firstSelected?.id) {
        mutableFloatStateOf(firstSelected?.lockBrightness ?: 0f)
    }
    var animationSpeed by remember(settings?.animationSpeed) {
        mutableFloatStateOf(settings?.animationSpeed ?: 1.0f)
    }
    var motionIntensity by remember(settings?.motionIntensity) {
        mutableFloatStateOf(settings?.motionIntensity ?: 1.0f)
    }
    var effectDensity by remember(settings?.effectDensity) {
        mutableFloatStateOf(settings?.effectDensity ?: 1.0f)
    }

    var activeDropdown by remember { mutableStateOf<ActiveApplyDropdown?>(null) }
    var isFineTuningExpanded by remember { mutableStateOf(false) }

    // Internal back gesture closes dropdown or collapses inline Fine Tuning before closing Apply window
    BackHandler(enabled = activeDropdown != null || isFineTuningExpanded) {
        when {
            activeDropdown != null -> activeDropdown = null
            isFineTuningExpanded -> isFineTuningExpanded = false
        }
    }

    val lockStyle = remember(lockAnimation) { styleOptionForKey(lockAnimation, "sakura") }
    val homeStyle = remember(homeAnimation) { styleOptionForKey(homeAnimation, "parallax") }
    val supportsSpeed = lockStyle.supportsSpeed || homeStyle.supportsSpeed
    val supportsDensity = lockStyle.supportsDensity || homeStyle.supportsDensity
    val supportsIntensity = lockStyle.supportsIntensity || homeStyle.supportsIntensity

    // HazeState scoped strictly to the opaque Apply window card so opened dropdowns
    // genuinely blur and refract the Apply menu itself as their sibling!
    val applyMenuHazeState = rememberHazeState()
    val feedback = rememberStudioFeedback()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .clickable(
                enabled = !isApplying && activeDropdown == null,
                onClick = onDismiss
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 22.dp),
        contentAlignment = Alignment.Center
    ) {
        // Container matching exact width of the Apply window so dropdown overlay has the same length
        Box(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
        ) {
            // Frosted-glass Apply window card (Haze + GlassRim matching the rest of the app);
            // inner Column is hazeSource for the 3 floating LiquidGlass dropdowns.
            val cardModifier = if (backgroundHazeState != null) {
                Modifier
                    .fillMaxWidth()
                    .frostedGlass(
                        hazeState = backgroundHazeState,
                        radius = 30.dp,
                        style = ApplyWindowFrostedStyle,
                        rimWidth = 2.4.dp
                    )
            } else {
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(30.dp))
                    .background(ObsidianSheet.copy(alpha = 0.90f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(30.dp))
            }

            Box(
                modifier = cardModifier
                    .clickable(enabled = false, onClick = {})
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .hazeSource(state = applyMenuHazeState)
                        .verticalScroll(rememberScrollState())
                        .padding(22.dp)
                        .testTag("apply_config_window"),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "Apply",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = (-0.5).sp
                            ),
                            color = StudioTextPrimary
                        )
                        Text(
                            text = if (selectedWallpapers.size == 1) "1 wallpaper selected"
                            else "${selectedWallpapers.size} wallpapers in rotation",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextSecondary
                        )
                    }
                    IconButton(
                        onClick = {
                            feedback.playButtonTick()
                            onDismiss()
                        },
                        enabled = !isApplying,
                        modifier = Modifier.testTag("apply_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close apply window",
                            tint = StudioTextSecondary
                        )
                    }
                }

                // Compact thumbnail strip (no text titles)
                if (selectedWallpapers.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        selectedWallpapers.take(5).forEach { wp ->
                            ConfigMiniThumbnail(wallpaper = wp)
                        }
                        if (selectedWallpapers.size > 5) {
                            Box(
                                modifier = Modifier
                                    .size(width = 36.dp, height = 48.dp)
                                    .liquidGlassSurface(cornerRadius = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "+${selectedWallpapers.size - 5}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StudioTextSecondary
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                }

                // 3 sleek thin liquid-glass dropdown triggers
                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    LiquidGlassDropdownTrigger(
                        label = "Lock Screen",
                        valueLabel = styleOptionForKey(lockAnimation, "sakura").label,
                        icon = Icons.Rounded.Lock,
                        expanded = activeDropdown == ActiveApplyDropdown.Lock,
                        onClick = {
                            feedback.playButtonTick()
                            activeDropdown = ActiveApplyDropdown.Lock
                        },
                        testTag = ActiveApplyDropdown.Lock.testTagPrefix
                    )

                    LiquidGlassDropdownTrigger(
                        label = "Home Screen",
                        valueLabel = styleOptionForKey(homeAnimation, "parallax").label,
                        icon = Icons.Rounded.Smartphone,
                        expanded = activeDropdown == ActiveApplyDropdown.Home,
                        onClick = {
                            feedback.playButtonTick()
                            activeDropdown = ActiveApplyDropdown.Home
                        },
                        testTag = ActiveApplyDropdown.Home.testTagPrefix
                    )

                    LiquidGlassDropdownTrigger(
                        label = "Rotation",
                        valueLabel = rotationOptions.firstOrNull { it.first == rotationInterval }?.second ?: "Every 1 hour",
                        icon = Icons.Rounded.Schedule,
                        expanded = activeDropdown == ActiveApplyDropdown.Rotation,
                        onClick = {
                            feedback.playButtonTick()
                            activeDropdown = ActiveApplyDropdown.Rotation
                        },
                        testTag = ActiveApplyDropdown.Rotation.testTagPrefix
                    )
                }

                // Liquid-glass toggle: Premium Entrance Zoom
                val zoomInteraction = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .springPressScale(zoomInteraction, pressedScale = 0.97f)
                        .liquidGlassSurface(
                            cornerRadius = 16.dp,
                            active = entranceZoom,
                            refraction = 0.055f,
                            edgeHighlight = 0.30f
                        )
                        .clickable(
                            interactionSource = zoomInteraction,
                            indication = null
                        ) {
                            feedback.playButtonTick()
                            entranceZoom = !entranceZoom
                        }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ZoomIn,
                            contentDescription = null,
                            tint = if (entranceZoom) Color.White else StudioTextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Premium Entrance Zoom",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.5.sp
                            ),
                            color = StudioTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Switch(
                        checked = entranceZoom,
                        onCheckedChange = {
                            feedback.playButtonTick()
                            entranceZoom = it
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = StudioAccentBlue.copy(alpha = 0.85f),
                            uncheckedThumbColor = StudioTextSecondary,
                            uncheckedTrackColor = Color.White.copy(alpha = 0.08f),
                            uncheckedBorderColor = Color.White.copy(alpha = 0.14f)
                        ),
                        modifier = Modifier.testTag("apply_entrance_zoom_toggle")
                    )
                }

                // Inline expandable Fine Tuning section (same layer, down-facing arrow)
                val fineTuningArrowRotation by animateFloatAsState(
                    targetValue = if (isFineTuningExpanded) 180f else 0f,
                    animationSpec = tween(200, easing = FastOutSlowInEasing),
                    label = "fine_tuning_arrow"
                )
                val fineTuningInteraction = remember { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassSurface(
                            cornerRadius = 18.dp,
                            active = isFineTuningExpanded,
                            refraction = 0.055f,
                            edgeHighlight = if (isFineTuningExpanded) 0.34f else 0.26f
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .springPressScale(fineTuningInteraction, pressedScale = 0.985f)
                            .clickable(
                                interactionSource = fineTuningInteraction,
                                indication = null
                            ) {
                                feedback.playButtonTick()
                                isFineTuningExpanded = !isFineTuningExpanded
                            }
                            .padding(horizontal = 16.dp)
                            .testTag("apply_fine_tuning_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = StudioAccentSoft,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Fine Tuning",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.5.sp
                                ),
                                color = StudioTextPrimary
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = if (isFineTuningExpanded) "Collapse fine tuning" else "Expand fine tuning",
                            tint = StudioTextSecondary,
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer { rotationZ = fineTuningArrowRotation }
                        )
                    }

                    AnimatedVisibility(
                        visible = isFineTuningExpanded,
                        enter = expandVertically(tween(240, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                        exit = shrinkVertically(tween(200, easing = FastOutSlowInEasing)) + fadeOut(tween(140))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                                .testTag("fine_tuning_section"),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

                            TuningSlider(
                                label = "Home Screen Brightness",
                                valueLabel = formatBrightnessPercent(homeBrightness),
                                value = homeBrightness,
                                range = -0.60f..0.40f,
                                centerValue = 0f,
                                onValueChange = { homeBrightness = it },
                                testTag = "home_brightness_slider"
                            )
                            TuningSlider(
                                label = "Lock Screen Brightness",
                                valueLabel = formatBrightnessPercent(lockBrightness),
                                value = lockBrightness,
                                range = -0.60f..0.40f,
                                centerValue = 0f,
                                onValueChange = { lockBrightness = it },
                                testTag = "lock_brightness_slider"
                            )
                            if (supportsSpeed) {
                                TuningSlider(
                                    label = "Animation Speed",
                                    valueLabel = "${((animationSpeed * 10).roundToInt() / 10f)}x",
                                    value = animationSpeed,
                                    range = 0.4f..2.0f,
                                    centerValue = 1.0f,
                                    onValueChange = { animationSpeed = it },
                                    testTag = "animation_speed_slider"
                                )
                            }
                            if (supportsDensity) {
                                TuningSlider(
                                    label = "Effect Density",
                                    valueLabel = "${((effectDensity * 10).roundToInt() / 10f)}x",
                                    value = effectDensity,
                                    range = 0.5f..2.0f,
                                    centerValue = 1.0f,
                                    onValueChange = { effectDensity = it },
                                    testTag = "effect_density_slider"
                                )
                            }
                            if (supportsIntensity) {
                                TuningSlider(
                                    label = "Effect Intensity",
                                    valueLabel = "${((motionIntensity * 10).roundToInt() / 10f)}x",
                                    value = motionIntensity,
                                    range = 0.5f..2.0f,
                                    centerValue = 1.0f,
                                    onValueChange = { motionIntensity = it },
                                    testTag = "effect_intensity_slider"
                                )
                            }
                        }
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                // Primary Liquid-Glass Apply action (plays dedicated apply chime upon save in MainActivity)
                val applyInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .springPressScale(applyInteraction, pressedScale = 0.96f)
                        .liquidGlassSurface(
                            cornerRadius = 18.dp,
                            active = true,
                            refraction = 0.075f,
                            edgeHighlight = 0.38f
                        )
                        .clickable(
                            interactionSource = applyInteraction,
                            indication = null,
                            enabled = !isApplying && selectedWallpapers.isNotEmpty()
                        ) {
                            onConfirmApply(
                                homeAnimation,
                                lockAnimation,
                                entranceZoom,
                                homeBrightness,
                                lockBrightness,
                                animationSpeed,
                                motionIntensity,
                                rotationInterval,
                                effectDensity
                            )
                        }
                        .testTag("apply_confirm_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isApplying) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Saving…",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (selectedWallpapers.size == 1) "Apply Wallpaper"
                                else "Apply (${selectedWallpapers.size})",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.5.sp
                                ),
                                color = Color.White
                            )
                        }
                    }
                }
            }
            }

            // SIBLING of Apply menu hazeSource: same-width, center-aligned, high-blur liquid-glass dropdown
            // refracting the Apply menu card right beneath it!
            AnimatedVisibility(
                visible = activeDropdown != null,
                enter = fadeIn(tween(170)) + scaleIn(tween(190, easing = FastOutSlowInEasing), initialScale = 0.94f),
                exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.96f),
                modifier = Modifier.matchParentSize()
            ) {
                val dropdown = activeDropdown
                if (dropdown != null) {
                    val options = when (dropdown) {
                        ActiveApplyDropdown.Lock,
                        ActiveApplyDropdown.Home -> availableMotionStyles.map { it.key to it.label }
                        ActiveApplyDropdown.Rotation -> rotationOptions
                    }
                    val selectedKey = when (dropdown) {
                        ActiveApplyDropdown.Lock -> lockAnimation
                        ActiveApplyDropdown.Home -> homeAnimation
                        ActiveApplyDropdown.Rotation -> rotationInterval
                    }

                    // Tap anywhere outside the centered list to close
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(30.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { activeDropdown = null }
                            )
                            .padding(horizontal = 22.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        // Exact same width ("same length") as the main Apply menu's inner dropdown row
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .hazeEffect(state = applyMenuHazeState, style = HighBlurLiquidDropdownStyle)
                                .liquidGlassLensOverlay(cornerRadius = 22.dp, edgeHighlight = 0.38f)
                                .clickable(enabled = false, onClick = {})
                                .padding(horizontal = 8.dp, vertical = 10.dp)
                                .testTag("${dropdown.testTagPrefix}_panel"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = dropdown.title.uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 1.2.sp,
                                    shadow = Shadow(
                                        color = Color.Black.copy(alpha = 0.45f),
                                        offset = Offset(0f, 1f),
                                        blurRadius = 6f
                                    )
                                ),
                                color = Color.White.copy(alpha = 0.72f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 5.dp)
                            )
                            HorizontalDivider(
                                color = Color.White.copy(alpha = 0.12f),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)
                            )
                            options.forEach { (key, title) ->
                                val isSelected = key == selectedKey
                                val itemInteraction = remember { MutableInteractionSource() }
                                // Concentric corner radius: outer panel (22.dp) - horizontal padding (8.dp) = 14.dp
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .springPressScale(itemInteraction, pressedScale = 0.965f)
                                        .clickable(
                                            interactionSource = itemInteraction,
                                            indication = null
                                        ) {
                                            feedback.playButtonTick()
                                            when (dropdown) {
                                                ActiveApplyDropdown.Lock -> lockAnimation = key
                                                ActiveApplyDropdown.Home -> homeAnimation = key
                                                ActiveApplyDropdown.Rotation -> {
                                                    rotationInterval = key
                                                    onIntervalChanged(key)
                                                }
                                            }
                                            activeDropdown = null
                                        }
                                        .padding(vertical = 3.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (isSelected) StudioAccentBlue.copy(alpha = 0.22f)
                                            else Color.White.copy(alpha = 0.04f)
                                        )
                                        .liquidGlassBorder(
                                            cornerRadius = 14.dp,
                                            active = isSelected,
                                            borderWidth = if (isSelected) 1.5.dp else 1.0.dp,
                                            edgeHighlight = if (isSelected) 0.58f else 0.36f
                                        )
                                        .padding(horizontal = 16.dp, vertical = 9.dp)
                                        .testTag("${dropdown.testTagPrefix}_$key"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontSize = if (isSelected) 15.sp else 14.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            letterSpacing = if (isSelected) 0.1.sp else 0.sp,
                                            shadow = Shadow(
                                                color = Color.Black.copy(alpha = 0.50f),
                                                offset = Offset(0f, 1f),
                                                blurRadius = 8f
                                            )
                                        ),
                                        color = if (isSelected) Color.White else Color.White.copy(alpha = 0.72f),
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiquidGlassDropdownTrigger(
    label: String,
    valueLabel: String,
    icon: ImageVector,
    expanded: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "dropdown_arrow"
    )

    // Accessible 48.dp touch target wrapping a razor-thin 34.dp liquid-glass capsule
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .springPressScale(interactionSource, pressedScale = 0.97f)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .liquidGlassSurface(
                    cornerRadius = 12.dp,
                    active = expanded,
                    refraction = 0.055f,
                    edgeHighlight = 0.30f
                )
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = StudioAccentSoft,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp
                    ),
                    color = StudioTextSecondary
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = valueLabel,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    ),
                    color = StudioTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Expand $label options",
                    tint = StudioTextSecondary,
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer { rotationZ = arrowRotation }
                )
            }
        }
    }
}

/**
 * Center-offset Liquid Glass slider:
 * Maps [centerValue] to exact 50% (dead center) regardless of whether [range] is symmetric,
 * draws a subtle center notch, grows the active liquid-glass fill from center to the thumb,
 * and uses LiquidGlass.kt optics on both the track and pill thumb.
 */
@Composable
private fun TuningSlider(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    centerValue: Float,
    onValueChange: (Float) -> Unit,
    testTag: String
) {
    val feedback = rememberStudioFeedback()
    val density = LocalDensity.current
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val fraction = valueToFraction(value, range, centerValue)
    var wasAtCenter by remember { mutableStateOf(kotlin.math.abs(fraction - 0.5f) < 0.02f) }

    fun updateFromFraction(rawFraction: Float) {
        val clamped = rawFraction.coerceIn(0f, 1f)
        val snapped = if (kotlin.math.abs(clamped - 0.5f) < 0.025f) 0.5f else clamped
        val isAtCenter = snapped == 0.5f
        if (isAtCenter && !wasAtCenter) {
            feedback.playButtonTick()
        }
        wasAtCenter = isAtCenter
        currentOnValueChange(fractionToValue(snapped, range, centerValue))
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                text = valueLabel,
                style = MaterialTheme.typography.labelMedium,
                color = StudioAccentSoft
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .testTag(testTag),
            contentAlignment = Alignment.CenterStart
        ) {
            val thumbWidth = 28.dp
            val thumbHeight = 20.dp
            val trackHeight = 10.dp
            val thumbWidthPx = with(density) { thumbWidth.toPx() }
            val maxWidthPx = with(density) { maxWidth.toPx() }
            val usableWidthPx = (maxWidthPx - thumbWidthPx).coerceAtLeast(1f)
            val usableWidthInt = usableWidthPx.roundToInt()

            val thumbOffsetPx = (usableWidthPx * fraction).roundToInt()
            val fillStartFraction = minOf(fraction, 0.5f)
            val fillEndFraction = maxOf(fraction, 0.5f)
            val fillStartPx = (thumbWidthPx / 2f) + usableWidthPx * fillStartFraction
            val fillWidthPx = (usableWidthPx * (fillEndFraction - fillStartFraction)).coerceAtLeast(0f)

            val gestureModifier = Modifier
                .fillMaxSize()
                .pointerInput(range, centerValue, usableWidthPx, thumbWidthPx) {
                    detectTapGestures { offset ->
                        val f = (offset.x - thumbWidthPx / 2f) / usableWidthPx
                        updateFromFraction(f)
                    }
                }
                .pointerInput(range, centerValue, usableWidthPx, thumbWidthPx) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val f = (change.position.x - thumbWidthPx / 2f) / usableWidthPx
                        updateFromFraction(f)
                    }
                }

            Box(modifier = gestureModifier, contentAlignment = Alignment.CenterStart) {
                // Liquid-glass track base
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(trackHeight)
                        .liquidGlassSurface(
                            cornerRadius = 999.dp,
                            active = false,
                            refraction = 0.04f,
                            edgeHighlight = 0.24f
                        )
                )

                // Active liquid-glass fill from center (0.5f) outward to thumb
                if (fillWidthPx > 1f) {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(fillStartPx.roundToInt(), 0) }
                            .width(with(density) { fillWidthPx.toDp() })
                            .height(trackHeight)
                            .liquidGlassSurface(
                                cornerRadius = 999.dp,
                                active = true,
                                refraction = 0.06f,
                                edgeHighlight = 0.36f
                            )
                    )
                }

                // Subtle center tick marking default (0% / 1.0x)
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(width = 2.dp, height = 14.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(Color.White.copy(alpha = 0.38f))
                )

                // Molded liquid-glass pill thumb
                Box(
                    modifier = Modifier
                        .offset { IntOffset(thumbOffsetPx.coerceIn(0, usableWidthInt), 0) }
                        .size(width = thumbWidth, height = thumbHeight)
                        .liquidGlassSurface(
                            cornerRadius = 999.dp,
                            active = true,
                            refraction = 0.085f,
                            edgeHighlight = 0.55f
                        )
                        .liquidGlassBorder(
                            cornerRadius = 999.dp,
                            active = true,
                            borderWidth = 1.dp,
                            edgeHighlight = 0.58f
                        )
                )
            }
        }
    }
}

private fun valueToFraction(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    centerValue: Float
): Float {
    val clamped = value.coerceIn(range.start, range.endInclusive)
    return if (clamped <= centerValue) {
        val span = (centerValue - range.start).coerceAtLeast(0.0001f)
        ((clamped - range.start) / span) * 0.5f
    } else {
        val span = (range.endInclusive - centerValue).coerceAtLeast(0.0001f)
        0.5f + ((clamped - centerValue) / span) * 0.5f
    }.coerceIn(0f, 1f)
}

private fun fractionToValue(
    fraction: Float,
    range: ClosedFloatingPointRange<Float>,
    centerValue: Float
): Float {
    val f = fraction.coerceIn(0f, 1f)
    return if (f <= 0.5f) {
        range.start + (f / 0.5f) * (centerValue - range.start)
    } else {
        centerValue + ((f - 0.5f) / 0.5f) * (range.endInclusive - centerValue)
    }
}

@Composable
private fun ConfigMiniThumbnail(wallpaper: Wallpaper) {
    val context = LocalContext.current
    var bmp by remember(wallpaper.id, wallpaper.customUri, wallpaper.resourceName) {
        mutableStateOf<Bitmap?>(null)
    }
    LaunchedEffect(wallpaper.id, wallpaper.customUri, wallpaper.resourceName) {
        bmp = withContext(Dispatchers.IO) {
            decodeScaledBitmapForDisplay(context, wallpaper, 120, 160, recordTelemetry = false)
        }
    }
    Box(
        modifier = Modifier
            .size(width = 36.dp, height = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianElevated)
            .border(1.dp, ObsidianHairline, RoundedCornerShape(10.dp))
    ) {
        val image = bmp
        if (image != null && !image.isRecycled) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private fun formatBrightnessPercent(value: Float): String {
    val pct = (value * 100f).roundToInt()
    return if (pct > 0) "+$pct%" else "$pct%"
}
