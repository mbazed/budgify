package com.mbazed.budgify

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MailIndexTest {
    @Test fun savedPasswordsStayInTheirCardSlot() {
        val ref = EmailAttachmentRef("m", "a", null, "statement.pdf", "application/pdf", 100, "Bank")
        assertEquals("Bank", ref.passwordSlot())
        assertNotEquals(ref.copy(statementSuffix="0001").passwordSlot(), ref.copy(statementSuffix="0002").passwordSlot())
        assertEquals("Axis:account", ref.copy(issuer = "Axis", filename = "Axis_Account_Statement.pdf").passwordSlot())
        assertEquals("Axis", ref.copy(issuer = "Axis", filename = "Axis_Credit_Card_Statement.pdf").passwordSlot())
        assertNull(ref.copy(issuer=null).passwordSlot())
    }
    private val profile = GmailHttpResponse(200, """{"emailAddress":"test@example.test","historyId":"42"}""")
    private val listing = GmailHttpResponse(200, """{"messages":[{"id":"a"},{"id":"b"}]}""")
    private fun body(id: String) = GmailHttpResponse(200, """{"id":"$id","internalDate":"123","payload":{"mimeType":"text/plain","body":{"data":"SGVsbG8"}}}""")

    @Test fun stopAndResumeAfterCommittedBatch() = runBlocking {
        val saved = mutableListOf<MailRecord>()
        val reads = mutableListOf<String>()
        val transport = GmailTransport { path ->
            when {
                path == "profile" -> profile
                path.startsWith("messages?") -> listing
                else -> {
                    val id = path.substringAfter('/').substringBefore('?')
                    reads += id
                    body(id)
                }
            }
        }
        try {
            scanGmail(transport, "test@example.test", emptyList(), emptyList(), emptySet(),
                checkpoint = { rows, _, _ -> saved += rows; throw CancellationException() })
            fail("Cancellation expected")
        } catch (_: CancellationException) { }
        assertEquals("SKIPPED", saved.single().result)
        val result = scanGmail(transport, "test@example.test", emptyList(), emptyList(), emptySet(),
            cachedIds = saved.map { it.id }.toSet())
        assertEquals(listOf("a", "b"), reads)
        assertEquals("42", result.nextHistoryId)
    }

    @Test fun unsuccessfulRequestsRemainRetryable() = runBlocking {
        val rows = mutableListOf<MailRecord>()
        scanGmail(GmailTransport { path ->
            when {
                path == "profile" -> profile
                path.startsWith("messages?") -> listing
                path.startsWith("messages/a?") -> GmailHttpResponse(503, "{}")
                else -> body("b")
            }
        }, "test@example.test", emptyList(), emptyList(), emptySet(),
            checkpoint = { records, _, _ -> rows += records }, sleeper = {})
        assertFalse(rows.first().skip(false))
        assertTrue(rows.last().skip(false))
    }

    @Test fun retryAndParserPolicies() {
        val failed = MailRecord("a", "FAILED", attempts = 3)
        assertTrue(failed.skip(false))
        assertFalse(failed.skip(true))
        assertFalse(MailRecord("b", "CHECKED", version = 0).skip(false))
        assertTrue(MailRecord("b", "CHECKED").skip(true))
    }

    @Test fun inventoryDropsInlinePdfAndRetainsStatus() {
        val ref = EmailAttachmentRef("a", null, "sample-data", "card.pdf", "application/pdf", 100, "Axis", true)
        val original = GmailStatementItem(ref, 100L, StatementAttachmentState.PARSED, "Parsed", linesExtracted = 4)
        val restored = original.record().item()
        assertNull(restored.attachment.inlineData)
        assertEquals(ref.storageId(), restored.attachment.storageId())
        assertEquals(4, restored.linesExtracted)
        assertEquals(StatementAttachmentState.PARSED, restored.state)
        assertTrue(restored.attachment.instructions)
    }

    @Test fun incrementalOnlyFetchesMatchingMail() = runBlocking {
        val reads = mutableListOf<String>()
        val result = scanGmail(GmailTransport { path ->
            when {
                path == "profile" -> profile
                path.startsWith("history?") -> GmailHttpResponse(200,
                    """{"history":[{"messagesAdded":[{"message":{"id":"private"}},{"message":{"id":"a"}}]}]}""")
                path.startsWith("messages?") -> GmailHttpResponse(200, """{"messages":[{"id":"a"}]}""")
                else -> { reads += path; body("a") }
            }
        }, "test@example.test", emptyList(), emptyList(), emptySet(), startHistoryId="39", filterHistory=true)
        assertEquals(1, result.stats.emailsScanned)
        assertTrue(reads.single().startsWith("messages/a?"))
    }

    @Test fun cachedCountRoundTrips() {
        val stats = GmailImportStats(cachedMessages=20)
        assertEquals(20, GmailImportStats.fromPrefsJson(stats.toPrefsJson())?.cachedMessages)
        assertTrue(stats.describeEmpty().contains("20"))
    }
    @Test fun repeatedWindowDownloadsOnlyOneAdditionalMessage() = runBlocking {
        val index = mutableSetOf<String>()
        var size = 676
        var bodyRequests = 0
        val transport = GmailTransport { path ->
            when {
                path == "profile" -> profile
                path.startsWith("messages?") -> {
                    val start = path.substringAfter("pageToken=", "0").toInt()
                    val end = minOf(start + 100, size)
                    val ids = (start until end).joinToString(",") { """{"id":"m$it"}""" }
                    val next = if (end < size) ""","nextPageToken":"$end"""" else ""
                    GmailHttpResponse(200, """{"messages":[$ids]$next}""")
                }
                else -> { bodyRequests++; body(path.substringAfter('/').substringBefore('?')) }
            }
        }
        suspend fun runWindow() = scanGmail(transport, "test@example.test", emptyList(), emptyList(), emptySet(),
            cachedIds = index.toSet(), checkpoint = { rows, _, _ -> index.addAll(rows.map { it.id }) })
        assertEquals(676, runWindow().stats.emailsScanned)
        bodyRequests = 0
        assertEquals(676, runWindow().stats.cachedMessages)
        assertEquals(0, bodyRequests)
        size++
        assertEquals(1, runWindow().stats.emailsScanned)
        assertEquals(1, bodyRequests)
    }
}
