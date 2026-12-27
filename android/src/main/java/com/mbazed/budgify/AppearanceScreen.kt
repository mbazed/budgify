package com.mbazed.budgify

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppearanceScreen(
    selectedTheme: BudgifyThemeId,
    selectedMode: AppearanceMode,
    onSelectTheme: (BudgifyThemeId) -> Unit,
    onSelectMode: (AppearanceMode) -> Unit,
    close: () -> Unit
) {
    BackHandler(onBack = close)
    val palette = LocalBudgifyPalette.current
    val systemDark = isSystemInDarkTheme()

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = palette.textPrimary,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Appearance",
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = close,
                        modifier = Modifier.semantics { contentDescription = "Back" }
                    ) {
                        Text("←", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        }
    ) { inset ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(146.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, 1.6f)),
            modifier = Modifier.fillMaxSize().padding(inset),
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Appearance mode selector
            item(span = { GridItemSpan(maxLineSpan) }) {
                GlassPanel(Modifier.fillMaxWidth(), material = GlassMaterial.Frosted, corner = 24.dp) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PaletteGlyph(palette.colorScheme.primary, size = 18.dp)
                            Text(
                                "Mode",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary
                            )
                        }
                        GlassSegmentedBar(
                            options = AppearanceMode.entries.map { it to it.label },
                            selectedOption = selectedMode,
                            onSelect = onSelectMode
                        )
                    }
                }
            }

            // Live miniature hero preview showing the active theme
            item(span = { GridItemSpan(maxLineSpan) }) {
                LiveThemePreviewBanner(selectedTheme, palette)
            }

            // Section header
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    Modifier.padding(start = 4.dp, top = 6.dp, bottom = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        "Themes",
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.textPrimary
                    )
                    Text(
                        "Choose a theme to apply it immediately.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            }

            // 10 interactive theme preview cards
            items(BudgifyThemeId.entries, key = { it.name }) { themeId ->
                val previewLight = resolveIsLight(themeId, selectedMode, systemDark)
                val previewPalette = remember(themeId, previewLight) {
                    resolvePalette(themeId, previewLight)
                }
                ThemePreviewCard(
                    themeId = themeId,
                    preview = previewPalette,
                    isSelected = themeId == selectedTheme,
                    onClick = { onSelectTheme(themeId) }
                )
            }
        }
    }
}

@Composable
private fun LiveThemePreviewBanner(themeId: BudgifyThemeId, palette: BudgifyPalette) {
    GlassPanel(Modifier.fillMaxWidth(), material = GlassMaterial.Clear, corner = 24.dp) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HeroGlassSurface(
                colors = palette.heroPrimary,
                modifier = Modifier.size(width = 76.dp, height = 56.dp),
                corner = 16.dp
            ) {
                Column(
                    Modifier.fillMaxSize().padding(8.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Spent",
                        color = palette.heroPrimary.onHeroMuted,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "₹18.4k",
                        color = palette.heroPrimary.onHero,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    themeId.displayName,
                    color = palette.textPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    themeId.description,
                    color = palette.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                themeId.previewSwatches.take(3).forEach { swatch ->
                    Box(
                        Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(0.6.dp, palette.glassBorderTop.copy(alpha = 0.6f), CircleShape)
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemePreviewCard(
    themeId: BudgifyThemeId,
    preview: BudgifyPalette,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val activePalette = LocalBudgifyPalette.current
    val haptics = LocalHapticFeedback.current
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (!reducedMotion && pressed) 0.96f else 1f,
        animationSpec = if (reducedMotion) snap() else spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "ThemeCardScale:${themeId.name}"
    )
    val shape = RoundedCornerShape(22.dp)
    val ringColor by animateColorAsState(
        targetValue = if (isSelected) activePalette.colorScheme.primary else activePalette.glassBorderBottom,
        animationSpec = if (reducedMotion) snap() else tween(220),
        label = "ThemeCardRing:${themeId.name}"
    )

    Column(
        Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(activePalette.glassFrostedFill)
            .border(if (isSelected) 2.dp else 0.9.dp, ringColor, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.RadioButton,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .semantics {
                selected = isSelected
                contentDescription = "${themeId.displayName} theme, ${themeId.description}"
            }
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Miniature live preview canvas (mesh backdrop + mini glass card + button + typography)
        Box(
            Modifier
                .fillMaxWidth()
                .height(98.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(preview.backdropBase)
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val aA = if (preview.isLight) 0.68f else 0.56f
                val aB = if (preview.isLight) 0.62f else 0.50f
                val rA = size.maxDimension * 0.82f
                val cA = Offset(size.width * 0.22f, size.height * 0.25f)
                drawCircle(
                    Brush.radialGradient(
                        listOf(preview.meshA.copy(alpha = aA), Color.Transparent),
                        center = cA,
                        radius = rA
                    ),
                    radius = rA,
                    center = cA
                )
                val rB = size.maxDimension * 0.78f
                val cB = Offset(size.width * 0.85f, size.height * 0.72f)
                drawCircle(
                    Brush.radialGradient(
                        listOf(preview.meshB.copy(alpha = aB), Color.Transparent),
                        center = cB,
                        radius = rB
                    ),
                    radius = rB,
                    center = cB
                )
                // Mini frosted glass card inside preview
                drawRoundRect(
                    color = preview.glassFrostedFill,
                    topLeft = Offset(size.width * 0.08f, size.height * 0.14f),
                    size = Size(size.width * 0.54f, size.height * 0.50f),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                )
                // Mini hero chip
                drawRoundRect(
                    brush = Brush.linearGradient(listOf(preview.heroPrimary.topLeft, preview.heroPrimary.bottomRight)),
                    topLeft = Offset(size.width * 0.66f, size.height * 0.14f),
                    size = Size(size.width * 0.26f, size.height * 0.50f),
                    cornerRadius = CornerRadius(9.dp.toPx(), 9.dp.toPx())
                )
                // Mini accent action bar
                drawRoundRect(
                    color = preview.primaryActionBg,
                    topLeft = Offset(size.width * 0.08f, size.height * 0.73f),
                    size = Size(size.width * 0.52f, size.height * 0.14f),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
                // Mini income dot
                drawCircle(
                    color = preview.income,
                    radius = 4.dp.toPx(),
                    center = Offset(size.width * 0.84f, size.height * 0.80f)
                )
            }
            Text(
                "Aa",
                color = preview.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 20.dp, top = 22.dp)
            )
            if (isSelected) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(activePalette.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    CheckCircleGlyph(activePalette.colorScheme.onPrimary, size = 13.dp)
                }
            }
        }

        Column(
            Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    themeId.displayName,
                    color = activePalette.textPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (themeId.defaultLight && preview.isLight) {
                    Text(
                        "Light",
                        color = activePalette.textMuted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
            Text(
                themeId.description,
                color = activePalette.textSecondary,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
