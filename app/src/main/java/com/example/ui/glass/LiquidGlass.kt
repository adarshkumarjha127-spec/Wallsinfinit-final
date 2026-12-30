package com.example.ui.glass

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * AGSL liquid-glass surface shader derived directly from the optical math in
 * com.example.rainglass.RainGlassShaders:
 *  - Lens / droplet normal:  nz = sqrt(max(1.0 - dot(d, d), 0.0))
 *  - Fresnel glassy sheen:   pow(field, 3.0) * 0.15
 *  - Meniscus rim highlight: smoothstep(0.75, 1.0, dist) * (1.0 - smoothstep(1.0, 1.02, dist))
 *  - Refractive normal shift across the molded pill face
 *
 * Designed for opaque controls (such as the Apply configuration window) where
 * we want crisp, liquid-molded glass depth without sampling the screen behind.
 */
private const val LIQUID_GLASS_AGSL = """
uniform float2 size;
uniform float radius;
uniform float uRefraction;
uniform float uEdgeHighlight;
uniform float uActive;

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 p = coord - halfSize;
    float r = min(radius, min(halfSize.x, halfSize.y) - 0.5);

    // Rounded-rect signed distance matching a molded liquid droplet capsule
    float2 q = abs(p) - halfSize + r;
    float sdf = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    float depth = clamp(-sdf / max(r, 1.0), 0.0, 1.0); // 0 at edge, 1 inside
    float dist = 1.0 - depth;                           // 0 center, 1 at rim

    // Outward rounded-rect normal (xy) + spherical nz component from RainGlassShaders
    float2 n2;
    if (q.x > 0.0 && q.y > 0.0) n2 = normalize(q);
    else if (q.x > q.y) n2 = float2(1.0, 0.0);
    else n2 = float2(0.0, 1.0);
    n2 *= sign(p);

    float nz = sqrt(max(1.0 - min(dist * dist, 1.0), 0.0));
    float3 normal = normalize(float3(n2 * dist, max(nz, 0.15)));

    // Dual light rig for refractive meniscus caustic & bounce
    float3 keyLight = normalize(float3(-0.45, -0.82, 0.42));
    float3 fillLight = normalize(float3(0.55, 0.78, 0.30));

    float keySpec = pow(max(dot(normal, keyLight), 0.0), 6.0);
    float fillSpec = pow(max(dot(normal, fillLight), 0.0), 5.0) * 0.55;

    // RainGlassShaders formulas: Fresnel-ish sheen & crisp meniscus edge highlight
    float field = (1.0 - dist);
    float shine = pow(clamp(field, 0.0, 1.0), 3.0) * 0.15;
    float edgeBand = smoothstep(0.76, 0.995, dist) * (1.0 - smoothstep(0.995, 1.03, dist));
    float innerRim = smoothstep(-2.4, 0.0, sdf) * (1.0 - smoothstep(-0.2, 0.6, sdf));

    // Subtle vertical liquid refraction gradient inside the opaque capsule
    float vGrad = 1.0 - clamp(coord.y / max(size.y, 1.0), 0.0, 1.0);
    float refractBand = sin((vGrad - 0.18 + n2.x * uRefraction) * 3.14159) * 0.055;

    // Clean liquid obsidian base + subtle crisp specular highlights
    float3 base = mix(float3(0.055, 0.064, 0.088), float3(0.095, 0.112, 0.148), vGrad * 0.75 + uActive * 0.25);
    float3 caustic = float3(0.84, 0.91, 1.0) * (keySpec * 0.26 + fillSpec * 0.12);
    float3 rimColor = mix(float3(0.78, 0.88, 1.0), float3(0.96, 0.98, 1.0), vGrad);
    float rimIntensity = (edgeBand * uEdgeHighlight + innerRim * (0.34 + 0.36 * max(dot(n2, float2(-0.5, -0.86)), 0.0)));

    float3 col = base + float3(shine * 0.55 + max(refractBand, 0.0)) + caustic + rimColor * rimIntensity;
    // Slight dark outer bevel to seat the liquid drop cleanly inside an opaque panel
    col *= (1.0 - smoothstep(-0.8, 0.4, sdf) * 0.18);

    float alpha = 1.0 - smoothstep(-0.5, 0.5, sdf);
    return half4(col * alpha, alpha);
}
"""

/**
 * Applies the RainGlassShaders-derived opaque liquid-glass surface to sleek pills,
 * dropdowns, toggles, buttons, and floating panels.
 */
fun Modifier.liquidGlassSurface(
    cornerRadius: Dp,
    active: Boolean = false,
    refraction: Float = 0.06f,
    edgeHighlight: Float = 0.28f
): Modifier = this
    .clip(RoundedCornerShape(cornerRadius))
    .let { mod ->
        if (Build.VERSION.SDK_INT >= 33) {
            mod.drawWithCache {
                val shader = RuntimeShader(LIQUID_GLASS_AGSL)
                shader.setFloatUniform("size", size.width, size.height)
                shader.setFloatUniform("radius", cornerRadius.toPx())
                shader.setFloatUniform("uRefraction", refraction)
                shader.setFloatUniform("uEdgeHighlight", edgeHighlight)
                shader.setFloatUniform("uActive", if (active) 1f else 0f)
                val brush = ShaderBrush(shader)
                onDrawWithContent {
                    drawRect(brush)
                    drawContent()
                }
            }
        } else {
            val fillBrush = Brush.verticalGradient(
                colors = if (active) {
                    listOf(Color(0xFF1F2736), Color(0xFF131823))
                } else {
                    listOf(Color(0xFF191E2A), Color(0xFF0E1118))
                }
            )
            val rimBrush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (active) 0.50f else 0.34f),
                    Color.White.copy(alpha = 0.08f),
                    Color.White.copy(alpha = if (active) 0.28f else 0.18f)
                )
            )
            mod
                .drawWithCache {
                    onDrawWithContent {
                        drawRect(fillBrush)
                        drawContent()
                    }
                }
                .border(1.dp, rimBrush, RoundedCornerShape(cornerRadius))
        }
    }

/**
 * Translucent specular meniscus & Fresnel gloss overlay derived from RainGlassShaders.
 * Designed to layer directly ON TOP of a high-blur Haze surface so underlying UI
 * visibly refracts through the opened dropdown menu.
 */
private const val LIQUID_GLASS_LENS_AGSL = """
uniform float2 size;
uniform float radius;
uniform float uEdgeHighlight;

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 p = coord - halfSize;
    float r = min(radius, min(halfSize.x, halfSize.y) - 0.5);

    float2 q = abs(p) - halfSize + r;
    float sdf = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    float depth = clamp(-sdf / max(r, 1.0), 0.0, 1.0);
    float dist = 1.0 - depth;

    float2 n2;
    if (q.x > 0.0 && q.y > 0.0) n2 = normalize(q);
    else if (q.x > q.y) n2 = float2(1.0, 0.0);
    else n2 = float2(0.0, 1.0);
    n2 *= sign(p);

    float nz = sqrt(max(1.0 - min(dist * dist, 1.0), 0.0));
    float3 normal = normalize(float3(n2 * dist, max(nz, 0.12)));

    float3 keyLight = normalize(float3(-0.42, -0.84, 0.34));
    float3 fillLight = normalize(float3(0.55, 0.78, 0.28));
    float spec = pow(max(dot(normal, keyLight), 0.0), 6.0) * 0.28 +
                 pow(max(dot(normal, fillLight), 0.0), 5.0) * 0.14;

    float field = (1.0 - dist);
    float shine = pow(clamp(field, 0.0, 1.0), 3.0) * 0.10;
    float edgeBand = smoothstep(0.75, 0.995, dist) * (1.0 - smoothstep(0.995, 1.03, dist));
    float innerRim = smoothstep(-2.8, 0.0, sdf) * (1.0 - smoothstep(-0.2, 0.6, sdf));
    float rim = edgeBand * uEdgeHighlight + innerRim * (0.28 + 0.40 * max(dot(n2, float2(-0.5, -0.86)), 0.0));

    float a = clamp(spec + shine * 0.45 + rim, 0.0, 0.85);
    float3 tint = mix(float3(0.84, 0.92, 1.0), float3(1.0, 1.0, 1.0), rim);
    return half4(tint * a, a);
}
"""

fun Modifier.liquidGlassLensOverlay(
    cornerRadius: Dp,
    edgeHighlight: Float = 0.34f
): Modifier = if (Build.VERSION.SDK_INT >= 33) {
    drawWithCache {
        val shader = RuntimeShader(LIQUID_GLASS_LENS_AGSL)
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("radius", cornerRadius.toPx())
        shader.setFloatUniform("uEdgeHighlight", edgeHighlight)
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
            listOf(Color.White.copy(0.55f), Color.White.copy(0.10f), Color.White.copy(0.32f))
        ),
        RoundedCornerShape(cornerRadius)
    )
}

/**
 * Curved liquid-glass meniscus outline shader derived from RainGlassShaders optical math.
 * Keeps the interior virtually transparent (letting high-blur Haze refraction shine through)
 * while tracing every option row with curved refraction-corner specular highlights rather
 * than a flat angular GlassRim border.
 */
private const val LIQUID_GLASS_BORDER_AGSL = """
uniform float2 size;
uniform float radius;
uniform float uBorderWidth;
uniform float uActive;
uniform float uEdgeHighlight;

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 p = coord - halfSize;
    float r = min(radius, min(halfSize.x, halfSize.y) - 0.5);

    // Rounded-rect SDF matching the liquid-glass dropdown refraction corners
    float2 q = abs(p) - halfSize + r;
    float sdf = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    float depth = clamp(-sdf / max(r, 1.0), 0.0, 1.0);
    float dist = 1.0 - depth;

    // Outward rounded-rect normal + spherical meniscus nz from RainGlassShaders
    float2 n2;
    if (q.x > 0.0 && q.y > 0.0) n2 = normalize(q);
    else if (q.x > q.y) n2 = float2(1.0, 0.0);
    else n2 = float2(0.0, 1.0);
    n2 *= sign(p);

    float nz = sqrt(max(1.0 - min(dist * dist, 1.0), 0.0));
    float3 normal = normalize(float3(n2 * dist, max(nz, 0.14)));

    // Strict thin meniscus border strictly hugging the curved rounded contour
    float innerEdge = -uBorderWidth;
    float borderMask = smoothstep(innerEdge - 0.9, innerEdge + 0.35, sdf) *
                       (1.0 - smoothstep(-0.35, 0.65, sdf));

    // Specular corner boost where liquid meniscus bends sharply (diagonal normals)
    float cornerBoost = abs(n2.x) * abs(n2.y) * 1.45;
    float3 keyLight = normalize(float3(-0.46, -0.82, 0.34));
    float3 fillLight = normalize(float3(0.54, 0.78, 0.28));
    float keySpec = pow(max(dot(normal, keyLight), 0.0), 5.0);
    float fillSpec = pow(max(dot(normal, fillLight), 0.0), 4.0) * 0.65;

    // Subtle interior meniscus lip inside active/selected items
    float innerGlow = (1.0 - smoothstep(-6.0, 0.0, sdf)) * 0.0;
    float activeWash = uActive * (1.0 - smoothstep(-0.4, 0.6, sdf)) * 0.11;
    float subtleTopSheen = uActive * pow(clamp(1.0 - coord.y / max(size.y, 1.0), 0.0, 1.0), 2.5) *
                           (1.0 - smoothstep(-0.4, 0.6, sdf)) * 0.07;

    float rimStrength = borderMask * (
        uEdgeHighlight * (0.48 + cornerBoost * 0.62) +
        keySpec * 0.42 +
        fillSpec * 0.24 +
        uActive * 0.28
    );

    float alpha = clamp(rimStrength + activeWash + subtleTopSheen + innerGlow, 0.0, 0.88);
    float3 tint = mix(float3(0.84, 0.92, 1.0), float3(1.0, 1.0, 1.0), clamp(cornerBoost + uActive * 0.35 + keySpec, 0.0, 1.0));
    return half4(tint * alpha, alpha);
}
"""

fun Modifier.liquidGlassBorder(
    cornerRadius: Dp,
    active: Boolean = false,
    borderWidth: Dp = 1.2.dp,
    edgeHighlight: Float = 0.42f
): Modifier = if (Build.VERSION.SDK_INT >= 33) {
    drawWithCache {
        val shader = RuntimeShader(LIQUID_GLASS_BORDER_AGSL)
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("radius", cornerRadius.toPx())
        shader.setFloatUniform("uBorderWidth", borderWidth.toPx())
        shader.setFloatUniform("uActive", if (active) 1f else 0f)
        shader.setFloatUniform("uEdgeHighlight", edgeHighlight)
        val brush = ShaderBrush(shader)
        onDrawWithContent {
            drawContent()
            drawRect(brush)
        }
    }
} else {
    border(
        borderWidth,
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = if (active) 0.68f else 0.38f),
                Color.White.copy(alpha = if (active) 0.22f else 0.12f),
                Color.White.copy(alpha = if (active) 0.50f else 0.26f)
            )
        ),
        RoundedCornerShape(cornerRadius)
    )
}
