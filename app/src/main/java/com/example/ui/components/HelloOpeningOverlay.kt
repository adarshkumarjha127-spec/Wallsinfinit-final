package com.example.ui.components

import android.graphics.Matrix
import android.graphics.PathMeasure
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.graphics.PathParser
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Apple "hello"-inspired dark handwriting opening animation.
 *
 * Engineered for zero per-frame recomposition and zero per-frame object allocations:
 *  - Animatable values are read strictly in draw/layer phases.
 *  - Completed calligraphic segments are cached incrementally so each frame only extracts
 *    the tiny active stroke delta instead of rebuilding the entire wordmark from letter W.
 *  - Uses a safe non-AMOLED deep obsidian-slate surface (#0E1219 -> #171E2B, never pure #000000)
 *    and fires [onReadyToReveal] while still opaque so the studio UI can mount quietly
 *    during the calm post-write glow before fading in smoothly.
 */
@Composable
fun HelloOpeningOverlay(
    isPrewarmReady: Boolean,
    onReadyToReveal: () -> Unit = {},
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val writeProgress = remember { Animatable(0f) }
    val overlayAlpha = remember { Animatable(1f) }
    val glowPulse = remember { Animatable(0f) }

    val latestPrewarmReady = rememberUpdatedState(isPrewarmReady)
    val latestOnReadyToReveal = rememberUpdatedState(onReadyToReveal)
    val latestOnFinished = rememberUpdatedState(onFinished)

    // Build handwriting vector strokes once in memory (monoline clean script proportions)
    val strokeData = remember { buildWallsInfinitScriptStrokes() }

    // Single sequential choreography: ZERO recompositions during the entire 3.4s write
    LaunchedEffect(Unit) {
        val writeEasing = CubicBezierEasing(0.30f, 0.06f, 0.24f, 1.0f)
        writeProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 3400, easing = writeEasing)
        )
        // Pen has lifted — quietly mount the main studio tree underneath while overlay is opaque
        latestOnReadyToReveal.value.invoke()
        glowPulse.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 360, easing = LinearEasing)
        )
        // Give the studio tree a calm moment to finish its first GPU pass without rushing
        if (!latestPrewarmReady.value) {
            withTimeoutOrNull(360L) {
                snapshotFlow { latestPrewarmReady.value }.first { it }
            }
        } else {
            delay(200L)
        }
        overlayAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(
                durationMillis = 420,
                easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
            )
        )
        latestOnFinished.value.invoke()
    }

    val safeObsidianCenter = Color(0xFF171E2B)
    val safeObsidianEdge = Color(0xFF0E1219)

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha.value }
            .background(
                Brush.radialGradient(
                    colors = listOf(safeObsidianCenter, safeObsidianEdge)
                )
            )
            .testTag("hello_opening_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val center = Offset(w * 0.5f, h * 0.5f)
                    val bloomRadius = w * 0.58f

                    val ambientBrush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF4A7FD6),
                            Color(0xFF1E2A3F),
                            Color.Transparent
                        ),
                        center = center,
                        radius = bloomRadius
                    )

                    // Fit the script viewBox (0..820 x 0..180) neatly to ~84% of screen width
                    val boxW = 820f
                    val boxH = 180f
                    val targetW = minOf(w * 0.84f, 540.dp.toPx())
                    val scale = targetW / boxW
                    val offsetX = (w - boxW * scale) * 0.5f
                    val offsetY = (h - boxH * scale) * 0.5f

                    val strokeWidthPx = (8.8f * scale).coerceAtLeast(3.2f)
                    val outerStrokeStyle = Stroke(
                        width = strokeWidthPx * 2.25f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                    val mainStrokeStyle = Stroke(
                        width = strokeWidthPx,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )

                    val nibRadius = strokeWidthPx * 3.1f
                    val nibCoreRadius = strokeWidthPx * 0.65f
                    val nibBrush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.90f),
                            Color(0xFF9EC5FF).copy(alpha = 0.42f),
                            Color.Transparent
                        ),
                        center = Offset.Zero,
                        radius = nibRadius
                    )

                    val viewportMatrix = Matrix().apply {
                        setScale(scale, scale)
                        postTranslate(offsetX, offsetY)
                    }

                    // Reusable path buffers — zero allocations per frame
                    val completedPath = android.graphics.Path()
                    val activePath = android.graphics.Path()
                    val partialSegPath = android.graphics.Path()
                    val completedCompose = completedPath.asComposePath()
                    val activeCompose = activePath.asComposePath()
                    val pos = FloatArray(2)

                    var cachedSegCount = 0
                    var lastProgress = -1f
                    val totalLen = strokeData.totalLength
                    val segs = strokeData.segments

                    onDrawBehind {
                        // Read Animatable values STRICTLY inside draw phase
                        val progress = writeProgress.value
                        val settled = glowPulse.value

                        // Soft ambient non-AMOLED atmospheric bloom behind the script wordmark
                        drawCircle(
                            brush = ambientBrush,
                            center = center,
                            radius = bloomRadius,
                            alpha = 0.14f + 0.06f * settled
                        )

                        // Handle replay / seek backward safely
                        if (progress < lastProgress) {
                            completedPath.rewind()
                            cachedSegCount = 0
                        }
                        lastProgress = progress

                        val drawnTarget = (progress * totalLen).coerceIn(0f, totalLen)
                        var remaining = drawnTarget
                        var segIdx = 0

                        // Skip already-cached completed segments in O(1)
                        while (segIdx < segs.size && remaining >= segs[segIdx].length) {
                            val seg = segs[segIdx]
                            if (segIdx >= cachedSegCount) {
                                // Append newly completed segment once, already transformed to viewport space
                                partialSegPath.rewind()
                                seg.measure.getSegment(0f, seg.length, partialSegPath, true)
                                partialSegPath.transform(viewportMatrix)
                                completedPath.addPath(partialSegPath)
                                cachedSegCount = segIdx + 1
                            }
                            remaining -= seg.length
                            segIdx++
                        }

                        var tipX = 0f
                        var tipY = 0f
                        var hasTip = false
                        activePath.rewind()

                        if (segIdx < segs.size && remaining > 0f) {
                            val activeSeg = segs[segIdx]
                            activeSeg.measure.getSegment(0f, remaining, activePath, true)
                            activePath.transform(viewportMatrix)
                            activeSeg.measure.getPosTan(remaining, pos, null)
                            tipX = pos[0] * scale + offsetX
                            tipY = pos[1] * scale + offsetY
                            hasTip = true
                        }

                        val outerGlowColor = Color(0xFFBBD7FF).copy(alpha = 0.24f + 0.08f * settled)
                        val mainInkColor = Color(0xFFF6F9FF)

                        // Soft outer pen luminescence (cached completed + tiny active tail)
                        if (cachedSegCount > 0) {
                            drawPath(path = completedCompose, color = outerGlowColor, style = outerStrokeStyle)
                        }
                        if (hasTip) {
                            drawPath(path = activeCompose, color = outerGlowColor, style = outerStrokeStyle)
                        }

                        // Main luminous white calligraphic stroke
                        if (cachedSegCount > 0) {
                            drawPath(path = completedCompose, color = mainInkColor, style = mainStrokeStyle)
                        }
                        if (hasTip) {
                            drawPath(path = activeCompose, color = mainInkColor, style = mainStrokeStyle)
                        }

                        // Luminous stylus nib trailing lightly while actively writing (translated cached brush)
                        if (hasTip && progress in 0.01f..0.992f) {
                            translate(left = tipX, top = tipY) {
                                drawCircle(
                                    brush = nibBrush,
                                    radius = nibRadius,
                                    center = Offset.Zero
                                )
                                drawCircle(
                                    color = Color.White,
                                    radius = nibCoreRadius,
                                    center = Offset.Zero
                                )
                            }
                        }
                    }
                }
        )
    }
}

private class ScriptSegment(val measure: PathMeasure, val length: Float)
private class ScriptStrokeData(val segments: List<ScriptSegment>, val totalLength: Float)

/**
 * Clean, single-weight continuous script paths for "Walls Infinit" designed specifically
 * for smooth PathMeasure writing animation (viewBox: 820 x 180).
 * Every letter uses smooth curves for an airy, unmistakable Apple "hello"-inspired flow.
 */
private fun buildWallsInfinitScriptStrokes(): ScriptStrokeData {
    // Word 1: "Walls" (x: 24..340) + Word 2: "Infinit" (x: 396..796)
    val svgPaths = listOf(
        // W
        "M 28 46 C 40 94, 52 138, 64 138 C 76 138, 88 76, 98 68 C 106 68, 118 138, 130 138 C 144 138, 158 76, 168 48",
        // a
        "M 206 94 C 194 76, 168 82, 164 108 C 160 132, 182 140, 198 122 C 204 114, 208 98, 210 88 C 206 112, 206 134, 222 134 C 232 134, 240 120, 246 106",
        // l (loop 1)
        "M 244 110 C 260 80, 274 34, 266 30 C 258 28, 248 68, 250 108 C 252 134, 266 140, 282 118",
        // l (loop 2)
        "M 280 120 C 296 86, 310 34, 302 30 C 294 28, 284 68, 286 108 C 288 134, 302 140, 318 118",
        // s
        "M 346 94 C 338 80, 318 82, 318 98 C 318 112, 344 110, 342 126 C 340 140, 316 142, 308 130",

        // I (capital flourish)
        "M 404 46 C 422 36, 444 36, 456 44 M 434 40 C 424 76, 412 114, 404 136 M 388 136 C 402 138, 420 138, 434 134",
        // n
        "M 452 134 C 458 112, 466 88, 474 88 C 482 88, 474 114, 472 130 C 478 106, 492 86, 504 88 C 514 90, 502 126, 514 134 C 524 140, 534 124, 540 108",
        // f (tall graceful loop)
        "M 538 112 C 556 78, 578 32, 568 28 C 558 26, 546 72, 540 124 C 536 154, 526 164, 518 158 M 526 92 C 542 90, 558 88, 570 90",
        // i (stem)
        "M 584 94 C 578 114, 576 134, 590 134 C 600 134, 608 122, 614 108",
        // n
        "M 612 134 C 618 112, 626 88, 634 88 C 642 88, 634 114, 632 130 C 638 106, 652 86, 664 88 C 674 90, 662 126, 674 134 C 684 140, 694 124, 700 108",
        // i (stem)
        "M 712 94 C 706 114, 704 134, 718 134 C 728 134, 738 120, 744 106",
        // t (stem)
        "M 762 48 C 752 86, 744 126, 756 134 C 768 142, 782 128, 794 112",
        // t crossbar
        "M 736 88 C 754 86, 774 84, 788 86",
        // dots on the two i's (drawn crisply right at the end like signing your name!)
        "M 594 64 L 595 66",
        "M 722 64 L 723 66"
    )

    val segments = ArrayList<ScriptSegment>(svgPaths.size)
    var total = 0f
    for (d in svgPaths) {
        val parsed = PathParser.createPathFromPathData(d) ?: continue
        val measure = PathMeasure(parsed, false)
        do {
            val len = measure.length
            if (len > 0f) {
                val segPath = android.graphics.Path()
                measure.getSegment(0f, len, segPath, true)
                val segMeasure = PathMeasure(segPath, false)
                segments.add(ScriptSegment(segMeasure, segMeasure.length))
                total += segMeasure.length
            }
        } while (measure.nextContour())
    }
    return ScriptStrokeData(segments, total.coerceAtLeast(1f))
}
