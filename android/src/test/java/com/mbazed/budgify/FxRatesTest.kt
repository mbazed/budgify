package com.mbazed.budgify

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

class FxRatesTest {
    @Test fun parsesValidAndRejectsInvalidFrankfurterRates() {
        assertEquals(86.42, parseFrankfurterInrRate("""{"amount":1.0,"base":"USD","date":"2026-12-20","rates":{"INR":86.42}}""")!!, 0.0001)
        assertNull(parseFrankfurterInrRate("""{"rates":{"INR":0}}"""))
        assertNull(parseFrankfurterInrRate("""{"rates":{"EUR":0.92}}"""))
        assertNull(parseFrankfurterInrRate("""not-json"""))
    }

    @Test fun convertsMinorUnitsWithCorrectCurrencyScaleAndFormatting() {
        // USD 12.50 * 86.42 = INR 1080.25 -> 108025 paise
        assertEquals(108025L, convertMinorUnitsToInrPaise(1250L, "USD", 86.42))
        // EUR 10.00 * 92.155 = INR 921.55 -> 92155 paise
        assertEquals(92155L, convertMinorUnitsToInrPaise(1000L, "EUR", 92.155))
        // JPY 1500 (0 decimals) * 0.56 = INR 840.00 -> 84000 paise
        assertEquals(84000L, convertMinorUnitsToInrPaise(1500L, "JPY", 0.56))
        assertNull(convertMinorUnitsToInrPaise(0L, "USD", 86.0))
        assertNull(convertMinorUnitsToInrPaise(100L, "USD", -1.0))

        assertEquals("USD 12.50", formatForeignAmount(1250L, "USD"))
        assertEquals("JPY 1500", formatForeignAmount(1500L, "JPY"))
    }

    @Test fun cachesFetchedRateAndHandlesUnsupportedAndErrors() = runBlocking {
        FxRates.clearMemoryCacheForTest()
        var calls = 0
        val transport = FxRateTransport { url ->
            calls++
            assertTrue(url.startsWith("https://api.frankfurter.dev/v1/2026-12-10?base=USD&symbols=INR"))
            """{"rates":{"INR":85.0}}"""
        }
        val first = FxRates.convertToEstimatedInr(null, "2026-12-10", "USD", 1000L, transport)
        val second = FxRates.convertToEstimatedInr(null, "2026-12-10", "USD", 2000L, transport)
        assertEquals(85000L, first)
        assertEquals(170000L, second)
        assertEquals(1, calls)

        // KWD is not supported on ECB/Frankfurter or USD-peg list
        assertNull(FxRates.convertToEstimatedInr(null, "2026-12-10", "KWD", 5000L) {
            fail("Should not call network for unsupported KWD")
            ""
        })

        // Network error returns null cleanly
        FxRates.clearMemoryCacheForTest()
        assertNull(FxRates.convertToEstimatedInr(null, "2026-12-11", "GBP", 1000L) {
            throw IOException("offline")
        })
    }

    @Test fun mailMatchReconcilesBilledInrAgainstEstimatedFxEntry() {
        val estimated = MailTx(
            reference = null,
            date = LocalDate.of(2026, 12, 18),
            paise = 106250L,
            currency = "INR",
            kind = MailTxKind.DEBIT,
            merchant = "CloudHost (USD 12.50 est.)",
            sourceId = "est-1",
            sourceType = MailSourceType.MANUAL,
        )
        val statementBilled = MailTx(
            reference = null,
            date = LocalDate.of(2026, 12, 20),
            paise = 109420L,
            currency = "INR",
            kind = MailTxKind.DEBIT,
            merchant = "CloudHost",
            sourceId = "stmt-1",
            originalCurrency = "USD",
            originalMinorUnits = 1250L,
            sourceType = MailSourceType.STATEMENT_PDF,
        )
        val decision = MailMatchPlanner.plan(listOf(statementBilled), listOf(estimated)).decisions.single()
        assertEquals(MailMatchStatus.FX_RECONCILED, decision.status)
        assertEquals(listOf("est-1"), decision.matchedSmsIds)
    }

    @Test fun extractsForeignSmsPaymentsAndIgnoresInrOrZero() {
        val usd = extractForeignSmsPayment("USD 12.50 spent at CloudHost on your Credit Card ending 4321 on 20/12/2026.")
        assertNotNull(usd)
        assertEquals("USD", usd!!.currency)
        assertEquals(1250L, usd.minorUnits)
        assertEquals(SmsDirection.DEBIT, usd.direction)
        assertEquals("CloudHost", usd.merchant)
        assertEquals(LocalDate.of(2026, 12, 20), usd.day)
        assertEquals("4321", usd.accountSuffix)

        val sym = extractForeignSmsPayment("Your Debit Card XX1122 was charged $25.00 at OpenAI on 19/12/26.")
        assertNotNull(sym)
        assertEquals("USD", sym!!.currency)
        assertEquals(2500L, sym.minorUnits)

        val eur = extractForeignSmsPayment("EUR 10.00 refunded to your Credit Card XX4321 on 21/12/2026.")
        assertNotNull(eur)
        assertEquals("EUR", eur!!.currency)
        assertEquals(SmsDirection.CREDIT, eur.direction)

        assertNull(extractForeignSmsPayment("Rs. 500.00 spent at Zomato on Credit Card XX4321 on 20/12/2026."))
        assertNull(extractForeignSmsPayment("USD 0.00 spent on your Credit Card XX4321."))
    }

    @Test fun convertsUsdPeggedAedUsingCachedUsdRate() = runBlocking {
        FxRates.clearMemoryCacheForTest()
        val urls = mutableListOf<String>()
        val transport = FxRateTransport { url ->
            urls += url
            """{"amount":1.0,"base":"USD","date":"2026-12-20","rates":{"INR":84.50}}"""
        }
        // AED 367.25 == USD 100.00 at 3.6725 peg -> INR 8,450.00 (845000 paise)
        val aedPaise = FxRates.convertToEstimatedInr(null, "2026-12-20", "AED", 36725L, transport)
        assertEquals(845000L, aedPaise)
        assertEquals(1, urls.size)
        assertTrue(urls.single().contains("base=USD&symbols=INR"))

        // Subsequent USD lookup for the same date reuses memory cache
        val usdPaise = FxRates.convertToEstimatedInr(null, "2026-12-20", "USD", 10000L, transport)
        assertEquals(845000L, usdPaise)
        assertEquals(1, urls.size)

        // Unsupported currency still returns null without network call
        assertNull(FxRates.convertToEstimatedInr(null, "2026-12-20", "KWD", 1000L, transport))
        assertEquals(1, urls.size)
    }
}
