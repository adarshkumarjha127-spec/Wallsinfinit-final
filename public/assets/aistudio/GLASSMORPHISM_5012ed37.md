# Glassmorphism spec (Kotlin + Jetpack Compose)

## Instructions for the AI
Follow this file exactly. Do not invent APIs. Change only what is needed for the glass UI. If a build fails, show the exact error and fix that line; do not rewrite the screen.

## 1. Dependencies (app/build.gradle.kts)

```kotlin
implementation("dev.chrisbanes.haze:haze:1.7.2")
implementation("dev.chrisbanes.haze:haze-materials:1.7.2")
```

- Use **1.7.2 on purpose**. Haze 2.x has a different API and newer releases need a much newer compile SDK. Do not upgrade, and do not mix 2.x code (`hazeBlur`, `blurEffect {}`) with 1.x.
- If the build asks for a higher `compileSdk`, raise it to the number in the error.

## 2. Rules that must not be broken
1. The **background** gets `Modifier.hazeSource(state)`.
2. The **glass card** gets `Modifier.hazeEffect(state)`.
3. They must be **siblings** in a `Box`. The card must NOT be inside the source.
4. Never use `Modifier.blur()` for glass. It blurs the card's own content, not what is behind it.
5. No opaque `Card`/`Surface` colour on the glass layer.
6. Order: `clip` → `hazeEffect` → `glassRim`.
7. Clip radius and rim radius must be the same.
8. The background needs detail (image or colourful gradient). Blurred flat black looks like nothing.

## 3. Corner reflection shader (GlassRim.kt)
AGSL needs Android 13 (API 33). Older phones get a gradient border.

```kotlin
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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

fun Modifier.glassRim(radius: Dp, width: Dp = 3.dp): Modifier =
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
                listOf(Color.White.copy(0.7f), Color.White.copy(0.05f), Color.White.copy(0.3f))
            ),
            RoundedCornerShape(radius)
        )
    }
```

## 4. Usage (GlassDemo.kt)

```kotlin
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import dev.chrisbanes.haze.materials.HazeMaterials

@OptIn(ExperimentalHazeMaterialsApi::class)
@Composable
fun GlassDemo() {
    val haze = rememberHazeState()
    val radius = 28.dp

    Box(Modifier.fillMaxSize()) {
        // SOURCE: replace with your wallpaper Image
        Box(
            Modifier
                .fillMaxSize()
                .hazeSource(haze)
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF6A11CB), Color(0xFF2575FC), Color(0xFFFF6A88))
                    )
                )
        )

        // GLASS: sibling of the source
        Box(
            Modifier
                .align(Alignment.Center)
                .size(300.dp, 180.dp)
                .clip(RoundedCornerShape(radius))
                .hazeEffect(state = haze, style = HazeMaterials.thin())
                .glassRim(radius),
            contentAlignment = Alignment.Center
        ) {
            Text("Frosted glass", color = Color.White)
        }
    }
}
```

## 5. Tuning
- Frost strength: `HazeMaterials.ultraThin()`, `thin()`, `regular()`, `thick()`.
- Sharper corner shine: change both `4.0` exponents to `8.0`.
- Wider reflection: `glassRim(radius, width = 6.dp)`.
- Light direction: change the `light` uniform.

## 6. References
- Haze: https://github.com/chrisbanes/haze
- AGSL: https://developer.android.com/develop/ui/views/graphics/agsl
