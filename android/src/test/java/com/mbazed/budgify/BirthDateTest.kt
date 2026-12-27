package com.mbazed.budgify

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BirthDateTest {
    private val today = LocalDate.of(2026, 6, 15)

    @Test
    fun mapsCursorForEveryPartialDateAndSeparator() {
        val digits = "29022024"
        for (length in 0..digits.length) {
            val formatted = BirthDateFormat.filter(AnnotatedString(digits.take(length)))
            val visible = formatted.text.text
            for (cursor in 0..visible.length) {
                assertEquals(visible.take(cursor).count(Char::isDigit),
                    formatted.offsetMapping.transformedToOriginal(cursor))
            }
            for (cursor in 0..length) {
                val position = formatted.offsetMapping.originalToTransformed(cursor)
                assertEquals(cursor, formatted.offsetMapping.transformedToOriginal(position))
            }
        }
        assertEquals("29 / 02 / 2024", BirthDateFormat.filter(AnnotatedString(digits)).text.text)
    }

    @Test
    fun acceptsTodayAndEarlierDates() {
        assertTrue(validBirthDate("15062026", today))
        assertTrue(validBirthDate("14062026", today))
        assertTrue(validBirthDate("13012000", today))
        assertTrue(validBirthDate("31012000", today))
        assertTrue(validBirthDate("30042000", today))
        assertTrue(validBirthDate("01010001", today))
        assertTrue(validBirthDate("31122025", LocalDate.of(2025, 12, 31)))
        assertTrue(validBirthDate("01012026", LocalDate.of(2026, 1, 1)))
        assertTrue(validBirthDate("31122025", LocalDate.of(2026, 1, 1)))
    }

    @Test
    fun handlesLeapYears() {
        assertTrue(validBirthDate("29022024", today))
        assertTrue(validBirthDate("29022024", LocalDate.of(2024, 2, 29)))
        assertTrue(validBirthDate("29022000", today))
        assertTrue(validBirthDate("29020004", today))
        assertTrue(validBirthDate("28022023", today))

        assertFalse(validBirthDate("29022023", today))
        assertFalse(validBirthDate("29021900", today))
        assertFalse(validBirthDate("29022100", LocalDate.of(2101, 1, 1)))
        assertFalse(validBirthDate("30022024", today))
        assertFalse(validBirthDate("29022024", LocalDate.of(2024, 2, 28)))
    }

    @Test
    fun rejectsDayAfterTodayAndFutureDates() {
        assertFalse(validBirthDate("16062026", today))
        assertFalse(validBirthDate("01072026", today))
        assertFalse(validBirthDate("02012026", LocalDate.of(2026, 1, 1)))
        assertFalse(validBirthDate("01012026", LocalDate.of(2025, 12, 31)))
        assertFalse(validBirthDate("01012027", today))
        assertFalse(validBirthDate("15062027", today))
        assertFalse(validBirthDate("01019999", today))
    }

    @Test
    fun rejectsInvalidDays() {
        assertFalse(validBirthDate("00012000", today))
        assertFalse(validBirthDate("32012000", today))
        assertFalse(validBirthDate("31042000", today))
        assertFalse(validBirthDate("31062000", today))
        assertFalse(validBirthDate("31092000", today))
        assertFalse(validBirthDate("31112000", today))
    }

    @Test
    fun rejectsInvalidMonths() {
        assertFalse(validBirthDate("01002000", today))
        assertFalse(validBirthDate("01132000", today))
        assertFalse(validBirthDate("01992000", today))
    }

    @Test
    fun rejectsYearZero() {
        assertFalse(validBirthDate("01010000", today))
        assertFalse(validBirthDate("29020000", today))
        assertFalse(validBirthDate("31120000", today))
    }

    @Test
    fun rejectsMalformedAndNonAsciiInputs() {
        assertFalse(validBirthDate("", today))
        assertFalse(validBirthDate("0101200", today))
        assertFalse(validBirthDate("010120001", today))
        assertFalse(validBirthDate("01/01/2000", today))
        assertFalse(validBirthDate("01-01-2000", today))
        assertFalse(validBirthDate(" 01012000", today))
        assertFalse(validBirthDate("01012000 ", today))
        assertFalse(validBirthDate("0101 000", today))
        assertFalse(validBirthDate("01012000\n", today))
        assertFalse(validBirthDate("0101200a", today))
        assertFalse(validBirthDate("\u0660\u0661\u0660\u0661\u0662\u0660\u0660\u0660", today))
        assertFalse(validBirthDate("\uFF10\uFF11\uFF10\uFF11\uFF12\uFF10\uFF10\uFF10", today))
    }
}
