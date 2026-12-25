package com.mbazed.budgify

import android.animation.ValueAnimator
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

internal val LocalReducedMotion = compositionLocalOf { false }

@Composable
internal fun rememberSystemReducedMotion(trigger: Int = 0): Boolean =
    remember(trigger) { !ValueAnimator.areAnimatorsEnabled() }

internal enum class GlassTier(val corner: Dp, val intensity: Float, val baseAlpha: Float) {
    Featured(30.dp, 0.90f, 0.72f),
    Standard(26.dp, 0.50f, 0.64f),
    Row(20.dp, 0.25f, 0.42f)
}

internal enum class HeroPalette(
    val glow: Color,
    val primaryHex: Long,
    val midHex: Long,
    val deepHex: Long,
    val rimHex: Long
) {
    Magenta(Color(0xFFEC1F7E), 0xFFEC1F7E, 0xFF9C1258, 0xFF2B0720, 0xFFFFB5D8),
    Cobalt(Color(0xFF1A84FF), 0xFF1A84FF, 0xFF0D44BA, 0xFF081438, 0xFFAED8FF)
}

private const val ObsidianAuroraShader = """
uniform float2 resolution;
uniform float phase;

half4 main(float2 coordinate) {
    float2 uv = coordinate / max(resolution, float2(1.0));
    float aspect = resolution.x / max(resolution.y, 1.0);
    float2 p = float2((uv.x - 0.5) * aspect, uv.y - 0.5);

    // Deep obsidian void with ultra-tight localized jewel-tone ambient pools
    float2 cMag = float2(-0.30 + 0.06 * cos(phase), -0.32 + 0.04 * sin(phase));
    float2 cCob = float2(0.32 + 0.06 * sin(phase * 0.8 + 1.2), -0.02 + 0.06 * cos(phase * 0.8));
    float2 cVio = float2(-0.18 + 0.05 * sin(phase + 2.4), 0.36 + 0.04 * cos(phase * 0.7));

    float gMag = exp(-6.2 * dot(p - cMag, p - cMag));
    float gCob = exp(-6.8 * dot(p - cCob, p - cCob));
    float gVio = exp(-7.5 * dot(p - cVio, p - cVio));

    float3 obsidian = float3(0.022, 0.022, 0.036);
    float3 light = gMag * float3(0.18, 0.025, 0.11) +
                   gCob * float3(0.022, 0.075, 0.22) +
                   gVio * float3(0.075, 0.025, 0.14);
    float3 color = obsidian + light;

    float grain = fract(52.9829189 * fract(dot(coordinate, float2(0.06711056, 0.00583715)))) - 0.5;
    color += grain * 0.008;
    return half4(clamp(color, 0.0, 1.0), 1.0);
}
"""

private const val SmokedCrystalShader = """
uniform float2 resolution;
uniform float cornerRadiusPx;
uniform float pxPerDp;
uniform float intensity;
uniform float baseAlpha;
uniform float press;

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

    // Razor-thin liquid glass meniscus bevel
    float lip = exp(-depthDp / 0.95);
    float band = exp(-depthDp / 14.0);

    float2 p = coordinate / max(resolution, float2(1.0));
    float topSheen = exp(-3.4 * p.y) * 0.085;
    float3 smoked = float3(0.048, 0.050, 0.072) + topSheen * float3(0.85, 0.88, 1.0);

    float2 keyDir = normalize(float2(-0.55 + 0.3 * press, -0.83 + 0.2 * press));
    float key = max(dot(normal, keyDir), 0.0);
    float rim = max(dot(normal, -keyDir), 0.0);
    float power = mix(0.45, 1.0, intensity) * (1.0 + 0.20 * press);

    float3 color = smoked;
    color += band * power * (key * float3(0.06, 0.062, 0.09) + rim * float3(0.02, 0.035, 0.07));
    color += lip * power * (
        (0.08 + 0.42 * key) * float3(0.95, 0.96, 1.0) +
        (0.16 * rim) * float3(0.55, 0.72, 1.0)
    );

    float grain = fract(52.9829189 * fract(dot(coordinate, float2(0.06711056, 0.00583715)))) - 0.5;
    color += grain * 0.007;

    float alpha = clamp(baseAlpha + 0.16 * band + 0.10 * lip + 0.04 * press, 0.0, 0.94);
    return half4(clamp(color, 0.0, 1.0) * alpha, alpha);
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
    float dTop = dot(p - float2(0.18, 0.12), p - float2(0.18, 0.12));
    float dBot = dot(p - float2(0.82, 0.88), p - float2(0.82, 0.88));
    float3 body = mix(midColor, topColor, exp(-2.2 * dTop));
    body = mix(body, deepColor, smoothstep(0.18, 1.15, p.y * 0.88 + p.x * 0.25));
    body += exp(-3.5 * dBot) * topColor * 0.28;

    // Liquid glass specular curve across top edge
    float lip = exp(-depthDp / 1.1);
    float band = exp(-depthDp / 16.0);
    float2 keyDir = normalize(float2(-0.52, -0.85));
    float key = max(dot(normal, keyDir), 0.0);
    float rim = max(dot(normal, -keyDir), 0.0);

    float specularSweep = exp(-14.0 * pow(p.y - 0.04 + 0.12 * p.x, 2.0)) * 0.20;
    body += specularSweep * float3(1.0, 1.0, 1.0);
    body += band * (key * 0.14 * rimTint + rim * 0.05 * topColor);
    body += lip * ((0.18 + 0.56 * key) * float3(1.0, 1.0, 1.0) + 0.22 * rim * rimTint);

    float grain = fract(52.9829189 * fract(dot(coordinate, float2(0.06711056, 0.00583715)))) - 0.5;
    body += grain * 0.010;
    return half4(clamp(body, 0.0, 1.0), 0.96);
}
"""

@Composable
internal fun LiquidBackdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val reducedMotion = LocalReducedMotion.current
    val phase = if (reducedMotion || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        0.7f
    } else {
        val infinite = rememberInfiniteTransition(label = "LiquidAmbient")
        val animated by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 6.2831855f,
            animationSpec = infiniteRepeatable(tween(24_000, easing = LinearEasing)),
            label = "AmbientPhase"
        )
        animated
    }
    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(ObsidianAuroraShader) }.getOrNull()
        } else null
    }
    Box(
        modifier.drawBehind {
            if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                shader.setFloatUniform("resolution", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                shader.setFloatUniform("phase", phase)
                drawRect(ShaderBrush(shader))
            } else {
                drawRect(Color(0xFF06060B))
                drawCircle(
                    Brush.radialGradient(
                        colors = listOf(Color(0x36EC1F7E), Color.Transparent),
                        center = Offset(size.width * 0.14f, size.height * 0.16f),
                        radius = size.minDimension * 0.62f
                    )
                )
                drawCircle(
                    Brush.radialGradient(
                        colors = listOf(Color(0x2F1A84FF), Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.42f),
                        radius = size.minDimension * 0.62f
                    )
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
    corner: Dp = 32.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(corner)
    val shader = remember(palette) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                RuntimeShader(LuminousHeroShader).apply {
                    val t = Color(palette.primaryHex)
                    val m = Color(palette.midHex)
                    val d = Color(palette.deepHex)
                    val r = Color(palette.rimHex)
                    setFloatUniform("topColor", t.red, t.green, t.blue)
                    setFloatUniform("midColor", m.red, m.green, m.blue)
                    setFloatUniform("deepColor", d.red, d.green, d.blue)
                    setFloatUniform("rimTint", r.red, r.green, r.blue)
                }
            }.getOrNull()
        } else null
    }
    Box(
        modifier
            .shadow(
                elevation = 22.dp,
                shape = shape,
                ambientColor = palette.glow.copy(alpha = 0.45f),
                spotColor = palette.glow.copy(alpha = 0.55f)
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
                        0f to Color(palette.primaryHex),
                        0.55f to Color(palette.midHex),
                        1f to Color(palette.deepHex)
                    )
                }
                onDrawBehind { drawRect(brush) }
            }
            .border(
                0.9.dp,
                Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.62f),
                    0.45f to Color.White.copy(alpha = 0.14f),
                    1f to Color(palette.rimHex).copy(alpha = 0.34f)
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
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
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
    val scale = if (reducedMotion || onClick == null) 1f else 1f - 0.018f * pressProgress
    val shape = RoundedCornerShape(tier.corner)
    val shader = remember(tier) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                RuntimeShader(SmokedCrystalShader).apply {
                    setFloatUniform("intensity", tier.intensity)
                    setFloatUniform("baseAlpha", tier.baseAlpha)
                }
            }.getOrNull()
        } else null
    }
    val clickModifier = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            role = Role.Button,
            onClick = onClick
        )
    } else Modifier

    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .then(clickModifier)
            .drawWithCache {
                val brush = if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    shader.setFloatUniform("resolution", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                    shader.setFloatUniform("cornerRadiusPx", tier.corner.toPx())
                    shader.setFloatUniform("pxPerDp", 1.dp.toPx())
                    shader.setFloatUniform("press", pressProgress)
                    ShaderBrush(shader)
                } else {
                    Brush.linearGradient(
                        listOf(
                            Color(0xC214151F),
                            Color(0xB80B0C13)
                        )
                    )
                }
                onDrawBehind { drawRect(brush) }
            }
            .border(
                0.75.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.28f + 0.14f * pressProgress),
                        Color.White.copy(alpha = 0.05f),
                        Color(0xFFA9C8FF).copy(alpha = 0.16f + 0.08f * pressProgress)
                    )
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
    content: @Composable RowScope.() -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressProgress by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "PillPress"
    )
    val scale = if (reducedMotion) 1f else 1f - 0.048f * pressProgress
    val shape = RoundedCornerShape(999.dp)
    val ink = Color(0xFF0A0A12)

    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = 18.dp,
                shape = shape,
                ambientColor = Color.White.copy(alpha = 0.35f),
                spotColor = Color(0xFFEC1F7E).copy(alpha = 0.38f)
            )
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    0f to Color.White,
                    1f to Color(0xFFEAEBF4)
                )
            )
            .border(
                1.dp,
                Brush.verticalGradient(
                    0f to Color.White,
                    1f to Color.White.copy(alpha = 0.45f)
                ),
                shape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick
            )
            .defaultMinSize(minHeight = 54.dp)
            .padding(horizontal = 22.dp, vertical = 12.dp),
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
internal fun LiquidGlassDialog(
    onDismissRequest: () -> Unit,
    title: String,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
    actions: @Composable RowScope.() -> Unit
) {
    Dialog(onDismissRequest = onDismissRequest) {
        GlassPanel(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(28.dp, RoundedCornerShape(30.dp), ambientColor = Color.Black, spotColor = Color.Black),
            tier = GlassTier.Featured
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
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
                        color = MaterialTheme.colorScheme.onBackground,
                        style = MaterialTheme.typography.titleLarge
                    )
                }
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    content = actions
                )
            }
        }
    }
}
