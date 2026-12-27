package com.mbazed.budgify

import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.ContentUris
import android.provider.Telephony
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

internal data class ReviewDetail(
    val review: SmsReceipt,
    val body: String?,
    val draft: Entry
)

internal object SmsImport {
    const val PREF_ENABLED = "enabled"
    const val PREF_EVER_ENABLED = "ever_enabled"
    const val PREF_INITIAL_SCAN_DONE = "initial_scan_done"
    const val PREF_LAST_SMS_ID = "last_sms_id"

    internal val scanMutex = Mutex()
    private val senderPattern = Regex("""(?:[A-Z]{2}-)?[A-Z][A-Z0-9]{4,8}(?:-(?:S|T))?""")
    private val prefix = Regex("""^[A-Z]{2}-""")
    private val suffix = Regex("""-(?:S|T)$""")

    fun allowed(context: Context): Boolean =
        !Cloud(context).ledgerLocked &&
            context.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED &&
            context.getSharedPreferences(accountScope(context).imports, Context.MODE_PRIVATE).getBoolean(PREF_ENABLED, false)

    fun hasCompletedScan(context: Context): Boolean {
        val prefs = context.getSharedPreferences(accountScope(context).imports, Context.MODE_PRIVATE)
        return prefs.getBoolean(PREF_INITIAL_SCAN_DONE, false) || prefs.getLong(PREF_LAST_SMS_ID, -1) >= 0
    }

    fun everEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(accountScope(context).imports, Context.MODE_PRIVATE)
        return prefs.getBoolean(PREF_EVER_ENABLED, false) || hasCompletedScan(context)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val edit = context.getSharedPreferences(accountScope(context).imports, Context.MODE_PRIVATE).edit()
            .putBoolean(PREF_ENABLED, enabled)
        if (enabled) edit.putBoolean(PREF_EVER_ENABLED, true)
        edit.apply()
        if (enabled) LedgerJobs.scheduleImport(context) else LedgerJobs.cancelImport(context)
    }

    suspend fun scan(context: Context, ledger: Ledger) = scanMutex.withLock {
        if (!allowed(context) || Store.open(context).ledger() !== ledger) return@withLock
        labelExistingReviews(context, ledger)
        val prefs = context.getSharedPreferences(accountScope(context).imports, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("upi_merchant_enriched_v2", false)) {
            enrichExistingEntries(context, ledger)
            prefs.edit().putBoolean("upi_merchant_enriched_v2", true).apply()
        }
        val watermark = prefs.getLong("last_sms_id", -1)
        val windowStart = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(90)
        val columns = arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE)
        var newest = watermark
        context.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, columns,
            if (watermark < 0) "${Telephony.Sms.DATE} >= ?" else "${Telephony.Sms._ID} > ?",
            arrayOf((if (watermark < 0) windowStart else watermark).toString()),
            "${Telephony.Sms._ID} ASC")?.use { cursor ->
            while (cursor.moveToNext()) {
                if (!allowed(context) || Store.open(context).ledger() !== ledger) return@withLock
                val id = cursor.getLong(0)
                val address = cursor.getString(1)?.uppercase(Locale.ROOT).orEmpty()
                val sender = address.removePrefixForImport()
                val message = cursor.getString(2).orEmpty()
                val timestamp = cursor.getLong(3)
                if (senderPattern.matches(address)) {
                    val classification = classifyFinancialSms(message)
                    when (val parsed = classification.result) {
                        FinancialSms.Ignore -> Unit
                        FinancialSms.Review -> {
                            val fxConverted = if (classification.reviewReason?.contains("Foreign currency") == true) {
                                tryConvertForeignSms(context, sender, timestamp, message)
                            } else null
                            if (fxConverted != null) {
                                ledger.importSms(fxConverted.first, fxConverted.second)
                            } else {
                                ledger.importSms(SmsReceipt("sms:$id", true, sender, timestamp, classification.reviewReason), null)
                            }
                        }
                        is FinancialSms.Payment -> {
                            val imported = transaction(parsed, sender, timestamp, message, CategoryMemory.snapshot(context))
                            if (imported == null) {
                                ledger.importSms(SmsReceipt("sms:$id", true, sender, timestamp, "No payment reference or clear card purchase"), null)
                            } else {
                                ledger.importSms(imported.first, imported.second)
                            }
                        }
                    }
                }
                newest = maxOf(id, newest)
            }
        } ?: return@withLock
        if (newest > watermark) check(prefs.edit().putLong(PREF_LAST_SMS_ID, newest).commit())
        if (ledger.pendingSmsReviews().any { it.reason?.contains("Foreign currency") == true }) {
            retryForeignReviews(context, ledger)
        }
        ledger.reconcileTransfersAndDuplicates(CategoryMemory.snapshot(context))
        prefs.edit().putBoolean(PREF_INITIAL_SCAN_DONE, true).apply()
    }

    private suspend fun retryForeignReviews(context: Context, ledger: Ledger) {
        for (review in ledger.pendingSmsReviews().filter { it.reason?.contains("Foreign currency") == true }) {
            if (!allowed(context) || Store.open(context).ledger() !== ledger) return
            val id = review.sourceId.removePrefix("sms:").toLongOrNull() ?: continue
            val uri = ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, id)
            val body = context.contentResolver.query(uri, arrayOf(Telephony.Sms.BODY), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: continue
            val converted = tryConvertForeignSms(context, review.sender, review.receivedAt, body) ?: continue
            ledger.resolveSmsReview(review.sourceId, converted.first, converted.second)
        }
    }

    private suspend fun tryConvertForeignSms(
        context: Context,
        sender: String,
        timestamp: Long,
        message: String,
    ): Pair<SmsReceipt, Entry>? {
        val fx = extractForeignSmsPayment(message) ?: return null
        val receivedDay = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
        val txDay = fx.day?.takeIf { !it.isAfter(receivedDay.plusDays(1)) } ?: receivedDay
        val estPaise = FxRates.convertToEstimatedInr(context, txDay.toString(), fx.currency, fx.minorUnits)
            ?: return null
        val baseMerchant = fx.merchant?.let { cleanMerchantDisplayName(it).ifBlank { it } } ?: "$sender FX"
        val label = formatForeignAmount(fx.minorUnits, fx.currency)
        val kind = if (fx.direction == SmsDirection.CREDIT) "Income" else "Expense"
        val name = if (fx.direction == SmsDirection.CREDIT) {
            "$baseMerchant ($label est.)"
        } else {
            "$baseMerchant ($label est.)"
        }.take(80)
        val category = if (kind == "Expense") resolveExpenseCategory(baseMerchant, remembered = CategoryMemory.snapshot(context)) else kind
        val identity = "fx:" + UUID.nameUUIDFromBytes("$sender|$timestamp|${message.trim()}".toByteArray(Charsets.UTF_8))
        return SmsReceipt(identity, false, sender, timestamp) to Entry(
            id = UUID.nameUUIDFromBytes(identity.toByteArray(Charsets.UTF_8)).toString(),
            name = name,
            paise = estPaise,
            kind = kind,
            category = category,
            day = txDay.toString(),
            created = timestamp,
        )
    }

    suspend fun retryReviews(context: Context, ledger: Ledger) = scanMutex.withLock {
        for (review in ledger.pendingSmsReviews()) {
            if (!allowed(context) || Store.open(context).ledger() !== ledger) return@withLock
            val id = review.sourceId.removePrefix("sms:").toLongOrNull() ?: continue
            val uri = ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, id)
            val sample = context.contentResolver.query(
                uri, arrayOf(Telephony.Sms.BODY, Telephony.Sms.ADDRESS, Telephony.Sms.DATE), null, null, null
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val address = cursor.getString(1)?.uppercase(Locale.ROOT).orEmpty()
                if (!senderPattern.matches(address) || address.removePrefixForImport() != review.sender ||
                    cursor.getLong(2) != review.receivedAt) {
                    return@use SmsClassification(FinancialSms.Review, "Sender or date needs review") to ""
                }
                val body = cursor.getString(0).orEmpty()
                classifyFinancialSms(body) to body
            }
            val classification = sample?.first
            val payment = classification?.result as? FinancialSms.Payment
            val imported = if (payment != null) {
                transaction(payment, review.sender, review.receivedAt, sample.second, CategoryMemory.snapshot(context))
            } else if (classification?.reviewReason?.contains("Foreign currency") == true) {
                tryConvertForeignSms(context, review.sender, review.receivedAt, sample.second)
            } else null
            if (imported != null) {
                ledger.resolveSmsReview(review.sourceId, imported.first, imported.second)
            } else if (classification?.result == FinancialSms.Ignore && classification.autoDismiss) {
                // Confirmed bill reminder or non-currency loyalty notice: dismiss without any ledger write.
                ledger.dismissSmsReview(review.sourceId)
            } else {
                val reason = classification?.reviewReason ?: when (classification?.result) {
                    is FinancialSms.Payment -> "No payment reference or clear card purchase"
                    null -> "Original SMS unavailable"
                    else -> "Previously held by import rules"
                }
                ledger.updateSmsReview(review.sourceId, reason)
            }
        }
    }

    suspend fun loadReviewDetail(context: Context, review: SmsReceipt): ReviewDetail =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            val receivedDay = Instant.ofEpochMilli(review.receivedAt).atZone(ZoneId.systemDefault()).toLocalDate()
            val body = if (allowed(context)) {
                review.sourceId.removePrefix("sms:").toLongOrNull()?.let { id ->
                    val uri = ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, id)
                    context.contentResolver.query(uri, arrayOf(Telephony.Sms.BODY), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
                }
            } else null
            val suggestion = suggestReviewDraft(review.sender, receivedDay, body.orEmpty())
            val draft = Entry(
                id = UUID.nameUUIDFromBytes("review:${review.sourceId}".toByteArray(Charsets.UTF_8)).toString(),
                name = suggestion.name,
                paise = suggestion.paise,
                kind = suggestion.kind,
                category = suggestion.category,
                day = suggestion.day.toString(),
                created = review.receivedAt
            )
            ReviewDetail(review = review, body = body, draft = draft)
        }

    suspend fun reviewExamples(context: Context, reviews: List<SmsReceipt>): List<Pair<String, String>> =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            if (!allowed(context)) return@withContext emptyList()
            reviews.groupBy { it.reason }
                .entries
                .sortedByDescending { it.value.size }
                .asSequence()
                .flatMap { (reason, group) ->
                    group.groupBy { it.sender }
                        .entries
                        .sortedByDescending { it.value.size }
                        .take(5)
                        .mapNotNull { (sender, senderGroup) ->
                            val review = senderGroup.first()
                            val id = review.sourceId.removePrefix("sms:").toLongOrNull() ?: return@mapNotNull null
                            val uri = ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, id)
                            context.contentResolver.query(uri, arrayOf(Telephony.Sms.BODY), null, null, null)?.use { cursor ->
                                if (!cursor.moveToFirst()) return@use null
                                val body = cursor.getString(0).orEmpty()
                                if (Regex("""\b(?:otp|one[- ]time password|verification code)\b""",
                                        RegexOption.IGNORE_CASE).containsMatchIn(body)) return@use null
                                val example = body
                                    .replace(Regex("""https?://\S+|www\.\S+""", RegexOption.IGNORE_CASE), "[link]")
                                    .replace(Regex("""[\w.+*-]+@[\w.-]+"""), "[address]")
                                    .replace(Regex("""\d"""), "0")
                                "${reason ?: "Review"} · $sender (${senderGroup.size})" to example
                            }
                        }
                }
                .take(16)
                .toList()
        }

    internal fun transaction(
        payment: FinancialSms.Payment,
        sender: String,
        timestamp: Long,
        message: String,
        remembered: CategoryRuleLookup? = null
    ): Pair<SmsReceipt, Entry>? {
        val receivedDay = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
        val card = payment.cardPurchase
        val reference = payment.reference
        val entryDay = card?.day ?: payment.settledDay
        val hasUpiKeyword = Regex("""\bUPI\b""", RegexOption.IGNORE_CASE).containsMatchIn(message)
        val identity = when {
            reference != null -> "upi:$reference:${payment.paise}:${payment.direction}"
            card != null && (card.day == null || !card.day.isAfter(receivedDay.plusDays(1))) ->
                "card:" + UUID.nameUUIDFromBytes("$sender|$timestamp|${message.trim()}".toByteArray(Charsets.UTF_8))
            card != null -> return null
            payment.isBankInfo && (payment.settledDay == null || !payment.settledDay.isAfter(receivedDay.plusDays(1))) ->
                "bank:" + UUID.nameUUIDFromBytes("$sender|$timestamp|${message.trim()}".toByteArray(Charsets.UTF_8))
            payment.isBankInfo -> return null
            payment.isRefund ->
                "refund:" + UUID.nameUUIDFromBytes("$sender|$timestamp|${message.trim()}".toByteArray(Charsets.UTF_8))
            payment.direction == SmsDirection.TRANSFER ->
                "transfer:" + UUID.nameUUIDFromBytes("$sender|$timestamp|${message.trim()}".toByteArray(Charsets.UTF_8))
            else ->
                "acct:" + UUID.nameUUIDFromBytes("$sender|$timestamp|${message.trim()}".toByteArray(Charsets.UTF_8))
        }
        val kind = when (payment.direction) {
            SmsDirection.DEBIT -> "Expense"
            SmsDirection.CREDIT -> "Income"
            SmsDirection.TRANSFER -> "Transfer"
        }
        val rawName = when {
            payment.isRefund -> payment.merchant?.takeIf { it.isNotBlank() }
                ?.let { "Refund: ${cleanMerchantDisplayName(it).ifBlank { it }}" } ?: "$sender refund"
            payment.direction == SmsDirection.TRANSFER ->
                payment.merchant?.takeIf { it.isNotBlank() }?.let { "$sender $it" } ?: "$sender card payment"
            card != null -> cleanMerchantDisplayName(card.merchant).ifBlank { card.merchant }
            payment.merchant?.isNotBlank() == true ->
                if (payment.isBankInfo) payment.merchant else cleanMerchantDisplayName(payment.merchant).ifBlank { payment.merchant }
            hasUpiKeyword -> "$sender UPI"
            payment.direction == SmsDirection.CREDIT -> "$sender credit"
            else -> "$sender debit"
        }.take(80)
        val expenseCategory = if (kind == "Expense") resolveExpenseCategory(rawName, message, remembered) else kind
        return SmsReceipt(identity, false, sender, timestamp) to Entry(
            id = UUID.nameUUIDFromBytes(identity.toByteArray(Charsets.UTF_8)).toString(),
            name = rawName,
            paise = payment.paise,
            kind = kind,
            category = expenseCategory,
            day = (entryDay ?: receivedDay).toString(),
            created = timestamp
        )
    }

    private suspend fun enrichExistingEntries(context: Context, ledger: Ledger) {
        val windowStart = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(90)
        val columns = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE)
        val genericPlaceholder = Regex("""^[A-Z0-9]{3,10}\s+(?:UPI|debit|credit)$""", RegexOption.IGNORE_CASE)
        val remembered = CategoryMemory.snapshot(context)
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            columns,
            "${Telephony.Sms.DATE} >= ?",
            arrayOf(windowStart.toString()),
            "${Telephony.Sms._ID} ASC"
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                if (!allowed(context)) return
                val address = cursor.getString(0)?.uppercase(Locale.ROOT).orEmpty()
                if (!senderPattern.matches(address)) continue
                val sender = address.removePrefixForImport()
                val body = cursor.getString(1).orEmpty()
                val timestamp = cursor.getLong(2)
                val payment = classifyFinancialSms(body).result as? FinancialSms.Payment ?: continue
                val (_, candidate) = transaction(payment, sender, timestamp, body, remembered) ?: continue
                val existing = ledger.find(candidate.id)
                if (existing == null) {
                    // Recover previously ignored "Sent Rs..." alerts safely
                    val receipt = SmsReceipt("enrich:${candidate.id}", false, sender, timestamp)
                    ledger.importSms(receipt, candidate)
                } else {
                    val upgradedName = if (genericPlaceholder.matches(existing.name.trim())) candidate.name
                    else cleanMerchantDisplayName(existing.name).ifBlank { existing.name }
                    val upgradedKind = if (candidate.kind == "Transfer" && existing.kind != "Transfer") "Transfer" else existing.kind
                    val upgradedCategory = when {
                        upgradedKind == "Transfer" -> "Transfer"
                        existing.kind == "Expense" && existing.category == "Other" -> resolveExpenseCategory(upgradedName, body, remembered)
                        else -> existing.category
                    }
                    if (upgradedName != existing.name || upgradedKind != existing.kind || upgradedCategory != existing.category) {
                        ledger.save(existing.copy(name = upgradedName, kind = upgradedKind, category = upgradedCategory))
                    }
                }
            }
        }
    }

    private suspend fun labelExistingReviews(context: Context, ledger: Ledger) {
        for (sourceId in ledger.unclassifiedSmsReviews()) {
            if (!allowed(context)) return
            val id = sourceId.removePrefix("sms:").toLongOrNull() ?: continue
            val uri = ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, id)
            val reason = context.contentResolver.query(uri, arrayOf(Telephony.Sms.BODY), null, null, null)
                ?.use { cursor ->
                    if (!cursor.moveToFirst()) return@use null
                    val classification = classifyFinancialSms(cursor.getString(0).orEmpty())
                    classification.reviewReason ?: when (classification.result) {
                        is FinancialSms.Payment -> "No payment reference or clear card purchase"
                        else -> "Previously held by import rules"
                    }
                }
            ledger.labelSmsReview(sourceId, reason ?: "Original SMS unavailable")
        }
    }

    private fun String.removePrefixForImport() = replace(prefix, "").replace(suffix, "")
}

class SmsArrival : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Telephony.Sms.Intents.SMS_RECEIVED_ACTION && SmsImport.allowed(context)) {
            LedgerJobs.scheduleImport(context)
        }
    }
}

class LedgerJobs : JobService() {
    private val supervisor = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + supervisor)
    private val running = java.util.concurrent.ConcurrentHashMap<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        // Keep even preferences, Room initialization and scheduler IPC off the main thread.
        val id = params.jobId
        val work = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            var retry = false
            try {
                val cloud = Cloud(this@LedgerJobs)
                if (cloud.ledgerLocked || params.extras.getString("store") != accountScope(this@LedgerJobs).database)
                    return@launch
                val ledger = Store.open(this@LedgerJobs).ledger()
                when (id) {
                    MAIL -> MailSync.background(this@LedgerJobs, ledger)
                    SYNC -> if (cloud.signedIn) cloud.sync(ledger)
                    else -> {
                        if (id == RETRY_REVIEWS) SmsImport.retryReviews(this@LedgerJobs, ledger)
                        else SmsImport.scan(this@LedgerJobs, ledger)
                        if (cloud.signedIn) scheduleSync(this@LedgerJobs)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                retry = id != PERIODIC && id != MAIL
            } finally {
                val current = coroutineContext[Job]
                if (current != null && running.remove(id, current)) jobFinished(params, retry)
            }
        }
        running.put(id, work)?.cancel()
        work.start()
        return true
    }

    override fun onDestroy() {
        running.clear()
        supervisor.cancel()
        super.onDestroy()
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        return true
    }

    companion object {
        private const val MAIL = 4105

        fun configureMail(context: Context) {
            if (Cloud(context).signedIn && GmailSyncState.automatic(context)) {
                schedule(context, MAIL) {
                    setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    setPersisted(true)
                    setPeriodic(TimeUnit.HOURS.toMillis(6))
                }
            } else context.getSystemService(JobScheduler::class.java).cancel(MAIL)
        }

        private const val IMPORT = 4101
        private const val SYNC = 4102
        private const val PERIODIC = 4103
        private const val RETRY_REVIEWS = 4104

        fun scheduleImport(context: Context) {
            if (Cloud(context).ledgerLocked) return
            schedule(context, IMPORT) { setMinimumLatency(2_000) }
            schedule(context, PERIODIC) { setPeriodic(TimeUnit.MINUTES.toMillis(15)); setPersisted(true) }
        }

        fun scheduleReviewRetry(context: Context) {
            if (Cloud(context).ledgerLocked) return
            schedule(context, RETRY_REVIEWS) { setMinimumLatency(0) }
        }

        fun cancelImport(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            scheduler.cancel(IMPORT)
            scheduler.cancel(PERIODIC)
            scheduler.cancel(RETRY_REVIEWS)
        }

        fun cancelCloudAndImport(context: Context) {
            cancelImport(context)
            context.getSystemService(JobScheduler::class.java).cancel(MAIL)
            context.getSystemService(JobScheduler::class.java).cancel(SYNC)
        }

        fun scheduleSync(context: Context) {
            if (Cloud(context).ledgerLocked) return
            schedule(context, SYNC) { setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY); setPersisted(true) }
        }

        private fun schedule(context: Context, id: Int, configure: JobInfo.Builder.() -> Unit) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val name = accountScope(context).database
            if (scheduler.getPendingJob(id)?.extras?.getString("store") == name) return
            val builder = JobInfo.Builder(id, ComponentName(context, LedgerJobs::class.java)).setExtras(android.os.PersistableBundle().apply { putString("store", name) }).apply(configure)
            scheduler.schedule(builder.build())
        }
    }
}
