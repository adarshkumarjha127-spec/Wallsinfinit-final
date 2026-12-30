package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.feedback.rememberStudioFeedback
import com.example.ui.feedback.springPressScale
import com.example.ui.glass.PureHazeGlassStyle
import com.example.ui.glass.frostedGlass
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect

enum class StudioTab(
    val label: String,
    val testTag: String
) {
    Discover(
        label = "Discover",
        testTag = "nav_discover"
    ),
    Experience(
        label = "Experience",
        testTag = "nav_experience"
    ),
    Engine(
        label = "Engine",
        testTag = "nav_engine"
    )
}

/**
 * Seamless, borderless frosted-glass header covering the exact top 1/7th of the screen.
 * Keeps full Haze blur radius across the upper 78% directly behind "Walls Infinit" for crisp
 * readability, then feathers smoothly to transparent along the lower 22% edge.
 * Zero tint, zero rounded corners, zero outer margins.
 * Must be placed as a SIBLING of the Modifier.hazeSource(hazeState) container.
 */
@Composable
fun FloatingGlassHeader(
    hazeState: HazeState,
    headerHeight: Dp,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(headerHeight)
            .hazeEffect(state = hazeState, style = PureHazeGlassStyle) {
                // Full solid blur behind "Walls Infinit", smooth clean feather strictly at bottom 18%
                mask = Brush.verticalGradient(
                    0.0f to Color.Black,
                    0.82f to Color.Black,
                    0.94f to Color.Black.copy(alpha = 0.42f),
                    1.0f to Color.Transparent
                )
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Walls Infinit",
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontSize = 32.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-1.1).sp,
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.42f),
                            offset = Offset(0f, 2f),
                            blurRadius = 12f
                        )
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (trailing != null) {
                    trailing()
                }
            }
        }
    }
}

/**
 * Single unified floating frosted-glass navigation pill containing Discover, Experience, and Engine.
 * Shapes stay identical on selection/click while subtle internal parts wander strictly within
 * each icon's 24.dp bounds for satisfying, intentional touch feedback.
 * Must be placed as a SIBLING of the Modifier.hazeSource(hazeState) container.
 */
@Composable
fun FloatingGlassBottomBar(
    selectedTab: StudioTab,
    onTabSelected: (StudioTab) -> Unit,
    hazeState: HazeState,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 22.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .height(66.dp)
                .frostedGlass(
                    hazeState = hazeState,
                    radius = 33.dp,
                    style = PureHazeGlassStyle,
                    rimWidth = 2.2.dp
                )
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            StudioTab.entries.forEach { tab ->
                UnifiedNavItem(
                    tab = tab,
                    isSelected = tab == selectedTab,
                    onClick = { onTabSelected(tab) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun UnifiedNavItem(
    tab: StudioTab,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var clickTrigger by remember { mutableIntStateOf(0) }

    val contentColor by animateColorAsState(
        targetValue = if (isSelected) StudioTextPrimary else StudioTextSecondary.copy(alpha = 0.72f),
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "nav_item_color"
    )
    val dotScale by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "nav_dot_scale"
    )
    val dotAlpha by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "nav_dot_alpha"
    )
    val interactionSource = remember { MutableInteractionSource() }
    val feedback = rememberStudioFeedback()

    Column(
        modifier = modifier
            .height(60.dp)
            .springPressScale(interactionSource, pressedScale = 0.92f)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    feedback.playButtonTick()
                    clickTrigger++
                    onClick()
                }
            )
            .testTag(tab.testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        AnimatedTabIcon(
            tab = tab,
            tint = contentColor,
            clickTrigger = clickTrigger,
            modifier = Modifier
                .size(24.dp)
                .clipToBounds()
                .semantics { contentDescription = tab.label }
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = tab.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp,
                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                letterSpacing = 0.2.sp,
                lineHeight = 11.sp
            ),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .size(4.dp)
                .graphicsLayer {
                    scaleX = dotScale
                    scaleY = dotScale
                    alpha = dotAlpha
                }
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

/**
 * Custom shape-preserving animated icons strictly clipped to their 24.dp bounding box.
 * Clicking causes the icon's own internal shapes to wander smoothly inside bounds and settle back.
 */
@Composable
private fun AnimatedTabIcon(
    tab: StudioTab,
    tint: Color,
    clickTrigger: Int,
    modifier: Modifier = Modifier
) {
    // Impulse 0 -> 1 -> 0 strictly driven on click, smooth spring settle
    val pulse = remember { Animatable(0f) }

    LaunchedEffect(clickTrigger) {
        if (clickTrigger > 0) {
            pulse.snapTo(0f)
            pulse.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing)
            )
            pulse.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    val p = pulse.value

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokePx = w * 0.075f
        val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)

        when (tab) {
            StudioTab.Discover -> {
                // Iconic 3-rectangle mosaic — left column slides UP, right column slides DOWN inside bounds
                val padX = w * 0.14f
                val padY = h * 0.15f
                val gap = w * 0.10f
                val colW = (w - padX * 2f - gap) * 0.5f
                val maxTravel = h * 0.09f
                val leftShift = -maxTravel * p
                val rightShift = maxTravel * p
                val cr = CornerRadius(w * 0.11f, w * 0.11f)

                // Left tall rectangle
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(padX, (padY + leftShift).coerceIn(strokePx * 0.6f, h - strokePx * 0.6f)),
                    size = Size(colW, h - padY * 2f),
                    cornerRadius = cr,
                    style = stroke
                )

                // Right two stacked rectangles
                val rightX = padX + colW + gap
                val rightTotalH = h - padY * 2f - gap
                val topRightH = rightTotalH * 0.44f
                val botRightH = rightTotalH - topRightH

                drawRoundRect(
                    color = tint,
                    topLeft = Offset(rightX, (padY + rightShift).coerceIn(strokePx * 0.6f, h - topRightH - strokePx)),
                    size = Size(colW, topRightH),
                    cornerRadius = cr,
                    style = stroke
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(rightX, (padY + topRightH + gap + rightShift).coerceIn(strokePx, h - botRightH - strokePx * 0.6f)),
                    size = Size(colW, botRightH),
                    cornerRadius = cr,
                    style = stroke
                )
            }

            StudioTab.Experience -> {
                // Clean rounded phone outline — top speaker bar & bottom gesture pill wander gently inside frame
                val frameW = w * 0.58f
                val frameH = h * 0.80f
                val left = (w - frameW) * 0.5f
                val top = (h - frameH) * 0.5f + (h * 0.04f * p)
                val frameCr = CornerRadius(w * 0.13f, w * 0.13f)

                drawRoundRect(
                    color = tint,
                    topLeft = Offset(left, top.coerceIn(strokePx * 0.6f, h - frameH - strokePx * 0.6f)),
                    size = Size(frameW, frameH),
                    cornerRadius = frameCr,
                    style = stroke
                )

                val clampedTop = top.coerceIn(strokePx * 0.6f, h - frameH - strokePx * 0.6f)
                // Inner top notch / speaker bar slides slightly right
                val notchY = clampedTop + frameH * 0.15f
                val notchHalf = frameW * 0.16f
                val notchShift = frameW * 0.12f * p
                drawLine(
                    color = tint,
                    start = Offset(w * 0.5f - notchHalf + notchShift, notchY),
                    end = Offset(w * 0.5f + notchHalf + notchShift, notchY),
                    strokeWidth = strokePx * 0.95f,
                    cap = StrokeCap.Round
                )

                // Inner bottom home pill slides slightly left
                val pillY = clampedTop + frameH * 0.84f
                val pillHalf = frameW * 0.22f
                val pillShift = -frameW * 0.12f * p
                drawLine(
                    color = tint,
                    start = Offset(w * 0.5f - pillHalf + pillShift, pillY),
                    end = Offset(w * 0.5f + pillHalf + pillShift, pillY),
                    strokeWidth = strokePx * 0.95f,
                    cap = StrokeCap.Round
                )
            }

            StudioTab.Engine -> {
                // Clean 3 horizontal tune sliders — knobs glide smoothly along their own tracks inside bounds
                val startX = w * 0.14f
                val endX = w * 0.86f
                val trackW = endX - startX
                val ys = listOf(h * 0.27f, h * 0.50f, h * 0.73f)
                val knobR = w * 0.085f
                val knobBase = listOf(0.32f, 0.70f, 0.42f)
                val knobDelta = listOf(0.36f, -0.38f, 0.34f)

                ys.forEachIndexed { idx, y ->
                    val frac = (knobBase[idx] + knobDelta[idx] * p).coerceIn(0.14f, 0.86f)
                    val cx = startX + trackW * frac

                    // Left track segment
                    if (cx - knobR > startX) {
                        drawLine(
                            color = tint,
                            start = Offset(startX, y),
                            end = Offset(cx - knobR, y),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Round
                        )
                    }
                    // Right track segment
                    if (cx + knobR < endX) {
                        drawLine(
                            color = tint,
                            start = Offset(cx + knobR, y),
                            end = Offset(endX, y),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Round
                        )
                    }
                    // Hollow crisp circle knob matching the clean unselected Tune aesthetic
                    drawCircle(
                        color = tint,
                        radius = knobR,
                        center = Offset(cx, y),
                        style = stroke
                    )
                }
            }
        }
    }
}
