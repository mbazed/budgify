package com.mbazed.budgify

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.net.ssl.SSLException

internal const val DEFAULT_GMAIL_LOOKBACK_DAYS = 90
internal const val DEFAULT_GMAIL_MAX_MESSAGES = 1000
internal const val GMAIL_PAGE_SIZE = 100
internal const val GMAIL_MAX_RETRIES = 3
internal const val GMAIL_MAX_CONSECUTIVE_NETWORK_ERRORS = 5
internal const val GMAIL_PARALLEL_FETCH_COUNT = 4

internal enum class GmailSyncMode {
    FULL_WINDOW,
    INCREMENTAL,
    FALLBACK_FULL_AFTER_404,
}

internal enum class GmailQueryMode {
    BANKS_AND_ALERTS,
    INCLUDE_RECEIPTS,
}

internal data class GmailHttpResponse(
    val statusCode: Int,
    val body: String,
    val retryAfterSeconds: Long? = null,
)

internal fun interface GmailTransport {
    fun get(path: String): GmailHttpResponse
}

internal class GmailApiException(
    message: String,
    val statusCode: Int? = null,
    val isNetworkError: Boolean = false,
) : IllegalStateException(message)

internal data class GmailImportStats(
    val syncMode: GmailSyncMode = GmailSyncMode.FULL_WINDOW,
    val queryMode: GmailQueryMode = GmailQueryMode.BANKS_AND_ALERTS,
    val lookbackDays: Int = DEFAULT_GMAIL_LOOKBACK_DAYS,
    val emailsScanned: Int = 0,
    val cachedMessages: Int = 0,
    val financialEmailsIdentified: Int = 0,
    val transactionsExtracted: Int = 0,
    val existingMatches: Int = 0,
    val duplicatesSkipped: Int = 0,
    val newTransactionsDiscovered: Int = 0,
    val transactionsRequiringReview: Int = 0,
    val statementAttachmentsFound: Int = 0,
    val statementAttachmentsEncrypted: Int = 0,
    val statementLinesExtracted: Int = 0,
    val fxReconciledCount: Int = 0,
    val parsingFailures: Int = 0,
    val skipReasons: Map<EmailParseSkipReason, Int> = emptyMap(),
    val statementStates: Map<StatementAttachmentState, Int> = emptyMap(),
    val partialResult: Boolean = false,
    val lastError: String? = null,
) {
    fun describeEmpty(): String {
        if (lastError != null) return lastError
        if (emailsScanned == 0 && cachedMessages > 0) return "$cachedMessages emails already checked. No new downloads."
        if (emailsScanned == 0) {
            return when (syncMode) {
                GmailSyncMode.INCREMENTAL -> "No new matching emails since your last Gmail sync."
                else -> "No matching bank or alert emails found in the last $lookbackDays days."
            }
        }
        val parts = mutableListOf<String>()
        if (duplicatesSkipped > 0) parts += "$duplicatesSkipped already in ledger"
        if (statementAttachmentsEncrypted > 0) parts += "$statementAttachmentsEncrypted encrypted PDF(s) need password"
        skipReasons.entries.sortedByDescending { it.value }.forEach { (reason, count) ->
            val label = when (reason) {
                EmailParseSkipReason.NON_FINANCIAL -> "non-financial"
                EmailParseSkipReason.PROMOTIONAL -> "promotional"
                EmailParseSkipReason.STATEMENT_NOTICE -> "statement notices"
                EmailParseSkipReason.FUTURE_REMINDER -> "future reminders"
                EmailParseSkipReason.FAILED_OR_DECLINED -> "failed/declined"
                EmailParseSkipReason.ZERO_AMOUNT -> "zero-amount checks"
                EmailParseSkipReason.NO_AMOUNT -> "no amount found"
                EmailParseSkipReason.AMBIGUOUS_AMOUNT -> "ambiguous amounts"
                EmailParseSkipReason.STATEMENT_ATTACHMENT -> "PDF statements"
                EmailParseSkipReason.UNSUPPORTED_FORMAT -> "unsupported format"
            }
            parts += "$count $label"
        }
        if (parsingFailures > 0) parts += "$parsingFailures parse errors"
        val detail = if (parts.isEmpty()) "no actionable transactions found" else parts.joinToString(", ")
        val suffix = if (partialResult) " (scan limit reached)" else ""
        return "Scanned $emailsScanned email(s): $detail$suffix."
    }

    fun toPrefsJson(): String = JSONObject()
        .put("syncMode", syncMode.name)
        .put("queryMode", queryMode.name)
        .put("lookbackDays", lookbackDays)
        .put("emailsScanned", emailsScanned)
        .put("cachedMessages", cachedMessages)
        .put("financialEmailsIdentified", financialEmailsIdentified)
        .put("transactionsExtracted", transactionsExtracted)
        .put("existingMatches", existingMatches)
        .put("duplicatesSkipped", duplicatesSkipped)
        .put("newTransactionsDiscovered", newTransactionsDiscovered)
        .put("transactionsRequiringReview", transactionsRequiringReview)
        .put("statementAttachmentsFound", statementAttachmentsFound)
        .put("statementAttachmentsEncrypted", statementAttachmentsEncrypted)
        .put("statementLinesExtracted", statementLinesExtracted)
        .put("fxReconciledCount", fxReconciledCount)
        .put("parsingFailures", parsingFailures)
        .put("partialResult", partialResult)
        .put("lastError", lastError ?: JSONObject.NULL)
        .put("skipReasons", JSONObject().apply {
            skipReasons.forEach { (k, v) -> put(k.name, v) }
        })
        .put("statementStates", JSONObject().apply {
            statementStates.forEach { (k, v) -> put(k.name, v) }
        })
        .toString()

    companion object {
        fun fromPrefsJson(raw: String?): GmailImportStats? = runCatching {
            if (raw.isNullOrBlank()) return null
            val o = JSONObject(raw)
            val skipsObj = o.optJSONObject("skipReasons")
            val skips = mutableMapOf<EmailParseSkipReason, Int>()
            skipsObj?.keys()?.forEach { key ->
                runCatching { EmailParseSkipReason.valueOf(key) }.getOrNull()?.let { reason ->
                    skips[reason] = skipsObj.optInt(key, 0)
                }
            }
            val statesObj = o.optJSONObject("statementStates")
            val states = mutableMapOf<StatementAttachmentState, Int>()
            statesObj?.keys()?.forEach { key ->
                runCatching { StatementAttachmentState.valueOf(key) }.getOrNull()?.let { state ->
                    states[state] = statesObj.optInt(key, 0)
                }
            }
            GmailImportStats(
                syncMode = runCatching { GmailSyncMode.valueOf(o.optString("syncMode")) }
                    .getOrDefault(GmailSyncMode.FULL_WINDOW),
                queryMode = runCatching { GmailQueryMode.valueOf(o.optString("queryMode")) }
                    .getOrDefault(GmailQueryMode.BANKS_AND_ALERTS),
                lookbackDays = o.optInt("lookbackDays", DEFAULT_GMAIL_LOOKBACK_DAYS),
                emailsScanned = o.optInt("emailsScanned"),
                cachedMessages = o.optInt("cachedMessages"),
                financialEmailsIdentified = o.optInt("financialEmailsIdentified"),
                transactionsExtracted = o.optInt("transactionsExtracted"),
                existingMatches = o.optInt("existingMatches"),
                duplicatesSkipped = o.optInt("duplicatesSkipped"),
                newTransactionsDiscovered = o.optInt("newTransactionsDiscovered"),
                transactionsRequiringReview = o.optInt("transactionsRequiringReview"),
                statementAttachmentsFound = o.optInt("statementAttachmentsFound"),
                statementAttachmentsEncrypted = o.optInt("statementAttachmentsEncrypted"),
                statementLinesExtracted = o.optInt("statementLinesExtracted"),
                fxReconciledCount = o.optInt("fxReconciledCount"),
                parsingFailures = o.optInt("parsingFailures"),
                skipReasons = skips,
                statementStates = states,
                partialResult = o.optBoolean("partialResult"),
                lastError = if (o.isNull("lastError")) null else o.optString("lastError").ifBlank { null },
            )
        }.getOrNull()
    }
}

internal data class GmailScanProgress(
    val stage: String,
    val processed: Int = 0,
    val total: Int = 0,
    val transactionsFound: Int? = null,
    val skippedDuplicates: Int = 0,
    val downloaded: Int = 0,
)

internal data class GmailCandidate(
    val entry: Entry,
    val receiptSourceId: String,
    val matchStatus: MailMatchStatus,
    val matchReason: String,
    val matchedSmsIds: List<String>,
    val sourceLabel: String,
    val isRefund: Boolean = false,
    val originalCurrency: String? = null,
    val originalMinorUnits: Long? = null,
) {
    val isAmbiguous: Boolean get() = matchStatus == MailMatchStatus.AMBIGUOUS
    val isFxReconciled: Boolean get() = matchStatus == MailMatchStatus.FX_RECONCILED
    val isFxReview: Boolean get() = matchStatus == MailMatchStatus.FX_REVIEW
    val isClearNew: Boolean
        get() = matchStatus == MailMatchStatus.MISSING_FOR_REVIEW && entry.paise > 0L
}

internal enum class StatementAttachmentState {
    NOT_SCANNED,
    PARSED,
    PASSWORD_REQUIRED,
    WRONG_PASSWORD,
    UNSUPPORTED_ENCRYPTION,
    SCANNED_OR_IMAGE_ONLY,
    TOO_LARGE,
    MALFORMED,
    FETCH_FAILED,
}

internal data class GmailStatementItem(
    val attachment: EmailAttachmentRef,
    val emailDateMs: Long,
    val state: StatementAttachmentState,
    val detail: String,
    val issuer: String? = null,
    val cardSuffix: String? = null,
    val totalDuePaise: Long? = null,
    val linesExtracted: Int = 0,
    val fxLineCount: Int = 0,
    val totalRowsExcluded: Int = 0,
)

internal data class GmailScanOutcome(
    val candidates: List<GmailCandidate>,
    val statements: List<GmailStatementItem>,
    val stats: GmailImportStats,
    val nextHistoryId: String?,
)

internal object GmailQueryBuilder {
    // Official Indian & international bank/card/fintech alert & statement domains (keeps broad phrase fallback).
    val BANK_SENDER_DOMAINS = listOf(
        "hdfcbank.net", "hdfcbank.com", "hdfcbank.bank.in",
        "icicibank.com", "icici.bank.in",
        "sbi.co.in", "alerts.sbi.co.in", "sbi.bank.in", "cbssbi.com", "sbicard.com",
        "axis.bank.in", "axisbank.com",
        "kotak.bank.in", "kotakalert.bank.in", "kotak.com",
        "bankofbaroda.co.in", "bankofbaroda.com", "bobfinancial.com", "bobcard.co.in",
        "idfcfirstbank.com", "indusind.com", "federalbank.co.in", "federal.bank.in",
        "rblbank.com", "yesbank.in", "aubank.in",
        "canarabank.com", "unionbankofindia.co.in", "pnbindia.in",
        "hsbc.co.in", "sc.com", "citibank.com",
        "aexp.com", "americanexpress.com",
        "getonecard.app", "fpltechnologies.com", "cred.club",
        "phonepe.com", "paytm.com", "sliceit.com", "jupiter.money", "fi.money", "niyo.in",
    )

    fun buildQuery(
        lookbackDays: Int,
        mode: GmailQueryMode = GmailQueryMode.BANKS_AND_ALERTS,
    ): String {
        val clampedDays = lookbackDays.coerceIn(7, 365)
        val exclusions = "-category:promotions -category:social -category:forums -\"newsletter\" -\"webinar\" -\"one time password\" -\"login alert\""
        return when (mode) {
            GmailQueryMode.BANKS_AND_ALERTS -> {
                val senders = BANK_SENDER_DOMAINS.joinToString(" OR ") { "from:$it" }
                val alerts = listOf(
                    "\"debited\"", "\"credited\"", "\"spent on\"", "\"transaction alert\"",
                    "\"was charged\"", "\"refund processed\"", "\"payment received\"",
                    "\"e-statement\"", "\"monthly statement\"", "\"card statement\"",
                    "\"credit card statement\"", "\"account statement\"",
                    "\"credit card bill\"", "\"USD\"", "\"EUR\"", "\"GBP\"",
                    "(has:attachment filename:pdf (statement OR e-statement OR estatement OR \"credit card\" OR \"account\"))",
                ).joinToString(" OR ")
                "newer_than:${clampedDays}d ($senders OR $alerts) $exclusions"
            }
            GmailQueryMode.INCLUDE_RECEIPTS -> {
                "newer_than:${clampedDays}d {INR Rs ₹ USD EUR GBP AED SGD debited credited spent paid payment purchase refund reversal transfer UPI IMPS NEFT RTGS transaction bill invoice receipt statement order} $exclusions"
            }
        }
    }

    fun isLikelyStatementAttachment(filename: String, issuer: String? = null): Boolean {
        val lower = filename.lowercase(java.util.Locale.ROOT)
        val excluded = listOf(
            "order_id", "order_invoice", "user_charge_invoice", "invoice",
            "ticketnew", "amort", "flexipay", "tnc", "w-8ben", "w8ben",
            "account_opening", "opening_form", "brochure", "flyer", "policy",
            "terms", "receipt", "agreement", "consent", "stamp duty",
            "weekly_statement", "weekly statement", "weekly-statement", "weeklystatement",
            "weekly_summary", "weekly summary", "fortnightly", "daily_statement", "daily statement",
            "application_form", "application form",
            "emi letter", "emi_letter", "welcome_kit", "welcome kit", "welcome_letter", "welcome letter",
            "mitc", "most_important_terms", "schedule_of_charges", "schedule of charges",
            "key_fact", "key fact", "kfs", "noc", "closure",
            "sanction_letter", "sanction letter", "reward_points", "reward points",
            "cas_statement", "consolidated_account_statement", "demat", "holding_statement",
            "holdings_statement", "portfolio", "nsdl", "cdsl", "cams", "kfintech",
            "form16", "form_16", "form26as", "interest_certificate", "provisional_certificate"
        )
        if (excluded.any { lower.contains(it) }) return false
        return lower.contains("statement") || lower.contains("stmt") ||
            lower.contains("estmt") || lower.contains("e-stmt") ||
            lower.contains("cc_") || lower.contains("creditcard") ||
            !issuer.isNullOrBlank()
    }

    fun encodeParam(value: String): String =
        java.net.URLEncoder.encode(value, Charsets.UTF_8.name())
}

internal class HttpGmailTransport(private val accessToken: String) : GmailTransport {
    override fun get(path: String): GmailHttpResponse {
        val conn = URL("https://gmail.googleapis.com/gmail/v1/users/me/$path")
            .openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000
            conn.readTimeout = 25_000
            conn.setRequestProperty("Authorization", "Bearer $accessToken")
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val retryAfter = conn.getHeaderField("Retry-After")?.trim()?.toLongOrNull()
            return GmailHttpResponse(code, body, retryAfter)
        } finally {
            conn.disconnect()
        }
    }
}

internal object GmailSyncState {
    private const val PREF_HISTORY_ID = "history_id"
    private const val PREF_LAST_SYNC_MS = "last_sync_ms"
    private const val PREF_LOOKBACK_DAYS = "lookback_days"
    private const val PREF_QUERY_MODE = "query_mode"
    private const val PREF_LAST_STATS = "last_stats_json"
    private const val PREF_CONNECTED_EMAIL = "connected_email"
    private const val PREF_NEEDS_RECONNECT = "needs_reconnect"

    private fun prefs(context: Context) =
        context.getSharedPreferences(accountScope(context).gmailPrefs, Context.MODE_PRIVATE)

    fun historyId(context: Context): String? = prefs(context).let {
        if (it.getInt("parser", 0) == MAIL_PARSER_VERSION) it.getString(PREF_HISTORY_ID, null)?.ifBlank { null } else null
    }
    fun bindMailbox(context: Context, email: String) {
        if (!email.equals(connectedEmail(context), true)) {
            prefs(context).edit().putString(PREF_CONNECTED_EMAIL, email).remove(PREF_HISTORY_ID).apply()
        }
    }
    fun automatic(context: Context) = prefs(context).getBoolean("automatic", false)
    fun needsReconnect(context: Context): Boolean = prefs(context).getBoolean(PREF_NEEDS_RECONNECT, false)
    fun setNeedsReconnect(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(PREF_NEEDS_RECONNECT, value).apply()
    }
    fun pdfEnabled(context: Context) = prefs(context).getBoolean("autoPdf", false)
    fun enablePdf(context: Context, value: Boolean) = prefs(context).edit().putBoolean("autoPdf", value).apply()
    fun enableAutomatic(context: Context, value: Boolean) {
        val edit = prefs(context).edit().putBoolean("automatic", value)
        if (value) edit.putBoolean(PREF_NEEDS_RECONNECT, false)
        edit.apply()
        LedgerJobs.configureMail(context)
    }
    fun restart(context: Context) = prefs(context).edit().remove(PREF_HISTORY_ID).apply()
    fun lastSyncMs(context: Context): Long = prefs(context).getLong(PREF_LAST_SYNC_MS, 0L)
    fun lookbackDays(context: Context): Int = prefs(context).getInt(PREF_LOOKBACK_DAYS, DEFAULT_GMAIL_LOOKBACK_DAYS)
    fun queryMode(context: Context): GmailQueryMode =
        runCatching { GmailQueryMode.valueOf(prefs(context).getString(PREF_QUERY_MODE, null).orEmpty()) }
            .getOrDefault(GmailQueryMode.BANKS_AND_ALERTS)
    fun lastStats(context: Context): GmailImportStats? = GmailImportStats.fromPrefsJson(prefs(context).getString(PREF_LAST_STATS, null))
    fun connectedEmail(context: Context): String? = prefs(context).getString(PREF_CONNECTED_EMAIL, null)?.takeIf { it.isNotBlank() }

    fun saveScan(context: Context, email: String, historyId: String?, lookbackDays: Int, stats: GmailImportStats) {
        val edit = prefs(context).edit()
            .putString(PREF_CONNECTED_EMAIL, email)
            .putLong(PREF_LAST_SYNC_MS, System.currentTimeMillis())
            .putInt(PREF_LOOKBACK_DAYS, lookbackDays)
            .putString(PREF_QUERY_MODE, stats.queryMode.name)
            .putString(PREF_LAST_STATS, stats.toPrefsJson())
            .putBoolean(PREF_NEEDS_RECONNECT, false)
        edit.putInt("parser", MAIL_PARSER_VERSION)
        if (!historyId.isNullOrBlank()) edit.putString(PREF_HISTORY_ID, historyId)
        else edit.remove(PREF_HISTORY_ID)
        edit.apply()
    }

    fun setLookbackDays(context: Context, days: Int) {
        if (lookbackDays(context) != days)
            prefs(context).edit().putInt(PREF_LOOKBACK_DAYS, days).remove(PREF_HISTORY_ID).apply()
    }

    fun setQueryMode(context: Context, mode: GmailQueryMode) {
        if (queryMode(context) != mode)
            prefs(context).edit().putString(PREF_QUERY_MODE, mode.name).remove(PREF_HISTORY_ID).apply()
    }

    suspend fun clear(context: Context) {
        MailSync.disconnect(context) { prefs(context).edit().clear().apply() }
    }
}

internal fun parseMimePartJson(obj: JSONObject?): MimePart? {
    if (obj == null) return null
    val headersArr = obj.optJSONArray("headers")
    val headers = buildList {
        if (headersArr != null) {
            for (i in 0 until headersArr.length()) {
                val h = headersArr.optJSONObject(i) ?: continue
                add(MimeHeader(h.optString("name"), h.optString("value")))
            }
        }
    }
    val bodyObj = obj.optJSONObject("body")
    val partsArr = obj.optJSONArray("parts")
    val children = buildList {
        if (partsArr != null) {
            for (i in 0 until partsArr.length()) {
                parseMimePartJson(partsArr.optJSONObject(i))?.let(::add)
            }
        }
    }
    return MimePart(
        mimeType = obj.optString("mimeType"),
        filename = obj.optString("filename").ifBlank { null },
        headers = headers,
        bodyData = bodyObj?.optString("data")?.ifBlank { null },
        attachmentId = bodyObj?.optString("attachmentId")?.ifBlank { null },
        size = bodyObj?.optInt("size", 0) ?: 0,
        parts = children,
    )
}

internal fun parseRawEmailJson(msg: JSONObject): RawEmail = RawEmail(
    messageId = msg.getString("id"),
    internalDateMs = msg.optString("internalDate").toLongOrNull() ?: msg.optLong("internalDate", 0L),
    snippet = msg.optString("snippet"),
    root = parseMimePartJson(msg.optJSONObject("payload")),
)

internal fun extractUpiRefsFromReceipts(receipts: List<SmsReceipt>): Map<Long, List<Pair<String, SmsDirection>>> {
    val map = mutableMapOf<Long, MutableList<Pair<String, SmsDirection>>>()
    for (r in receipts) {
        if (!r.sourceId.startsWith("upi:")) continue
        val parts = r.sourceId.split(':')
        if (parts.size != 4) continue
        val ref = parts[1]
        val paise = parts[2].toLongOrNull() ?: continue
        val dir = runCatching { SmsDirection.valueOf(parts[3]) }.getOrNull() ?: continue
        map.getOrPut(paise) { mutableListOf() } += ref to dir
    }
    return map
}

internal fun buildExistingMailTxPool(
    entries: List<Entry>,
    receipts: List<SmsReceipt>,
): List<MailTx> {
    val refsById = mutableMapOf<String, String>()
    for (r in receipts) {
        if (r.sourceId.startsWith("upi:")) {
            val parts = r.sourceId.split(':')
            if (parts.size == 4) {
                val deterministicId = UUID.nameUUIDFromBytes(r.sourceId.toByteArray(Charsets.UTF_8)).toString()
                refsById[deterministicId] = parts[1]
            }
        }
    }
    return entries.map { entry ->
        val txKind = when (entry.kind) {
            "Transfer" -> MailTxKind.TRANSFER
            "Income" -> if (entry.name.startsWith("Refund:", ignoreCase = true)) MailTxKind.REFUND else MailTxKind.CREDIT
            else -> MailTxKind.DEBIT
        }
        MailTx(
            reference = refsById[entry.id],
            date = runCatching { LocalDate.parse(entry.day) }.getOrDefault(LocalDate.now()),
            paise = entry.paise,
            currency = "INR",
            kind = txKind,
            merchant = entry.name,
            sourceId = entry.id,
            sourceType = if (refsById.containsKey(entry.id)) MailSourceType.SMS else MailSourceType.MANUAL,
        )
    }
}

private fun describeNetworkError(io: IOException): String = when (io) {
    is SocketTimeoutException -> "timed out"
    is UnknownHostException -> "offline or DNS lookup failed"
    is SSLException -> "secure connection interrupted"
    is EOFException -> "connection closed early"
    is ConnectException -> "could not connect"
    else -> io.javaClass.simpleName.ifBlank { "network error" }
}

internal suspend fun gmailGetWithRetry(
    transport: GmailTransport,
    path: String,
    allowNotFound: Boolean = false,
    maxRetries: Int = GMAIL_MAX_RETRIES,
    stage: String = "request",
    sleeper: suspend (Long) -> Unit = { delay(it) },
): GmailHttpResponse {
    var attempt = 0
    while (true) {
        currentCoroutineContext().ensureActive()
        val resp = try {
            transport.get(path)
        } catch (io: IOException) {
            if (attempt >= maxRetries) {
                val reason = describeNetworkError(io)
                throw GmailApiException(
                    "Network error during Gmail $stage ($reason). Check your connection and try again.",
                    isNetworkError = true,
                )
            }
            attempt++
            sleeper(backoffDelayMs(attempt, null))
            continue
        }
        when {
            resp.statusCode in 200..299 -> return resp
            allowNotFound && resp.statusCode == 404 -> return resp
            resp.statusCode == 401 -> throw GmailApiException("Gmail access expired. Start another scan to reconnect.", 401)
            resp.statusCode == 403 && !resp.body.contains("rateLimitExceeded", ignoreCase = true) &&
                !resp.body.contains("userRateLimitExceeded", ignoreCase = true) ->
                throw GmailApiException("Gmail permission denied. Confirm read-only access and retry.", 403)
            resp.statusCode == 429 || resp.statusCode == 403 || resp.statusCode in 500..599 -> {
                if (attempt >= maxRetries) {
                    throw GmailApiException(
                        "Gmail is temporarily busy (HTTP ${resp.statusCode}). Try again shortly.",
                        statusCode = resp.statusCode,
                        isNetworkError = true,
                    )
                }
                attempt++
                sleeper(backoffDelayMs(attempt, resp.retryAfterSeconds))
            }
            else -> throw GmailApiException("Gmail returned HTTP ${resp.statusCode}.", resp.statusCode)
        }
    }
}

private fun backoffDelayMs(attempt: Int, retryAfterSeconds: Long?): Long {
    if (retryAfterSeconds != null && retryAfterSeconds > 0) {
        return (retryAfterSeconds.coerceAtMost(10L)) * 1000L
    }
    return (750L shl (attempt - 1)).coerceAtMost(5_000L)
}

internal suspend fun scanGmail(
    transport: GmailTransport,
    expectedEmail: String,
    existingEntries: List<Entry>,
    acceptedReceipts: List<SmsReceipt>,
    heldReviewIds: Set<String>,
    lookbackDays: Int = DEFAULT_GMAIL_LOOKBACK_DAYS,
    queryMode: GmailQueryMode = GmailQueryMode.BANKS_AND_ALERTS,
    startHistoryId: String? = null,
    maxMessages: Int = DEFAULT_GMAIL_MAX_MESSAGES,
    parallelFetchCount: Int = 1,
    autoDownloadStatements: Boolean = false,
    onVerified: suspend () -> Unit = {},
    cachedIds: Set<String> = emptySet(),
    filterHistory: Boolean = false,
    checkpoint: suspend (List<MailRecord>, List<GmailStatementItem>, List<GmailCandidate>) -> Unit = { _, _, _ -> },
    onProgress: (GmailScanProgress) -> Unit = {},
    sleeper: suspend (Long) -> Unit = { delay(it) },
): GmailScanOutcome {
    onProgress(GmailScanProgress("Verifying Gmail account…"))
    val profile = JSONObject(gmailGetWithRetry(transport, "profile", stage = "profile", sleeper = sleeper).body)
    val actualEmail = profile.optString("emailAddress")
    if (!actualEmail.equals(expectedEmail, ignoreCase = true)) {
        throw GmailApiException("Selected Gmail account does not match your Budgify sign-in email.")
    }
    onVerified()
    val latestHistoryId = profile.optString("historyId").ifBlank { null }

    var syncMode = if (!startHistoryId.isNullOrBlank()) GmailSyncMode.INCREMENTAL else GmailSyncMode.FULL_WINDOW
    var partialResult = false
    val messageIds = linkedSetOf<String>()
    val skippedIds = hashSetOf<String>()
    fun include(id: String?): Boolean {
        if (id == null || id in messageIds) return true
        if (id in cachedIds) { skippedIds += id; return true }
        if (messageIds.size >= maxMessages) { partialResult = true; return false }
        messageIds += id
        return true
    }

    suspend fun listFullWindow(stopWhenPageAllCached: Boolean = false) {
        val q = GmailQueryBuilder.encodeParam(GmailQueryBuilder.buildQuery(lookbackDays, queryMode))
        var pageToken: String? = null
        do {
            currentCoroutineContext().ensureActive()
            onProgress(GmailScanProgress("Finding matching emails…"))
            val tokenParam = if (pageToken != null) "&pageToken=${GmailQueryBuilder.encodeParam(pageToken)}" else ""
            val path = "messages?maxResults=$GMAIL_PAGE_SIZE&q=$q&fields=messages(id),nextPageToken$tokenParam"
            val json = JSONObject(gmailGetWithRetry(transport, path, stage = "list", sleeper = sleeper).body)
            val arr = json.optJSONArray("messages")
            var pageSize = 0
            var pageUncached = 0
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val id = arr.optJSONObject(i)?.optString("id")?.ifBlank { null }
                    if (id != null) {
                        pageSize++
                        if (id !in cachedIds) pageUncached++
                    }
                    if (!include(id)) return
                }
            }
            if (stopWhenPageAllCached && pageSize > 0 && pageUncached == 0) return
            pageToken = json.optString("nextPageToken").ifBlank { null }
        } while (pageToken != null)
    }

    if (syncMode == GmailSyncMode.INCREMENTAL && startHistoryId != null) {
        var pageToken: String? = null
        var expired = false
        do {
            currentCoroutineContext().ensureActive()
            onProgress(GmailScanProgress("Checking for new emails…"))
            val tokenParam = if (pageToken != null) "&pageToken=${GmailQueryBuilder.encodeParam(pageToken)}" else ""
            val path = "history?startHistoryId=${GmailQueryBuilder.encodeParam(startHistoryId)}&historyTypes=messageAdded&maxResults=$GMAIL_PAGE_SIZE$tokenParam"
            val resp = gmailGetWithRetry(transport, path, allowNotFound = true, stage = "history", sleeper = sleeper)
            if (resp.statusCode == 404) {
                expired = true
                break
            }
            val json = JSONObject(resp.body)
            val history = json.optJSONArray("history")
            if (history != null) {
                for (i in 0 until history.length()) {
                    val added = history.optJSONObject(i)?.optJSONArray("messagesAdded") ?: continue
                    for (j in 0 until added.length()) {
                        val id = added.optJSONObject(j)?.optJSONObject("message")?.optString("id")?.ifBlank { null }
                        if (!include(id)) break
                    }
                }
            }
            pageToken = json.optString("nextPageToken").ifBlank { null }
        } while (pageToken != null && !partialResult)

        // History contains all additions, including unrelated private mail. Apply the
        // configured Gmail search server-side before requesting any message bodies.
        if (!expired && filterHistory && messageIds.isNotEmpty()) {
            messageIds.clear()
            partialResult = false
            listFullWindow(stopWhenPageAllCached = true)
        }
        if (expired) {
            messageIds.clear()
            partialResult = false
            syncMode = GmailSyncMode.FALLBACK_FULL_AFTER_404
            listFullWindow(stopWhenPageAllCached = false)
        }
    } else {
        listFullWindow(stopWhenPageAllCached = false)
    }

    val existingReceiptIds = acceptedReceipts.mapTo(hashSetOf()) { it.sourceId }
    val existingEntryIds = existingEntries.mapTo(hashSetOf()) { it.id }
    val existingPool = buildExistingMailTxPool(existingEntries, acceptedReceipts).toMutableList()

    var emailsScanned = 0
    var financialIdentified = 0
    var transactionsExtracted = 0
    var existingMatches = 0
    var duplicatesSkipped = 0
    var statementAttachmentsFound = 0
    var statementAttachmentsEncrypted = 0
    var statementLinesExtracted = 0
    var fxReconciledCount = 0
    var parsingFailures = 0
    val skipCounts = mutableMapOf<EmailParseSkipReason, Int>()
    val statementStateCounts = mutableMapOf<StatementAttachmentState, Int>()

    val candidates = mutableListOf<GmailCandidate>()
    val statements = mutableListOf<GmailStatementItem>()
    val seenCandidateIds = hashSetOf<String>()

    fun recordSkip(reason: EmailParseSkipReason) {
        skipCounts[reason] = (skipCounts[reason] ?: 0) + 1
    }

    fun evaluateTx(
        tx: MailTx,
        displayName: String,
        category: String,
        receiptId: String,
        internalDateMs: Long,
        sourceLabel: String,
        isRefund: Boolean,
    ) {
        if (tx.kind == MailTxKind.STATEMENT_TOTAL) return
        val entryKind = when (tx.kind) {
            MailTxKind.DEBIT -> "Expense"
            MailTxKind.CREDIT, MailTxKind.REFUND -> "Income"
            MailTxKind.TRANSFER -> "Transfer"
            MailTxKind.STATEMENT_TOTAL -> return
        }
        val entryId = UUID.nameUUIDFromBytes(receiptId.toByteArray(Charsets.UTF_8)).toString()
        if (receiptId in existingReceiptIds || entryId in existingEntryIds || entryId in seenCandidateIds) {
            existingMatches++
            duplicatesSkipped++
            return
        }
        val decision = MailMatchPlanner.plan(listOf(tx), existingPool).decisions.single()
        when (decision.status) {
            MailMatchStatus.STATEMENT_TOTAL_EXCLUDED -> return
            MailMatchStatus.EXACT_DUPLICATE -> {
                existingMatches++
                duplicatesSkipped++
                return
            }
            MailMatchStatus.FX_RECONCILED -> fxReconciledCount++
            else -> Unit
        }
        val entryCategory = when {
            entryKind == "Expense" -> category.ifBlank { inferExpenseCategory(displayName) }
            else -> entryKind
        }
        val entry = Entry(
            id = entryId,
            name = displayName.ifBlank { "Email transaction" }.take(80),
            paise = tx.paise.coerceAtLeast(0L),
            kind = entryKind,
            category = entryCategory,
            day = tx.date.toString(),
            created = if (internalDateMs > 0L) internalDateMs else System.currentTimeMillis(),
        )
        seenCandidateIds += entryId
        existingPool += tx.copy(sourceId = entryId)
        candidates += GmailCandidate(
            entry = entry,
            receiptSourceId = receiptId,
            matchStatus = decision.status,
            matchReason = decision.reason,
            matchedSmsIds = decision.matchedSmsIds,
            sourceLabel = sourceLabel,
            isRefund = isRefund,
            originalCurrency = tx.originalCurrency ?: tx.currency.takeIf { !it.equals("INR", true) },
            originalMinorUnits = tx.originalMinorUnits ?: tx.paise.takeIf { !tx.currency.equals("INR", true) },
        )
    }

    val idList = messageIds.toList()
    val batchSize = parallelFetchCount.coerceIn(1, 6)
    var processedCount = 0
    var consecutiveNetworkErrors = 0
    var pausedError: String? = null

    suspend fun fetchMessageJson(msgId: String): Pair<String, Result<JSONObject>> {
        val encodedId = GmailQueryBuilder.encodeParam(msgId)
        val result = try {
            val body = gmailGetWithRetry(
                transport = transport,
                path = "messages/$encodedId?format=full&fields=id,internalDate,snippet,payload",
                stage = "message",
                sleeper = sleeper,
            ).body
            Result.success(JSONObject(body))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Throwable) {
            Result.failure(e)
        }
        return msgId to result
    }

    batchLoop@ for (chunk in idList.chunked(batchSize)) {
        currentCoroutineContext().ensureActive()
        onProgress(
            GmailScanProgress(
                stage = "Scanning emails",
                processed = processedCount,
                total = idList.size,
                transactionsFound = transactionsExtracted,
                skippedDuplicates = duplicatesSkipped,
                downloaded = emailsScanned,
            )
        )
        val records = mutableListOf<MailRecord>()
        val candidateStart = candidates.size
        val statementStart = statements.size
        val fetched = if (chunk.size == 1) {
            listOf(fetchMessageJson(chunk.single()))
        } else {
            coroutineScope {
                chunk.map { id -> async(Dispatchers.IO) { fetchMessageJson(id) } }.awaitAll()
            }
        }
        for ((msgId, result) in fetched) {
            currentCoroutineContext().ensureActive()
            processedCount++
            var resultCode = "FAILED"
            try {
                val msgJson = result.getOrThrow()
                consecutiveNetworkErrors = 0
                emailsScanned++
                val rawEmail = parseRawEmailJson(msgJson)
                val extracted = extractEmailTransactions(rawEmail)
                if (extracted.parseError != null) parsingFailures++
                if (extracted.isFinancial || extracted.statementAttachments.isNotEmpty()) {
                    financialIdentified++
                }
                if (extracted.transactions.isEmpty() && extracted.statementAttachments.isEmpty()) {
                    if (extracted.parseError == null) resultCode = "SKIPPED"
                    recordSkip(extracted.skipReason ?: EmailParseSkipReason.NON_FINANCIAL)
                    continue
                }
                transactionsExtracted += extracted.transactions.size
                for ((txIdx, item) in extracted.transactions.withIndex()) {
                    val receiptId = if (!item.tx.reference.isNullOrBlank() && item.tx.currency.equals("INR", true)) {
                        val dir = when (item.tx.kind) {
                            MailTxKind.DEBIT -> SmsDirection.DEBIT
                            MailTxKind.CREDIT, MailTxKind.REFUND -> SmsDirection.CREDIT
                            MailTxKind.TRANSFER -> SmsDirection.TRANSFER
                            MailTxKind.STATEMENT_TOTAL -> continue
                        }
                        "upi:${item.tx.reference}:${item.tx.paise}:$dir"
                    } else {
                        "mail:$msgId:$txIdx"
                    }
                    evaluateTx(
                        tx = item.tx,
                        displayName = item.displayName,
                        category = item.category,
                        receiptId = receiptId,
                        internalDateMs = rawEmail.internalDateMs,
                        sourceLabel = "Email",
                        isRefund = item.isRefund,
                    )
                }
                if (extracted.statementAttachments.isNotEmpty()) {
                    if (extracted.transactions.isEmpty()) recordSkip(EmailParseSkipReason.STATEMENT_ATTACHMENT)
                    for (att in extracted.statementAttachments) {
                        currentCoroutineContext().ensureActive()
                        statementAttachmentsFound++
                        if (!autoDownloadStatements) {
                            val likely = GmailQueryBuilder.isLikelyStatementAttachment(att.filename, att.issuer)
                            val item = GmailStatementItem(
                                attachment = att,
                                emailDateMs = rawEmail.internalDateMs,
                                state = StatementAttachmentState.NOT_SCANNED,
                                detail = if (likely) "Likely statement PDF · tap Scan PDF to extract"
                                else "PDF attached · tap Scan PDF if it’s a statement",
                            )
                            statements += item
                            statementStateCounts[item.state] = (statementStateCounts[item.state] ?: 0) + 1
                            continue
                        }
                        val stmtResult = processStatementAttachment(
                            transport = transport,
                            attachment = att,
                            emailDateMs = rawEmail.internalDateMs,
                            password = null,
                            sleeper = sleeper,
                        )
                        statements += stmtResult.item
                        statementStateCounts[stmtResult.item.state] =
                            (statementStateCounts[stmtResult.item.state] ?: 0) + 1
                        when (stmtResult.item.state) {
                            StatementAttachmentState.PASSWORD_REQUIRED,
                            StatementAttachmentState.WRONG_PASSWORD -> statementAttachmentsEncrypted++
                            StatementAttachmentState.PARSED -> {
                                statementLinesExtracted += stmtResult.lines.size
                                transactionsExtracted += stmtResult.lines.size
                                for ((lineIdx, line) in stmtResult.lines.withIndex()) {
                                    val receiptId = "stmt:${att.messageId}:${att.filename.hashCode()}:$lineIdx:${line.tx.date}:${line.tx.paise}"
                                    evaluateTx(
                                        tx = line.tx,
                                        displayName = line.displayName,
                                        category = line.category,
                                        receiptId = receiptId,
                                        internalDateMs = rawEmail.internalDateMs,
                                        sourceLabel = "PDF Statement",
                                        isRefund = line.isRefund,
                                    )
                                }
                            }
                            StatementAttachmentState.FETCH_FAILED,
                            StatementAttachmentState.MALFORMED -> parsingFailures++
                            else -> Unit
                        }
                    }
                }
                if (extracted.parseError == null) resultCode = "CHECKED"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (api: GmailApiException) {
                if (api.statusCode == 401 || (api.statusCode == 403 && !api.isNetworkError)) {
                    throw api
                }
                parsingFailures++
                recordSkip(EmailParseSkipReason.UNSUPPORTED_FORMAT)
                consecutiveNetworkErrors++
                if (consecutiveNetworkErrors >= GMAIL_MAX_CONSECUTIVE_NETWORK_ERRORS) {
                    partialResult = true
                    pausedError = "Scan paused after $emailsScanned of ${idList.size} emails. " +
                        "${api.message ?: "Check your connection and try again."} Showing items found so far."
                    break
                }
            } catch (_: Exception) {
                parsingFailures++
                recordSkip(EmailParseSkipReason.UNSUPPORTED_FORMAT)
            } finally {
                records += MailRecord(msgId, resultCode)
            }
        }
        // Commit only after the corresponding ledger writes have succeeded.
        checkpoint(records, statements.drop(statementStart), candidates.drop(candidateStart))
        if (pausedError != null) break@batchLoop
    }

    onProgress(GmailScanProgress("Finishing email review…", processedCount, idList.size,
        transactionsExtracted, duplicatesSkipped, emailsScanned))
    val sortedStatements = statements.sortedByDescending {
        GmailQueryBuilder.isLikelyStatementAttachment(it.attachment.filename, it.attachment.issuer)
    }
    val reviewCount = candidates.count { it.isAmbiguous || it.isFxReview || it.isFxReconciled }
    val stats = GmailImportStats(
        syncMode = syncMode,
        queryMode = queryMode,
        lookbackDays = lookbackDays,
        emailsScanned = emailsScanned,
        cachedMessages = skippedIds.size,
        financialEmailsIdentified = financialIdentified,
        transactionsExtracted = transactionsExtracted,
        existingMatches = existingMatches,
        duplicatesSkipped = duplicatesSkipped,
        newTransactionsDiscovered = candidates.count { it.isClearNew },
        transactionsRequiringReview = reviewCount,
        statementAttachmentsFound = statementAttachmentsFound,
        statementAttachmentsEncrypted = statementAttachmentsEncrypted,
        statementLinesExtracted = statementLinesExtracted,
        fxReconciledCount = fxReconciledCount,
        parsingFailures = parsingFailures,
        skipReasons = skipCounts,
        statementStates = statementStateCounts,
        partialResult = partialResult,
        lastError = pausedError,
    )
    return GmailScanOutcome(
        candidates = candidates,
        statements = sortedStatements,
        stats = stats,
        nextHistoryId = if (pausedError != null || partialResult) null else latestHistoryId,
    )
}

internal data class ProcessedStatement(
    val item: GmailStatementItem,
    val lines: List<StatementTxLine>,
    val matchedPassword: String? = null,
    val emailHint: String? = null,
)

internal suspend fun fetchStatementEmailText(
    transport: GmailTransport,
    messageId: String,
    sleeper: suspend (Long) -> Unit = { delay(it) },
): String? {
    return try {
        val path = "messages/${GmailQueryBuilder.encodeParam(messageId)}?format=full&fields=id,snippet,payload"
        val rawJson = JSONObject(gmailGetWithRetry(transport, path, stage = "hint", sleeper = sleeper).body)
        val rawEmail = parseRawEmailJson(rawJson)
        val (plain, html) = extractBodyText(rawEmail.root)
        listOf(plain, html, rawEmail.snippet)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("\n")
            .ifBlank { null }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        null
    }
}

internal suspend fun fetchStatementInstructionHint(
    transport: GmailTransport,
    messageId: String,
    sleeper: suspend (Long) -> Unit = { delay(it) },
): String? = fetchStatementEmailText(transport, messageId, sleeper)?.let(::extractPasswordInstructionHint)

internal suspend fun processStatementAttachment(
    transport: GmailTransport,
    attachment: EmailAttachmentRef,
    emailDateMs: Long,
    password: String?,
    candidatePasswords: List<String> = emptyList(),
    fallbackCandidatesProvider: (suspend () -> Pair<List<String>, String?>)? = null,
    sleeper: suspend (Long) -> Unit = { delay(it) },
): ProcessedStatement {
    if (attachment.sizeBytes > MAX_PDF_BYTES) {
        return ProcessedStatement(
            GmailStatementItem(
                attachment = attachment,
                emailDateMs = emailDateMs,
                state = StatementAttachmentState.TOO_LARGE,
                detail = "PDF exceeds 10 MB safety limit.",
            ),
            emptyList(),
        )
    }
    val rawBytes = try {
        val data = attachment.inlineData ?: run {
            val attId = attachment.attachmentId
            if (attId == null) {
                // Small inline PDFs are never persisted. Retrieve just their parent on demand.
                val path = "messages/${GmailQueryBuilder.encodeParam(attachment.messageId)}?format=full&fields=id,payload"
                val raw = JSONObject(gmailGetWithRetry(transport, path, stage = "attachment", sleeper = sleeper).body)
                return@run findPdfAttachments(attachment.messageId, parseMimePartJson(raw.optJSONObject("payload")))
                    .singleOrNull { it.storageId() == attachment.storageId() }?.inlineData
                    ?: return ProcessedStatement(
                    GmailStatementItem(attachment, emailDateMs, StatementAttachmentState.FETCH_FAILED, "Attachment data missing."),
                    emptyList(),
                )
            }
            val path = "messages/${GmailQueryBuilder.encodeParam(attachment.messageId)}/attachments/${GmailQueryBuilder.encodeParam(attId)}"
            JSONObject(gmailGetWithRetry(transport, path, stage = "attachment", sleeper = sleeper).body).optString("data")
        }
        decodeBase64Url(data)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        return ProcessedStatement(
            GmailStatementItem(attachment, emailDateMs, StatementAttachmentState.FETCH_FAILED, "Could not download PDF attachment."),
            emptyList(),
        )
    }
    val attempts: List<String?> = when {
        password != null -> buildList {
            add(password)
            val trimmed = password.trim()
            if (trimmed.isNotEmpty()) {
                add(trimmed)
                add(trimmed.lowercase())
                add(trimmed.uppercase())
            }
        }.distinct()
        candidatePasswords.isNotEmpty() -> candidatePasswords.distinct()
        else -> listOf(null)
    }
    val tried = mutableSetOf<String?>()
    var matchedPassword: String? = null
    var emailHint: String? = null
    var extracted: PdfExtractResult = PdfExtractResult.PasswordRequired
    for (candidate in attempts) {
        currentCoroutineContext().ensureActive()
        tried += candidate
        val attemptResult = extractPdfText(rawBytes, candidate)
        if (attemptResult is PdfExtractResult.Success) {
            extracted = attemptResult
            matchedPassword = candidate
            break
        }
        extracted = attemptResult
        if (attemptResult !is PdfExtractResult.WrongPassword) break
    }
    if (password == null &&
        (extracted is PdfExtractResult.PasswordRequired || extracted is PdfExtractResult.WrongPassword) &&
        fallbackCandidatesProvider != null
    ) {
        val (extraCandidates, hint) = fallbackCandidatesProvider()
        emailHint = hint
        for (candidate in extraCandidates.distinct()) {
            if (candidate in tried) continue
            currentCoroutineContext().ensureActive()
            tried += candidate
            val attemptResult = extractPdfText(rawBytes, candidate)
            if (attemptResult is PdfExtractResult.Success) {
                extracted = attemptResult
                matchedPassword = candidate
                break
            }
            extracted = attemptResult
            if (attemptResult !is PdfExtractResult.WrongPassword) break
        }
    }
    // If derived candidates were auto-tried and none matched, prompt manually without saying "wrong password".
    val triedAuto = password == null && (candidatePasswords.isNotEmpty() || tried.any { !it.isNullOrEmpty() })
    if (triedAuto && extracted is PdfExtractResult.WrongPassword) {
        extracted = PdfExtractResult.PasswordRequired
    }
    return when (val finalResult = extracted) {
        is PdfExtractResult.Success -> {
            val fallback = if (emailDateMs > 0L) {
                Instant.ofEpochMilli(emailDateMs).atZone(ZoneId.systemDefault()).toLocalDate()
            } else LocalDate.now()
            val parsed = parseStatementText(finalResult.text, fallbackDate = fallback, sourcePrefix = "stmt:${attachment.messageId}")
            val detail = buildString {
                append(parsed.issuer ?: "Statement")
                if (!parsed.cardSuffix.isNullOrBlank()) append(" ••${parsed.cardSuffix}")
                append(" · ${parsed.transactions.size} items")
                if (parsed.totalRowsExcluded > 0) append(" (${parsed.totalRowsExcluded} summary rows excluded)")
            }
            ProcessedStatement(
                GmailStatementItem(
                    attachment = attachment,
                    emailDateMs = emailDateMs,
                    state = StatementAttachmentState.PARSED,
                    detail = detail,
                    issuer = parsed.issuer,
                    cardSuffix = parsed.cardSuffix,
                    totalDuePaise = parsed.totalDuePaise,
                    linesExtracted = parsed.transactions.size,
                    fxLineCount = parsed.fxLineCount,
                    totalRowsExcluded = parsed.totalRowsExcluded,
                ),
                parsed.transactions,
                matchedPassword = matchedPassword,
                emailHint = emailHint,
            )
        }
        PdfExtractResult.PasswordRequired -> ProcessedStatement(
            GmailStatementItem(
                attachment = attachment,
                emailDateMs = emailDateMs,
                state = StatementAttachmentState.PASSWORD_REQUIRED,
                detail = "Password-protected PDF. Unlock on-device to extract transactions.",
            ),
            emptyList(),
            emailHint = emailHint,
        )
        PdfExtractResult.WrongPassword -> ProcessedStatement(
            GmailStatementItem(
                attachment = attachment,
                emailDateMs = emailDateMs,
                state = StatementAttachmentState.WRONG_PASSWORD,
                detail = "Incorrect password. Try again (passwords are never saved).",
            ),
            emptyList(),
            emailHint = emailHint,
        )
        is PdfExtractResult.UnsupportedEncryption -> ProcessedStatement(
            GmailStatementItem(
                attachment = attachment,
                emailDateMs = emailDateMs,
                state = StatementAttachmentState.UNSUPPORTED_ENCRYPTION,
                detail = "Uses PDF encryption V${finalResult.version}/R${finalResult.revision} (not yet supported offline).",
            ),
            emptyList(),
            emailHint = emailHint,
        )
        PdfExtractResult.ScannedOrImageOnly -> ProcessedStatement(
            GmailStatementItem(
                attachment = attachment,
                emailDateMs = emailDateMs,
                state = StatementAttachmentState.SCANNED_OR_IMAGE_ONLY,
                detail = "Image-only/scanned PDF contains no extractable text.",
            ),
            emptyList(),
            emailHint = emailHint,
        )
        PdfExtractResult.TooLarge -> ProcessedStatement(
            GmailStatementItem(
                attachment = attachment,
                emailDateMs = emailDateMs,
                state = StatementAttachmentState.TOO_LARGE,
                detail = "PDF exceeded safe decompression limits.",
            ),
            emptyList(),
            emailHint = emailHint,
        )
        is PdfExtractResult.Malformed -> ProcessedStatement(
            GmailStatementItem(
                attachment = attachment,
                emailDateMs = emailDateMs,
                state = StatementAttachmentState.MALFORMED,
                detail = "Unreadable PDF (${finalResult.reason}).",
            ),
            emptyList(),
            emailHint = emailHint,
        )
    }
}
