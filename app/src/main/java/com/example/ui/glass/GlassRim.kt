package com.example.ui.glass

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.hazeEffect

/**
 * Pure tint-free Haze 1.7.2 style so the user sees exact optical blur/refraction
 * from the content behind the glass with zero color wash.
 */
val PureHazeGlassStyle: HazeStyle = HazeStyle(
    backgroundColor = Color.Transparent,
    tints = emptyList(),
    blurRadius = 26.dp,
    noiseFactor = 0f
)

private const val RIM_AGSL = """
uniform float2 size;
uniform float radius;
uniform float rimWidth;
uniform float2 light;

half4 main(float2 coord) {
    float2 p = coord - size * 0.5;
    float2 q = abs(p) - size * 0.5 + radius;
    float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;

    // surface normal of the rounded rectangle
    float2 n;
    if (q.x > 0.0 && q.y > 0.0) n = normalize(q);
    else if (q.x > q.y) n = float2(1.0, 0.0);
    else n = float2(0.0, 1.0);
    n *= sign(p);

    float rim = smoothstep(-rimWidth, 0.0, d);
    float facing = dot(n, normalize(light));
    float main_ = pow(max(facing, 0.0), 4.0);        // lit corner
    float bounce = pow(max(-facing, 0.0), 4.0) * 0.5; // opposite corner
    float a = clamp(rim * rim * (0.12 + 0.85 * (main_ + bounce)), 0.0, 1.0);
    return half4(a, a, a, a); // premultiplied white
}
"""

fun Modifier.glassRim(radius: Dp, width: Dp = 2.5.dp): Modifier =
    if (Build.VERSION.SDK_INT >= 33) {
        drawWithCache {
            val shader = RuntimeShader(RIM_AGSL)
            shader.setFloatUniform("size", size.width, size.height)
            shader.setFloatUniform("radius", radius.toPx())
            shader.setFloatUniform("rimWidth", width.toPx())
            shader.setFloatUniform("light", -0.6f, -0.8f) // top-left
            val brush = ShaderBrush(shader)
            onDrawWithContent {
                drawContent()
                drawRect(brush)
            }
        }
    } else {
        border(
            1.dp,
            Brush.linearGradient(
                listOf(Color.White.copy(0.65f), Color.White.copy(0.06f), Color.White.copy(0.28f))
            ),
            RoundedCornerShape(radius)
        )
    }

/**
 * Pure tint-free Haze 1.7.2 frosted glass modifier:
 * clip -> hazeEffect (no background/tint overlay) -> glassRim.
 */
@Composable
fun Modifier.frostedGlass(
    hazeState: HazeState,
    radius: Dp,
    style: HazeStyle = PureHazeGlassStyle,
    rimWidth: Dp = 2.5.dp
): Modifier = this
    .clip(RoundedCornerShape(radius))
    .hazeEffect(state = hazeState, style = style)
    .glassRim(radius = radius, width = rimWidth)
