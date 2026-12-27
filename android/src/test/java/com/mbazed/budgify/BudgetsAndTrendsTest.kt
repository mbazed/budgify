package com.mbazed.budgify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

class BudgetsAndTrendsTest {

    @Test
    fun evaluateBudgetHandlesUnsetOnTrackApproachingAndExceeded() {
        val unset = evaluateBudget(spentPaise = 50_000, limitPaise = 0)
        assertEquals(BudgetStatus.UNSET, unset.status)
        assertEquals(0, unset.percentInt)

        val onTrack = evaluateBudget(spentPaise = 400_000, limitPaise = 1_000_000)
        assertEquals(BudgetStatus.ON_TRACK, onTrack.status)
        assertEquals(40, onTrack.percentInt)
        assertEquals(600_000L, onTrack.remainingPaise)
        assertEquals(0.4f, onTrack.fraction, 0.001f)

        val approaching = evaluateBudget(spentPaise = 850_000, limitPaise = 1_000_000)
        assertEquals(BudgetStatus.APPROACHING, approaching.status)
        assertEquals(85, approaching.percentInt)
        assertEquals(150_000L, approaching.remainingPaise)

        val exactCap = evaluateBudget(spentPaise = 1_000_000, limitPaise = 1_000_000)
        assertEquals(BudgetStatus.APPROACHING, exactCap.status)
        assertEquals(100, exactCap.percentInt)
        assertEquals(0L, exactCap.remainingPaise)

        val exceeded = evaluateBudget(spentPaise = 1_250_000, limitPaise = 1_000_000)
        assertEquals(BudgetStatus.EXCEEDED, exceeded.status)
        assertEquals(125, exceeded.percentInt)
        assertEquals(-250_000L, exceeded.remainingPaise)
        assertEquals(1.0f, exceeded.fraction, 0.001f)
    }

    @Test
    fun computeMonthlyTrendCalculatesSixMonthWindowAndIgnoresTransfers() {
        val anchor = YearMonth.of(2026, 12)
        val entries = listOf(
            Entry(name = "Rent", paise = 2_000_000, kind = "Expense", category = "Bills", day = "2026-10-05"),
            Entry(name = "Groceries", paise = 1_000_000, kind = "Expense", category = "Food", day = "2026-11-12"),
            Entry(name = "Self transfer", paise = 5_000_000, kind = "Transfer", category = "Transfer", day = "2026-11-14"),
            Entry(name = "Salary", paise = 10_000_000, kind = "Income", category = "Income", day = "2026-12-01"),
            Entry(name = "Groceries", paise = 800_000, kind = "Expense", category = "Food", day = "2026-12-08")
        )
        val trend = computeMonthlyTrend(entries, anchor, months = 6)
        assertEquals(6, trend.points.size)
        assertEquals("Jul", trend.points.first().label)
        assertEquals("Dec", trend.points.last().label)
        assertEquals(800_000L, trend.currentPaise)
        assertEquals(1_000_000L, trend.previousPaise)
        assertEquals(-200_000L, trend.deltaPaise)
        assertEquals(-20, trend.deltaPercent)
        assertEquals("↓ 20% vs Nov", trend.summaryLabel)
    }

    @Test
    fun computeMonthlyTrendHandlesZeroPriorMonthSafely() {
        val anchor = YearMonth.of(2026, 12)
        val entries = listOf(
            Entry(name = "Coffee", paise = 25_000, kind = "Expense", category = "Food", day = "2026-12-05")
        )
        val trend = computeMonthlyTrend(entries, anchor, months = 6)
        assertNull(trend.deltaPercent)
        assertEquals("First active month", trend.summaryLabel)
    }

    @Test
    fun detectRecurringExpensesFindsMonthlySubscriptionsAndSkipsIrregularOrFrequentMerchants() {
        val anchor = YearMonth.of(2026, 12)
        val entries = listOf(
            // Repeating monthly Netflix subscription -> DETECTED
            Entry(name = "Netflix India", paise = 64_900, kind = "Expense", category = "Entertainment", day = "2026-10-05"),
            Entry(name = "NETFLIX", paise = 64_900, kind = "Expense", category = "Entertainment", day = "2026-11-05"),
            Entry(name = "Netflix", paise = 64_900, kind = "Expense", category = "Entertainment", day = "2026-12-05"),
            // Repeating JioFiber within ±₹100 tolerance -> DETECTED
            Entry(name = "JioFiber Broadband", paise = 117_900, kind = "Expense", category = "Bills", day = "2026-11-08"),
            Entry(name = "JioFiber Broadband", paise = 118_500, kind = "Expense", category = "Bills", day = "2026-12-08"),
            // Wildly varying Amazon purchases -> EXCLUDED
            Entry(name = "Amazon", paise = 49_900, kind = "Expense", category = "Shopping", day = "2026-11-10"),
            Entry(name = "Amazon", paise = 520_000, kind = "Expense", category = "Shopping", day = "2026-12-10"),
            // High-frequency daily coffee (5x in 2 months) -> EXCLUDED
            Entry(name = "Blue Tokai", paise = 32_000, kind = "Expense", category = "Food", day = "2026-11-02"),
            Entry(name = "Blue Tokai", paise = 32_000, kind = "Expense", category = "Food", day = "2026-11-09"),
            Entry(name = "Blue Tokai", paise = 32_000, kind = "Expense", category = "Food", day = "2026-11-18"),
            Entry(name = "Blue Tokai", paise = 32_000, kind = "Expense", category = "Food", day = "2026-12-01"),
            Entry(name = "Blue Tokai", paise = 32_000, kind = "Expense", category = "Food", day = "2026-12-04"),
            // Generic bank placeholder -> EXCLUDED
            Entry(name = "HDFCBK UPI", paise = 50_000, kind = "Expense", category = "Other", day = "2026-11-12"),
            Entry(name = "HDFCBK UPI", paise = 50_000, kind = "Expense", category = "Other", day = "2026-12-12"),
            // One-off purchase -> EXCLUDED
            Entry(name = "IKEA", paise = 850_000, kind = "Expense", category = "Shopping", day = "2026-12-15")
        )

        val recurring = detectRecurringExpenses(entries, anchor)
        assertEquals(2, recurring.size)
        assertEquals("JioFiber Broadband", recurring[0].displayName)
        assertEquals(2, recurring[0].monthCount)
        assertEquals("Netflix", recurring[1].displayName)
        assertEquals(3, recurring[1].monthCount)
        assertEquals(64_900L, recurring[1].typicalPaise)
        assertTrue(recurring.none { it.displayName == "Amazon" || it.displayName == "Blue Tokai" || it.displayName == "IKEA" })
    }
}
