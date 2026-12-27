package com.mbazed.budgify

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeSystemTest {

    @Test
    fun allTenThemesExistAndResolveDistinctPalettes() {
        assertEquals(10, BudgifyThemeId.entries.size)
        val darkBases = BudgifyThemeId.entries.map { resolvePalette(it, isLight = false).backdropBase }.toSet()
        val lightBases = BudgifyThemeId.entries.map { resolvePalette(it, isLight = true).backdropBase }.toSet()
        assertEquals("Every theme should have a distinct dark backdrop base", 10, darkBases.size)
        assertEquals("Every theme should have a distinct light backdrop base", 10, lightBases.size)
    }

    @Test
    fun resolveIsLightRespectsModeAndArcticDefault() {
        assertTrue(resolveIsLight(BudgifyThemeId.AURORA, AppearanceMode.LIGHT, systemDark = true))
        assertFalse(resolveIsLight(BudgifyThemeId.AURORA, AppearanceMode.DARK, systemDark = false))
        assertFalse(resolveIsLight(BudgifyThemeId.AURORA, AppearanceMode.SYSTEM, systemDark = true))
        assertTrue(resolveIsLight(BudgifyThemeId.AURORA, AppearanceMode.SYSTEM, systemDark = false))

        // System mode always follows systemDark across all themes, including Arctic
        assertFalse(resolveIsLight(BudgifyThemeId.ARCTIC, AppearanceMode.SYSTEM, systemDark = true))
        assertTrue(resolveIsLight(BudgifyThemeId.ARCTIC, AppearanceMode.SYSTEM, systemDark = false))
        assertFalse(resolveIsLight(BudgifyThemeId.ARCTIC, AppearanceMode.DARK, systemDark = false))
        assertTrue(resolveIsLight(BudgifyThemeId.ARCTIC, AppearanceMode.LIGHT, systemDark = true))
    }

    @Test
    fun obsidianDarkUsesTrueOledBlackBase() {
        val obsidian = resolvePalette(BudgifyThemeId.OBSIDIAN, isLight = false)
        assertEquals(Color(0xFF000000), obsidian.backdropBase)
    }

    @Test
    fun storageFallbacksHandleUnknownValuesSafely() {
        assertEquals(BudgifyThemeId.AURORA, BudgifyThemeId.fromStorage(null))
        assertEquals(BudgifyThemeId.AURORA, BudgifyThemeId.fromStorage(""))
        assertEquals(BudgifyThemeId.AURORA, BudgifyThemeId.fromStorage("NO_SUCH_THEME"))
        assertEquals(BudgifyThemeId.EMERALD, BudgifyThemeId.fromStorage("emerald"))

        assertEquals(AppearanceMode.SYSTEM, AppearanceMode.fromStorage(null))
        assertEquals(AppearanceMode.SYSTEM, AppearanceMode.fromStorage("INVALID"))
        assertEquals(AppearanceMode.LIGHT, AppearanceMode.fromStorage("LIGHT"))
    }

    @Test
    fun semanticFinancialColorsRemainDistinctAndLegibleAcrossAllThemes() {
        for (id in BudgifyThemeId.entries) {
            for (isLight in listOf(false, true)) {
                val p = resolvePalette(id, isLight)
                assertNotEquals("$id ($isLight) income vs expense", p.income, p.expense)
                assertNotEquals("$id ($isLight) income vs error", p.income, p.error)
                assertEquals(7, p.categoryColors.size)

                assertTrue("$id primary action contrast", contrastRatio(p.primaryActionFg, p.primaryActionBg) >= 4.5)
                assertTrue("$id selected chip contrast", contrastRatio(p.selectedChipFg, p.selectedChipBg) >= 4.5)
                val bg = p.colorScheme.surface
                assertTrue(
                    "$id ($isLight) textPrimary contrast too low: ${contrastRatio(p.textPrimary, bg)}",
                    contrastRatio(p.textPrimary, bg) >= 7.0
                )
                assertTrue(
                    "$id ($isLight) textSecondary contrast too low: ${contrastRatio(p.textSecondary, bg)}",
                    contrastRatio(p.textSecondary, bg) >= 4.5
                )
                assertTrue(
                    "$id ($isLight) income contrast too low: ${contrastRatio(p.income, bg)}",
                    contrastRatio(p.income, bg) >= 4.5
                )
                assertTrue(
                    "$id ($isLight) expense contrast too low: ${contrastRatio(p.expense, bg)}",
                    contrastRatio(p.expense, bg) >= 4.0
                )
            }
        }
    }
}
