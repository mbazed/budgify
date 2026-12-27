package com.mbazed.budgify

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class GmailImportTest {
    private fun b64url(text: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))

    private fun emailJson(id: String, body: String, dateMs: Long = 1766500000000L): String =
        """{"id":"$id","internalDate":"$dateMs","snippet":"payment","payload":{"mimeType":"text/plain","headers":[{"name":"Subject","value":"Transaction alert"}],"body":{"data":"${b64url(body)}"}}}"""

    @Test fun queryCovers90DaysAndIncludesStatements() {
        val bankQuery = GmailQueryBuilder.buildQuery(90, GmailQueryMode.BANKS_AND_ALERTS)
        assertTrue(bankQuery.contains("newer_than:90d"))
        assertFalse(bankQuery.contains("-subject:statement"))
        assertTrue(bankQuery.contains("from:hdfcbank.net"))
        assertTrue(bankQuery.contains("from:icicibank.com"))
        assertTrue(bankQuery.contains("from:sbicard.com"))
        assertTrue(bankQuery.contains("from:axis.bank.in"))
        assertTrue(bankQuery.contains("from:getonecard.app"))
        assertTrue(bankQuery.contains("from:cred.club"))
        assertTrue(bankQuery.contains("-category:promotions"))
        assertTrue(bankQuery.contains("-category:social"))
        assertFalse(bankQuery.contains("-\"apply now\""))
        assertFalse(bankQuery.contains("-\"reward points\""))
        assertTrue(bankQuery.contains("-\"one time password\""))
        assertTrue(bankQuery.contains("monthly statement"))
        assertTrue(bankQuery.contains("credit card statement"))
        assertTrue(bankQuery.contains("has:attachment filename:pdf"))
        assertTrue(bankQuery.contains("from:hdfcbank.bank.in"))
        assertTrue(bankQuery.contains("USD"))
        assertEquals(1000, DEFAULT_GMAIL_MAX_MESSAGES)
        assertFalse("Default bank query should drop noisy 'order' trigger", bankQuery.contains(" order"))

        val broadQuery = GmailQueryBuilder.buildQuery(90, GmailQueryMode.INCLUDE_RECEIPTS)
        assertTrue(broadQuery.contains("order"))
        assertTrue(broadQuery.contains("receipt"))
        assertTrue(broadQuery.contains("-category:promotions"))
    }

    @Test fun paginatesMultiplePagesAndDeduplicatesAgainstSmsRef() = runBlocking {
        val smsRef = "123456789012"
        val smsReceipt = SmsReceipt("upi:$smsRef:45000:DEBIT", false, "HDFCBK", 1766500000000L)
        val smsEntry = Entry(
            id = java.util.UUID.nameUUIDFromBytes(smsReceipt.sourceId.toByteArray()).toString(),
            name = "Zomato", paise = 45000, kind = "Expense", category = "Food", day = "2026-12-23"
        )
        val transport = GmailTransport { path ->
            when {
                path == "profile" -> GmailHttpResponse(200, """{"emailAddress":"user@example.com","historyId":"500"}""")
                path.startsWith("messages?maxResults=100") && !path.contains("pageToken=") ->
                    GmailHttpResponse(200, """{"messages":[{"id":"m1"}],"nextPageToken":"p2"}""")
                path.contains("pageToken=p2") ->
                    GmailHttpResponse(200, """{"messages":[{"id":"m2"}]}""")
                path.startsWith("messages/m1?") ->
                    GmailHttpResponse(200, emailJson("m1", "INR 450.00 debited from A/c XX1234 via UPI. UPI Ref $smsRef."))
                path.startsWith("messages/m2?") ->
                    GmailHttpResponse(200, emailJson("m2", "INR 799.00 debited from A/c XX1234 via UPI. UPI Ref 987654321098."))
                else -> GmailHttpResponse(404, "{}")
            }
        }
        val outcome = scanGmail(
            transport = transport,
            expectedEmail = "user@example.com",
            existingEntries = listOf(smsEntry),
            acceptedReceipts = listOf(smsReceipt),
            heldReviewIds = emptySet(),
            lookbackDays = 90,
            sleeper = {},
        )
        assertEquals(GmailSyncMode.FULL_WINDOW, outcome.stats.syncMode)
        assertEquals(2, outcome.stats.emailsScanned)
        assertEquals(1, outcome.stats.duplicatesSkipped)
        assertEquals(1, outcome.stats.newTransactionsDiscovered)
        assertEquals(1, outcome.candidates.size)
        assertEquals(79900L, outcome.candidates.single().entry.paise)
        assertEquals("500", outcome.nextHistoryId)
    }

    @Test fun fallsBackToFullSyncWhenHistoryIdExpiresWith404() = runBlocking {
        val transport = GmailTransport { path ->
            when {
                path == "profile" -> GmailHttpResponse(200, """{"emailAddress":"user@example.com","historyId":"900"}""")
                path.startsWith("history?startHistoryId=100") -> GmailHttpResponse(404, """{"error":"historyId expired"}""")
                path.startsWith("messages?maxResults=100") ->
                    GmailHttpResponse(200, """{"messages":[{"id":"m3"}]}""")
                path.startsWith("messages/m3?") ->
                    GmailHttpResponse(200, emailJson("m3", "INR 120.00 spent on Example Debit Card XX1234 at Cafe on 20/12/2026."))
                else -> GmailHttpResponse(404, "{}")
            }
        }
        val outcome = scanGmail(
            transport = transport,
            expectedEmail = "user@example.com",
            existingEntries = emptyList(),
            acceptedReceipts = emptyList(),
            heldReviewIds = emptySet(),
            startHistoryId = "100",
            sleeper = {},
        )
        assertEquals(GmailSyncMode.FALLBACK_FULL_AFTER_404, outcome.stats.syncMode)
        assertEquals(1, outcome.stats.emailsScanned)
        assertEquals("900", outcome.nextHistoryId)
    }

    @Test fun retries429WithBackoffAndRespectsRetryAfter() = runBlocking {
        var calls = 0
        val delays = mutableListOf<Long>()
        val transport = GmailTransport {
            calls++
            if (calls == 1) GmailHttpResponse(429, "rate limited", retryAfterSeconds = 2)
            else GmailHttpResponse(200, """{"ok":true}""")
        }
        val resp = gmailGetWithRetry(transport, "profile", sleeper = { delays += it })
        assertEquals(200, resp.statusCode)
        assertEquals(2, calls)
        assertEquals(listOf(2000L), delays)
    }

    @Test fun rejectsMismatchedGoogleAccount() = runBlocking {
        val transport = GmailTransport {
            GmailHttpResponse(200, """{"emailAddress":"other@example.com","historyId":"10"}""")
        }
        val failed = runCatching {
            scanGmail(transport, "user@example.com", emptyList(), emptyList(), emptySet(), sleeper = {})
        }.exceptionOrNull()
        assertTrue(failed is GmailApiException)
        assertTrue(failed!!.message!!.contains("does not match"))
    }

    @Test fun honorsMaxMessagesLimitAndReportsPartialResult() = runBlocking {
        val transport = GmailTransport { path ->
            when {
                path == "profile" -> GmailHttpResponse(200, """{"emailAddress":"user@example.com","historyId":"10"}""")
                path.startsWith("messages?maxResults=100") ->
                    GmailHttpResponse(200, """{"messages":[{"id":"a"},{"id":"b"},{"id":"c"}],"nextPageToken":"more"}""")
                path.startsWith("messages/") ->
                    GmailHttpResponse(200, emailJson("x", "Hello weekly newsletter"))
                else -> GmailHttpResponse(404, "{}")
            }
        }
        val outcome = scanGmail(
            transport = transport,
            expectedEmail = "user@example.com",
            existingEntries = emptyList(),
            acceptedReceipts = emptyList(),
            heldReviewIds = emptySet(),
            maxMessages = 2,
            sleeper = {},
        )
        assertTrue(outcome.stats.partialResult)
        assertEquals(2, outcome.stats.emailsScanned)
        assertTrue(outcome.stats.describeEmpty().contains("scan limit reached"))
    }

    @Test fun statsSerializeRoundTripWithoutMessageBodies() {
        val stats = GmailImportStats(
            syncMode = GmailSyncMode.INCREMENTAL,
            queryMode = GmailQueryMode.BANKS_AND_ALERTS,
            lookbackDays = 90,
            emailsScanned = 12,
            financialEmailsIdentified = 5,
            transactionsExtracted = 4,
            existingMatches = 2,
            duplicatesSkipped = 2,
            newTransactionsDiscovered = 1,
            transactionsRequiringReview = 1,
            statementAttachmentsFound = 1,
            statementAttachmentsEncrypted = 1,
            skipReasons = mapOf(EmailParseSkipReason.NON_FINANCIAL to 6, EmailParseSkipReason.PROMOTIONAL to 1),
            statementStates = mapOf(StatementAttachmentState.NOT_SCANNED to 1, StatementAttachmentState.UNSUPPORTED_ENCRYPTION to 1),
            partialResult = true,
        )
        val restored = GmailImportStats.fromPrefsJson(stats.toPrefsJson())
        assertEquals(stats, restored)
    }

    @Test fun lazyPdfModeQueuesAttachmentsWithoutDownloadingAndSortsStatementsFirst() = runBlocking {
        var attachmentCalls = 0
        val transport = GmailTransport { path ->
            when {
                path == "profile" -> GmailHttpResponse(200, """{"emailAddress":"user@example.com","historyId":"40"}""")
                path.startsWith("messages?maxResults=100") ->
                    GmailHttpResponse(200, """{"messages":[{"id":"m1"},{"id":"m2"}]}""")
                path.startsWith("messages/m1?") -> GmailHttpResponse(
                    200,
                    """{"id":"m1","internalDate":"1766500000000","snippet":"doc","payload":{"mimeType":"multipart/mixed","headers":[{"name":"Subject","value":"Flyer"}],"parts":[{"mimeType":"application/pdf","filename":"brochure.pdf","body":{"attachmentId":"a1","size":1000}}]}}"""
                )
                path.startsWith("messages/m2?") -> GmailHttpResponse(
                    200,
                    """{"id":"m2","internalDate":"1766500000000","snippet":"stmt","payload":{"mimeType":"multipart/mixed","headers":[{"name":"Subject","value":"Card Statement"}],"parts":[{"mimeType":"application/pdf","filename":"HDFC_Statement_Dec.pdf","body":{"attachmentId":"a2","size":2000}}]}}"""
                )
                path.contains("/attachments/") -> {
                    attachmentCalls++
                    GmailHttpResponse(500, "{}")
                }
                else -> GmailHttpResponse(404, "{}")
            }
        }
        val outcome = scanGmail(
            transport = transport,
            expectedEmail = "user@example.com",
            existingEntries = emptyList(),
            acceptedReceipts = emptyList(),
            heldReviewIds = emptySet(),
            autoDownloadStatements = false,
            sleeper = {},
        )
        assertEquals(0, attachmentCalls)
        assertEquals(2, outcome.statements.size)
        assertEquals("HDFC_Statement_Dec.pdf", outcome.statements.first().attachment.filename)
        assertEquals(StatementAttachmentState.NOT_SCANNED, outcome.statements.first().state)
        assertEquals(2, outcome.stats.statementStates[StatementAttachmentState.NOT_SCANNED])
        assertTrue(GmailQueryBuilder.isLikelyStatementAttachment("Credit Card Statement.pdf"))
        assertTrue(GmailQueryBuilder.isLikelyStatementAttachment("Statement_2026MTH11_123456.pdf"))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("Order_Invoice12345.pdf"))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("Charges Invoice - Order 100 - Ticketnew.pdf"))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("Amort_12345.pdf"))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("Flexipay_TnC.pdf"))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("W-8BEN.pdf"))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("Account_Opening_Form.pdf"))
        assertTrue(GmailQueryBuilder.isLikelyStatementAttachment("4375XXXXXXXX1234_20-12-2026.pdf", issuer = "HDFC"))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("Order_Invoice12345.pdf", issuer = "HDFC"))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("Stamp duty Payment Document_abc.pdf", issuer = "HDFC"))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("weekly_statement_KYW0E0POX0_0-0-0_0-0-0.pdf"))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("Your_Application_Form.pdf", issuer = "HSBC"))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("AXIS BANK EMI Letter with Monthly EMI Details.pdf", issuer = "Axis"))
    }

    @Test fun propagatesCoroutineCancellationDuringScan() = runBlocking {
        var calls = 0
        val job = launch {
            val transport = GmailTransport { path ->
                calls++
                if (path == "profile") GmailHttpResponse(200, """{"emailAddress":"user@example.com","historyId":"10"}""")
                else GmailHttpResponse(429, "rate limited", retryAfterSeconds = 10)
            }
            gmailGetWithRetry(transport, "messages", sleeper = {
                awaitCancellation()
            })
        }
        kotlinx.coroutines.yield()
        job.cancel(CancellationException("user cancelled"))
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(calls >= 1)
    }

    @Test fun skipsTransientMessageNetworkFailureAndReturnsFoundItems() = runBlocking {
        val transport = GmailTransport { path ->
            when {
                path == "profile" -> GmailHttpResponse(200, """{"emailAddress":"user@example.com","historyId":"20"}""")
                path.startsWith("messages?maxResults=100") ->
                    GmailHttpResponse(200, """{"messages":[{"id":"bad"},{"id":"good"}]}""")
                path.startsWith("messages/bad?") ->
                    throw java.net.SocketTimeoutException("read timed out")
                path.startsWith("messages/good?") ->
                    GmailHttpResponse(200, emailJson("good", "INR 250.00 debited from A/c XX1234 via UPI. UPI Ref 111222333444."))
                else -> GmailHttpResponse(404, "{}")
            }
        }
        val outcome = scanGmail(
            transport = transport,
            expectedEmail = "user@example.com",
            existingEntries = emptyList(),
            acceptedReceipts = emptyList(),
            heldReviewIds = emptySet(),
            sleeper = {},
        )
        assertEquals(1, outcome.stats.emailsScanned)
        assertEquals(1, outcome.stats.parsingFailures)
        assertEquals(1, outcome.candidates.size)
        assertEquals(25000L, outcome.candidates.single().entry.paise)
        assertEquals("20", outcome.nextHistoryId)
    }

    @Test fun stopsAfterConsecutiveNetworkFailuresWithoutDroppingProgress() = runBlocking {
        val ids = (listOf("ok") + (1..6).map { "fail$it" }).joinToString(",") { """{"id":"$it"}""" }
        val transport = GmailTransport { path ->
            when {
                path == "profile" -> GmailHttpResponse(200, """{"emailAddress":"user@example.com","historyId":"30"}""")
                path.startsWith("messages?maxResults=100") ->
                    GmailHttpResponse(200, """{"messages":[$ids]}""")
                path.startsWith("messages/ok?") ->
                    GmailHttpResponse(200, emailJson("ok", "INR 499.00 debited from A/c XX1234 via UPI. UPI Ref 555666777888."))
                else -> throw java.io.EOFException("unexpected EOF")
            }
        }
        val outcome = scanGmail(
            transport = transport,
            expectedEmail = "user@example.com",
            existingEntries = emptyList(),
            acceptedReceipts = emptyList(),
            heldReviewIds = emptySet(),
            sleeper = {},
        )
        assertTrue(outcome.stats.partialResult)
        assertEquals(null, outcome.nextHistoryId)
        assertEquals(1, outcome.candidates.size)
        assertTrue(outcome.stats.lastError!!.contains("connection closed early"))
        assertTrue(outcome.stats.lastError!!.contains("Showing items found so far"))
    }
}
