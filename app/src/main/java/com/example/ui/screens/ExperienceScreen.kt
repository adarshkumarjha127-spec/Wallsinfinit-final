package com.example.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SignalCellular4Bar
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Wallet
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AppSettings
import com.example.data.Wallpaper
import com.example.ui.components.availableMotionStyles
import com.example.ui.components.decodeAndCacheThumbnail
import com.example.ui.components.getCachedThumbnail
import com.example.ui.components.styleOptionForKey
import com.example.ui.feedback.rememberStudioFeedback
import com.example.ui.feedback.springPressScale
import com.example.ui.glass.liquidGlassSurface
import com.example.ui.preview.InteractiveWallpaperPreview
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianHairline
import com.example.ui.theme.StudioAccentBlue
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.StudioTextTertiary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExperiencePreviewState(
    val wallpaperId: Int?,
    val targetScreen: String, // "home" or "lock"
    val overrideEffectKey: String?
)

private data class MockAppIcon(
    val label: String,
    val icon: ImageVector,
    val tint: Color
)

private val homePageOneApps = listOf(
    MockAppIcon("Clock", Icons.Rounded.AccessTime, Color(0xFF4F8EF7)),
    MockAppIcon("Calendar", Icons.Rounded.CalendarMonth, Color(0xFFEF6C6C)),
    MockAppIcon("Notes", Icons.Rounded.Description, Color(0xFFF5B841)),
    MockAppIcon("Weather", Icons.Rounded.WbSunny, Color(0xFF38BDF8)),
    MockAppIcon("Files", Icons.Rounded.Folder, Color(0xFF60A5FA)),
    MockAppIcon("Photos", Icons.Rounded.PhotoLibrary, Color(0xFFA78BFA)),
    MockAppIcon("Settings", Icons.Rounded.Settings, Color(0xFF94A3B8)),
    MockAppIcon("Calc", Icons.Rounded.Calculate, Color(0xFF34D399))
)

private val homePageTwoApps = listOf(
    MockAppIcon("Compass", Icons.Rounded.Explore, Color(0xFFFB7185)),
    MockAppIcon("Maps", Icons.Rounded.Map, Color(0xFF4ADE80)),
    MockAppIcon("Timer", Icons.Rounded.Timer, Color(0xFFFB923C)),
    MockAppIcon("Light", Icons.Rounded.FlashlightOn, Color(0xFFFACC15)),
    MockAppIcon("Music", Icons.Rounded.MusicNote, Color(0xFFC084FC)),
    MockAppIcon("Radio", Icons.Rounded.Radio, Color(0xFF22D3EE)),
    MockAppIcon("Record", Icons.Rounded.Mic, Color(0xFFF87171)),
    MockAppIcon("Wallet", Icons.Rounded.Wallet, Color(0xFF818CF8))
)

private val homeDockApps = listOf(
    MockAppIcon("Phone", Icons.Rounded.Call, Color(0xFF34D399)),
    MockAppIcon("Messages", Icons.Rounded.ChatBubbleOutline, Color(0xFF60A5FA)),
    MockAppIcon("Camera", Icons.Rounded.CameraAlt, Color(0xFFE2E8F0)),
    MockAppIcon("Gallery", Icons.Rounded.PhotoLibrary, Color(0xFFF472B6))
)

/**
 * Compact Home / Lock toggle pill for the Experience tab's top header,
 * replacing the oversized 3-dot dropdown menu.
 */
@Composable
fun ExperienceHeaderToggle(
    previewState: ExperiencePreviewState,
    onPreviewStateChange: (ExperiencePreviewState) -> Unit
) {
    val feedback = rememberStudioFeedback()
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(99.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf("home" to Icons.Rounded.Smartphone, "lock" to Icons.Rounded.Lock).forEach { (mode, icon) ->
            val selected = previewState.targetScreen == mode
            val bg by animateColorAsState(
                targetValue = if (selected) Color.White.copy(alpha = 0.22f) else Color.Transparent,
                animationSpec = tween(180),
                label = "exp_mode_bg"
            )
            val interaction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(width = 48.dp, height = 36.dp)
                    .springPressScale(interaction, pressedScale = 0.92f)
                    .clip(RoundedCornerShape(99.dp))
                    .background(bg)
                    .clickable(interactionSource = interaction, indication = null) {
                        if (!selected) {
                            feedback.playButtonTick()
                            onPreviewStateChange(previewState.copy(targetScreen = mode, overrideEffectKey = null))
                        }
                    }
                    .testTag("preview_mode_$mode"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = if (mode == "home") "Home Screen preview" else "Lock Screen preview",
                    tint = if (selected) Color.White else StudioTextSecondary,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

@Composable
fun ExperienceScreen(
    wallpapers: List<Wallpaper>,
    activeWallpaper: Wallpaper?,
    settings: AppSettings?,
    previewState: ExperiencePreviewState,
    onPreviewStateChange: (ExperiencePreviewState) -> Unit,
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    isActive: Boolean = true,
    modifier: Modifier = Modifier
) {
    val feedback = rememberStudioFeedback()
    val selectedWallpaper = remember(wallpapers, activeWallpaper, previewState.wallpaperId) {
        wallpapers.firstOrNull { it.id == previewState.wallpaperId }
            ?: activeWallpaper
            ?: wallpapers.firstOrNull()
    }

    val activeEffect = remember(previewState, settings) {
        val key = previewState.overrideEffectKey
            ?: if (previewState.targetScreen == "lock") settings?.lockAnimationType ?: "sakura"
            else settings?.animationType ?: "parallax"
        styleOptionForKey(key)
    }

    // Internal 2-page home screen pager inside the phone frame
    val phoneHomePager = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val pagerDragOffset = remember(phoneHomePager.currentPage, phoneHomePager.currentPageOffsetFraction) {
        (phoneHomePager.currentPage + phoneHomePager.currentPageOffsetFraction).coerceIn(0f, 1f)
    }

    // Live clock ticks every 15s for authentic phone preview feel
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isActive) {
        while (isActive) {
            nowMillis = System.currentTimeMillis()
            delay(15_000L)
        }
    }
    val timeText = remember(nowMillis) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nowMillis))
    }
    val dateText = remember(nowMillis) {
        SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(nowMillis))
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(
                top = topContentPadding,
                bottom = bottomContentPadding,
                start = 12.dp,
                end = 12.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        // Reserve room cleanly for the two sleek bottom sliders (wallpapers + effects)
        val controlsReserve = 128.dp
        val availableFrameHeight = (maxHeight - controlsReserve).coerceAtLeast(220.dp)
        val maxFrameWidth = minOf(maxWidth * 0.84f, availableFrameHeight * 0.48f, 300.dp)

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxSize()
        ) {
            // Centered phone-style preview frame
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(maxFrameWidth)
                        .aspectRatio(0.47f)
                        .shadow(
                            elevation = 28.dp,
                            shape = RoundedCornerShape(40.dp),
                            ambientColor = Color.Black,
                            spotColor = Color.Black
                        )
                        .clip(RoundedCornerShape(40.dp))
                        .background(Color(0xFF0A0C12))
                        .border(
                            width = 1.6.dp,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.28f),
                                    Color.White.copy(alpha = 0.08f),
                                    Color.White.copy(alpha = 0.16f)
                                )
                            ),
                            shape = RoundedCornerShape(40.dp)
                        )
                        .padding(7.dp)
                        .testTag("experience_phone_frame")
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(33.dp))
                            .background(Color(0xFF07090F))
                    ) {
                        if (selectedWallpaper != null) {
                            val previewKey = "${selectedWallpaper.id}|${previewState.targetScreen}|${activeEffect.key}"
                            Crossfade(
                                targetState = previewKey,
                                animationSpec = tween(260),
                                label = "experience_preview_crossfade"
                            ) { _ ->
                                InteractiveWallpaperPreview(
                                    wallpaper = selectedWallpaper,
                                    settings = settings,
                                    targetScreen = previewState.targetScreen,
                                    overrideAnimationType = activeEffect.key,
                                    externalDragOffset = if (previewState.targetScreen == "home") pagerDragOffset else null,
                                    isActive = isActive,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        // Soft readability gradient for phone status bar
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(86.dp)
                                .align(Alignment.TopCenter)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color.Black.copy(alpha = 0.40f), Color.Transparent)
                                    )
                                )
                        )

                        // Simulated phone status bar + camera cutout
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 10.dp)
                                .align(Alignment.TopCenter),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = timeText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 9.5.sp
                                ),
                                color = Color.White.copy(alpha = 0.94f)
                            )
                            Box(
                                modifier = Modifier
                                    .size(width = 44.dp, height = 12.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(Color.Black.copy(alpha = 0.88f))
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.SignalCellular4Bar, null, tint = Color.White.copy(0.90f), modifier = Modifier.size(10.dp))
                                Icon(Icons.Rounded.Wifi, null, tint = Color.White.copy(0.90f), modifier = Modifier.size(10.dp))
                                Icon(Icons.Rounded.BatteryChargingFull, null, tint = Color.White.copy(0.90f), modifier = Modifier.size(11.dp))
                            }
                        }

                        if (previewState.targetScreen == "lock") {
                            PhoneLockOverlay(
                                timeText = timeText,
                                dateText = dateText,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            PhoneHomeOverlay(
                                pagerState = phoneHomePager,
                                timeText = timeText,
                                dateText = dateText,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        // Home gesture indicator pill
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 7.dp)
                                .width(78.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(Color.White.copy(alpha = 0.72f))
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Two sleek horizontal slider strips replacing the oversized 3-dot menu
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Slider 1: Effects horizontal pill strip
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("experience_effects_slider"),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(availableMotionStyles, key = { it.key }) { option ->
                        val isSelected = activeEffect.key == option.key
                        val interaction = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .height(36.dp)
                                .springPressScale(interaction, pressedScale = 0.94f)
                                .liquidGlassSurface(
                                    cornerRadius = 18.dp,
                                    active = isSelected,
                                    refraction = 0.055f,
                                    edgeHighlight = if (isSelected) 0.44f else 0.24f
                                )
                                .clickable(interactionSource = interaction, indication = null) {
                                    feedback.playButtonTick()
                                    onPreviewStateChange(previewState.copy(overrideEffectKey = option.key))
                                }
                                .padding(horizontal = 14.dp)
                                .testTag("preview_effect_${option.key}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (isSelected) Color.White else StudioTextSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }

                // Slider 2: Wallpapers horizontal thumbnail strip
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("experience_wallpapers_slider"),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(wallpapers, key = { it.id }) { wp ->
                        val isSelected = wp.id == selectedWallpaper?.id
                        ExperienceWallpaperThumbChip(
                            wallpaper = wp,
                            isSelected = isSelected,
                            isActive = isActive,
                            onClick = {
                                feedback.playButtonTick()
                                onPreviewStateChange(previewState.copy(wallpaperId = wp.id))
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExperienceWallpaperThumbChip(
    wallpaper: Wallpaper,
    isSelected: Boolean,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    var thumb by remember(wallpaper.id, wallpaper.customUri, wallpaper.resourceName) {
        mutableStateOf<ImageBitmap?>(getCachedThumbnail(wallpaper))
    }
    LaunchedEffect(isActive, wallpaper.id, wallpaper.customUri, wallpaper.resourceName) {
        if (isActive && thumb == null) {
            thumb = withContext(Dispatchers.IO) {
                decodeAndCacheThumbnail(context, wallpaper)
            }
        }
    }
    val interaction = remember { MutableInteractionSource() }
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) StudioAccentBlue else Color.White.copy(alpha = 0.16f),
        animationSpec = tween(180),
        label = "exp_thumb_border"
    )
    Box(
        modifier = Modifier
            .size(width = 48.dp, height = 64.dp)
            .springPressScale(interaction, pressedScale = 0.92f)
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianElevated)
            .border(if (isSelected) 2.dp else 0.75.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .testTag("preview_wallpaper_${wallpaper.id}")
    ) {
        val img = thumb
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = "Preview artwork",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun PhoneHomeOverlay(
    pagerState: androidx.compose.foundation.pager.PagerState,
    timeText: String,
    dateText: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(top = 34.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 2 swipeable Home Screen pages — dragging slides the real preview wallpaper behind them!
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) { page ->
            if (page == 0) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Minimal At-a-Glance widget + search bar pill
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column {
                            Text(
                                text = timeText,
                                style = MaterialTheme.typography.displaySmall.copy(
                                    fontSize = 32.sp,
                                    fontWeight = FontWeight.Light,
                                    letterSpacing = (-1.0).sp
                                ),
                                color = Color.White.copy(alpha = 0.96f)
                            )
                            Text(
                                text = dateText,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Normal
                                ),
                                color = Color.White.copy(alpha = 0.80f)
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(26.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(Color.White.copy(alpha = 0.16f))
                                .border(0.6.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(99.dp))
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Search, null, tint = Color.White.copy(0.75f), modifier = Modifier.size(12.dp))
                            Text(
                                text = "Search",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.sp),
                                color = Color.White.copy(alpha = 0.65f)
                            )
                        }
                    }

                    // Page 1 universal icons grid (2 rows x 4)
                    MockAppGrid(apps = homePageOneApps)
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Universal audio player mini widget on Page 2
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.34f))
                            .border(0.6.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(StudioAccentBlue.copy(alpha = 0.42f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.GraphicEq, null, tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Ambient Drift",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Now Playing",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, letterSpacing = 0.sp),
                                color = Color.White.copy(alpha = 0.65f),
                                maxLines = 1
                            )
                        }
                    }

                    // Page 2 universal icons grid (2 rows x 4)
                    MockAppGrid(apps = homePageTwoApps)
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Tiny Home Page indicator dots (Page 1 / Page 2)
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(2) { idx ->
                val active = pagerState.currentPage == idx
                Box(
                    modifier = Modifier
                        .size(width = if (active) 12.dp else 4.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(if (active) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.36f))
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Persistent frosted dock: Phone, Messages, Camera, Gallery
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.White.copy(alpha = 0.14f))
                .border(0.6.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(18.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            homeDockApps.forEach { app ->
                MockAppTile(app = app, showLabel = false, iconBoxSize = 29.dp)
            }
        }
    }
}

@Composable
private fun MockAppGrid(apps: List<MockAppIcon>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        apps.chunked(4).forEach { rowApps ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                rowApps.forEach { app ->
                    MockAppTile(app = app, showLabel = true, iconBoxSize = 30.dp)
                }
            }
        }
    }
}

@Composable
private fun MockAppTile(
    app: MockAppIcon,
    showLabel: Boolean,
    iconBoxSize: Dp
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier.width(38.dp)
    ) {
        Box(
            modifier = Modifier
                .size(iconBoxSize)
                .clip(RoundedCornerShape(10.dp))
                .background(app.tint.copy(alpha = 0.26f))
                .border(0.6.dp, app.tint.copy(alpha = 0.48f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = app.icon,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.94f),
                modifier = Modifier.size(iconBoxSize * 0.54f)
            )
        }
        if (showLabel) {
            Text(
                text = app.label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 7.5.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.sp,
                    lineHeight = 9.sp
                ),
                color = Color.White.copy(alpha = 0.86f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PhoneLockOverlay(
    timeText: String,
    dateText: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(top = 56.dp, bottom = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = timeText,
                style = MaterialTheme.typography.displayLarge.copy(
                    fontSize = 48.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = (-2.0).sp
                ),
                color = Color.White.copy(alpha = 0.95f)
            )
            Text(
                text = dateText,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Normal,
                    letterSpacing = 0.4.sp
                ),
                color = Color.White.copy(alpha = 0.82f)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.40f))
                    .border(0.6.dp, Color.White.copy(alpha = 0.24f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.FlashlightOn, null, tint = Color.White.copy(0.9f), modifier = Modifier.size(14.dp))
            }
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.40f))
                    .border(0.6.dp, Color.White.copy(alpha = 0.24f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.CameraAlt, null, tint = Color.White.copy(0.9f), modifier = Modifier.size(14.dp))
            }
        }
    }
}
