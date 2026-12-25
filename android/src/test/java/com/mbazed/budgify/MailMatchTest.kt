package com.mbazed.budgify

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MailMatchTest {
    private val date = LocalDate.of(2026, 12, 20)

    private fun tx(
        sourceId: String,
        reference: String? = null,
        date: LocalDate = this.date,
        paise: Long = 25000L,
        currency: String = "INR",
        kind: MailTxKind = MailTxKind.DEBIT,
        merchant: String = "Coffee Shop",
        accountSuffix: String? = null,
        originalCurrency: String? = null,
        originalMinorUnits: Long? = null,
        bankRef: String? = null,
        sourceType: MailSourceType = MailSourceType.EMAIL,
    ) = MailTx(
        reference = reference,
        date = date,
        paise = paise,
        currency = currency,
        kind = kind,
        merchant = merchant,
        sourceId = sourceId,
        accountSuffix = accountSuffix,
        originalCurrency = originalCurrency,
        originalMinorUnits = originalMinorUnits,
        bankRef = bankRef,
        sourceType = sourceType,
    )

    @Test
    fun exactDuplicateMatchedByReference() {
        val mail = tx(sourceId = "mail-1", reference = "UTR123456")
        val sms = tx(sourceId = "sms-1", reference = "utr-123456")

        val plan = MailMatchPlanner.plan(listOf(mail), listOf(sms))

        assertEquals(1, plan.exactDuplicates.size)
        assertEquals(listOf("sms-1"), plan.exactDuplicates.single().matchedSmsIds)
    }

    @Test
    fun similarFieldsRequireReview() {
        val mail = tx(sourceId = "mail-2", merchant = "  Eternal Limited ")
        val sms = tx(sourceId = "sms-2", merchant = "Zomato")

        val plan = MailMatchPlanner.plan(listOf(mail), listOf(sms))

        assertEquals(1, plan.ambiguous.size)
        assertEquals(MailMatchStatus.AMBIGUOUS, plan.decisions.single().status)
        assertEquals(listOf("sms-2"), plan.decisions.single().matchedSmsIds)
    }

    @Test
    fun ambiguousWhenMultipleSmsMatchSameFields() {
        val mail = tx(sourceId = "mail-3")
        val sms1 = tx(sourceId = "sms-3a")
        val sms2 = tx(sourceId = "sms-3b")

        val plan = MailMatchPlanner.plan(listOf(mail), listOf(sms1, sms2))

        assertEquals(1, plan.ambiguous.size)
        assertEquals(listOf("sms-3a", "sms-3b"), plan.ambiguous.single().matchedSmsIds)
    }

    @Test
    fun ambiguousWhenReferenceMatchesButAmountConflicts() {
        val mail = tx(sourceId = "mail-4", reference = "REF998877", paise = 10000L)
        val sms = tx(sourceId = "sms-4", reference = "REF998877", paise = 12000L)

        val plan = MailMatchPlanner.plan(listOf(mail), listOf(sms))

        assertEquals(1, plan.ambiguous.size)
        assertEquals(listOf("sms-4"), plan.ambiguous.single().matchedSmsIds)
    }

    @Test
    fun missingForReviewWhenNoSmsCandidateMatches() {
        val mail = tx(sourceId = "mail-5", paise = 99900L, merchant = "New Bookstore")
        val sms = tx(sourceId = "sms-5", paise = 10000L, merchant = "Other Store")

        val plan = MailMatchPlanner.plan(listOf(mail), listOf(sms))

        assertEquals(1, plan.missingForReview.size)
        assertTrue(plan.missingForReview.single().matchedSmsIds.isEmpty())
    }

    @Test
    fun statementTotalExcludedEvenIfAmountAndDateMatch() {
        val mail = tx(sourceId = "mail-6", kind = MailTxKind.STATEMENT_TOTAL, paise = 500000L)
        val sms = tx(sourceId = "sms-6", kind = MailTxKind.DEBIT, paise = 500000L)

        val plan = MailMatchPlanner.plan(listOf(mail), listOf(sms))

        assertEquals(1, plan.statementTotalsExcluded.size)
        assertTrue(plan.exactDuplicates.isEmpty())
    }

    @Test
    fun fxReviewForForeignCurrencyTransaction() {
        val mail = tx(sourceId = "mail-7", currency = "USD", paise = 1500L, merchant = "Cloud Host")
        val sms = tx(sourceId = "sms-7", currency = "INR", paise = 126000L, merchant = "Cloud Host")

        val plan = MailMatchPlanner.plan(listOf(mail), listOf(sms))

        assertEquals(1, plan.fxReview.size)
        assertEquals(listOf("sms-7"), plan.fxReview.single().matchedSmsIds)
    }

    @Test
    fun fxReconciledWhenStatementProvidesBilledInrForForeignAlert() {
        val stmt = tx(
            sourceId = "stmt-usd",
            date = date.plusDays(2),
            paise = 128450L,
            currency = "INR",
            merchant = "Cloud Host",
            accountSuffix = "1234",
            originalCurrency = "USD",
            originalMinorUnits = 1500L,
            sourceType = MailSourceType.STATEMENT_PDF,
        )
        val smsAlert = tx(
            sourceId = "sms-usd",
            date = date,
            paise = 1500L,
            currency = "USD",
            merchant = "Cloud Host",
            accountSuffix = "1234",
            sourceType = MailSourceType.SMS,
        )

        val plan = MailMatchPlanner.plan(listOf(stmt), listOf(smsAlert))

        assertEquals(1, plan.fxReconciled.size)
        assertEquals(listOf("sms-usd"), plan.fxReconciled.single().matchedSmsIds)
    }

    @Test
    fun refundIsNotCollapsedIntoOriginalDebit() {
        val refund = tx(sourceId = "mail-ref", kind = MailTxKind.REFUND, paise = 50000L, merchant = "Amazon")
        val purchase = tx(sourceId = "sms-buy", kind = MailTxKind.DEBIT, paise = 50000L, merchant = "Amazon")

        val plan = MailMatchPlanner.plan(listOf(refund), listOf(purchase))

        assertEquals(1, plan.missingForReview.size)
        assertTrue(plan.exactDuplicates.isEmpty())
    }

    @Test
    fun transferRepaymentDeduplicatesWithinTwoDays() {
        val cardReceipt = tx(sourceId = "mail-repay", kind = MailTxKind.TRANSFER, paise = 4519100L, date = date.plusDays(1))
        val bankTransfer = tx(sourceId = "sms-repay", kind = MailTxKind.TRANSFER, paise = 4519100L, date = date)

        val plan = MailMatchPlanner.plan(listOf(cardReceipt), listOf(bankTransfer))

        assertEquals(1, plan.exactDuplicates.size)
        assertEquals(listOf("sms-repay"), plan.exactDuplicates.single().matchedSmsIds)
    }

    @Test
    fun conflictingCardSuffixPreventsFalseDuplicate() {
        val mail = tx(sourceId = "mail-s1", reference = "123456789012", accountSuffix = "1111")
        val sms = tx(sourceId = "sms-s2", reference = "123456789012", accountSuffix = "9999")

        val plan = MailMatchPlanner.plan(listOf(mail), listOf(sms))

        assertEquals(1, plan.ambiguous.size)
        assertTrue(plan.exactDuplicates.isEmpty())
    }

    @Test
    fun statementPostingWindowAllowsThreeDays() {
        val stmt = tx(
            sourceId = "stmt-post",
            date = date.plusDays(3),
            paise = 75000L,
            merchant = "Grocery Mart",
            sourceType = MailSourceType.STATEMENT_PDF,
        )
        val sms = tx(sourceId = "sms-swipe", date = date, paise = 75000L, merchant = "Grocery Mart")

        val plan = MailMatchPlanner.plan(listOf(stmt), listOf(sms))

        assertEquals(1, plan.ambiguous.size)
        assertEquals(listOf("sms-swipe"), plan.ambiguous.single().matchedSmsIds)
    }
}
