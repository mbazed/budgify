package com.mbazed.budgify

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.util.UUID

@Entity(tableName = "entries")
data class Entry(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val paise: Long,
    val kind: String,
    val category: String,
    val day: String = LocalDate.now().toString(),
    val created: Long = System.currentTimeMillis()
)

@Entity(tableName = "pending_changes")
data class PendingChange(
    @PrimaryKey val entryId: String,
    val changeId: String = UUID.randomUUID().toString(),
    val deleted: Boolean
)

@Entity(tableName = "sms_receipts")
data class SmsReceipt(
    @PrimaryKey val sourceId: String,
    val needsReview: Boolean,
    val sender: String,
    val receivedAt: Long,
    val reason: String? = null
)

@Entity(tableName = "cloud_versions")
data class CloudVersion(@PrimaryKey val id: String, val revision: Long)

@Dao
abstract class Ledger {
    @Transaction
    open suspend fun addMailIfAbsent(entry: Entry, receipt: SmsReceipt? = null): Boolean {
        if (receipt != null && claimSms(receipt) == -1L) return false
        if (find(entry.id) != null || version(entry.id) != null || pending().any { it.entryId == entry.id }) return false
        save(entry)
        return true
    }

    @Transaction
    open suspend fun reconcileFxStatementEntry(
        entry: Entry,
        statementReceipt: SmsReceipt,
        matchedSmsReviewIds: List<String>
    ) {
        if (claimSms(statementReceipt) == -1L) return
        if (find(entry.id) == null && version(entry.id) == null && pending().none { it.entryId == entry.id }) {
            save(entry)
        }
        if (matchedSmsReviewIds.isNotEmpty()) {
            for (matchedId in matchedSmsReviewIds) {
                if (matchedId != entry.id) {
                    find(matchedId)?.let { existingEst -> remove(existingEst) }
                }
            }
            dismissSmsReviews(matchedSmsReviewIds)
        }
    }
    @Query("SELECT revision FROM cloud_versions WHERE id = :id")
    abstract suspend fun version(id: String): Long?
    @Upsert abstract suspend fun recordVersion(version: CloudVersion)
    @Transaction
    open suspend fun uploaded(change: PendingChange, revision: Long) {
        recordVersion(CloudVersion(change.entryId, revision))
        acknowledge(change.entryId, change.changeId)
    }
    @Query("SELECT * FROM entries ORDER BY day DESC, created DESC")
    abstract fun observe(): Flow<List<Entry>>
    @Query("SELECT * FROM entries ORDER BY day DESC, created DESC")
    abstract suspend fun allEntries(): List<Entry>
    @Query("SELECT COUNT(*) FROM pending_changes")
    abstract fun pendingCount(): Flow<Int>
    @Query("SELECT * FROM pending_changes ORDER BY entryId")
    abstract suspend fun pending(): List<PendingChange>
    @Query("SELECT * FROM entries WHERE id = :id")
    abstract suspend fun find(id: String): Entry?
    @Query("SELECT * FROM entries WHERE kind = 'Expense' AND category = 'Other'")
    abstract suspend fun uncategorizedExpenses(): List<Entry>
    @Query("DELETE FROM pending_changes WHERE entryId = :id AND changeId = :changeId")
    abstract suspend fun acknowledge(id: String, changeId: String)

    @Transaction
    open suspend fun autoCategorizeOtherExpenses(remembered: CategoryRuleLookup? = null): Int {
        var updated = 0
        val genericBankPlaceholder = Regex("""^[A-Z0-9]{3,10}\s+(?:UPI|debit|credit)$""", RegexOption.IGNORE_CASE)
        for (entry in uncategorizedExpenses()) {
            val isGeneric = genericBankPlaceholder.matches(entry.name.trim())
            val nextName = if (isGeneric) entry.name else cleanMerchantDisplayName(entry.name).ifBlank { entry.name }
            val nextCategory = resolveExpenseCategory(nextName, remembered = remembered)
            if (nextCategory != entry.category || nextName != entry.name) {
                save(entry.copy(name = nextName, category = nextCategory))
                updated++
            }
        }
        return updated
    }

    @Transaction
    open suspend fun recategorizeByMerchantKey(
        merchantKey: String,
        category: String,
        excludeId: String = ""
    ): Int {
        if (category !in expenseCategories) return 0
        var updated = 0
        for (entry in allEntries()) {
            if (entry.id == excludeId || entry.kind != "Expense" || entry.category == category) continue
            if (merchantRuleKey(entry.name) == merchantKey) {
                save(entry.copy(category = category))
                updated++
            }
        }
        return updated
    }

    /**
     * Automatically reconciles:
     * 1) Credit card bill payments & duplicate card-side receipt confirmations -> single Transfer entry.
     * 2) Outgoing OneCard / CRED / CheQ / bank Card Bill / ICICI BIL*INFT*Fxx payments (>= ₹100) -> Transfer.
     * 3) Self-transfers between the owner's own accounts (dynamically learned from exact-name/amount
     *    opposite-direction pairs within ±1 day, zero hardcoded personal names) -> single Transfer entry.
     * 4) Exact-paise full refunds matching a prior same-merchant expense within 0..14 days -> paired Transfer
     *    entries so full refunds don't inflate both Total spent and Total income.
     */
    @Transaction
    open suspend fun reconcileTransfersAndDuplicates(remembered: CategoryRuleLookup? = null): Int {
        val all = allEntries().toMutableList()
        val removedIds = hashSetOf<String>()
        var changed = 0

        fun parseDay(entry: Entry) = runCatching { java.time.LocalDate.parse(entry.day) }.getOrNull()
        fun daysApart(a: Entry, b: Entry): Long {
            val da = parseDay(a) ?: return 999L
            val db = parseDay(b) ?: return 999L
            return kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(da, db))
        }
        fun signedDays(from: Entry, to: Entry): Long {
            val da = parseDay(from) ?: return 999L
            val db = parseDay(to) ?: return 999L
            return java.time.temporal.ChronoUnit.DAYS.between(da, db)
        }
        val genericUpiPlaceholder = Regex("""^[A-Z0-9]{3,10}\s+(?:UPI|debit|credit)$""", RegexOption.IGNORE_CASE)
        val cardConfirmName = Regex("""^(?:SBICRD|ICICIT|AXISBK|BOBONE|HDFCBK|KOTAKB|ONECARD)\s+(?:card\s+payment|UPI)$""", RegexOption.IGNORE_CASE)
        val cardBillOutgoingName = Regex("""^(?:(?:SBI|HDFC|ICICI|Axis|Kotak|BOB|Amex|Credit)\s+Card\s+Bill|CRED|CheQ|OneCard|Card\s+Bill\s+Payment|Flp\d+|Fky\d+|Fkp\d+)$""", RegexOption.IGNORE_CASE)
        val selfExcludedMerchants = Regex("""\b(?:uber|amazon|flipkart|zomato|swiggy|blinkit|bigbasket|ikea|nykaa|pothys|bookmyshow|cinepolis|pvr|railways|irctc|easemytrip|abhibus|google|adobe|apple|refund)\b""", RegexOption.IGNORE_CASE)
        val normalizedToken = { s: String -> s.lowercase().replace(Regex("""[^a-z]"""), "") }

        // Step A: Reclassify obvious outgoing credit card bill payments (>= ₹100) to Transfer
        for (i in all.indices) {
            val e = all[i]
            if (e.id in removedIds) continue
            if (e.kind == "Expense" && e.paise >= 10_000L && cardBillOutgoingName.matches(e.name.trim())) {
                val cleanName = if (Regex("""^(?:Flp|Fky|Fkp)\d+$""", RegexOption.IGNORE_CASE).matches(e.name.trim())) {
                    "Card Bill Payment"
                } else e.name
                val updated = e.copy(name = cleanName, kind = "Transfer", category = "Transfer")
                save(updated)
                all[i] = updated
                changed++
            }
        }

        // Step B: Deduplicate card-side receipt confirmations matching a bank-side bill payment Transfer (same paise, <= 2 days)
        val billTransfers = all.filter { it.id !in removedIds && it.kind == "Transfer" && cardBillOutgoingName.matches(it.name.trim()) }
        for (bankLeg in billTransfers) {
            val dupes = all.filter { other ->
                other.id != bankLeg.id &&
                    other.id !in removedIds &&
                    other.paise == bankLeg.paise &&
                    daysApart(bankLeg, other) <= 2L &&
                    (other.kind == "Transfer" || other.kind == "Income") &&
                    cardConfirmName.matches(other.name.trim()) &&
                    !other.name.contains("balance transfer", ignoreCase = true) &&
                    !other.name.contains("savings transfer", ignoreCase = true)
            }
            for (dupe in dupes) {
                remove(dupe)
                removedIds += dupe.id
                changed++
            }
        }

        // Step C: Dynamically learn owner name tokens from exact-name opposite-direction pairs (same paise, <= 1 day)
        val ownerTokens = mutableSetOf<String>()
        val active = all.filter { it.id !in removedIds }
        for (exp in active.filter { it.kind == "Expense" }) {
            if (genericUpiPlaceholder.matches(exp.name.trim()) || selfExcludedMerchants.containsMatchIn(exp.name)) continue
            val expNorm = normalizedToken(exp.name)
            if (expNorm.length < 6) continue
            for (inc in active.filter { it.kind == "Income" && it.paise == exp.paise && daysApart(exp, it) <= 1L }) {
                if (normalizedToken(inc.name) == expNorm) {
                    ownerTokens += expNorm
                    // Add first+second concatenated token prefix to catch VPA handles like name00@bank
                    val parts = exp.name.trim().lowercase().split(Regex("""\s+""")).filter { it.length >= 4 }
                    if (parts.size >= 2) ownerTokens += (parts[0] + parts[1])
                }
            }
        }

        // Step D: Collapse self-transfers matching learned owner tokens (same paise, <= 1 day)
        if (ownerTokens.isNotEmpty()) {
            fun looksLikeOwner(name: String): Boolean {
                val n = normalizedToken(name)
                return n.length >= 6 && ownerTokens.any { tok -> n == tok || n.startsWith(tok) || tok.startsWith(n) }
            }
            for (i in all.indices) {
                val exp = all[i]
                if (exp.id in removedIds || exp.kind != "Expense") continue
                if (!looksLikeOwner(exp.name)) continue
                val matchInc = all.firstOrNull { inc ->
                    inc.id !in removedIds &&
                        inc.id != exp.id &&
                        inc.kind == "Income" &&
                        inc.paise == exp.paise &&
                        daysApart(exp, inc) <= 1L &&
                        (looksLikeOwner(inc.name) || genericUpiPlaceholder.matches(inc.name.trim()))
                }
                if (matchInc != null) {
                    val updated = exp.copy(name = "Self transfer", kind = "Transfer", category = "Transfer")
                    save(updated)
                    all[i] = updated
                    remove(matchInc)
                    removedIds += matchInc.id
                    changed++
                }
            }
        }

        // Step E: Remove exact cross-channel SMS-vs-Email duplicates (never collapses two same-channel repeat spends)
        val mailEntryIds = acceptedReceipts()
            .filter { it.sourceId.startsWith("mail:") || it.sourceId.startsWith("stmt:") }
            .mapTo(hashSetOf()) { java.util.UUID.nameUUIDFromBytes(it.sourceId.toByteArray(Charsets.UTF_8)).toString() }
        val genericMailSender = Regex("""^(?:Axis(?:\s+Bank(?:\s+Alerts)?)?|HDFC(?:\s+Bank)?|ICICI(?:\s+Bank)?|SBI(?:\s+Card)?|Kotak|Email)$""", RegexOption.IGNORE_CASE)
        if (mailEntryIds.isNotEmpty()) {
            val nonMail = all.filter { it.id !in removedIds && it.id !in mailEntryIds }
            for (mailEntry in all.filter { it.id !in removedIds && it.id in mailEntryIds }) {
                val matchingSms = nonMail.firstOrNull { sms ->
                    sms.id !in removedIds &&
                        sms.paise == mailEntry.paise &&
                        sms.kind == mailEntry.kind &&
                        daysApart(sms, mailEntry) <= 1L &&
                        (
                            genericMailSender.matches(mailEntry.name.trim()) ||
                                genericUpiPlaceholder.matches(sms.name.trim()) ||
                                normalizedToken(sms.name) == normalizedToken(mailEntry.name)
                            )
                } ?: continue
                // Keep the richer merchant name if SMS had a generic placeholder (e.g. "HDFCBK UPI").
                if (genericUpiPlaceholder.matches(matchingSms.name.trim()) &&
                    !genericMailSender.matches(mailEntry.name.trim())
                ) {
                    val enriched = matchingSms.copy(name = mailEntry.name, category = mailEntry.category)
                    save(enriched)
                    val idx = all.indexOfFirst { it.id == matchingSms.id }
                    if (idx >= 0) all[idx] = enriched
                }
                remove(mailEntry)
                removedIds += mailEntry.id
                changed++
            }
        }

        // Step F: Pair exact-paise full refunds with their original same-merchant expense (0..14 days prior)
        // so cancelled purchases don't artificially inflate both Total spent and Total income.
        val refundTag = Regex("""^(?:refund\s*:\s*)|(?:\b(?:refund|reversal)\b)""", RegexOption.IGNORE_CASE)
        fun refundMerchantKey(name: String): String? {
            val stripped = name.replace(refundTag, " ").trim()
            return merchantRuleKey(stripped)
        }
        val pairedRefundExpenseIds = hashSetOf<String>()
        for (i in all.indices) {
            val inc = all[i]
            if (inc.id in removedIds || inc.kind != "Income") continue
            if (!refundTag.containsMatchIn(inc.name)) continue
            val refKey = refundMerchantKey(inc.name) ?: continue
            val matchIdx = all.indices.firstOrNull { j ->
                val exp = all[j]
                exp.id != inc.id &&
                    exp.id !in removedIds &&
                    exp.id !in pairedRefundExpenseIds &&
                    exp.kind == "Expense" &&
                    exp.paise == inc.paise &&
                    signedDays(exp, inc) in 0L..14L &&
                    merchantRuleKey(exp.name) == refKey
            } ?: continue
            val exp = all[matchIdx]
            val expUpdated = exp.copy(kind = "Transfer", category = "Transfer")
            val incUpdated = inc.copy(kind = "Transfer", category = "Transfer")
            save(expUpdated)
            save(incUpdated)
            all[matchIdx] = expUpdated
            all[i] = incUpdated
            pairedRefundExpenseIds += exp.id
            changed += 2
        }

        changed += recategorizeOtherExpenses(remembered)
        return changed
    }

    open suspend fun recategorizeOtherExpenses(remembered: CategoryRuleLookup? = null): Int {
        var updatedCount = 0
        for (entry in allEntries()) {
            if (entry.kind != "Expense" || entry.category != "Other") continue
            val newCategory = resolveExpenseCategory(entry.name, remembered = remembered)
            if (newCategory != "Other") {
                save(entry.copy(category = newCategory))
                updatedCount++
            }
        }
        return updatedCount
    }
    @Query("DELETE FROM entries WHERE id = :id AND NOT EXISTS (SELECT 1 FROM pending_changes WHERE entryId = :id)")
    protected abstract suspend fun removeSynced(id: String)

    @Transaction
    open suspend fun merge(entries: List<Entry>, deleted: List<String>, versions: List<CloudVersion>) {
        val unsynced = pending().mapTo(hashSetOf()) { it.entryId }
        entries.filterNot { it.id in unsynced }.forEach { upsertEntry(it) }
        deleted.forEach { removeSynced(it) }
        versions.filterNot { it.id in unsynced }.forEach { recordVersion(it) }
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun claimSms(receipt: SmsReceipt): Long
    @Query("SELECT * FROM sms_receipts WHERE needsReview = 1 ORDER BY receivedAt DESC")
    abstract fun smsReviews(): Flow<List<SmsReceipt>>
    @Query("SELECT * FROM sms_receipts WHERE needsReview = 0")
    abstract suspend fun acceptedReceipts(): List<SmsReceipt>
    @Query("SELECT * FROM sms_receipts WHERE needsReview = 1")
    abstract suspend fun heldReceipts(): List<SmsReceipt>
    @Query("SELECT * FROM sms_receipts WHERE sourceId = :sourceId LIMIT 1")
    abstract suspend fun findReceipt(sourceId: String): SmsReceipt?
    @Query("SELECT sourceId FROM sms_receipts WHERE needsReview = 1 AND reason IS NULL")
    abstract suspend fun unclassifiedSmsReviews(): List<String>
    @Query("UPDATE sms_receipts SET reason = :reason WHERE sourceId = :sourceId AND needsReview = 1 AND reason IS NULL")
    abstract suspend fun labelSmsReview(sourceId: String, reason: String)
    @Query("UPDATE sms_receipts SET needsReview = 0 WHERE sourceId = :sourceId")
    abstract suspend fun dismissSmsReview(sourceId: String)
    @Query("UPDATE sms_receipts SET needsReview = 0 WHERE sourceId IN (:sourceIds)")
    abstract suspend fun dismissSmsReviews(sourceIds: List<String>)

    @Transaction
    open suspend fun approveSmsReview(sourceId: String, entry: Entry) {
        save(entry)
        dismissSmsReview(sourceId)
    }

    @Query("SELECT * FROM sms_receipts WHERE needsReview = 1 AND sourceId LIKE 'sms:%'")
    abstract suspend fun pendingSmsReviews(): List<SmsReceipt>
    @Query("UPDATE sms_receipts SET reason = :reason WHERE sourceId = :sourceId AND needsReview = 1")
    abstract suspend fun updateSmsReview(sourceId: String, reason: String)
    @Query("SELECT EXISTS(SELECT 1 FROM sms_receipts WHERE sourceId = :sourceId AND needsReview = 1)")
    protected abstract suspend fun isPendingSmsReview(sourceId: String): Boolean

    @Transaction
    open suspend fun resolveSmsReview(sourceId: String, receipt: SmsReceipt, entry: Entry) {
        if (!isPendingSmsReview(sourceId)) return
        importSms(receipt, entry)
        dismissSmsReview(sourceId)
    }

    @Transaction
    open suspend fun importSms(receipt: SmsReceipt, entry: Entry?) {
        if (claimSms(receipt) == -1L || entry == null) return
        if (find(entry.id) == null) save(entry)
    }

    @Upsert protected abstract suspend fun upsertEntry(entry: Entry)
    @Delete protected abstract suspend fun deleteEntry(entry: Entry)
    @Upsert protected abstract suspend fun queue(change: PendingChange)

    @Transaction
    open suspend fun save(entry: Entry) {
        upsertEntry(entry)
        queue(PendingChange(entryId = entry.id, deleted = false))
    }

    @Transaction
    open suspend fun remove(entry: Entry) {
        deleteEntry(entry)
        queue(PendingChange(entryId = entry.id, deleted = true))
    }
}

@Database(entities = [Entry::class, PendingChange::class, SmsReceipt::class, CloudVersion::class], version = 5, exportSchema = false)
abstract class Store : RoomDatabase() {
    abstract fun ledger(): Ledger

    companion object {
        private val stores = mutableMapOf<String, Store>()

        @Synchronized fun open(context: android.content.Context): Store {
            check(!Cloud(context).ledgerLocked)
            val name = accountScope(context).database
            return stores.getOrPut(name) {
                Room.databaseBuilder(context.applicationContext, Store::class.java, name)
                    .addMigrations(ledgerMigration1To2, ledgerMigration2To3, ledgerMigration3To4,
                        object : Migration(4, 5) {
                            override fun migrate(db: SupportSQLiteDatabase) {
                                db.execSQL("CREATE TABLE cloud_versions (id TEXT NOT NULL PRIMARY KEY, revision INTEGER NOT NULL)")
                                db.execSQL("INSERT INTO cloud_versions SELECT id, 1 FROM entries")
                                db.execSQL("INSERT OR IGNORE INTO cloud_versions SELECT entryId, 1 FROM pending_changes")
                            }
                        })
                    .build()
            }
        }
    }
}

private val ledgerMigration2To3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE sms_receipts (sourceId TEXT NOT NULL PRIMARY KEY, needsReview INTEGER NOT NULL, sender TEXT NOT NULL, receivedAt INTEGER NOT NULL)")
    }
}

private val ledgerMigration3To4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE sms_receipts ADD COLUMN reason TEXT")
    }
}

val ledgerMigration1To2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE pending_changes (
                entryId TEXT NOT NULL PRIMARY KEY,
                changeId TEXT NOT NULL,
                deleted INTEGER NOT NULL
            )
        """.trimIndent())
        db.execSQL("""
            INSERT INTO pending_changes (entryId, changeId, deleted)
            SELECT id, id, 0 FROM entries
        """.trimIndent())
    }
}

fun parseAmount(text: String): Long? {
    if (!Regex("""[0-9]{1,10}(\.[0-9]{1,2})?""").matches(text.trim())) return null
    return text.trim().toBigDecimal().movePointRight(2).longValueExact().takeIf { it > 0 }
}

fun money(value: Long): String {
    val digits = kotlin.math.abs(value).toString().padStart(3, '0')
    val rupees = digits.dropLast(2)
    val prefix = rupees.dropLast(3).reversed().chunked(2).joinToString(",").reversed()
    return (if (value < 0) "−₹" else "₹") + (if (prefix.isEmpty()) "" else "$prefix,") +
        rupees.takeLast(3) + (if (digits.endsWith("00")) "" else "." + digits.takeLast(2))
}

fun List<Entry>.total(kind: String) = filter { it.kind == kind }.sumOf { it.paise }
