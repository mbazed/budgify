package com.mbazed.budgify

import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardPercentTest {
    @Test fun reportsZeroIncomeAndOverspendingWithoutClamping() {
        assertEquals("—", spendingPercent(100, 0))
        assertEquals("—", spendingPercent(0, 0))
        assertEquals("0%", spendingPercent(0, 100))
        assertEquals("100%", spendingPercent(100, 100))
        assertEquals("123.5%", spendingPercent(12345, 10000))
    }

    @Test fun preservesBoundariesAndAvoidsLongOverflow() {
        assertEquals("<0.1%", spendingPercent(1, Long.MAX_VALUE))
        assertEquals("<100%", spendingPercent(Long.MAX_VALUE - 1, Long.MAX_VALUE))
        assertEquals(">100%", spendingPercent(Long.MAX_VALUE, Long.MAX_VALUE - 1))
        assertEquals("200%", spendingPercent(Long.MAX_VALUE, Long.MAX_VALUE / 2))
    }
}
