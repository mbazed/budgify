package com.mbazed.budgify

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class GmailCacheTest {
    private fun b64url(text: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))

    private fun emailJson(id: String, body: String, dateMs: Long = 1766500000000L): String =
        """{"id":"$id","internalDate":"$dateMs","snippet":"payment","payload":{"mimeType":"text/plain","headers":[{"name":"Subject","value":"Transaction alert"}],"body":{"data":"${b64url(body)}"}}}"""

    private fun messageIdFromPath(path: String): String =
        path.removePrefix("messages/").substringBefore("?")

    @Test fun skipsMessageGetForCachedIdsInFullWindow() = runBlocking {
        val fetchedIds = mutableListOf<String>()
        val transport = GmailTransport { path ->
            when {
                path == "profile" -> GmailHttpResponse(200, """{"emailAddress":"user@example.com","historyId":"500"}""")
                path.startsWith("messages?maxResults=100") ->
                    GmailHttpResponse(200, """{"messages":[{"id":"m1"},{"id":"m2"}]}""")
                path.startsWith("messages/") -> {
                    val id = messageIdFromPath(path)
                    fetchedIds += id
                    GmailHttpResponse(200, emailJson(id, "INR 799.00 debited from A/c XX1234 via UPI. UPI Ref 987654321098."))
                }
                else -> GmailHttpResponse(404, "{}")
            }
        }
        val updates = mutableListOf<GmailScanProgress>()
        val outcome = scanGmail(
            onProgress = { updates += it },
            transport = transport,
            expectedEmail = "user@example.com",
            existingEntries = emptyList(),
            acceptedReceipts = emptyList(),
            heldReviewIds = emptySet(),
            lookbackDays = 90,
            cachedIds = setOf("m1"),
            sleeper = {},
        )
        assertEquals(GmailSyncMode.FULL_WINDOW, outcome.stats.syncMode)
        assertEquals(listOf("m2"), fetchedIds)
        assertEquals(1, outcome.stats.cachedMessages)
        assertEquals(1, outcome.stats.emailsScanned)
        assertEquals(1, outcome.candidates.size)
        assertEquals("500", outcome.nextHistoryId)
        // Gmail's listing limit is not a progress denominator. Only uncached
        // messages are part of this pass, and final counts follow the checkpoint.
        assertTrue(updates.takeWhile { it.transactionsFound == null }.all { it.total == 0 })
        assertEquals(1, updates.last().total)
        assertEquals(1, updates.last().processed)
        assertEquals(outcome.stats.emailsScanned, updates.last().downloaded)
        assertEquals(outcome.stats.transactionsExtracted, updates.last().transactionsFound)
        assertEquals(outcome.stats.duplicatesSkipped, updates.last().skippedDuplicates)
    }

    @Test fun skipsMessageGetForCachedIdsAfterExpiredCursorFallback() = runBlocking {
        val fetchedIds = mutableListOf<String>()
        val transport = GmailTransport { path ->
            when {
                path == "profile" -> GmailHttpResponse(200, """{"emailAddress":"user@example.com","historyId":"900"}""")
                path.startsWith("history?startHistoryId=100") ->
                    GmailHttpResponse(404, """{"error":"historyId expired"}""")
                path.startsWith("messages?maxResults=100") ->
                    GmailHttpResponse(200, """{"messages":[{"id":"m1"},{"id":"m2"}]}""")
                path.startsWith("messages/") -> {
                    val id = messageIdFromPath(path)
                    fetchedIds += id
                    GmailHttpResponse(200, emailJson(id, "INR 120.00 spent on Example Debit Card XX1234 at Cafe on 20/12/2026."))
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
            startHistoryId = "100",
            cachedIds = setOf("m1"),
            sleeper = {},
        )
        assertEquals(GmailSyncMode.FALLBACK_FULL_AFTER_404, outcome.stats.syncMode)
        assertEquals(listOf("m2"), fetchedIds)
        assertEquals(1, outcome.stats.cachedMessages)
        assertEquals(1, outcome.stats.emailsScanned)
        assertEquals("900", outcome.nextHistoryId)
    }

    @Test fun skipsMessageGetForCachedIdsInIncrementalHistoryOverlap() = runBlocking {
        val fetchedIds = mutableListOf<String>()
        val transport = GmailTransport { path ->
            when {
                path == "profile" -> GmailHttpResponse(200, """{"emailAddress":"user@example.com","historyId":"200"}""")
                path.startsWith("history?startHistoryId=100") -> GmailHttpResponse(
                    200,
                    """{"history":[{"messagesAdded":[{"message":{"id":"m1"}},{"message":{"id":"m2"}}]}],"historyId":"200"}"""
                )
                path.startsWith("messages/") -> {
                    val id = messageIdFromPath(path)
                    fetchedIds += id
                    GmailHttpResponse(200, emailJson(id, "INR 250.00 debited from A/c XX1234 via UPI. UPI Ref 111222333444."))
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
            startHistoryId = "100",
            cachedIds = setOf("m1"),
            sleeper = {},
        )
        assertEquals(GmailSyncMode.INCREMENTAL, outcome.stats.syncMode)
        assertEquals(listOf("m2"), fetchedIds)
        assertEquals(1, outcome.stats.cachedMessages)
        assertEquals(1, outcome.stats.emailsScanned)
        assertEquals("200", outcome.nextHistoryId)
    }

    @Test fun doesNotCountCachedIdsAgainstMaxMessagesLimit() = runBlocking {
        val fetchedIds = mutableListOf<String>()
        val transport = GmailTransport { path ->
            when {
                path == "profile" -> GmailHttpResponse(200, """{"emailAddress":"user@example.com","historyId":"600"}""")
                path.startsWith("messages?maxResults=100") ->
                    GmailHttpResponse(200, """{"messages":[{"id":"m1"},{"id":"m2"},{"id":"m3"}]}""")
                path.startsWith("messages/") -> {
                    val id = messageIdFromPath(path)
                    fetchedIds += id
                    GmailHttpResponse(200, emailJson(id, "INR 499.00 debited from A/c XX1234 via UPI. UPI Ref 555666777888."))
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
            maxMessages = 1,
            cachedIds = setOf("m1"),
            sleeper = {},
        )
        assertEquals(listOf("m2"), fetchedIds)
        assertEquals(1, outcome.stats.cachedMessages)
        assertEquals(1, outcome.stats.emailsScanned)
        assertTrue(outcome.stats.partialResult)
        assertEquals(1, outcome.candidates.size)
    }

    @Test fun filterHistoryStopsAfterFirstAllCachedPage() = runBlocking {
        var listCalls = 0
        val fetchedIds = mutableListOf<String>()
        val transport = GmailTransport { path ->
            when {
                path == "profile" -> GmailHttpResponse(200, """{"emailAddress":"user@example.com","historyId":"300"}""")
                path.startsWith("history?startHistoryId=200") -> GmailHttpResponse(
                    200,
                    """{"history":[{"messagesAdded":[{"message":{"id":"noise1"}}]}],"historyId":"300"}"""
                )
                path.startsWith("messages?maxResults=100") -> {
                    listCalls++
                    if (path.contains("pageToken=p2")) {
                        throw AssertionError("Page 2 should not be requested when page 1 is all cached")
                    }
                    GmailHttpResponse(200, """{"messages":[{"id":"m1"},{"id":"m2"}],"nextPageToken":"p2"}""")
                }
                path.startsWith("messages/") -> {
                    val id = messageIdFromPath(path)
                    fetchedIds += id
                    GmailHttpResponse(404, "{}")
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
            startHistoryId = "200",
            cachedIds = setOf("m1", "m2"),
            filterHistory = true,
            sleeper = {},
        )
        assertEquals(1, listCalls)
        assertTrue(fetchedIds.isEmpty())
        assertEquals(0, outcome.stats.emailsScanned)
        assertEquals(2, outcome.stats.cachedMessages)
    }

    @Test fun filterHistoryFetchesNewFinancialEmailThenStopsAtCachedPage() = runBlocking {
        var listCalls = 0
        val fetchedIds = mutableListOf<String>()
        val transport = GmailTransport { path ->
            when {
                path == "profile" -> GmailHttpResponse(200, """{"emailAddress":"user@example.com","historyId":"400"}""")
                path.startsWith("history?startHistoryId=300") -> GmailHttpResponse(
                    200,
                    """{"history":[{"messagesAdded":[{"message":{"id":"new1"}}]}],"historyId":"400"}"""
                )
                path.startsWith("messages?maxResults=100") -> {
                    listCalls++
                    when {
                        path.contains("pageToken=p3") ->
                            throw AssertionError("Page 3 should not be requested when page 2 is all cached")
                        path.contains("pageToken=p2") ->
                            GmailHttpResponse(200, """{"messages":[{"id":"m2"},{"id":"m3"}],"nextPageToken":"p3"}""")
                        else ->
                            GmailHttpResponse(200, """{"messages":[{"id":"new1"},{"id":"m1"}],"nextPageToken":"p2"}""")
                    }
                }
                path.startsWith("messages/") -> {
                    val id = messageIdFromPath(path)
                    fetchedIds += id
                    GmailHttpResponse(200, emailJson(id, "INR 349.00 debited from A/c XX1234 via UPI. UPI Ref 222333444555."))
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
            startHistoryId = "300",
            cachedIds = setOf("m1", "m2", "m3"),
            filterHistory = true,
            sleeper = {},
        )
        assertEquals(2, listCalls)
        assertEquals(listOf("new1"), fetchedIds)
        assertEquals(1, outcome.stats.emailsScanned)
    }
}
