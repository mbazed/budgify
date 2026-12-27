package com.mbazed.budgify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.util.Base64

class MailParserTest {
    private fun b64urlNoPad(text: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(StandardCharsets.UTF_8))

    private fun plainEmail(
        id: String,
        subject: String,
        body: String,
        from: String = "alerts@examplebank.test",
        dateHeader: String = "Mon, 21 Dec 2026 10:00:00 +0530",
        snippet: String = "",
    ): RawEmail = RawEmail(
        messageId = id,
        internalDateMs = 1766291400000L,
        snippet = snippet,
        root = MimePart(
            mimeType = "text/plain",
            headers = listOf(
                MimeHeader("Subject", subject),
                MimeHeader("From", from),
                MimeHeader("Date", dateHeader),
            ),
            bodyData = b64urlNoPad(body),
        ),
    )

    @Test fun decodesBase64UrlWithoutPaddingAndUrlSafeChars() {
        val sample = "INR ₹1,250.50 debited — café & tea? ~test>>"
        val encoded = b64urlNoPad(sample)
        val decoded = String(decodeBase64Url(encoded), StandardCharsets.UTF_8)
        assertEquals(sample, decoded)
        // Also confirms whitespace stripping works
        assertEquals(sample, String(decodeBase64Url(encoded.chunked(8).joinToString("\n")), StandardCharsets.UTF_8))
    }

    @Test fun decodesQuotedPrintableSoftBreaksAndUtf8Hex() {
        val raw = "Amount: =E2=82=B9450.00 de=\r\nbited at Cafe=\n Latte"
        assertEquals("Amount: ₹450.00 debited at Cafe Latte", decodeQuotedPrintable(raw, StandardCharsets.UTF_8))
    }

    @Test fun extractsCharsetFromContentTypeWithFallback() {
        assertEquals(StandardCharsets.ISO_8859_1, charsetFromContentType("text/plain; charset=ISO-8859-1"))
        assertEquals(StandardCharsets.UTF_8, charsetFromContentType("text/html; charset=\"UTF-8\""))
        assertEquals(StandardCharsets.UTF_8, charsetFromContentType("text/plain; charset=nonexistent-charset-99"))
        assertEquals(StandardCharsets.UTF_8, charsetFromContentType(null))
    }

    @Test fun convertsHtmlToTextStrippingScriptsAndDecodingRupeeEntities() {
        val html = """
            <html>
            <head><title>Alert</title><style>.x{color:red}</style></head>
            <body>
              <!-- secret comment -->
              <script>alert("ignore me")</script>
              <table>
                <tr><th>Merchant</th><td>Blue Tokai Coffee</td></tr>
                <tr><th>Amount</th><td>&#8377;340.00</td></tr>
                <tr><th>Billed</th><td>&#x20B9;340.00 &amp; taxes</td></tr>
              </table>
            </body>
            </html>
        """.trimIndent()
        val text = htmlToText(html)
        assertFalse(text.contains("ignore me"))
        assertFalse(text.contains("color:red"))
        assertFalse(text.contains("secret comment"))
        assertTrue(text.contains("Merchant | Blue Tokai Coffee"))
        assertTrue(text.contains("Amount | ₹340.00"))
        assertTrue(text.contains("Billed | ₹340.00 & taxes"))
    }

    @Test fun deduplicatesMultipartAlternativePlainAndHtml() {
        val plain = "INR 620.00 debited from A/c XX4321 via UPI to Swiggy. UPI Ref 445566778899 on 20/12/2026."
        val html = """
            <html><body>
              <p>INR 620.00 debited from A/c XX4321 via UPI to Swiggy. UPI Ref 445566778899 on 20/12/2026.</p>
            </body></html>
        """.trimIndent()
        val email = RawEmail(
            messageId = "mp1",
            internalDateMs = 1766291400000L,
            snippet = "INR 620.00 debited",
            root = MimePart(
                mimeType = "multipart/alternative",
                headers = listOf(
                    MimeHeader("Subject", "UPI Alert"),
                    MimeHeader("From", "alerts@examplebank.test"),
                ),
                parts = listOf(
                    MimePart("text/plain", bodyData = b64urlNoPad(plain)),
                    MimePart("text/html", bodyData = b64urlNoPad(html)),
                ),
            ),
        )
        val res = extractEmailTransactions(email)
        assertTrue(res.isFinancial)
        assertEquals(1, res.transactions.size)
        val tx = res.transactions.single().tx
        assertEquals(62000L, tx.paise)
        assertEquals("INR", tx.currency)
        assertEquals("445566778899", tx.reference)
        assertEquals(MailTxKind.DEBIT, tx.kind)
    }

    @Test fun detectsPdfAttachmentInsideMultipartMixed() {
        val email = RawEmail(
            messageId = "mix1",
            internalDateMs = 1766291400000L,
            snippet = "Your monthly credit card statement is attached.",
            root = MimePart(
                mimeType = "multipart/mixed",
                headers = listOf(
                    MimeHeader("Subject", "Your December e-statement is ready"),
                    MimeHeader("From", "statements@examplebank.test"),
                ),
                parts = listOf(
                    MimePart(
                        "text/plain",
                        bodyData = b64urlNoPad("Your monthly e-statement is attached. Total amount due Rs. 24,500.00."),
                    ),
                    MimePart(
                        mimeType = "application/pdf",
                        filename = "CardStatement_Dec2026.pdf",
                        attachmentId = "ATT-123",
                        size = 45_000,
                    ),
                ),
            ),
        )
        val res = extractEmailTransactions(email)
        assertTrue(res.isFinancial)
        assertTrue(res.transactions.isEmpty())
        assertEquals(1, res.statementAttachments.size)
        assertEquals("ATT-123", res.statementAttachments.single().attachmentId)
        assertEquals("CardStatement_Dec2026.pdf", res.statementAttachments.single().filename)
        assertEquals(EmailParseSkipReason.STATEMENT_ATTACHMENT, res.skipReason)
        assertTrue(res.statementTotalExcluded >= 1)
    }

    @Test fun extractsStructuredHtmlTableTransaction() {
        val html = """
            <html><body>
              <h3>Transaction Confirmation</h3>
              <table>
                <tr><td>Merchant</td><td>Uber India</td></tr>
                <tr><td>Amount</td><td>&#8377;285.50</td></tr>
                <tr><td>Date</td><td>21/12/2026</td></tr>
                <tr><td>UPI Ref</td><td>998877665544</td></tr>
                <tr><td>Card</td><td>XX7890</td></tr>
              </table>
            </body></html>
        """.trimIndent()
        val email = RawEmail(
            messageId = "tbl1",
            internalDateMs = 1766291400000L,
            snippet = "Uber India transaction",
            root = MimePart(
                mimeType = "text/html",
                headers = listOf(
                    MimeHeader("Subject", "Payment receipt"),
                    MimeHeader("From", "receipts@examplepay.test"),
                ),
                bodyData = b64urlNoPad(html),
            ),
        )
        val res = extractEmailTransactions(email)
        assertTrue(res.isFinancial)
        assertEquals(1, res.transactions.size)
        val item = res.transactions.single()
        assertEquals(28550L, item.tx.paise)
        assertEquals("INR", item.tx.currency)
        assertEquals(LocalDate.of(2026, 12, 21), item.tx.date)
        assertEquals("998877665544", item.tx.reference)
        assertEquals("7890", item.tx.accountSuffix)
        assertEquals("Travel", item.category)
    }

    @Test fun extractsPairedFxAndBilledInrAmount() {
        val email = plainEmail(
            id = "fx1",
            subject = "International card charge",
            body = "You spent USD 12.50 (INR 1,054.20) at CloudHost on your card ending 1122 on 19/12/2026. Ref TXN99887766.",
        )
        val res = extractEmailTransactions(email)
        assertTrue(res.isFinancial)
        assertEquals(1, res.transactions.size)
        val tx = res.transactions.single().tx
        assertEquals(105420L, tx.paise)
        assertEquals("INR", tx.currency)
        assertEquals("USD", tx.originalCurrency)
        assertEquals(1250L, tx.originalMinorUnits)
        assertEquals("1122", tx.accountSuffix)
    }

    @Test fun extractsPureForeignCurrencyAlertWithoutInr() {
        val email = plainEmail(
            id = "fx2",
            subject = "Card transaction alert",
            body = "Your credit card ending 5566 was charged USD 18.00 at AcmeSaaS on 18/12/2026.",
        )
        val res = extractEmailTransactions(email)
        assertTrue(res.isFinancial)
        assertEquals(1, res.transactions.size)
        val tx = res.transactions.single().tx
        assertEquals(1800L, tx.paise)
        assertEquals("USD", tx.currency)
        assertEquals(MailTxKind.DEBIT, tx.kind)
        assertEquals("5566", tx.accountSuffix)
    }

    @Test fun classifiesCardBillRepaymentAsTransfer() {
        val email = plainEmail(
            id = "rep1",
            subject = "Payment received for Credit Card",
            body = "Dear Customer, thank you for your payment of Rs. 15,000.00 towards your credit card bill received on 20/12/2026. Ref 112233445566.",
        )
        val htmlTable = """
            <table>
              <tr><td>Merchant</td><td>Credit Card Bill Payment</td></tr>
              <tr><td>Amount</td><td>Rs. 15,000.00</td></tr>
              <tr><td>Date</td><td>20/12/2026</td></tr>
              <tr><td>Reference</td><td>112233445566</td></tr>
            </table>
            <p>Thank you for your payment towards your credit card.</p>
        """.trimIndent()
        val structured = RawEmail(
            messageId = "rep2",
            internalDateMs = 1766291400000L,
            snippet = "Payment received",
            root = MimePart(
                mimeType = "text/html",
                headers = listOf(MimeHeader("Subject", "Credit Card Bill Payment"), MimeHeader("From", "alerts@examplebank.test")),
                bodyData = b64urlNoPad(htmlTable),
            ),
        )
        val res1 = extractEmailTransactions(email)
        val res2 = extractEmailTransactions(structured)
        assertTrue("Structured repayment must parse as TRANSFER", res2.transactions.single().tx.kind == MailTxKind.TRANSFER)
        if (res1.transactions.isNotEmpty()) {
            assertEquals(MailTxKind.TRANSFER, res1.transactions.single().tx.kind)
        }
    }

    @Test fun classifiesSettledRefundAsRefundKind() {
        val html = """
            <table>
              <tr><td>Merchant</td><td>Zomato</td></tr>
              <tr><td>Type</td><td>Refund</td></tr>
              <tr><td>Amount</td><td>Rs. 320.00</td></tr>
              <tr><td>Date</td><td>21/12/2026</td></tr>
              <tr><td>Reference</td><td>REF20261221</td></tr>
            </table>
        """.trimIndent()
        val email = RawEmail(
            messageId = "ref1",
            internalDateMs = 1766291400000L,
            snippet = "Refund processed",
            root = MimePart(
                mimeType = "text/html",
                headers = listOf(MimeHeader("Subject", "Refund confirmation"), MimeHeader("From", "support@zomato.test")),
                bodyData = b64urlNoPad(html),
            ),
        )
        val res = extractEmailTransactions(email)
        assertTrue(res.isFinancial)
        val item = res.transactions.single()
        assertEquals(MailTxKind.REFUND, item.tx.kind)
        assertTrue(item.isRefund)
        assertTrue(item.displayName.startsWith("Refund:"))
    }

    @Test fun skipsFailedFuturePromotionalAndStatementNoticeEmailsWithReasons() {
        val failed = extractEmailTransactions(
            plainEmail("f1", "Payment failed", "Your UPI transaction of INR 500.00 failed due to insufficient balance.")
        )
        assertTrue(failed.transactions.isEmpty())
        assertEquals(EmailParseSkipReason.FAILED_OR_DECLINED, failed.skipReason)

        val future = extractEmailTransactions(
            plainEmail("f2", "Auto-pay reminder", "Upcoming payment: INR 1,299.00 will be debited on 28/12/2026.")
        )
        assertTrue(future.transactions.isEmpty())
        assertEquals(EmailParseSkipReason.FUTURE_REMINDER, future.skipReason)

        val promo = extractEmailTransactions(
            plainEmail("f3", "Special offer on Credit Card", "Flat 10% off up to Rs. 500! Apply now. Unsubscribe anytime.")
        )
        assertTrue(promo.transactions.isEmpty())
        assertFalse(promo.isFinancial)
        assertEquals(EmailParseSkipReason.PROMOTIONAL, promo.skipReason)

        val notice = extractEmailTransactions(
            plainEmail("f4", "Your monthly statement is ready", "Your e-statement is ready. Total amount due Rs. 18,450.00. Min amount due Rs. 950.00.")
        )
        assertTrue(notice.transactions.isEmpty())
        assertEquals(EmailParseSkipReason.STATEMENT_NOTICE, notice.skipReason)
    }

    @Test fun reportsMalformedBase64AsParseErrorWithoutCrashing() {
        val email = RawEmail(
            messageId = "bad1",
            internalDateMs = 1766291400000L,
            snippet = "Transaction alert Rs 100",
            root = MimePart(
                mimeType = "text/plain",
                headers = listOf(MimeHeader("Subject", "Bank alert")),
                bodyData = "!!!NOT_VALID_BASE64!!!",
            ),
        )
        val res = extractEmailTransactions(email)
        assertNotNull(res.parseError)
        assertNull(res.transactions.firstOrNull())
    }

    @Test fun doesNotMisclassifyPurchaseAsBillsFromBankBoilerplate() {
        val email = plainEmail(
            id = "cat1",
            subject = "Axis Bank Credit Card Alert",
            body = "INR 1,299.00 spent on Axis Bank Credit Card ending 1234 at Amazon on 20/12/2026. Pay your credit card bill on time via Axis Bank Limited.",
            from = "alerts@axis.bank.in",
        )
        val res = extractEmailTransactions(email)
        assertTrue(res.isFinancial)
        val item = res.transactions.single()
        assertEquals("Amazon", item.displayName)
        assertEquals("Shopping", item.category)
    }
}
