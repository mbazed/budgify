package com.mbazed.budgify
import org.junit.Assert.*
import org.junit.Test

class LedgerTest {
    @Test fun amounts() {
        assertEquals(34905L, parseAmount("349.05"))
        assertEquals(10L, parseAmount("0.1"))
        listOf("0", "-1", "1.005", "NaN", "1e4", "").forEach { assertNull(parseAmount(it)) }
    }
    @Test fun grouping() {
        assertEquals("−₹1,23,456.07", money(-12345607))
        assertEquals("₹0", money(0))
    }
    @Test fun transfersAreNeutral() {
        val entries = listOf("Transfer","Income","Expense").map { Entry(name = it, paise = 500, kind = it, category = it) }
        assertEquals(500L, entries.total("Expense"))
        assertEquals(500L, entries.total("Income"))
    }
}
