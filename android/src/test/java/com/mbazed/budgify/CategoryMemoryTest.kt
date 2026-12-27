package com.mbazed.budgify

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CategoryMemoryTest {

    @Test
    fun merchantRuleKeyNormalizesNamesAndSkipsUnsafePlaceholders() {
        assertEquals("swiggy instamart", merchantRuleKey("SWIGGY INSTAMART - PD"))
        assertEquals("zomato", merchantRuleKey("Eternal Limited"))
        assertEquals("acme studio", merchantRuleKey("Acme Studio ($12.00 est.)"))
        assertEquals("blue tokai", merchantRuleKey("BLUE TOKAI COFFEE ROASTERS"))

        // Generic placeholders, refunds, and ultra-short strings must never become rules
        assertNull(merchantRuleKey(""))
        assertNull(merchantRuleKey("  "))
        assertNull(merchantRuleKey("AB"))
        assertNull(merchantRuleKey("HDFCBK UPI"))
        assertNull(merchantRuleKey("ICICIT debit"))
        assertNull(merchantRuleKey("AXISBK credit"))
        assertNull(merchantRuleKey("SBICRD card payment"))
        assertNull(merchantRuleKey("Axis Bank"))
        assertNull(merchantRuleKey("Self transfer"))
        assertNull(merchantRuleKey("Card Bill Payment"))
        assertNull(merchantRuleKey("Refund: Swiggy"))
    }

    @Test
    fun rememberedRuleOverridesBuiltInHeuristics() {
        val memory = CategoryRuleLookup { key ->
            when (key) {
                "amazon" -> "Bills"
                "neighborhood corner" -> "Food"
                else -> null
            }
        }
        // Overrides built-in Shopping -> Bills
        assertEquals("Bills", resolveExpenseCategory("Amazon Pay India", remembered = memory))
        // Categorizes previously "Other" merchant
        assertEquals("Food", resolveExpenseCategory("Neighborhood Corner", remembered = memory))
        // Falls back to built-in heuristics when no rule exists
        assertEquals("Travel", resolveExpenseCategory("Rapido Auto", remembered = memory))
        assertEquals("Other", resolveExpenseCategory("Unknown Local Vendor", remembered = memory))
    }

    @Test
    fun recategorizeByMerchantKeyUpdatesOnlyMatchingExpensesAndQueuesSync() = runBlocking {
        val ledger = FakeLedger(
            Entry(id = "e1", name = "Local Roasters", paise = 25000, kind = "Expense", category = "Food", day = "2026-12-20"),
            Entry(id = "e2", name = "LOCAL ROASTERS - PD", paise = 30000, kind = "Expense", category = "Other", day = "2026-12-18"),
            Entry(id = "e3", name = "Local Roasters ($4.00 est.)", paise = 34000, kind = "Expense", category = "Shopping", day = "2026-12-15"),
            Entry(id = "e4", name = "Local Roasters", paise = 50000, kind = "Income", category = "Income", day = "2026-12-14"),
            Entry(id = "e5", name = "Other Merchant", paise = 15000, kind = "Expense", category = "Other", day = "2026-12-12")
        )
        val key = requireNotNull(merchantRuleKey("Local Roasters"))
        val updated = ledger.recategorizeByMerchantKey(key, "Food", excludeId = "e1")
        assertEquals(2, updated)
        assertEquals("Food", ledger.find("e2")?.category)
        assertEquals("Food", ledger.find("e3")?.category)
        assertEquals("Income", ledger.find("e4")?.category)
        assertEquals("Other", ledger.find("e5")?.category)
        assertEquals(setOf("e2", "e3"), ledger.pending().map { it.entryId }.toSet())
    }

    @Test
    fun autoCategorizeOtherExpensesUsesRememberedRules() = runBlocking {
        val ledger = FakeLedger(
            Entry(id = "u1", name = "Corner Tiffins", paise = 12000, kind = "Expense", category = "Other", day = "2026-12-21"),
            Entry(id = "u2", name = "Custom Studio", paise = 99000, kind = "Expense", category = "Other", day = "2026-12-21"),
            Entry(id = "u3", name = "HDFCBK UPI", paise = 50000, kind = "Expense", category = "Other", day = "2026-12-21")
        )
        val memory = CategoryRuleLookup { key -> if (key == "custom studio") "Bills" else null }
        val updated = ledger.autoCategorizeOtherExpenses(memory)
        assertEquals(2, updated)
        assertEquals("Food", ledger.find("u1")?.category)
        assertEquals("Bills", ledger.find("u2")?.category)
        assertEquals("Other", ledger.find("u3")?.category)
    }

    @Test
    fun reconcilePairsFullSameMerchantRefundsAndPreservesPartialRefunds() = runBlocking {
        val ledger = FakeLedger(
            // Exact-paise full refund 2 days later -> both become Transfer
            Entry(id = "exp1", name = "Swiggy", paise = 48500, kind = "Expense", category = "Food", day = "2026-12-10"),
            Entry(id = "ref1", name = "Refund: Swiggy", paise = 48500, kind = "Income", category = "Income", day = "2026-12-12"),
            // Partial refund -> neither is touched
            Entry(id = "exp2", name = "Amazon", paise = 150000, kind = "Expense", category = "Shopping", day = "2026-12-10"),
            Entry(id = "ref2", name = "Refund: Amazon", paise = 25000, kind = "Income", category = "Income", day = "2026-12-12"),
            // Different merchant same amount -> not paired
            Entry(id = "exp3", name = "Zomato", paise = 60000, kind = "Expense", category = "Food", day = "2026-12-10"),
            Entry(id = "ref3", name = "Refund: Blinkit", paise = 60000, kind = "Income", category = "Income", day = "2026-12-11"),
            // CheQ credit card repayment -> Transfer
            Entry(id = "cc1", name = "CheQ", paise = 2500000, kind = "Expense", category = "Bills", day = "2026-12-15")
        )
        val changed = ledger.reconcileTransfersAndDuplicates()
        assertEquals(3, changed) // exp1 + ref1 + cc1
        assertEquals("Transfer", ledger.find("exp1")?.kind)
        assertEquals("Transfer", ledger.find("ref1")?.kind)
        assertEquals("Expense", ledger.find("exp2")?.kind)
        assertEquals("Income", ledger.find("ref2")?.kind)
        assertEquals("Expense", ledger.find("exp3")?.kind)
        assertEquals("Income", ledger.find("ref3")?.kind)
        assertEquals("Transfer", ledger.find("cc1")?.kind)
    }

    private class FakeLedger(vararg initial: Entry) : Ledger() {
        private val entries = linkedMapOf<String, Entry>().apply {
            initial.forEach { put(it.id, it) }
        }
        private val changes = linkedMapOf<String, PendingChange>()
        private val receipts = linkedMapOf<String, SmsReceipt>()
        private val versions = linkedMapOf<String, Long>()

        override suspend fun version(id: String): Long? = versions[id]
        override suspend fun recordVersion(version: CloudVersion) { versions[version.id] = version.revision }
        override fun observe(): Flow<List<Entry>> = flowOf(entries.values.toList())
        override suspend fun allEntries(): List<Entry> = entries.values.toList()
        override fun pendingCount(): Flow<Int> = flowOf(changes.size)
        override suspend fun pending(): List<PendingChange> = changes.values.toList()
        override suspend fun find(id: String): Entry? = entries[id]
        override suspend fun uncategorizedExpenses(): List<Entry> =
            entries.values.filter { it.kind == "Expense" && it.category == "Other" }
        override suspend fun acknowledge(id: String, changeId: String) {
            if (changes[id]?.changeId == changeId) changes.remove(id)
        }
        override suspend fun removeSynced(id: String) {
            if (id !in changes) entries.remove(id)
        }
        override suspend fun claimSms(receipt: SmsReceipt): Long =
            if (receipts.containsKey(receipt.sourceId)) -1L else { receipts[receipt.sourceId] = receipt; 1L }
        override fun smsReviews(): Flow<List<SmsReceipt>> = flowOf(receipts.values.filter { it.needsReview })
        override suspend fun acceptedReceipts(): List<SmsReceipt> = receipts.values.filterNot { it.needsReview }
        override suspend fun heldReceipts(): List<SmsReceipt> = receipts.values.filter { it.needsReview }
        override suspend fun findReceipt(sourceId: String): SmsReceipt? = receipts[sourceId]
        override suspend fun unclassifiedSmsReviews(): List<String> = emptyList()
        override suspend fun labelSmsReview(sourceId: String, reason: String) = Unit
        override suspend fun dismissSmsReview(sourceId: String) {
            receipts[sourceId]?.let { receipts[sourceId] = it.copy(needsReview = false) }
        }
        override suspend fun dismissSmsReviews(sourceIds: List<String>) {
            sourceIds.forEach { dismissSmsReview(it) }
        }
        override suspend fun pendingSmsReviews(): List<SmsReceipt> = receipts.values.filter { it.needsReview }
        override suspend fun updateSmsReview(sourceId: String, reason: String) = Unit
        override suspend fun isPendingSmsReview(sourceId: String): Boolean = receipts[sourceId]?.needsReview == true
        override suspend fun upsertEntry(entry: Entry) { entries[entry.id] = entry }
        override suspend fun deleteEntry(entry: Entry) { entries.remove(entry.id) }
        override suspend fun queue(change: PendingChange) { changes[change.entryId] = change }
    }
}
