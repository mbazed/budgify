package com.mbazed.budgify

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

internal enum class BudgifyThemeId(
    val displayName: String,
    val description: String,
    val previewSwatches: List<Color>,
    val defaultLight: Boolean = false
) {
    AURORA(
        "Aurora",
        "Deep indigo, violet, cyan & lavender",
        listOf(Color(0xFF0A0C1B), Color(0xFF6E5BFF), Color(0xFF39C6E8), Color(0xFFD5A6FF))
    ),
    MIDNIGHT(
        "Midnight",
        "Midnight navy, sapphire & ice blue",
        listOf(Color(0xFF050B18), Color(0xFF1D4ED8), Color(0xFF38BDF8), Color(0xFFBAE6FD))
    ),
    OBSIDIAN(
        "Obsidian",
        "OLED black, graphite & silver",
        listOf(Color(0xFF000000), Color(0xFF1C1E24), Color(0xFF6B7280), Color(0xFFE5E7EB))
    ),
    EMERALD(
        "Emerald",
        "Deep forest green, jade & mint",
        listOf(Color(0xFF04140F), Color(0xFF059669), Color(0xFF34D399), Color(0xFFA7F3D0))
    ),
    AMETHYST(
        "Amethyst",
        "Dark plum, royal purple & lilac",
        listOf(Color(0xFF12081B), Color(0xFF7E22CE), Color(0xFFA855F7), Color(0xFFE9D5FF))
    ),
    OCEAN(
        "Ocean",
        "Deep teal, marine blue & turquoise",
        listOf(Color(0xFF031418), Color(0xFF0284C7), Color(0xFF14B8A6), Color(0xFF99F6E4))
    ),
    SUNSET(
        "Sunset",
        "Burgundy, coral, peach & warm amber",
        listOf(Color(0xFF1A0910), Color(0xFFBE123C), Color(0xFFF97316), Color(0xFFFDE68A))
    ),
    ARCTIC(
        "Arctic",
        "Frosted white, pale blue & cool silver",
        listOf(Color(0xFFF2F6FC), Color(0xFFCDE3F8), Color(0xFF60A5FA), Color(0xFF94A3B8)),
        defaultLight = true
    ),
    ROSE_QUARTZ(
        "Rose Quartz",
        "Dusty rose, muted pink & champagne",
        listOf(Color(0xFF1A0D14), Color(0xFFBE5A7D), Color(0xFFE5A4B4), Color(0xFFF3DEC6))
    ),
    MONOCHROME(
        "Monochrome",
        "Minimal neutral tones & restrained accents",
        listOf(Color(0xFF111113), Color(0xFF3F3F46), Color(0xFF71717A), Color(0xFFF4F4F5))
    );

    companion object {
        fun fromStorage(raw: String?): BudgifyThemeId {
            if (raw.isNullOrBlank()) return AURORA
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: AURORA
        }
    }
}

internal enum class AppearanceMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light");

    companion object {
        fun fromStorage(raw: String?): AppearanceMode {
            if (raw.isNullOrBlank()) return SYSTEM
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SYSTEM
        }
    }
}

@Immutable
internal data class HeroCardColors(
    val topLeft: Color,
    val mid: Color,
    val bottomRight: Color,
    val glow: Color,
    val rimTint: Color,
    val onHero: Color = Color.White,
    val onHeroMuted: Color = Color.White.copy(alpha = 0.74f)
)

@Immutable
internal data class BudgifyPalette(
    val id: BudgifyThemeId,
    val isLight: Boolean,
    val colorScheme: ColorScheme,
    val backdropBase: Color,
    val meshA: Color,
    val meshB: Color,
    val meshC: Color,
    val meshD: Color,
    val glassClearFill: Color,
    val glassFrostedFill: Color,
    val glassElevatedFill: Color,
    val glassSubtleFill: Color,
    val glassTintedFill: Color,
    val glassBorderTop: Color,
    val glassBorderBottom: Color,
    val glassSpecular: Color,
    val glassInnerShadow: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val divider: Color,
    val topBarScrim: Color,
    val heroPrimary: HeroCardColors,
    val heroSecondary: HeroCardColors,
    val income: Color,
    val expense: Color,
    val transfer: Color,
    val warning: Color,
    val error: Color,
    val primaryActionBg: Color,
    val primaryActionFg: Color,
    val selectedChipBg: Color,
    val selectedChipFg: Color,
    val selectedChipMuted: Color,
    val categoryColors: List<Color>,
    val avatarRing: List<Color>
)

internal fun resolveIsLight(
    themeId: BudgifyThemeId,
    mode: AppearanceMode,
    systemDark: Boolean
): Boolean = when (mode) {
    AppearanceMode.LIGHT -> true
    AppearanceMode.DARK -> false
    AppearanceMode.SYSTEM -> !systemDark
}

internal fun resolvePalette(themeId: BudgifyThemeId, isLight: Boolean): BudgifyPalette =
    if (isLight) buildLightPalette(themeId) else buildDarkPalette(themeId)

private fun darkCategoryColors(): List<Color> = listOf(
    Color(0xFFFF7BA8), // Food
    Color(0xFF56C7FF), // Travel
    Color(0xFFFFCA5C), // Shopping
    Color(0xFF8EA8FF), // Bills
    Color(0xFFD790FF), // Entertainment
    Color(0xFF4BE3B0), // Health
    Color(0xFFB4BCD3)  // Other
)

private fun lightCategoryColors(): List<Color> = listOf(
    Color(0xFFD12F6B), // Food
    Color(0xFF0A7EC2), // Travel
    Color(0xFFC27803), // Shopping
    Color(0xFF4353C4), // Bills
    Color(0xFF8636C4), // Entertainment
    Color(0xFF0E8F68), // Health
    Color(0xFF596277)  // Other
)

private fun buildDarkPalette(id: BudgifyThemeId): BudgifyPalette {
    val base: Color
    val meshA: Color
    val meshB: Color
    val meshC: Color
    val meshD: Color
    val accent: Color
    val accentSecondary: Color
    val surface: Color
    val surfaceVar: Color
    val onSurfaceVar: Color
    val heroPrimary: HeroCardColors
    val heroSecondary: HeroCardColors
    val ring: List<Color>

    when (id) {
        BudgifyThemeId.AURORA -> {
            base = Color(0xFF070812)
            meshA = Color(0xFF46358F) // Deep indigo-violet
            meshB = Color(0xFF1D4E89) // Twilight blue
            meshC = Color(0xFF155E75) // Soft cyan depth
            meshD = Color(0xFF6B3F8E) // Lavender mist
            accent = Color(0xFF9F8CFF)
            accentSecondary = Color(0xFF5ED4F3)
            surface = Color(0xFF121426)
            surfaceVar = Color(0xFF1C2038)
            onSurfaceVar = Color(0xFFAEB5D1)
            heroPrimary = HeroCardColors(
                topLeft = Color(0xFF805AD5),
                mid = Color(0xFF4C3A9E),
                bottomRight = Color(0xFF1C1844),
                glow = Color(0xFF7B61FF),
                rimTint = Color(0xFFD8C8FF)
            )
            heroSecondary = HeroCardColors(
                topLeft = Color(0xFF2896C9),
                mid = Color(0xFF1A4E8C),
                bottomRight = Color(0xFF0B1C3E),
                glow = Color(0xFF38BDF8),
                rimTint = Color(0xFFB3E8FF)
            )
            ring = listOf(Color(0xFF5ED4F3), Color(0xFF9F8CFF), Color(0xFFD5A6FF), Color(0xFF4BE3B0), Color(0xFF5ED4F3))
        }
        BudgifyThemeId.MIDNIGHT -> {
            base = Color(0xFF040814)
            meshA = Color(0xFF163A7D)
            meshB = Color(0xFF0F4C81)
            meshC = Color(0xFF1E3A5F)
            meshD = Color(0xFF0E7490)
            accent = Color(0xFF60A5FA)
            accentSecondary = Color(0xFF7DD3FC)
            surface = Color(0xFF0D1528)
            surfaceVar = Color(0xFF16223D)
            onSurfaceVar = Color(0xFFA7B8D6)
            heroPrimary = HeroCardColors(
                topLeft = Color(0xFF2563EB),
                mid = Color(0xFF1D408A),
                bottomRight = Color(0xFF0A1633),
                glow = Color(0xFF3B82F6),
                rimTint = Color(0xFFBFDBFE)
            )
            heroSecondary = HeroCardColors(
                topLeft = Color(0xFF0EA5E9),
                mid = Color(0xFF0B4E7A),
                bottomRight = Color(0xFF071A2F),
                glow = Color(0xFF38BDF8),
                rimTint = Color(0xFFBAE6FD)
            )
            ring = listOf(Color(0xFF7DD3FC), Color(0xFF3B82F6), Color(0xFF6366F1), Color(0xFF7DD3FC))
        }
        BudgifyThemeId.OBSIDIAN -> {
            base = Color(0xFF000000)
            meshA = Color(0xFF1C1F26)
            meshB = Color(0xFF14161A)
            meshC = Color(0xFF232730)
            meshD = Color(0xFF17181C)
            accent = Color(0xFFD4D8E1)
            accentSecondary = Color(0xFF9CA3AF)
            surface = Color(0xFF0D0E11)
            surfaceVar = Color(0xFF191B20)
            onSurfaceVar = Color(0xFFA1A6B0)
            heroPrimary = HeroCardColors(
                topLeft = Color(0xFF363A45),
                mid = Color(0xFF1C1F26),
                bottomRight = Color(0xFF090A0D),
                glow = Color(0xFF6B7280),
                rimTint = Color(0xFFE5E7EB)
            )
            heroSecondary = HeroCardColors(
                topLeft = Color(0xFF282E3A),
                mid = Color(0xFF151921),
                bottomRight = Color(0xFF07080A),
                glow = Color(0xFF64748B),
                rimTint = Color(0xFFD1D5DB)
            )
            ring = listOf(Color(0xFFE5E7EB), Color(0xFF6B7280), Color(0xFF9CA3AF), Color(0xFFE5E7EB))
        }
        BudgifyThemeId.EMERALD -> {
            base = Color(0xFF04100C)
            meshA = Color(0xFF0B5240)
            meshB = Color(0xFF0F4C4C)
            meshC = Color(0xFF134E3A)
            meshD = Color(0xFF065F46)
            accent = Color(0xFF34D399)
            accentSecondary = Color(0xFF6EE7B7)
            surface = Color(0xFF0A1F18)
            surfaceVar = Color(0xFF122E25)
            onSurfaceVar = Color(0xFFA0C4B7)
            heroPrimary = HeroCardColors(
                topLeft = Color(0xFF0D9468),
                mid = Color(0xFF075C44),
                bottomRight = Color(0xFF042219),
                glow = Color(0xFF10B981),
                rimTint = Color(0xFFA7F3D0)
            )
            heroSecondary = HeroCardColors(
                topLeft = Color(0xFF0E8F9A),
                mid = Color(0xFF0B5360),
                bottomRight = Color(0xFF062028),
                glow = Color(0xFF2DD4BF),
                rimTint = Color(0xFF99F6E4)
            )
            ring = listOf(Color(0xFF34D399), Color(0xFF2DD4BF), Color(0xFFA7F3D0), Color(0xFF34D399))
        }
        BudgifyThemeId.AMETHYST -> {
            base = Color(0xFF0C0614)
            meshA = Color(0xFF4F2378)
            meshB = Color(0xFF311E68)
            meshC = Color(0xFF6B2A6B)
            meshD = Color(0xFF3B245E)
            accent = Color(0xFFC084FC)
            accentSecondary = Color(0xFFE9A8F2)
            surface = Color(0xFF180E26)
            surfaceVar = Color(0xFF26173B)
            onSurfaceVar = Color(0xFFC0B0D4)
            heroPrimary = HeroCardColors(
                topLeft = Color(0xFF9333EA),
                mid = Color(0xFF5C1E99),
                bottomRight = Color(0xFF210B3D),
                glow = Color(0xFFA855F7),
                rimTint = Color(0xFFE9D5FF)
            )
            heroSecondary = HeroCardColors(
                topLeft = Color(0xFFA855A3),
                mid = Color(0xFF612B75),
                bottomRight = Color(0xFF240F34),
                glow = Color(0xFFC084FC),
                rimTint = Color(0xFFF3E8FF)
            )
            ring = listOf(Color(0xFFC084FC), Color(0xFFE879F9), Color(0xFF818CF8), Color(0xFFC084FC))
        }
        BudgifyThemeId.OCEAN -> {
            base = Color(0xFF031016)
            meshA = Color(0xFF0C5A70)
            meshB = Color(0xFF0D4478)
            meshC = Color(0xFF0E6966)
            meshD = Color(0xFF115E78)
            accent = Color(0xFF2DD4BF)
            accentSecondary = Color(0xFF38BDF8)
            surface = Color(0xFF091E26)
            surfaceVar = Color(0xFF112D38)
            onSurfaceVar = Color(0xFF9AC2CE)
            heroPrimary = HeroCardColors(
                topLeft = Color(0xFF0D9488),
                mid = Color(0xFF0B5862),
                bottomRight = Color(0xFF05242B),
                glow = Color(0xFF14B8A6),
                rimTint = Color(0xFF99F6E4)
            )
            heroSecondary = HeroCardColors(
                topLeft = Color(0xFF0284C7),
                mid = Color(0xFF0C4A7A),
                bottomRight = Color(0xFF071F3A),
                glow = Color(0xFF38BDF8),
                rimTint = Color(0xFFBAE6FD)
            )
            ring = listOf(Color(0xFF2DD4BF), Color(0xFF38BDF8), Color(0xFF99F6E4), Color(0xFF2DD4BF))
        }
        BudgifyThemeId.SUNSET -> {
            base = Color(0xFF14070D)
            meshA = Color(0xFF7A223A)
            meshB = Color(0xFF7C3522)
            meshC = Color(0xFF5A1E3E)
            meshD = Color(0xFF8C4A1F)
            accent = Color(0xFFFB923C)
            accentSecondary = Color(0xFFFDA4AF)
            surface = Color(0xFF221017)
            surfaceVar = Color(0xFF321822)
            onSurfaceVar = Color(0xFFD2B2B8)
            heroPrimary = HeroCardColors(
                topLeft = Color(0xFFCA3C58),
                mid = Color(0xFF861E3A),
                bottomRight = Color(0xFF300B1B),
                glow = Color(0xFFE11D48),
                rimTint = Color(0xFFFECDD3)
            )
            heroSecondary = HeroCardColors(
                topLeft = Color(0xFFEA7230),
                mid = Color(0xFF9D3D19),
                bottomRight = Color(0xFF3A160B),
                glow = Color(0xFFF97316),
                rimTint = Color(0xFFFED7AA)
            )
            ring = listOf(Color(0xFFFDA4AF), Color(0xFFFB923C), Color(0xFFFDE68A), Color(0xFFFDA4AF))
        }
        BudgifyThemeId.ARCTIC -> {
            // Arctic dark variant (when user explicitly selects Dark mode)
            base = Color(0xFF0A121E)
            meshA = Color(0xFF1F3C5C)
            meshB = Color(0xFF2A4661)
            meshC = Color(0xFF1A314A)
            meshD = Color(0xFF365570)
            accent = Color(0xFF93C5FD)
            accentSecondary = Color(0xFFCBD5E1)
            surface = Color(0xFF132030)
            surfaceVar = Color(0xFF1E3046)
            onSurfaceVar = Color(0xFFB4C5D8)
            heroPrimary = HeroCardColors(
                topLeft = Color(0xFF4778A8),
                mid = Color(0xFF2A4F73),
                bottomRight = Color(0xFF112338),
                glow = Color(0xFF60A5FA),
                rimTint = Color(0xFFDBEAFE)
            )
            heroSecondary = HeroCardColors(
                topLeft = Color(0xFF5D768E),
                mid = Color(0xFF374C61),
                bottomRight = Color(0xFF172330),
                glow = Color(0xFF94A3B8),
                rimTint = Color(0xFFE2E8F0)
            )
            ring = listOf(Color(0xFFE2E8F0), Color(0xFF93C5FD), Color(0xFFCBD5E1), Color(0xFFE2E8F0))
        }
        BudgifyThemeId.ROSE_QUARTZ -> {
            base = Color(0xFF140B10)
            meshA = Color(0xFF69334B)
            meshB = Color(0xFF5A374E)
            meshC = Color(0xFF6B493B)
            meshD = Color(0xFF4E2A3C)
            accent = Color(0xFFF0B1C5)
            accentSecondary = Color(0xFFF3D5B5)
            surface = Color(0xFF22141B)
            surfaceVar = Color(0xFF311E28)
            onSurfaceVar = Color(0xFFD0B6C1)
            heroPrimary = HeroCardColors(
                topLeft = Color(0xFFB85C7E),
                mid = Color(0xFF7D3452),
                bottomRight = Color(0xFF2E1220),
                glow = Color(0xFFDB7093),
                rimTint = Color(0xFFFCE7F3)
            )
            heroSecondary = HeroCardColors(
                topLeft = Color(0xFFB68F6B),
                mid = Color(0xFF7A5643),
                bottomRight = Color(0xFF2C1D19),
                glow = Color(0xFFD6B28D),
                rimTint = Color(0xFFFDEBD6)
            )
            ring = listOf(Color(0xFFF0B1C5), Color(0xFFF3D5B5), Color(0xFFD8A0B8), Color(0xFFF0B1C5))
        }
        BudgifyThemeId.MONOCHROME -> {
            base = Color(0xFF0A0A0C)
            meshA = Color(0xFF232328)
            meshB = Color(0xFF1A1A1F)
            meshC = Color(0xFF2C2C32)
            meshD = Color(0xFF1D1D22)
            accent = Color(0xFFE4E4E7)
            accentSecondary = Color(0xFFA1A1AA)
            surface = Color(0xFF141418)
            surfaceVar = Color(0xFF212127)
            onSurfaceVar = Color(0xFFA1A1AA)
            heroPrimary = HeroCardColors(
                topLeft = Color(0xFF3D3D44),
                mid = Color(0xFF222227),
                bottomRight = Color(0xFF0F0F12),
                glow = Color(0xFF71717A),
                rimTint = Color(0xFFF4F4F5)
            )
            heroSecondary = HeroCardColors(
                topLeft = Color(0xFF2D2D33),
                mid = Color(0xFF1A1A1F),
                bottomRight = Color(0xFF0C0C0E),
                glow = Color(0xFF52525B),
                rimTint = Color(0xFFD4D4D8)
            )
            ring = listOf(Color(0xFFF4F4F5), Color(0xFF71717A), Color(0xFFD4D4D8), Color(0xFFF4F4F5))
        }
    }

    val textPrimary = Color(0xFFF5F7FC)
    val error = Color(0xFFFF6B7E)
    val scheme = darkColorScheme(
        primary = accent,
        onPrimary = Color(0xFF0B0C14),
        primaryContainer = heroPrimary.mid,
        onPrimaryContainer = Color(0xFFF8F9FF),
        secondary = accentSecondary,
        onSecondary = Color(0xFF08121E),
        secondaryContainer = heroSecondary.mid,
        onSecondaryContainer = Color(0xFFEFF6FF),
        background = base,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceVar,
        onSurfaceVariant = onSurfaceVar,
        outline = onSurfaceVar.copy(alpha = 0.6f),
        outlineVariant = Color.White.copy(alpha = 0.14f),
        error = error,
        onError = Color(0xFF2A040A),
        errorContainer = Color(0xFF5E1622),
        onErrorContainer = Color(0xFFFFD8DE)
    )

    return BudgifyPalette(
        id = id,
        isLight = false,
        colorScheme = scheme,
        backdropBase = base,
        meshA = meshA,
        meshB = meshB,
        meshC = meshC,
        meshD = meshD,
        glassClearFill = Color.White.copy(alpha = 0.08f),
        glassFrostedFill = surface.copy(alpha = 0.52f),
        glassElevatedFill = surface.copy(alpha = 0.82f),
        glassSubtleFill = Color.White.copy(alpha = 0.08f),
        glassTintedFill = accent.copy(alpha = 0.24f),
        glassBorderTop = Color.White.copy(alpha = 0.32f),
        glassBorderBottom = Color.White.copy(alpha = 0.09f),
        glassSpecular = Color.White.copy(alpha = 0.24f),
        glassInnerShadow = Color.Black.copy(alpha = 0.22f),
        textPrimary = textPrimary,
        textSecondary = onSurfaceVar,
        textMuted = onSurfaceVar.copy(alpha = 0.72f),
        divider = Color.White.copy(alpha = 0.09f),
        topBarScrim = base.copy(alpha = 0.88f),
        heroPrimary = heroPrimary,
        heroSecondary = heroSecondary,
        income = Color(0xFF4BE3B0),
        expense = Color(0xFFFF7A9A),
        transfer = Color(0xFF9AC5FF),
        warning = Color(0xFFFFC857),
        error = error,
        primaryActionBg = heroPrimary.mid,
        primaryActionFg = Color.White,
        selectedChipBg = heroPrimary.mid,
        selectedChipFg = Color.White,
        selectedChipMuted = Color.White.copy(alpha = 0.78f),
        categoryColors = darkCategoryColors(),
        avatarRing = ring
    )
}

private fun buildLightPalette(id: BudgifyThemeId): BudgifyPalette {
    val base: Color
    val meshA: Color
    val meshB: Color
    val meshC: Color
    val meshD: Color
    val accent: Color
    val accentSecondary: Color
    val surface: Color
    val surfaceVar: Color
    val onSurfaceVar: Color
    val heroPrimary: HeroCardColors
    val heroSecondary: HeroCardColors
    val ring: List<Color>

    when (id) {
        BudgifyThemeId.AURORA -> {
            base = Color(0xFFF4F3FB)
            meshA = Color(0xFFCEC7FA)
            meshB = Color(0xFFBFE3F8)
            meshC = Color(0xFFE3CCF8)
            meshD = Color(0xFFC5F0EE)
            accent = Color(0xFF5B4BDB)
            accentSecondary = Color(0xFF0B86B8)
            surface = Color(0xFFFFFFFF)
            surfaceVar = Color(0xFFE9E7F6)
            onSurfaceVar = Color(0xFF4D516C)
            heroPrimary = HeroCardColors(Color(0xFF6B5CE7), Color(0xFF4A3CB8), Color(0xFF2B2270), Color(0xFF6B5CE7), Color(0xFFE5E0FF))
            heroSecondary = HeroCardColors(Color(0xFF1F92C9), Color(0xFF155E99), Color(0xFF0E345E), Color(0xFF0EA5E9), Color(0xFFD0EEFF))
            ring = listOf(Color(0xFF0B86B8), Color(0xFF5B4BDB), Color(0xFFA855F7), Color(0xFF0E8F68), Color(0xFF0B86B8))
        }
        BudgifyThemeId.MIDNIGHT -> {
            base = Color(0xFFF1F5FC)
            meshA = Color(0xFFBDD4F8)
            meshB = Color(0xFFC9E3F8)
            meshC = Color(0xFFCBD5F0)
            meshD = Color(0xFFBAE6FD)
            accent = Color(0xFF1D4ED8)
            accentSecondary = Color(0xFF0369A1)
            surface = Color(0xFFFFFFFF)
            surfaceVar = Color(0xFFE4ECF8)
            onSurfaceVar = Color(0xFF42526B)
            heroPrimary = HeroCardColors(Color(0xFF2563EB), Color(0xFF1D44A8), Color(0xFF112661), Color(0xFF2563EB), Color(0xFFDBEAFE))
            heroSecondary = HeroCardColors(Color(0xFF0284C7), Color(0xFF0B5486), Color(0xFF072B4B), Color(0xFF0284C7), Color(0xFFBAE6FD))
            ring = listOf(Color(0xFF0284C7), Color(0xFF1D4ED8), Color(0xFF4F46E5), Color(0xFF0284C7))
        }
        BudgifyThemeId.OBSIDIAN -> {
            base = Color(0xFFF5F5F7)
            meshA = Color(0xFFDADCE2)
            meshB = Color(0xFFE4E6EB)
            meshC = Color(0xFFD3D6DD)
            meshD = Color(0xFFEBEDF0)
            accent = Color(0xFF1F2329)
            accentSecondary = Color(0xFF525866)
            surface = Color(0xFFFFFFFF)
            surfaceVar = Color(0xFFE8EAEE)
            onSurfaceVar = Color(0xFF4F5563)
            heroPrimary = HeroCardColors(Color(0xFF2E323B), Color(0xFF1C1F26), Color(0xFF0F1115), Color(0xFF3F4552), Color(0xFFE5E7EB))
            heroSecondary = HeroCardColors(Color(0xFF49505E), Color(0xFF2E3440), Color(0xFF1B1F27), Color(0xFF525B6B), Color(0xFFE5E7EB))
            ring = listOf(Color(0xFF1F2329), Color(0xFF6B7280), Color(0xFF9CA3AF), Color(0xFF1F2329))
        }
        BudgifyThemeId.EMERALD -> {
            base = Color(0xFFF1F8F5)
            meshA = Color(0xFFB5E6D3)
            meshB = Color(0xFFC2ECE2)
            meshC = Color(0xFFCCEEDC)
            meshD = Color(0xFFB3E5E0)
            accent = Color(0xFF047857)
            accentSecondary = Color(0xFF0F766E)
            surface = Color(0xFFFFFFFF)
            surfaceVar = Color(0xFFE0F1EA)
            onSurfaceVar = Color(0xFF35594C)
            heroPrimary = HeroCardColors(Color(0xFF059669), Color(0xFF046C4E), Color(0xFF033B2B), Color(0xFF059669), Color(0xFFA7F3D0))
            heroSecondary = HeroCardColors(Color(0xFF0D9488), Color(0xFF0A6662), Color(0xFF073636), Color(0xFF0D9488), Color(0xFF99F6E4))
            ring = listOf(Color(0xFF047857), Color(0xFF0F766E), Color(0xFF34D399), Color(0xFF047857))
        }
        BudgifyThemeId.AMETHYST -> {
            base = Color(0xFFF6F2FA)
            meshA = Color(0xFFDEC7F7)
            meshB = Color(0xFFD2CDF7)
            meshC = Color(0xFFEBC8F2)
            meshD = Color(0xFFE4D8FA)
            accent = Color(0xFF7E22CE)
            accentSecondary = Color(0xFFA21CAF)
            surface = Color(0xFFFFFFFF)
            surfaceVar = Color(0xFFEDE4F6)
            onSurfaceVar = Color(0xFF56426B)
            heroPrimary = HeroCardColors(Color(0xFF8B3FE0), Color(0xFF6024A8), Color(0xFF33115E), Color(0xFF7E22CE), Color(0xFFE9D5FF))
            heroSecondary = HeroCardColors(Color(0xFF9E4BA8), Color(0xFF6C2C7A), Color(0xFF391446), Color(0xFF9333EA), Color(0xFFF5D0FE))
            ring = listOf(Color(0xFF7E22CE), Color(0xFFA855F7), Color(0xFF6366F1), Color(0xFF7E22CE))
        }
        BudgifyThemeId.OCEAN -> {
            base = Color(0xFFF0F8FA)
            meshA = Color(0xFFB5E3EC)
            meshB = Color(0xFFBCDDF5)
            meshC = Color(0xFFB8EAE2)
            meshD = Color(0xFFCDE9F4)
            accent = Color(0xFF0F766E)
            accentSecondary = Color(0xFF0369A1)
            surface = Color(0xFFFFFFFF)
            surfaceVar = Color(0xFFDFEFF3)
            onSurfaceVar = Color(0xFF365661)
            heroPrimary = HeroCardColors(Color(0xFF0D9488), Color(0xFF0B626C), Color(0xFF06343B), Color(0xFF0D9488), Color(0xFF99F6E4))
            heroSecondary = HeroCardColors(Color(0xFF0284C7), Color(0xFF0C5686), Color(0xFF082D4B), Color(0xFF0284C7), Color(0xFFBAE6FD))
            ring = listOf(Color(0xFF0F766E), Color(0xFF0284C7), Color(0xFF2DD4BF), Color(0xFF0F766E))
        }
        BudgifyThemeId.SUNSET -> {
            base = Color(0xFFFBF4F1)
            meshA = Color(0xFFF6C6C2)
            meshB = Color(0xFFFAD8BD)
            meshC = Color(0xFFF4C5D3)
            meshD = Color(0xFFF9E2B5)
            accent = Color(0xFFC2410C)
            accentSecondary = Color(0xFFBE123C)
            surface = Color(0xFFFFFFFF)
            surfaceVar = Color(0xFFF4E6E1)
            onSurfaceVar = Color(0xFF664642)
            heroPrimary = HeroCardColors(Color(0xFFD63F5B), Color(0xFF9E213C), Color(0xFF4D0D20), Color(0xFFE11D48), Color(0xFFFECDD3))
            heroSecondary = HeroCardColors(Color(0xFFE56A2C), Color(0xFFB14317), Color(0xFF561D0A), Color(0xFFF97316), Color(0xFFFED7AA))
            ring = listOf(Color(0xFFBE123C), Color(0xFFEA580C), Color(0xFFD97706), Color(0xFFBE123C))
        }
        BudgifyThemeId.ARCTIC -> {
            base = Color(0xFFF2F6FC)
            meshA = Color(0xFFCDE3F8)
            meshB = Color(0xFFDCE7F7)
            meshC = Color(0xFFE2E8F0)
            meshD = Color(0xFFCCE7F5)
            accent = Color(0xFF2563EB)
            accentSecondary = Color(0xFF475569)
            surface = Color(0xFFFFFFFF)
            surfaceVar = Color(0xFFE4ECF5)
            onSurfaceVar = Color(0xFF475569)
            heroPrimary = HeroCardColors(Color(0xFF3B82F6), Color(0xFF2559B5), Color(0xFF153166), Color(0xFF3B82F6), Color(0xFFDBEAFE))
            heroSecondary = HeroCardColors(Color(0xFF527294), Color(0xFF344C66), Color(0xFF1A2838), Color(0xFF64748B), Color(0xFFE2E8F0))
            ring = listOf(Color(0xFF2563EB), Color(0xFF60A5FA), Color(0xFF94A3B8), Color(0xFF2563EB))
        }
        BudgifyThemeId.ROSE_QUARTZ -> {
            base = Color(0xFFFAF3F5)
            meshA = Color(0xFFF2CED9)
            meshB = Color(0xFFF3DEC8)
            meshC = Color(0xFFEAC8DB)
            meshD = Color(0xFFF5E6D8)
            accent = Color(0xFFA64366)
            accentSecondary = Color(0xFF9C6644)
            surface = Color(0xFFFFFFFF)
            surfaceVar = Color(0xFFF1E3E8)
            onSurfaceVar = Color(0xFF664B55)
            heroPrimary = HeroCardColors(Color(0xFFC46486), Color(0xFF8F3E5D), Color(0xFF471C2E), Color(0xFFDB7093), Color(0xFFFCE7F3))
            heroSecondary = HeroCardColors(Color(0xFFB38867), Color(0xFF805941), Color(0xFF3D271E), Color(0xFFB08968), Color(0xFFFDEBD6))
            ring = listOf(Color(0xFFA64366), Color(0xFFD6A08A), Color(0xFFC46486), Color(0xFFA64366))
        }
        BudgifyThemeId.MONOCHROME -> {
            base = Color(0xFFF4F4F5)
            meshA = Color(0xFFE0E0E4)
            meshB = Color(0xFFE8E8EC)
            meshC = Color(0xFFD8D8DE)
            meshD = Color(0xFFEDEDEF)
            accent = Color(0xFF27272A)
            accentSecondary = Color(0xFF52525B)
            surface = Color(0xFFFFFFFF)
            surfaceVar = Color(0xFFE6E6EA)
            onSurfaceVar = Color(0xFF52525B)
            heroPrimary = HeroCardColors(Color(0xFF3F3F46), Color(0xFF27272A), Color(0xFF141416), Color(0xFF52525B), Color(0xFFE4E4E7))
            heroSecondary = HeroCardColors(Color(0xFF52525B), Color(0xFF36363C), Color(0xFF1F1F23), Color(0xFF71717A), Color(0xFFE4E4E7))
            ring = listOf(Color(0xFF27272A), Color(0xFF71717A), Color(0xFFA1A1AA), Color(0xFF27272A))
        }
    }

    val textPrimary = Color(0xFF121624)
    val error = Color(0xFFB91C2E)
    val scheme = lightColorScheme(
        primary = accent,
        onPrimary = Color.White,
        primaryContainer = surfaceVar,
        onPrimaryContainer = textPrimary,
        secondary = accentSecondary,
        onSecondary = Color.White,
        secondaryContainer = surfaceVar,
        onSecondaryContainer = textPrimary,
        background = base,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceVar,
        onSurfaceVariant = onSurfaceVar,
        outline = onSurfaceVar.copy(alpha = 0.55f),
        outlineVariant = Color(0xFF121624).copy(alpha = 0.12f),
        error = error,
        onError = Color.White,
        errorContainer = Color(0xFFFEE2E5),
        onErrorContainer = Color(0xFF6B0F1A)
    )

    return BudgifyPalette(
        id = id,
        isLight = true,
        colorScheme = scheme,
        backdropBase = base,
        meshA = meshA,
        meshB = meshB,
        meshC = meshC,
        meshD = meshD,
        glassClearFill = Color.White.copy(alpha = 0.42f),
        glassFrostedFill = Color.White.copy(alpha = 0.68f),
        glassElevatedFill = Color.White.copy(alpha = 0.90f),
        glassSubtleFill = Color(0xFF121624).copy(alpha = 0.055f),
        glassTintedFill = accent.copy(alpha = 0.13f),
        glassBorderTop = Color.White.copy(alpha = 0.92f),
        glassBorderBottom = Color(0xFF121624).copy(alpha = 0.10f),
        glassSpecular = Color.White.copy(alpha = 0.62f),
        glassInnerShadow = Color(0xFF1E293B).copy(alpha = 0.06f),
        textPrimary = textPrimary,
        textSecondary = onSurfaceVar,
        textMuted = onSurfaceVar.copy(alpha = 0.72f),
        divider = Color(0xFF121624).copy(alpha = 0.085f),
        topBarScrim = base.copy(alpha = 0.88f),
        heroPrimary = heroPrimary,
        heroSecondary = heroSecondary,
        income = Color(0xFF0A7D56),
        expense = Color(0xFFC0264C),
        transfer = Color(0xFF1D4ED8),
        warning = Color(0xFFB45309),
        error = error,
        primaryActionBg = accent,
        primaryActionFg = Color.White,
        selectedChipBg = accent,
        selectedChipFg = Color.White,
        selectedChipMuted = Color.White.copy(alpha = 0.78f),
        categoryColors = lightCategoryColors(),
        avatarRing = ring
    )
}

internal object ThemePrefs {
    private const val PREFS_NAME = "budgify_appearance"
    private const val KEY_THEME = "theme_id"
    private const val KEY_MODE = "appearance_mode"

    fun loadThemeId(context: Context): BudgifyThemeId {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return BudgifyThemeId.fromStorage(prefs.getString(KEY_THEME, null))
    }

    fun loadMode(context: Context): AppearanceMode {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return AppearanceMode.fromStorage(prefs.getString(KEY_MODE, null))
    }

    fun saveThemeId(context: Context, id: BudgifyThemeId) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_THEME, id.name).apply()
    }

    fun saveMode(context: Context, mode: AppearanceMode) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_MODE, mode.name).apply()
    }
}

internal val LocalBudgifyPalette = staticCompositionLocalOf {
    resolvePalette(BudgifyThemeId.AURORA, false)
}

@Composable
internal fun BudgifyTheme(
    themeId: BudgifyThemeId,
    mode: AppearanceMode,
    typography: Typography,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val isLight = resolveIsLight(themeId, mode, systemDark)
    val raw = remember(themeId, isLight) { resolvePalette(themeId, isLight) }
    val reducedMotion = LocalReducedMotion.current
    val animSpec = if (reducedMotion) snap<Color>() else tween(320)

    val backdropBase by animateColorAsState(raw.backdropBase, animSpec, label = "backdropBase")
    val meshA by animateColorAsState(raw.meshA, animSpec, label = "meshA")
    val meshB by animateColorAsState(raw.meshB, animSpec, label = "meshB")
    val meshC by animateColorAsState(raw.meshC, animSpec, label = "meshC")
    val meshD by animateColorAsState(raw.meshD, animSpec, label = "meshD")
    val primary by animateColorAsState(raw.colorScheme.primary, animSpec, label = "primary")
    val secondary by animateColorAsState(raw.colorScheme.secondary, animSpec, label = "secondary")
    val textPrimary by animateColorAsState(raw.textPrimary, animSpec, label = "textPrimary")
    val textSecondary by animateColorAsState(raw.textSecondary, animSpec, label = "textSecondary")

    val animated = raw.copy(
        colorScheme = raw.colorScheme.copy(
            primary = primary,
            secondary = secondary,
            background = backdropBase,
            onBackground = textPrimary,
            onSurface = textPrimary,
            onSurfaceVariant = textSecondary
        ),
        backdropBase = backdropBase,
        meshA = meshA,
        meshB = meshB,
        meshC = meshC,
        meshD = meshD,
        textPrimary = textPrimary,
        textSecondary = textSecondary
    )

    CompositionLocalProvider(LocalBudgifyPalette provides animated) {
        MaterialTheme(
            colorScheme = animated.colorScheme,
            typography = typography,
            content = content
        )
    }
}

/** WCAG relative luminance helper (used by ThemeSystemTest for contrast checks). */
internal fun relativeLuminance(color: Color): Double {
    fun channel(v: Float): Double {
        val c = v.toDouble().coerceIn(0.0, 1.0)
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
}

internal fun contrastRatio(fg: Color, bg: Color): Double {
    val l1 = relativeLuminance(fg)
    val l2 = relativeLuminance(bg)
    return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
}
