package com.mbazed.budgify

import android.accounts.Account
import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.TimeUnit

internal data class AutoImportOutcome(
    val outcome: GmailScanOutcome,
    val added: Int,
    val fxApplied: Int,
    val skipped: List<GmailCandidate>,
    val remainingReview: List<GmailCandidate>,
)

internal fun mailAuthorization(email: String?): AuthorizationRequest =
    AuthorizationRequest.builder().apply {
        if (!email.isNullOrBlank()) setAccount(Account(email, "com.google"))
    }.setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/gmail.readonly"))).build()

internal object MailSync {
    private val mutex = Mutex()
    data class BackgroundScan(val owner: AccountScope, val progress: GmailScanProgress, val job: Job)
    private val backgroundScan = kotlinx.coroutines.flow.MutableStateFlow<BackgroundScan?>(null)
    val runningBackgroundScan: kotlinx.coroutines.flow.StateFlow<BackgroundScan?> = backgroundScan

    suspend fun disconnect(context: Context, clear: () -> Unit) {
        val owner = accountScope(context)
        val email = GmailSyncState.connectedEmail(context)
        GmailSyncState.enableAutomatic(context, false)
        mutex.withLock {
            if (owner != accountScope(context)) return
            if (!email.isNullOrBlank()) MailCache.open(context, email).reset()
            if (owner == accountScope(context)) clear()
        }
    }

    // A job never launches UI, saves a token or requests additional scopes.
    suspend fun background(context: Context, ledger: Ledger) = withContext(Dispatchers.IO) {
        if (!GmailSyncState.automatic(context) || !Cloud(context).signedIn) return@withContext
        val email = GmailSyncState.connectedEmail(context) ?: return@withContext
        val auth = Tasks.await(Identity.getAuthorizationClient(context).authorize(mailAuthorization(email)),
            30, TimeUnit.SECONDS)
        if (auth.hasResolution() || auth.accessToken.isNullOrBlank()) {
            if (Cloud(context).signedIn && Store.open(context).ledger() === ledger) {
                GmailSyncState.enableAutomatic(context, false)
                GmailSyncState.setNeedsReconnect(context, true)
            }
            return@withContext
        }
        val owner = accountScope(context)
        val job = currentCoroutineContext().job
        try {
            sync(context, ledger, email, HttpGmailTransport(checkNotNull(auth.accessToken)), background = true) {
                backgroundScan.value = BackgroundScan(owner, it, job)
            }
            Unit
        } finally {
            if (backgroundScan.value?.job === job) backgroundScan.value = null
        }
    }

    suspend fun sync(
        context: Context, ledger: Ledger, email: String, transport: GmailTransport,
        full: Boolean = false, retry: Boolean = false, rebuild: Boolean = false,
        background: Boolean = false, progress: (GmailScanProgress) -> Unit = {}
    ): AutoImportOutcome = mutex.withLock {
        val owner = accountScope(context)
        val days = GmailSyncState.lookbackDays(context)
        val mode = GmailSyncState.queryMode(context)
        fun active() {
            if (!Cloud(context).signedIn || owner != accountScope(context) ||
                Store.open(context).ledger() !== ledger || days != GmailSyncState.lookbackDays(context) ||
                mode != GmailSyncState.queryMode(context) || (background && !GmailSyncState.automatic(context)))
                throw CancellationException("Sync settings changed")
        }
        active()
        val index = MailCache.open(context, email)
        val records = if (rebuild) emptyMap() else index.records().associateBy { it.id }
        val cache = records.values.filter { it.skip(retry) }.mapTo(hashSetOf()) { it.id }
        val complete = records.values.none { it.id !in cache }
        val cursor = if (full || retry || rebuild || !complete ||
            !email.equals(GmailSyncState.connectedEmail(context), true)) null else GmailSyncState.historyId(context)
        var added = 0
        var fx = 0
        val scan = scanGmail(
            transport, email, ledger.allEntries(), ledger.acceptedReceipts(),
            ledger.heldReceipts().mapTo(hashSetOf()) { it.sourceId },
            lookbackDays = days, queryMode = mode, startHistoryId = cursor,
            parallelFetchCount = GMAIL_PARALLEL_FETCH_COUNT, cachedIds = cache,
            filterHistory = true, onProgress = progress,
            onVerified = {
                active()
                if (rebuild) {
                    GmailSyncState.restart(context)
                    index.invalidate()
                }
                GmailSyncState.bindMailbox(context, email)
            },
            checkpoint = { batch, statements, items ->
                active()
                val remembered = CategoryMemory.snapshot(context)
                fun Entry.withRememberedCategory(): Entry =
                    if (kind == "Expense") copy(category = resolveExpenseCategory(name, remembered = remembered)) else this
                val review = mutableListOf<MailReviewRow>()
                for (c in items) {
                    val receipt = SmsReceipt(c.receiptSourceId, false, c.sourceLabel, c.entry.created)
                    val baseEntry = c.entry.withRememberedCategory()
                    when {
                        c.isClearNew -> if (ledger.addMailIfAbsent(baseEntry, receipt)) added++
                        c.isFxReconciled -> { ledger.reconcileFxStatementEntry(baseEntry, receipt, c.matchedSmsIds); fx++ }
                        c.isFxReview && !c.originalCurrency.isNullOrBlank() && (c.originalMinorUnits ?: 0L) > 0L -> {
                            val fxCur = checkNotNull(c.originalCurrency)
                            val fxMinor = checkNotNull(c.originalMinorUnits)
                            val estPaise = FxRates.convertToEstimatedInr(context, baseEntry.day, fxCur, fxMinor)
                            if (estPaise != null) {
                                val label = formatForeignAmount(fxMinor, fxCur)
                                val estEntry = baseEntry.copy(
                                    paise = estPaise,
                                    name = "${baseEntry.name} ($label est.)".take(80),
                                )
                                if (ledger.addMailIfAbsent(estEntry, receipt)) added++
                            } else {
                                review += c.reviewRow()
                            }
                        }
                        else -> review += c.reviewRow()
                    }
                }
                // Receipts make replays idempotent if interrupted between the two databases.
                if (items.any { it.isClearNew || it.isFxReconciled }) LedgerJobs.scheduleSync(context)
                index.checkpoint(batch.map { row ->
                    if (row.result != "FAILED") row else row.copy(attempts = (records[row.id]?.attempts ?: 0) + 1)
                }, statements.map { it.record() }, review)
            }
        )
        active()
        if (added + fx > 0) {
            ledger.reconcileTransfersAndDuplicates(CategoryMemory.snapshot(context))
            LedgerJobs.scheduleSync(context)
        }
        active()
        GmailSyncState.saveScan(context, email, scan.nextHistoryId, days, scan.stats)
        if (GmailSyncState.pdfEnabled(context)) {
            val queue = index.statements().filter {
                (it.state == StatementAttachmentState.NOT_SCANNED.name ||
                    it.state == StatementAttachmentState.FETCH_FAILED.name) &&
                    GmailQueryBuilder.isLikelyStatementAttachment(it.filename, it.issuer)
            }.take(10)
            for ((i, row) in queue.withIndex()) {
                active()
                currentCoroutineContext().ensureActive()
                if (!GmailSyncState.pdfEnabled(context)) break
                progress(GmailScanProgress("Checking statement ${i+1} of ${queue.size}", i, queue.size))
                val result = parse(context, ledger, index, transport, row.item(), null, email)
                added += result.added
                fx += result.fx
            }
            if (queue.isNotEmpty()) {
                val updatedStates = index.statements()
                    .groupingBy { StatementAttachmentState.valueOf(it.state) }
                    .eachCount()
                GmailSyncState.saveScan(
                    context, email, scan.nextHistoryId, days,
                    scan.stats.copy(statementStates = updatedStates)
                )
            }
        }
        // Sweep any previously cached FX_REVIEW items (including older rows without currency column).
        val fxReasonRegex = Regex("""\(([A-Z]{3})\s*!=""")
        var fxConvertedFromCache = 0
        for (row in index.reviews()) {
            if (row.kindOfMatch != MailMatchStatus.FX_REVIEW.name) continue
            active()
            val fxCur = row.currency?.takeIf { it.isNotBlank() }
                ?: fxReasonRegex.find(row.reason)?.groupValues?.get(1)
                ?: continue
            val fxMinor = row.minor ?: row.paise
            if (fxMinor <= 0L) continue
            val estPaise = FxRates.convertToEstimatedInr(context, row.day, fxCur, fxMinor) ?: continue
            val label = formatForeignAmount(fxMinor, fxCur)
            val remembered = CategoryMemory.snapshot(context)
            val estEntry = Entry(
                id = row.id,
                name = "${row.name} ($label est.)".take(80),
                paise = estPaise,
                kind = row.kind,
                category = if (row.kind == "Expense") resolveExpenseCategory(row.name, remembered = remembered) else row.category,
                day = row.day,
                created = row.created,
            )
            if (ledger.addMailIfAbsent(estEntry, SmsReceipt(row.receipt, false, row.source, row.created))) added++
            index.removeReview(row.receipt)
            fxConvertedFromCache++
        }
        if (fxConvertedFromCache > 0) {
            ledger.reconcileTransfersAndDuplicates(CategoryMemory.snapshot(context))
            LedgerJobs.scheduleSync(context)
        }
        val reviews = index.reviews().map { it.candidate() }
        AutoImportOutcome(scan.copy(statements = index.statements().map { it.item() }),
            added, fx, reviews.filter { it.isAmbiguous }, reviews.filterNot { it.isAmbiguous })
    }

    data class PdfResult(
        val item: GmailStatementItem,
        val added: Int,
        val fx: Int,
        val emailHint: String? = null,
        val suggestedPassword: String? = null,
    )

    suspend fun statement(context: Context, ledger: Ledger, email: String, token: String,
                          item: GmailStatementItem, password: String?): PdfResult = mutex.withLock {
        check(Cloud(context).signedIn && Store.open(context).ledger() === ledger)
        val transport = HttpGmailTransport(token)
        val profile = org.json.JSONObject(gmailGetWithRetry(transport, "profile", stage = "profile", sleeper = { delay(it) }).body)
        check(profile.optString("emailAddress").equals(email, true))
        parse(context, ledger, MailCache.open(context, email), transport, item, password, email)
    }

    private suspend fun parse(context: Context, ledger: Ledger, index: MailIndex, transport: GmailTransport,
                              stmt: GmailStatementItem, password: String?, email: String): PdfResult {
        check(Cloud(context).signedIn && Store.open(context).ledger() === ledger)
        val vault = StatementUnlockProfile(context)
        val slot = stmt.attachment.passwordSlot()
        val savedSlotPw = if (password == null) slot?.let { runCatching { vault.read(it) }.getOrNull() } else null
        val hintsProfile = if (password == null) runCatching { vault.readProfile() }.getOrNull() else null
        // Read the statement email body upfront (in memory only) when no slot password is saved yet.
        val emailBody = if (password == null && savedSlotPw == null) {
            fetchStatementEmailText(transport, stmt.attachment.messageId)
        } else null
        val emailHintUpfront = emailBody?.let { extractPasswordInstructionHint(it) }
        var emailDerived: List<String> = if (emailBody != null) {
            derivePasswordsFromEmailHint(emailBody, hintsProfile, stmt.attachment.statementSuffix, email)
        } else emptyList()
        val candidates = if (password == null) {
            (listOfNotNull(savedSlotPw) + emailDerived + deriveStatementPasswords(
                stmt.attachment.issuer,
                hintsProfile,
                stmt.attachment.statementSuffix,
            )).distinct()
        } else emptyList()
        val res = processStatementAttachment(
            transport = transport,
            attachment = stmt.attachment,
            emailDateMs = stmt.emailDateMs,
            password = password,
            candidatePasswords = candidates,
            fallbackCandidatesProvider = if (password == null && emailBody == null) {
                {
                    val body = fetchStatementEmailText(transport, stmt.attachment.messageId)
                    if (body == null) emptyList<String>() to null
                    else {
                        val derived = derivePasswordsFromEmailHint(body, hintsProfile, stmt.attachment.statementSuffix, email)
                        emailDerived = derived
                        derived to extractPasswordInstructionHint(body)
                    }
                }
            } else null,
        )
        currentCoroutineContext().ensureActive()
        check(Cloud(context).signedIn && Store.open(context).ledger() === ledger)
        if (password == null &&
            savedSlotPw == null &&
            slot != null &&
            res.item.state == StatementAttachmentState.PARSED &&
            !res.matchedPassword.isNullOrEmpty()
        ) {
            runCatching { vault.save(slot, res.matchedPassword) }
        }
        var added = 0
        var fx = 0
        val review = mutableListOf<MailReviewRow>()
        if (res.item.state == StatementAttachmentState.PARSED) {
            val pool = buildExistingMailTxPool(ledger.allEntries(), ledger.acceptedReceipts()).toMutableList()
            res.lines.forEachIndexed { idx, line ->
                val receiptId = "stmt:${stmt.attachment.messageId}:${stmt.attachment.filename.hashCode()}:$idx:${line.tx.date}:${line.tx.paise}"
                val entryId = UUID.nameUUIDFromBytes(receiptId.toByteArray(Charsets.UTF_8)).toString()
                if (ledger.findReceipt(receiptId) != null || ledger.find(entryId) != null) return@forEachIndexed
                val decision = MailMatchPlanner.plan(listOf(line.tx), pool).decisions.single()
                if (decision.status == MailMatchStatus.EXACT_DUPLICATE ||
                    decision.status == MailMatchStatus.STATEMENT_TOTAL_EXCLUDED) return@forEachIndexed
                val kind = when (line.tx.kind) {
                    MailTxKind.DEBIT -> "Expense"
                    MailTxKind.CREDIT, MailTxKind.REFUND -> "Income"
                    MailTxKind.TRANSFER -> "Transfer"
                    MailTxKind.STATEMENT_TOTAL -> return@forEachIndexed
                }
                val remembered = CategoryMemory.snapshot(context)
                val resolvedCat = if (kind == "Expense") {
                    remembered.categoryForKey(merchantRuleKey(line.displayName).orEmpty()) ?: line.category
                } else kind
                val entry = Entry(entryId, line.displayName.take(80), line.tx.paise, kind,
                    resolvedCat, line.tx.date.toString(), stmt.emailDateMs)
                val fxCur = line.tx.originalCurrency ?: line.tx.currency.takeIf { !it.equals("INR", true) }
                val fxMinor = line.tx.originalMinorUnits ?: line.tx.paise.takeIf { !line.tx.currency.equals("INR", true) }
                val c = GmailCandidate(entry, receiptId, decision.status, decision.reason, decision.matchedSmsIds,
                    "PDF Statement", line.isRefund, fxCur, fxMinor)
                pool += line.tx.copy(sourceId = entryId)
                val receipt = SmsReceipt(receiptId, false, c.sourceLabel, entry.created)
                when {
                    c.isClearNew -> if (ledger.addMailIfAbsent(entry, receipt)) added++
                    c.isFxReconciled -> { ledger.reconcileFxStatementEntry(entry, receipt, c.matchedSmsIds); fx++ }
                    c.isFxReview && !fxCur.isNullOrBlank() && fxMinor != null && fxMinor > 0L -> {
                        val estPaise = FxRates.convertToEstimatedInr(context, entry.day, fxCur, fxMinor)
                        if (estPaise != null) {
                            val label = formatForeignAmount(fxMinor, fxCur)
                            val inserted = ledger.addMailIfAbsent(
                                entry.copy(paise = estPaise, name = "${entry.name} ($label est.)".take(80)),
                                receipt,
                            )
                            if (inserted) added++
                        } else {
                            review += c.reviewRow()
                        }
                    }
                    else -> review += c.reviewRow()
                }
            }
            if (added + fx > 0) {
                ledger.reconcileTransfersAndDuplicates(CategoryMemory.snapshot(context))
                LedgerJobs.scheduleSync(context)
            }
        }
        index.checkpoint(emptyList(), listOf(res.item.record()), review)
        val suggested = (emailDerived + candidates).firstOrNull()
        return PdfResult(res.item, added, fx, emailHint = res.emailHint ?: emailHintUpfront, suggestedPassword = suggested)
    }
}
