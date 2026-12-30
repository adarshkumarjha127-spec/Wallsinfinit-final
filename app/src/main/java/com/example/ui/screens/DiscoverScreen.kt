package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.Wallpaper
import com.example.ui.components.WallpaperPaletteCircles
import com.example.ui.components.decodeAndCacheThumbnail
import com.example.ui.components.getCachedThumbnail
import com.example.ui.feedback.rememberStudioFeedback
import com.example.ui.feedback.springPressScale
import com.example.ui.glass.PureHazeGlassStyle
import com.example.ui.glass.frostedGlass
import com.example.ui.glass.liquidGlassSurface
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.StudioAccentBlue
import com.example.ui.theme.StudioStatusRose
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val CardShape = RoundedCornerShape(22.dp)
private val CardPlaceholderBrush = Brush.verticalGradient(
    colors = listOf(Color(0xFF141824), Color(0xFF0A0C12))
)
private val CardBottomScrimBrush = Brush.verticalGradient(
    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.56f))
)

@Composable
fun DiscoverScreen(
    wallpapers: List<Wallpaper>,
    selectedIds: Set<Int>,
    activeWallpaperId: Int?,
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    onToggleSelection: (Wallpaper) -> Unit,
    onToggleFavorite: (Wallpaper) -> Unit,
    onDeleteWallpaper: (Wallpaper) -> Unit,
    modifier: Modifier = Modifier
) {
    var actionTarget by remember { mutableStateOf<Wallpaper?>(null) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val columnCount = when {
            maxWidth >= 840.dp -> 4
            maxWidth >= 560.dp -> 3
            else -> 2
        }

        if (wallpapers.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = topContentPadding, bottom = bottomContentPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Tap + to add a wallpaper",
                    style = MaterialTheme.typography.bodyMedium,
                    color = StudioTextSecondary
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columnCount),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("discover_gallery_grid"),
                contentPadding = PaddingValues(
                    start = 14.dp,
                    end = 14.dp,
                    top = topContentPadding,
                    bottom = bottomContentPadding
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(
                    items = wallpapers,
                    key = { it.id },
                    contentType = { "wallpaper_card" }
                ) { wp ->
                    DiscoverWallpaperCard(
                        wallpaper = wp,
                        isSelected = wp.id in selectedIds,
                        isActive = wp.id == activeWallpaperId,
                        onTap = { onToggleSelection(wp) },
                        onLongPress = { actionTarget = wp }
                    )
                }
            }
        }
    }

    actionTarget?.let { target ->
        WallpaperActionDialog(
            wallpaper = target,
            onDismiss = { actionTarget = null },
            onToggleFavorite = {
                onToggleFavorite(target)
                actionTarget = null
            },
            onDelete = if (target.isCustom) {
                {
                    onDeleteWallpaper(target)
                    actionTarget = null
                }
            } else null
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DiscoverWallpaperCard(
    wallpaper: Wallpaper,
    isSelected: Boolean,
    isActive: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit
) {
    val context = LocalContext.current
    val feedback = rememberStudioFeedback()
    val interactionSource = remember { MutableInteractionSource() }
    var thumbnail by remember(wallpaper.id, wallpaper.customUri, wallpaper.resourceName) {
        mutableStateOf<ImageBitmap?>(getCachedThumbnail(wallpaper))
    }

    LaunchedEffect(wallpaper.id, wallpaper.customUri, wallpaper.resourceName) {
        if (thumbnail == null) {
            val decoded = withContext(Dispatchers.IO) {
                decodeAndCacheThumbnail(
                    context = context,
                    wallpaper = wallpaper
                )
            }
            thumbnail = decoded
        }
    }

    // Crisp ~0.2s selection border & tick animations
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) {
            StudioAccentBlue.copy(alpha = 0.92f)
        } else {
            Color.White.copy(alpha = 0.08f)
        },
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "card_border"
    )
    val borderWidth = if (isSelected) 2.2.dp else 0.75.dp
    val cardScale by animateFloatAsState(
        targetValue = if (isSelected) 0.985f else 1f,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "card_scale"
    )
    val tickScale by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = 700f
        ),
        label = "tick_scale"
    )
    val tickAlpha by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "tick_alpha"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.68f)
            .springPressScale(interactionSource, pressedScale = 0.955f)
            .graphicsLayer {
                scaleX = cardScale
                scaleY = cardScale
            }
            .clip(CardShape)
            .background(ObsidianElevated)
            .border(borderWidth, borderColor, CardShape)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    feedback.playWallpaperSelect(isNowSelected = !isSelected)
                    onTap()
                },
                onLongClick = {
                    feedback.playLongPress()
                    onLongPress()
                }
            )
            .semantics {
                contentDescription = if (isSelected) "Wallpaper selected" else "Wallpaper option"
            }
            .testTag("wallpaper_card_${wallpaper.id}")
    ) {
        val bmp = thumbnail
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CardPlaceholderBrush)
            )
        }

        // Subtle dark lower feather so overlapping palette circles always pop cleanly
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .align(Alignment.BottomCenter)
                .background(CardBottomScrimBrush)
        )

        // Subtle selection blue wash
        if (tickAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(StudioAccentBlue.copy(alpha = 0.09f * tickAlpha))
            )
        }

        // Three overlapping circular palette indicators — NO titles, NO artist names
        WallpaperPaletteCircles(
            wallpaper = wallpaper,
            circleSize = 16.dp,
            overlapStep = 10.dp,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 12.dp, bottom = 12.dp)
        )

        // Subtle favorite dot (icon only, no text) when favorited
        if (wallpaper.isFavorite) {
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = "Favorite",
                tint = Color(0xFFFF7A90),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 12.dp)
                    .size(16.dp)
            )
        } else if (isActive) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 13.dp, bottom = 16.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.85f))
            )
        }

        // Snappy ~0.2s tick badge in top-end when selected
        if (tickAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .size(26.dp)
                    .graphicsLayer {
                        alpha = tickAlpha
                        scaleX = tickScale
                        scaleY = tickScale
                    }
                    .clip(CircleShape)
                    .background(StudioAccentBlue)
                    .border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Selected",
                    tint = ObsidianCanvas,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

/**
 * Floating frosted-glass `+` and persistent `Apply (N)` controls for Discover.
 * MUST be rendered as a sibling of Modifier.hazeSource(hazeState).
 */
@Composable
fun DiscoverFloatingControls(
    selectedCount: Int,
    hazeState: HazeState,
    bottomNavClearance: Dp,
    onAddClick: () -> Unit,
    onApplyClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val feedback = rememberStudioFeedback()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 22.dp, end = 22.dp, bottom = bottomNavClearance),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Persistent floating Apply (N) pill when one or more wallpapers are selected
            AnimatedVisibility(
                visible = selectedCount > 0,
                enter = fadeIn(tween(180)) + scaleIn(tween(200), initialScale = 0.88f) + slideInVertically { it / 2 },
                exit = fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.9f) + slideOutVertically { it / 2 }
            ) {
                val applyInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .height(52.dp)
                        .springPressScale(applyInteraction, pressedScale = 0.94f)
                        .frostedGlass(
                            hazeState = hazeState,
                            radius = 26.dp,
                            style = PureHazeGlassStyle,
                            rimWidth = 2.4.dp
                        )
                        .clickable(
                            interactionSource = applyInteraction,
                            indication = null
                        ) {
                            feedback.playButtonTick()
                            onApplyClick()
                        }
                        .padding(horizontal = 22.dp)
                        .testTag("discover_apply_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Layers,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Apply ($selectedCount)",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                letterSpacing = 0.2.sp
                            ),
                            color = Color.White
                        )
                    }
                }
            }

            if (selectedCount == 0) {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Floating frosted-glass + button to add wallpapers from device
            val addInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .springPressScale(addInteraction, pressedScale = 0.92f)
                    .frostedGlass(
                        hazeState = hazeState,
                        radius = 27.dp,
                        style = PureHazeGlassStyle,
                        rimWidth = 2.4.dp
                    )
                    .clickable(
                        interactionSource = addInteraction,
                        indication = null
                    ) {
                        feedback.playButtonTick()
                        onAddClick()
                    }
                    .testTag("discover_add_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add wallpaper from device",
                    tint = StudioTextPrimary,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}

@Composable
private fun WallpaperActionDialog(
    wallpaper: Wallpaper,
    onDismiss: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val feedback = rememberStudioFeedback()
    Dialog(onDismissRequest = onDismiss) {
        // Pure liquid-glass window derived from RainGlassShaders (no Haze, no GlassRim)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassSurface(
                    cornerRadius = 28.dp,
                    active = true,
                    refraction = 0.08f,
                    edgeHighlight = 0.40f
                )
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                WallpaperPaletteCircles(wallpaper = wallpaper, circleSize = 18.dp, overlapStep = 11.dp)
                Text(
                    text = if (wallpaper.isCustom) "Custom Wallpaper" else "Studio Artwork",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = StudioTextPrimary
                )
            }

            Spacer(modifier = Modifier.height(2.dp))

            val favInteraction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .springPressScale(favInteraction, pressedScale = 0.96f)
                    .liquidGlassSurface(
                        cornerRadius = 16.dp,
                        active = wallpaper.isFavorite,
                        refraction = 0.06f,
                        edgeHighlight = 0.34f
                    )
                    .clickable(
                        interactionSource = favInteraction,
                        indication = null
                    ) {
                        feedback.playButtonTick()
                        onToggleFavorite()
                    }
                    .testTag("dialog_favorite_button"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (wallpaper.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = null,
                    tint = if (wallpaper.isFavorite) Color(0xFFFF7A90) else StudioTextPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (wallpaper.isFavorite) "Remove Favorite" else "Mark Favorite",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                    color = StudioTextPrimary
                )
            }

            if (onDelete != null) {
                val deleteInteraction = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .springPressScale(deleteInteraction, pressedScale = 0.96f)
                        .liquidGlassSurface(
                            cornerRadius = 16.dp,
                            active = false,
                            refraction = 0.055f,
                            edgeHighlight = 0.30f
                        )
                        .clickable(
                            interactionSource = deleteInteraction,
                            indication = null
                        ) {
                            feedback.playButtonTick()
                            onDelete()
                        }
                        .testTag("dialog_delete_button"),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = StudioStatusRose,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Delete Wallpaper",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                        color = StudioStatusRose
                    )
                }
            }

            val closeInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .align(Alignment.End)
                    .height(48.dp)
                    .springPressScale(closeInteraction, pressedScale = 0.94f)
                    .clickable(
                        interactionSource = closeInteraction,
                        indication = null
                    ) {
                        feedback.playButtonTick()
                        onDismiss()
                    }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Close",
                    style = MaterialTheme.typography.labelLarge,
                    color = StudioTextSecondary
                )
            }
        }
    }
}
