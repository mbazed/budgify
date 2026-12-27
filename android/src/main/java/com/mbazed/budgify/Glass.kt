package com.mbazed.budgify

import android.animation.ValueAnimator
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.window.DialogProperties
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

internal val LocalReducedMotion = compositionLocalOf { false }

@Composable
internal fun rememberSystemReducedMotion(trigger: Int = 0): Boolean =
    remember(trigger) { !ValueAnimator.areAnimatorsEnabled() }

/**
 * Glass surface roles. Dense panels also have an opaque underlay on every API level.
 */
internal enum class GlassMaterial(
    val corner: Dp,
    val intensity: Float,
    val baseAlphaDark: Float,
    val baseAlphaLight: Float,
    val elevationDp: Dp,
    val blurPixels: Int = 0
) {
    /** Decorative and floating elements: airy transparency, crisp specular edge. */
    Clear(26.dp, 0.75f, 0.14f, 0.36f, 6.dp),
    /** Primary actions and selected controls: subtle theme tint with luminous rim. */
    Tinted(22.dp, 0.85f, 0.28f, 0.56f, 10.dp),
    /** Cards and content surfaces: translucent frosted Liquid Glass with crisp contrast. */
    Frosted(26.dp, 0.70f, 0.48f, 0.68f, 6.dp),
    /** Floating controls and navigation chrome: elevated glass with strong foreground separation. */
    Elevated(30.dp, 0.92f, 0.80f, 0.88f, 12.dp),
    Dense(28.dp, 0.34f, 1f, 1f, 0.dp, 32),
    Inset(16.dp, 0.22f, 0.055f, 0.04f, 0.dp),
    /** Secondary controls and contextual elements: light touch, minimal border. */
    Subtle(18.dp, 0.38f, 0.16f, 0.42f, 0.dp)
}

/** Compatibility alias for existing callers while migrating to [GlassMaterial]. */
internal enum class GlassTier(val material: GlassMaterial) {
    Featured(GlassMaterial.Elevated),
    Standard(GlassMaterial.Frosted),
    Row(GlassMaterial.Subtle);

    val corner: Dp get() = material.corner
}

internal enum class HeroPalette {
    Magenta,
    Cobalt
}

private const val AtmosphericMeshShader = """
uniform float2 resolution;
uniform float phase;
uniform float3 uBase;
uniform float3 uMeshA;
uniform float3 uMeshB;
uniform float3 uMeshC;
uniform float3 uMeshD;
uniform float uIsLight;

half4 main(float2 coordinate) {
    float2 uv = coordinate / max(resolution, float2(1.0));
    float aspect = resolution.x / max(resolution.y, 1.0);
    float2 p = float2((uv.x - 0.5) * aspect, uv.y - 0.5);

    // Multi-depth atmospheric pools spanning top, mid, and lower screen
    float2 cA = float2(-0.30 + 0.055 * cos(phase), -0.32 + 0.035 * sin(phase));
    float2 cB = float2(0.32 + 0.050 * sin(phase * 0.8 + 1.2), -0.10 + 0.045 * cos(phase * 0.8));
    float2 cC = float2(-0.22 + 0.045 * sin(phase * 0.9 + 2.4), 0.30 + 0.035 * cos(phase * 0.7));
    float2 cD = float2(0.28 + 0.040 * cos(phase * 0.6 + 0.8), 0.40 + 0.040 * sin(phase * 0.9));
    float2 cE = float2(0.02 + 0.050 * sin(phase * 0.55 + 1.7), -0.18 + 0.030 * cos(phase * 0.65));

    float gA = exp(-3.0 * dot(p - cA, p - cA));
    float gB = exp(-3.1 * dot(p - cB, p - cB));
    float gC = exp(-3.3 * dot(p - cC, p - cC));
    float gD = exp(-3.6 * dot(p - cD, p - cD));
    float gE = exp(-4.8 * dot(p - cE, p - cE));

    float3 color = uBase;
    if (uIsLight > 0.5) {
        color = mix(color, uMeshA, clamp(gA * 0.66, 0.0, 0.68));
        color = mix(color, uMeshB, clamp(gB * 0.58, 0.0, 0.62));
        color = mix(color, uMeshC, clamp(gC * 0.52, 0.0, 0.56));
        color = mix(color, uMeshD, clamp(gD * 0.48, 0.0, 0.52));
        color = mix(color, mix(uMeshA, uMeshB, 0.5), clamp(gE * 0.30, 0.0, 0.34));
    } else {
        float w = 0.64;
        color += gA * uMeshA * w;
        color += gB * uMeshB * (w * 0.96);
        color += gC * uMeshC * (w * 0.86);
        color += gD * uMeshD * (w * 0.78);
        color += gE * mix(uMeshA, uMeshD, 0.5) * 0.28;
        // Soft vertical depth gradient keeping contrast anchored behind controls
        float vignette = smoothstep(0.18, 1.0, uv.y) * 0.16;
        color *= (1.0 - vignette);
    }

    // Fine hash dither eliminates 8-bit gradient banding
    float grain = fract(52.9829189 * fract(dot(coordinate, float2(0.06711056, 0.00583715)))) - 0.5;
    color += grain * 0.007;
    return half4(clamp(color, 0.0, 1.0), 1.0);
}
"""

private const val LiquidGlassSurfaceShader = """
uniform float2 resolution;
uniform float cornerRadiusPx;
uniform float pxPerDp;
uniform float intensity;
uniform float baseAlpha;
uniform float press;
uniform float3 uSurfaceTint;
uniform float3 uRimTint;
uniform float uIsLight;

half4 main(float2 coordinate) {
    float2 halfSize = 0.5 * resolution;
    float r = min(cornerRadiusPx, min(halfSize.x, halfSize.y) * 0.99);
    float2 uv = coordinate - halfSize;
    float2 q = abs(uv) - (halfSize - r);
    float sdf = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    float depthDp = max(-sdf, 0.0) / max(pxPerDp, 1.0);

    float2 sgn = float2(uv.x < 0.0 ? -1.0 : 1.0, uv.y < 0.0 ? -1.0 : 1.0);
    float2 outside = max(q, 0.0);
    float2 nCorner = outside / max(length(outside), 0.0001);
    float2 nInner = (q.x > q.y) ? float2(1.0, 0.0) : float2(0.0, 1.0);
    float2 normal = mix(nInner, nCorner, step(0.0001, max(q.x, q.y))) * sgn;

    // Physical liquid glass bevel: crisp meniscus lip + diffused inner refraction band
    float lip = exp(-depthDp / 1.0);
    float band = exp(-depthDp / 16.0);
    float innerShadow = exp(-depthDp / 6.0);

    float2 p = coordinate / max(resolution, float2(1.0));
    float topSheen = exp(-4.6 * p.y) * (uIsLight > 0.5 ? 0.30 : 0.16);
    float dSweep = (p.x * 0.52 + p.y * 0.85) - 0.16;
    float sweep = exp(-14.0 * dSweep * dSweep) * (uIsLight > 0.5 ? 0.22 : 0.10);

    float2 keyDir = normalize(float2(-0.52 + 0.24 * press, -0.85 + 0.18 * press));
    float key = max(dot(normal, keyDir), 0.0);
    float rim = max(dot(normal, -keyDir), 0.0);
    float power = mix(0.45, 1.0, intensity) * (1.0 + 0.18 * press);

    float3 body = uSurfaceTint + topSheen * float3(1.0, 1.0, 1.0) + sweep * float3(1.0, 1.0, 1.0);
    if (uIsLight > 0.5) {
        body -= innerShadow * (1.0 - key) * float3(0.04, 0.05, 0.08) * 0.45;
        body += band * power * key * float3(0.08, 0.09, 0.12);
        body += lip * power * ((0.35 + 0.55 * key) * float3(1.0, 1.0, 1.0) + 0.12 * rim * uRimTint);
    } else {
        body -= innerShadow * (1.0 - key) * float3(0.05, 0.05, 0.08) * 0.35;
        body += band * power * (key * uRimTint * 0.12 + rim * uRimTint * 0.06);
        body += lip * power * ((0.16 + 0.58 * key) * float3(1.0, 1.0, 1.0) + 0.22 * rim * uRimTint);
    }

    float grain = fract(52.9829189 * fract(dot(coordinate, float2(0.06711056, 0.00583715)))) - 0.5;
    body += grain * 0.006;

    float alpha = clamp(baseAlpha + 0.08 * band + 0.16 * lip + 0.05 * press, 0.0, 0.94);
    return half4(clamp(body, 0.0, 1.0) * alpha, alpha);
}
"""

private const val LuminousHeroShader = """
uniform float2 resolution;
uniform float cornerRadiusPx;
uniform float pxPerDp;
uniform float3 topColor;
uniform float3 midColor;
uniform float3 deepColor;
uniform float3 rimTint;

half4 main(float2 coordinate) {
    float2 halfSize = 0.5 * resolution;
    float r = min(cornerRadiusPx, min(halfSize.x, halfSize.y) * 0.99);
    float2 uv = coordinate - halfSize;
    float2 q = abs(uv) - (halfSize - r);
    float sdf = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    float depthDp = max(-sdf, 0.0) / max(pxPerDp, 1.0);

    float2 sgn = float2(uv.x < 0.0 ? -1.0 : 1.0, uv.y < 0.0 ? -1.0 : 1.0);
    float2 outside = max(q, 0.0);
    float2 nCorner = outside / max(length(outside), 0.0001);
    float2 nInner = (q.x > q.y) ? float2(1.0, 0.0) : float2(0.0, 1.0);
    float2 normal = mix(nInner, nCorner, step(0.0001, max(q.x, q.y))) * sgn;

    float2 p = coordinate / max(resolution, float2(1.0));
    float dTop = dot(p - float2(0.16, 0.12), p - float2(0.16, 0.12));
    float dBot = dot(p - float2(0.84, 0.88), p - float2(0.84, 0.88));
    float3 body = mix(midColor, topColor, exp(-2.3 * dTop));
    body = mix(body, deepColor, smoothstep(0.15, 1.15, p.y * 0.86 + p.x * 0.24));
    body += exp(-3.4 * dBot) * topColor * 0.26;

    // Physical Liquid Glass translucency: directional specular, internal reflection, soft inner shadow
    float lip = exp(-depthDp / 1.15);
    float band = exp(-depthDp / 18.0);
    float innerShadow = exp(-depthDp / 7.5);
    float2 keyDir = normalize(float2(-0.50, -0.86));
    float key = max(dot(normal, keyDir), 0.0);
    float rim = max(dot(normal, -keyDir), 0.0);

    float ds = p.y - 0.07 + 0.14 * p.x;
    float specularSweep = exp(-14.0 * ds * ds) * 0.13;
    float diag = (p.x * 0.62 - p.y * 0.78) - 0.02;
    float diagSheen = exp(-18.0 * diag * diag) * 0.075;
    float innerReflect = exp(-26.0 * (p.y - 0.92) * (p.y - 0.92)) * 0.06;

    body -= innerShadow * (1.0 - key) * float3(0.04, 0.05, 0.08) * 0.35;
    body += (specularSweep + diagSheen) * float3(1.0, 1.0, 1.0);
    body += innerReflect * rimTint;
    body += band * (key * 0.14 * rimTint + rim * 0.07 * topColor);
    body += lip * ((0.18 + 0.50 * key) * float3(1.0, 1.0, 1.0) + 0.24 * rim * rimTint);

    float grain = fract(52.9829189 * fract(dot(coordinate, float2(0.06711056, 0.00583715)))) - 0.5;
    body += grain * 0.008;
    float outAlpha = clamp(0.74 + 0.08 * lip + 0.04 * band, 0.0, 0.86);
    return half4(clamp(body, 0.0, 1.0) * outAlpha, outAlpha);
}
"""

@Composable
internal fun LiquidBackdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val palette = LocalBudgifyPalette.current
    val reducedMotion = LocalReducedMotion.current
    val phase = if (reducedMotion || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        null
    } else {
        val infinite = rememberInfiniteTransition(label = "LiquidAmbient")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 6.2831855f,
            animationSpec = infiniteRepeatable(tween(28_000, easing = LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse),
            label = "AmbientPhase"
        )
    }
    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(AtmosphericMeshShader) }.getOrNull()
        } else null
    }
    val brush = remember(shader) {
        if (Build.VERSION.SDK_INT >= 33 && shader != null) ShaderBrush(shader) else null
    }
    Box(
        modifier.drawBehind {
            if (shader != null && brush != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                shader.setFloatUniform("resolution", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                shader.setFloatUniform("phase", phase?.value ?: 0.7f)
                shader.setFloatUniform("uBase", palette.backdropBase.red, palette.backdropBase.green, palette.backdropBase.blue)
                shader.setFloatUniform("uMeshA", palette.meshA.red, palette.meshA.green, palette.meshA.blue)
                shader.setFloatUniform("uMeshB", palette.meshB.red, palette.meshB.green, palette.meshB.blue)
                shader.setFloatUniform("uMeshC", palette.meshC.red, palette.meshC.green, palette.meshC.blue)
                shader.setFloatUniform("uMeshD", palette.meshD.red, palette.meshD.green, palette.meshD.blue)
                shader.setFloatUniform("uIsLight", if (palette.isLight) 1f else 0f)
                drawRect(brush)
            } else {
                drawRect(palette.backdropBase)
                val alphaA = if (palette.isLight) 0.56f else 0.42f
                val alphaB = if (palette.isLight) 0.48f else 0.36f
                val alphaC = if (palette.isLight) 0.42f else 0.30f
                val rad = size.maxDimension * 0.85f
                drawCircle(
                    Brush.radialGradient(
                        colors = listOf(palette.meshA.copy(alpha = alphaA), Color.Transparent),
                        center = Offset(size.width * 0.16f, size.height * 0.16f),
                        radius = rad
                    ),
                    radius = rad,
                    center = Offset(size.width * 0.16f, size.height * 0.16f)
                )
                drawCircle(
                    Brush.radialGradient(
                        colors = listOf(palette.meshB.copy(alpha = alphaB), Color.Transparent),
                        center = Offset(size.width * 0.86f, size.height * 0.42f),
                        radius = rad
                    ),
                    radius = rad,
                    center = Offset(size.width * 0.86f, size.height * 0.42f)
                )
                drawCircle(
                    Brush.radialGradient(
                        colors = listOf(palette.meshC.copy(alpha = alphaC), Color.Transparent),
                        center = Offset(size.width * 0.28f, size.height * 0.84f),
                        radius = rad
                    ),
                    radius = rad,
                    center = Offset(size.width * 0.28f, size.height * 0.84f)
                )
            }
        },
        content = content
    )
}

@Composable
internal fun HeroGlassCard(
    palette: HeroPalette,
    modifier: Modifier = Modifier,
    corner: Dp = 28.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val active = LocalBudgifyPalette.current
    val colors = if (palette == HeroPalette.Magenta) active.heroPrimary else active.heroSecondary
    // Dense white chart labels need a deeper wash than the welcome illustrations.
    HeroGlassSurface(colors, modifier, corner, financial = true, content = content)
}

@Composable
internal fun HeroGlassSurface(
    colors: HeroCardColors,
    modifier: Modifier = Modifier,
    corner: Dp = 28.dp,
    financial: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val isLight = LocalBudgifyPalette.current.isLight
    val shape = RoundedCornerShape(corner)
    val shader = remember(colors) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                RuntimeShader(LuminousHeroShader).apply {
                    setFloatUniform("topColor", colors.topLeft.red, colors.topLeft.green, colors.topLeft.blue)
                    setFloatUniform("midColor", colors.mid.red, colors.mid.green, colors.mid.blue)
                    setFloatUniform("deepColor", colors.bottomRight.red, colors.bottomRight.green, colors.bottomRight.blue)
                    setFloatUniform("rimTint", colors.rimTint.red, colors.rimTint.green, colors.rimTint.blue)
                }
            }.getOrNull()
        } else null
    }
    Box(
        modifier
            .shadow(
                elevation = if (financial) 0.dp else if (isLight) 14.dp else 18.dp,
                shape = shape,
                ambientColor = colors.glow.copy(alpha = if (isLight) 0.22f else 0.30f),
                spotColor = colors.glow.copy(alpha = if (isLight) 0.28f else 0.36f)
            )
            .clip(shape)
            .drawWithCache {
                val brush = if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    shader.setFloatUniform("resolution", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                    shader.setFloatUniform("cornerRadiusPx", corner.toPx())
                    shader.setFloatUniform("pxPerDp", 1.dp.toPx())
                    ShaderBrush(shader)
                } else {
                    Brush.linearGradient(
                        0f to colors.topLeft.copy(alpha = 0.80f),
                        0.55f to colors.mid.copy(alpha = 0.76f),
                        1f to colors.bottomRight.copy(alpha = 0.82f)
                    )
                }
                onDrawBehind {
                    drawRect(brush)
                }
            }
            .border(
                0.8.dp,
                Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.44f),
                    0.48f to Color.White.copy(alpha = 0.08f),
                    1f to colors.rimTint.copy(alpha = 0.24f)
                ),
                shape
            ),
        content = content
    )
}

@Composable
internal fun GlassPanel(
    modifier: Modifier = Modifier,
    featured: Boolean = false,
    tier: GlassTier = if (featured) GlassTier.Featured else GlassTier.Standard,
    material: GlassMaterial = tier.material,
    corner: Dp = material.corner,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalBudgifyPalette.current
    val haptics = LocalHapticFeedback.current
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressProgress by animateFloatAsState(
        targetValue = if (onClick != null && pressed) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "GlassPress"
    )
    val scale = if (reducedMotion || onClick == null) 1f else 1f - 0.016f * pressProgress
    val shape = RoundedCornerShape(corner)
    val baseFill = when (material) {
        GlassMaterial.Clear -> palette.glassClearFill
        GlassMaterial.Tinted -> palette.glassTintedFill
        GlassMaterial.Frosted -> palette.glassFrostedFill
        GlassMaterial.Elevated -> palette.glassElevatedFill
        GlassMaterial.Subtle -> palette.glassSubtleFill
        GlassMaterial.Dense -> palette.colorScheme.surface
        GlassMaterial.Inset -> palette.textPrimary
    }
    val baseAlpha = if (palette.isLight) material.baseAlphaLight else material.baseAlphaDark
    val shader = remember(material, palette.isLight, baseFill, palette.colorScheme.secondary) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                RuntimeShader(LiquidGlassSurfaceShader).apply {
                    setFloatUniform("intensity", material.intensity)
                    setFloatUniform("baseAlpha", baseAlpha)
                    setFloatUniform("uSurfaceTint", baseFill.red, baseFill.green, baseFill.blue)
                    val rim = if (palette.isLight) palette.colorScheme.primary else palette.colorScheme.secondary
                    setFloatUniform("uRimTint", rim.red, rim.green, rim.blue)
                    setFloatUniform("uIsLight", if (palette.isLight) 1f else 0f)
                }
            }.getOrNull()
        } else null
    }
    val clickModifier = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            role = Role.Button,
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
        )
    } else Modifier

    // Android HWUI renders elevation shadows behind translucent glass as a visible inset dark rect.
    // Limit shadows to floating elements. List clipping cuts off shadows at viewport boundaries.
    val elevationModifier = if (material == GlassMaterial.Elevated) {
        Modifier.shadow(
            elevation = material.elevationDp,
            shape = shape,
            ambientColor = if (palette.isLight) Color(0xFF1E293B).copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.45f),
            spotColor = if (palette.isLight) Color(0xFF1E293B).copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.55f)
        )
    } else Modifier

    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(elevationModifier)
            .clip(shape)
            .then(clickModifier)
            .then(if (material == GlassMaterial.Dense) Modifier.background(baseFill) else Modifier)
            .drawWithCache {
                val brush = if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    shader.setFloatUniform("resolution", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                    shader.setFloatUniform("cornerRadiusPx", corner.toPx())
                    shader.setFloatUniform("pxPerDp", 1.dp.toPx())
                    shader.setFloatUniform("press", pressProgress)
                    ShaderBrush(shader)
                } else {
                    Brush.linearGradient(
                        listOf(
                            baseFill.copy(alpha = (baseAlpha + 0.08f).coerceAtMost(0.95f)),
                            baseFill.copy(alpha = baseAlpha.coerceAtMost(0.90f))
                        )
                    )
                }
                onDrawBehind { drawRect(brush) }
            }
            .border(
                if (material == GlassMaterial.Subtle) 0.7.dp else 0.9.dp,
                Brush.linearGradient(
                    0f to palette.glassBorderTop.copy(alpha = (palette.glassBorderTop.alpha + 0.10f * pressProgress).coerceAtMost(1f)),
                    0.5f to palette.glassBorderBottom,
                    1f to palette.glassBorderTop.copy(alpha = palette.glassBorderTop.alpha * 0.55f)
                ),
                shape
            ),
        content = content
    )
}

@Composable
internal fun LiquidActionPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val palette = LocalBudgifyPalette.current
    val haptics = LocalHapticFeedback.current
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressProgress by animateFloatAsState(
        targetValue = if (enabled && pressed) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "PillPress"
    )
    val scale = if (reducedMotion || !enabled) 1f else 1f - 0.042f * pressProgress
    val shape = RoundedCornerShape(18.dp)
    val bgTop = if (palette.isLight) palette.primaryActionBg.copy(alpha = 0.98f) else palette.heroPrimary.topLeft.copy(alpha = 0.98f)
    val bgBot = if (palette.isLight) palette.primaryActionBg else palette.heroPrimary.mid.copy(alpha = 0.99f)
    val ink = palette.primaryActionFg

    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.48f
            }
            .shadow(
                elevation = 16.dp,
                shape = shape,
                ambientColor = palette.heroPrimary.glow.copy(alpha = if (palette.isLight) 0.24f else 0.34f),
                spotColor = palette.heroPrimary.glow.copy(alpha = if (palette.isLight) 0.32f else 0.44f)
            )
            .clip(shape)
            .background(Brush.linearGradient(0f to bgTop, 1f to bgBot))
            .background(
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (palette.isLight) 0.16f else 0.20f),
                    0.45f to Color.Transparent
                )
            )
            .border(
                1.dp,
                Brush.linearGradient(
                    0f to Color.White.copy(alpha = if (palette.isLight) 0.36f else 0.52f),
                    0.55f to Color.White.copy(alpha = 0.12f),
                    1f to palette.heroPrimary.rimTint.copy(alpha = if (palette.isLight) 0.22f else 0.34f)
                ),
                shape
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .defaultMinSize(minHeight = 54.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides ink) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(color = ink)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    content = content
                )
            }
        }
    }
}

@Composable
internal fun GlassSecondaryPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    val palette = LocalBudgifyPalette.current
    val haptics = LocalHapticFeedback.current
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressProgress by animateFloatAsState(
        targetValue = if (enabled && pressed) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "SecondaryPillPress"
    )
    val scale = if (reducedMotion || !enabled) 1f else 1f - 0.028f * pressProgress
    val shape = RoundedCornerShape(16.dp)
    val fillTop = when {
        active -> palette.colorScheme.primary.copy(alpha = if (palette.isLight) 0.18f else 0.28f)
        palette.isLight -> Color.White.copy(alpha = 0.68f + 0.10f * pressProgress)
        else -> Color.White.copy(alpha = 0.13f + 0.06f * pressProgress)
    }
    val fillBot = when {
        active -> palette.colorScheme.primary.copy(alpha = if (palette.isLight) 0.11f else 0.16f)
        palette.isLight -> Color.White.copy(alpha = 0.48f)
        else -> Color.White.copy(alpha = 0.06f)
    }
    val borderColor = if (active) palette.colorScheme.primary.copy(alpha = 0.58f) else palette.glassBorderTop.copy(alpha = 0.56f)
    val ink = palette.textPrimary

    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.48f
            }
            .clip(shape)
            .background(Brush.verticalGradient(0f to fillTop, 1f to fillBot))
            .border(
                0.8.dp,
                Brush.verticalGradient(0f to borderColor, 1f to palette.glassBorderBottom),
                shape
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides ink) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(color = ink)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    content = content
                )
            }
        }
    }
}

/**
 * Brand-compliant Google Sign-In button integrated into the Liquid Glass aesthetic.
 * Uses Google's permitted dark (#131314) / light (#FFFFFF) treatments with the
 * official four-color Google "G" mark.
 */
@Composable
internal fun GoogleSignInGlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val palette = LocalBudgifyPalette.current
    val haptics = LocalHapticFeedback.current
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressProgress by animateFloatAsState(
        targetValue = if (enabled && pressed) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "GoogleBtnPress"
    )
    val scale = if (reducedMotion || !enabled) 1f else 1f - 0.032f * pressProgress
    val shape = RoundedCornerShape(16.dp)
    // Approved dark charcoal Google button preserved identically across all themes (dark & light)
    val container = Color(0xFF1E1F24)
    val labelColor = Color(0xFFE8EAED)
    val border = Color(0xFF8E918F)

    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.52f
            }
            .shadow(
                elevation = 10.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.24f),
                spotColor = Color.Black.copy(alpha = 0.30f)
            )
            .clip(shape)
            .background(container)
            .border(0.85.dp, border.copy(alpha = if (palette.isLight) 0.42f else 0.58f), shape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .defaultMinSize(minHeight = 54.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GoogleGMark(size = 20.dp)
            Text(
                text = text,
                color = labelColor,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.1.sp
                ),
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun GoogleGMark(size: Dp = 20.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val w = this.size.width
        val h = this.size.height
        val sx = w / 24f
        val sy = h / 24f

        // Official 4-color Google G geometry scaled to 24x24 viewport
        val blue = Path().apply {
            moveTo(22.56f * sx, 12.25f * sy)
            cubicTo(22.56f * sx, 11.47f * sy, 22.49f * sx, 10.72f * sy, 22.36f * sx, 10f * sy)
            lineTo(12f * sx, 10f * sy)
            lineTo(12f * sx, 14.26f * sy)
            lineTo(17.92f * sx, 14.26f * sy)
            cubicTo(17.66f * sx, 15.63f * sy, 16.88f * sx, 16.79f * sy, 15.71f * sx, 17.57f * sy)
            lineTo(15.71f * sx, 20.34f * sy)
            lineTo(19.28f * sx, 20.34f * sy)
            cubicTo(21.36f * sx, 18.42f * sy, 22.56f * sx, 15.60f * sy, 22.56f * sx, 12.25f * sy)
            close()
        }
        val green = Path().apply {
            moveTo(12f * sx, 23f * sy)
            cubicTo(14.97f * sx, 23f * sy, 17.46f * sx, 22.02f * sy, 19.28f * sx, 20.34f * sy)
            lineTo(15.71f * sx, 17.57f * sy)
            cubicTo(14.73f * sx, 18.23f * sy, 13.48f * sx, 18.63f * sy, 12f * sx, 18.63f * sy)
            cubicTo(9.14f * sx, 18.63f * sy, 6.71f * sx, 16.70f * sy, 5.84f * sx, 14.10f * sy)
            lineTo(2.18f * sx, 14.10f * sy)
            lineTo(2.18f * sx, 16.94f * sy)
            cubicTo(3.99f * sx, 20.53f * sy, 7.70f * sx, 23f * sy, 12f * sx, 23f * sy)
            close()
        }
        val yellow = Path().apply {
            moveTo(5.84f * sx, 14.09f * sy)
            cubicTo(5.62f * sx, 13.43f * sy, 5.49f * sx, 12.73f * sy, 5.49f * sx, 12f * sy)
            cubicTo(5.49f * sx, 11.27f * sy, 5.62f * sx, 10.57f * sy, 5.84f * sx, 9.91f * sy)
            lineTo(5.84f * sx, 7.07f * sy)
            lineTo(2.18f * sx, 7.07f * sy)
            cubicTo(1.43f * sx, 8.55f * sy, 1f * sx, 10.22f * sy, 1f * sx, 12f * sy)
            cubicTo(1f * sx, 13.78f * sy, 1.43f * sx, 15.45f * sy, 2.18f * sx, 16.93f * sy)
            lineTo(5.03f * sx, 14.71f * sy)
            lineTo(5.84f * sx, 14.09f * sy)
            close()
        }
        val red = Path().apply {
            moveTo(12f * sx, 5.38f * sy)
            cubicTo(13.62f * sx, 5.38f * sy, 15.06f * sx, 5.94f * sy, 16.21f * sx, 7.02f * sy)
            lineTo(19.36f * sx, 3.87f * sy)
            cubicTo(17.45f * sx, 2.09f * sy, 14.97f * sx, 1f * sy, 12f * sx, 1f * sy)
            cubicTo(7.70f * sx, 1f * sy, 3.99f * sx, 3.47f * sy, 2.18f * sx, 7.07f * sy)
            lineTo(5.84f * sx, 9.91f * sy)
            cubicTo(6.71f * sx, 7.31f * sy, 9.14f * sx, 5.38f * sy, 12f * sx, 5.38f * sy)
            close()
        }
        drawPath(blue, Color(0xFF4285F4), style = Fill)
        drawPath(green, Color(0xFF34A853), style = Fill)
        drawPath(yellow, Color(0xFFFBBC05), style = Fill)
        drawPath(red, Color(0xFFEA4335), style = Fill)
    }
}

/**
 * Reusable translucent segmented control with animated active indicator and haptic feedback.
 */
@Composable
internal fun <T> GlassSegmentedBar(
    options: List<Pair<T, String>>,
    selectedOption: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    compact: Boolean = false
) {
    val palette = LocalBudgifyPalette.current
    val haptics = LocalHapticFeedback.current
    val reducedMotion = LocalReducedMotion.current
    val trackShape = RoundedCornerShape(if (compact) 14.dp else 16.dp)
    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val width = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val wrap = width / scale < options.size * 98
    Column(
        modifier
            .fillMaxWidth()
            .clip(trackShape)
            .background(palette.glassSubtleFill)
            .border(0.75.dp, palette.divider, trackShape)
            .padding(if (compact) 3.dp else 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val columns = when {
            !wrap -> options.size
            options.size == 4 && width / scale >= 190 -> 2
            else -> 1
        }
        options.chunked(columns.coerceAtLeast(1)).forEach { line ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                line.forEach { (option, label) ->
                    val active = option == selectedOption
                    val bg by animateColorAsState(
                        targetValue = if (active) palette.primaryActionBg else Color.Transparent,
                        animationSpec = if (reducedMotion) snap() else tween(200),
                        label = "SegBg:$label"
                    )
                    val fg by animateColorAsState(
                        targetValue = if (active) palette.primaryActionFg else palette.textSecondary,
                        animationSpec = if (reducedMotion) snap() else tween(200),
                        label = "SegFg:$label"
                    )
                    val pillShape = RoundedCornerShape(if (compact) 11.dp else 12.dp)
                    Box(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(pillShape)
                            .background(bg)
                            .clickable(enabled = enabled, role = Role.RadioButton) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(option)
                            }
                            .semantics { selected = active }
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            color = fg.copy(alpha = if (enabled) 1f else 0.5f),
                            style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Lightweight inset Liquid Glass search input for filtering transactions.
 */
@Composable
internal fun GlassSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalBudgifyPalette.current
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clip(shape)
            .background(palette.glassSubtleFill)
            .border(0.8.dp, palette.divider, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SearchGlyph(palette.textSecondary, size = 17.dp)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(
                    placeholder,
                    color = palette.textMuted,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.textPrimary),
                cursorBrush = SolidColor(palette.colorScheme.primary),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            Box(
                Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(palette.glassSubtleFill)
                    .clickable(role = Role.Button) { onQueryChange("") },
                contentAlignment = Alignment.Center
            ) {
                CloseGlyph(palette.textSecondary, size = 13.dp)
            }
        }
    }
}

/**
 * Elevated frosted Liquid Glass snackbar host matching the design system.
 */
@Composable
internal fun GlassSnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    val palette = LocalBudgifyPalette.current
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        GlassPanel(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth(),
            material = GlassMaterial.Elevated,
            corner = 18.dp
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    data.visuals.message,
                    color = palette.textPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                data.visuals.actionLabel?.let { label ->
                    Text(
                        label,
                        color = palette.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.clickable { data.performAction() }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LiquidGlassDialog(
    onDismissRequest: () -> Unit,
    title: String,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
    actions: @Composable () -> Unit
) {
    val palette = LocalBudgifyPalette.current
    Dialog(onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ModalDiffusion()
        GlassPanel(
            modifier = Modifier.imePadding().padding(20.dp).widthIn(max = 480.dp).fillMaxWidth(),
            material = GlassMaterial.Dense
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (icon != null) icon()
                    Text(
                        title,
                        modifier = Modifier.weight(1f).semantics { heading() },
                        color = palette.textPrimary,
                        style = MaterialTheme.typography.titleLarge
                    )
                }
                CompositionLocalProvider(LocalContentColor provides palette.textPrimary) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) { actions() }
            }
        }
    }
}
