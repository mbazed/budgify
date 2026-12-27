package com.mbazed.budgify

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val gmailSyncDateFmt = DateTimeFormatter.ofPattern("d MMM, HH:mm")

@Composable
internal fun GmailReview(email: String, onStatementAccess: () -> Unit) {
    val context = LocalContext.current
    val client = remember { Identity.getAuthorizationClient(context) }
    val scope = rememberCoroutineScope()
    val ledger = remember { Store.open(context).ledger() }

    var lookbackDays by remember { mutableIntStateOf(GmailSyncState.lookbackDays(context)) }
    var queryMode by remember { mutableStateOf(GmailSyncState.queryMode(context)) }
    var lastStats by remember { mutableStateOf(GmailSyncState.lastStats(context)) }
    var lastSyncMs by remember { mutableLongStateOf(GmailSyncState.lastSyncMs(context)) }
    var hasHistoryCursor by remember { mutableStateOf(GmailSyncState.historyId(context) != null) }

    val model = rememberMailScan()
    val foreground by model.progress.collectAsState()
    val backgroundScan by MailSync.runningBackgroundScan.collectAsState()
    val background = backgroundScan?.takeIf { it.owner == accountScope(context) }
    var localBusy by remember { mutableStateOf(false) }
    val busy = localBusy || model.running != null || background != null
    val hostView = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(hostView, busy) {
        val prev = hostView.keepScreenOn
        if (busy) hostView.keepScreenOn = true
        onDispose { hostView.keepScreenOn = prev }
    }
    var forceFullScan by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<GmailScanProgress?>(null) }
    var status by remember { mutableStateOf("") }
    var isError by remember { mutableStateOf(false) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var cachedToken by remember { mutableStateOf<String?>(null) }

    var candidates by remember { mutableStateOf<List<GmailCandidate>>(emptyList()) }
    var skippedDuplicates by remember { mutableStateOf<List<GmailCandidate>>(emptyList()) }
    var showSkippedDuplicates by remember { mutableStateOf(false) }
    var showOtherPdfs by remember { mutableStateOf(false) }
    var statements by remember { mutableStateOf<List<GmailStatementItem>>(emptyList()) }
    var unlockTarget by remember { mutableStateOf<GmailStatementItem?>(null) }
    var unlockEmailHint by remember { mutableStateOf<String?>(null) }
    var unlockSuggestedPw by remember { mutableStateOf<String?>(null) }
    val vault = remember { StatementUnlockProfile(context) }
    var pdfPassword by remember { mutableStateOf("") }
    var unlockError by remember { mutableStateOf("") }

    val index = remember(email) { MailCache.open(context, email) }
    val failures by remember(index) { index.failures() }.collectAsState(initial = 0)
    var advanced by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var retry by remember { mutableStateOf(false) }
    var rebuild by remember { mutableStateOf(false) }
    var automatic by remember { mutableStateOf(GmailSyncState.automatic(context)) }
    var needsReconnect by remember { mutableStateOf(GmailSyncState.needsReconnect(context)) }
    var autoPdf by remember { mutableStateOf(GmailSyncState.pdfEnabled(context)) }
    var selectedPdf by remember { mutableStateOf<GmailStatementItem?>(null) }
    suspend fun restore() {
        statements = index.statements().map { it.item() }
        val reviews = index.reviews().map { it.candidate() }
        candidates = reviews.filterNot { it.isAmbiguous }
        skippedDuplicates = reviews.filter { it.isAmbiguous }
    }
    LaunchedEffect(index, busy) {
        if (!busy) {
            restore()
            lastStats = GmailSyncState.lastStats(context)
            lastSyncMs = GmailSyncState.lastSyncMs(context)
            needsReconnect = GmailSyncState.needsReconnect(context)
            automatic = GmailSyncState.automatic(context)
            hasHistoryCursor = GmailSyncState.historyId(context) != null
        }
    }

    fun finishError(message: String) {
        localBusy = false
        progress = null
        isError = true
        status = message
    }

    fun scanPdf(stmt: GmailStatementItem, token: String, password: String? = null, rememberPassword: Boolean = false) {
        localBusy = true
        progress = GmailScanProgress("Reading statement…")
        isError = false
        status = ""
        activeJob = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    MailSync.statement(context, ledger, email, token, stmt, password)
                }
                restore()
                when (result.item.state) {
                    StatementAttachmentState.PARSED -> {
                        val issuer = stmt.attachment.passwordSlot()
                        val saveFailed = if (rememberPassword && issuer != null && password != null)
                            withContext(Dispatchers.IO) { runCatching { vault.save(issuer, password) }.isFailure }
                            else false
                        unlockTarget = null
                        isError = false
                        status = "Added ${result.added} · FX reconciled ${result.fx}" +
                            if (saveFailed) " · Password could not be saved." else ""
                    }
                    StatementAttachmentState.WRONG_PASSWORD, StatementAttachmentState.PASSWORD_REQUIRED -> {
                        pdfPassword = ""
                        unlockEmailHint = result.emailHint
                        unlockSuggestedPw = result.suggestedPassword
                        unlockError = if (result.item.state == StatementAttachmentState.WRONG_PASSWORD)
                            "That password didn’t work. Check the original email." else ""
                        unlockTarget = result.item
                    }
                    else -> { unlockTarget = null; finishError(result.item.detail) }
                }
            } catch (cancel: CancellationException) {
                status = "Statement scan stopped."
                throw cancel
            } catch (_: Exception) {
                cachedToken = null
                unlockTarget = null
                finishError("Could not open the statement. Try again to reconnect.")
            } finally {
                localBusy = false
                activeJob = null
                progress = null
            }
        }
    }

    fun runScan(token: String?, fullRescan: Boolean) {
        if (token.isNullOrBlank()) return finishError("Gmail authorization was cancelled or unavailable.")
        cachedToken = token
        selectedPdf?.let {
            selectedPdf = null
            scanPdf(it, token)
            return
        }
        localBusy = false
        progress = null
        showSkippedDuplicates = false
        model.start(context.applicationContext, ledger, email, token, fullRescan, retry, rebuild)
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (!localBusy) {
            finishError("Gmail access changed while you were away. Try again.")
            return@rememberLauncherForActivityResult
        }
        runCatching { client.getAuthorizationResultFromIntent(res.data).accessToken }
            .onSuccess { runScan(it, forceFullScan) }
            .onFailure { finishError("Gmail access was not granted.") }
    }

    fun startAuthorization(fullRescan: Boolean = false, failedOnly: Boolean = false,
                           reparse: Boolean = false, pdf: GmailStatementItem? = null) {
        if (localBusy || model.running != null || MailSync.runningBackgroundScan.value != null) return
        selectedPdf = pdf
        retry = failedOnly
        rebuild = reparse
        forceFullScan = fullRescan
        localBusy = true
        isError = false
        status = ""
        progress = GmailScanProgress("Checking Gmail permission…")
        fun handleAuthResult(result: com.google.android.gms.auth.api.identity.AuthorizationResult) {
            if (!scope.coroutineContext.isActive) return
            if (result.hasResolution()) {
                val intent = result.pendingIntent ?: return finishError("Gmail consent prompt unavailable.")
                consent.launch(IntentSenderRequest.Builder(intent).build())
            } else {
                runScan(result.accessToken, fullRescan)
            }
        }
        fun handleAuthFailure(err: Exception) {
            if (!scope.coroutineContext.isActive) return
            val message = if (err is com.google.android.gms.common.api.ApiException) {
                when (err.statusCode) {
                    7 -> "Network error contacting Google Play services. Check your connection."
                    16 -> "Gmail authorization was cancelled."
                    else -> "Add your Google account in Android Settings → Passwords & accounts, then try again (code ${err.statusCode})."
                }
            } else {
                "Add your Google account in Android Settings → Passwords & accounts, then try again."
            }
            finishError(message)
        }
        client.authorize(mailAuthorization(email)).addOnSuccessListener(::handleAuthResult)
            .addOnFailureListener {
                if (!scope.coroutineContext.isActive) return@addOnFailureListener
                client.authorize(mailAuthorization(null)).addOnSuccessListener(::handleAuthResult)
                    .addOnFailureListener(::handleAuthFailure)
            }
    }

    val palette = LocalBudgifyPalette.current
    val scheme = MaterialTheme.colorScheme
    val currentProgress = progress ?: foreground ?: background?.progress
    val shownStatus = status.ifBlank { model.status.takeIf { model.finishedAt >= lastSyncMs }.orEmpty() }
    val failed = if (status.isBlank()) model.error && shownStatus.isNotBlank() else isError
    val connected = GmailSyncState.connectedEmail(context)?.equals(email, true) == true
    var confirmDisconnect by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        GlassPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FeatureBadge("mail", scheme.secondary, size = 42.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Gmail", style = MaterialTheme.typography.titleLarge)
                        StatusPill(when {
                            needsReconnect -> "Reconnect required"
                            connected -> "Connected"
                            else -> "Read-only access required"
                        }, active = connected || needsReconnect,
                            activeColor = if (needsReconnect) palette.warning else palette.income)
                    }
                }
                Text("Budgify checks emails on this device and skips duplicates. Imported transactions sync to your account.",
                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                if (currentProgress == null && !busy) {
                    when {
                        failed -> Text(shownStatus, color = scheme.error)
                        needsReconnect -> Text("Allow Gmail access again to resume checks.", color = palette.warning)
                        !hasHistoryCursor && lastSyncMs > 0L -> Text("Check this period once. Previously reviewed emails are skipped.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    LiquidActionPill({ startAuthorization() }, modifier = Modifier.fillMaxWidth()) {
                        Text(when {
                            needsReconnect -> "Reconnect Gmail"
                            failed -> "Try scanning again"
                            lastStats?.partialResult == true -> "Continue scan"
                            hasHistoryCursor -> "Scan new emails"
                            lastSyncMs > 0L -> "Update index"
                            else -> "Scan Gmail"
                        })
                    }
                }
            }
        }
        if (currentProgress != null) {
            val job = activeJob ?: model.running ?: background?.job
            MailScanProgress(currentProgress, job?.let { { it.cancel() } })
        } else if (!failed && shownStatus.isNotBlank()) {
            Text(shownStatus, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
        }
        SettingsGroup("Import preferences") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Import history", style = MaterialTheme.typography.titleSmall)
                GlassSegmentedBar(listOf(30, 90, 180).map { it to "$it days" }, lookbackDays,
                    onSelect = {
                        GmailSyncState.setLookbackDays(context, it)
                        lookbackDays = it
                        hasHistoryCursor = GmailSyncState.historyId(context) != null
                    }, enabled = !busy)
                Text("Email sources", style = MaterialTheme.typography.titleSmall)
                GlassSegmentedBar(listOf(
                    GmailQueryMode.BANKS_AND_ALERTS to "Bank alerts",
                    GmailQueryMode.INCLUDE_RECEIPTS to "Include receipts"
                ), queryMode, onSelect = {
                    GmailSyncState.setQueryMode(context, it)
                    queryMode = it
                    hasHistoryCursor = GmailSyncState.historyId(context) != null
                }, enabled = !busy)
            }
            SettingsRow("Scan PDF statements", "Up to 10 likely statements per scan",
                checked = autoPdf, enabled = !busy, divider = true) {
                autoPdf = !autoPdf
                GmailSyncState.enablePdf(context, autoPdf)
            }
            SettingsRow("Statement access", enabled = !busy, divider = true, onClick = onStatementAccess)
            if (lastSyncMs > 0L) {
                SettingsRow("Background sync", "About every 6 hours when online",
                    checked = automatic, enabled = !busy && !needsReconnect, divider = true) {
                    automatic = !automatic
                    GmailSyncState.enableAutomatic(context, automatic)
                }
            }
            SettingsRow("Advanced settings", divider = true, enabled = !busy,
                trailing = { Text(if (advanced) "Hide" else "Show", color = scheme.primary) }) {
                advanced = !advanced
            }
            AnimatedVisibility(advanced) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("Check the entire period for missed messages. Reprocessing also downloads previously reviewed emails.",
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    TextButton({ startAuthorization(true) }, enabled = !busy) { Text("Check last $lookbackDays days") }
                    TextButton({ startAuthorization(true, reparse = true) }, enabled = !busy) { Text("Reprocess $lookbackDays days") }
                }
            }
        }
        if (failures > 0) TextButton({ startAuthorization(true, failedOnly = true) }, enabled = !busy) {
            Text("Retry failed emails ($failures)")
        }
        if (!busy) lastStats?.let { stats ->
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val time = Instant.ofEpochMilli(lastSyncMs).atZone(ZoneId.systemDefault()).format(gmailSyncDateFmt)
                    Text(if (stats.partialResult) "Partial scan · $time" else "Last scan · $time", style = MaterialTheme.typography.titleSmall)
                    Text("${emailCount(stats.emailsScanned)} reviewed · ${stats.cachedMessages} already checked", style = MaterialTheme.typography.bodyMedium)
                    Text("${transactionCount(stats.transactionsExtracted)} found · ${stats.duplicatesSkipped} duplicates skipped",
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    if (advanced) GmailStatsGrid(stats)
                }
            }
        }

        // Statement PDF attachments list (only likely statements shown upfront; invoices/forms collapsed)
        if (statements.isNotEmpty()) {
            val likelyStatements = statements.filter {
                GmailQueryBuilder.isLikelyStatementAttachment(it.attachment.filename, it.attachment.issuer) ||
                    it.state == StatementAttachmentState.PARSED ||
                    it.state == StatementAttachmentState.PASSWORD_REQUIRED ||
                    it.state == StatementAttachmentState.WRONG_PASSWORD ||
                    it.state == StatementAttachmentState.MALFORMED ||
                    it.state == StatementAttachmentState.FETCH_FAILED
            }
            val otherPdfs = statements - likelyStatements.toSet()
            val visibleStatements = if (showOtherPdfs) likelyStatements + otherPdfs else likelyStatements
            Text(
                if (likelyStatements.isNotEmpty()) "Statement PDFs (${likelyStatements.size})" else "PDF Attachments (${statements.size})",
                style = MaterialTheme.typography.titleSmall,
                color = palette.textPrimary
            )
            val done = likelyStatements.count { it.state == StatementAttachmentState.PARSED }
            val locked = likelyStatements.count { it.state == StatementAttachmentState.PASSWORD_REQUIRED || it.state == StatementAttachmentState.WRONG_PASSWORD }
            Text("$done processed · $locked locked · ${likelyStatements.count { it.state == StatementAttachmentState.NOT_SCANNED }} pending",
                style = MaterialTheme.typography.bodySmall)
            var shown by remember { mutableIntStateOf(8) }
            visibleStatements.take(shown).forEach { stmt ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.glassSubtleFill,
                    border = BorderStroke(0.7.dp, palette.divider),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FeatureBadge("pdf", palette.warning, size = 34.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stmt.attachment.filename, style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                            Text(stmt.detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                        if (stmt.state in listOf(StatementAttachmentState.NOT_SCANNED,
                            StatementAttachmentState.PASSWORD_REQUIRED, StatementAttachmentState.WRONG_PASSWORD,
                            StatementAttachmentState.MALFORMED, StatementAttachmentState.FETCH_FAILED)) {
                            TextButton(enabled = !busy, onClick = {
                                val token = cachedToken
                                if (token == null) startAuthorization(pdf = stmt) else scanPdf(stmt, token)
                            }) {
                                Text(when (stmt.state) {
                                    StatementAttachmentState.NOT_SCANNED -> "Scan PDF"
                                    StatementAttachmentState.FETCH_FAILED, StatementAttachmentState.MALFORMED -> "Retry"
                                    else -> "Unlock"
                                })
                            }
                        }
                    }
                }
            }
            if (visibleStatements.size > shown) TextButton({ shown += 12 }) { Text("Show more statements") }
            if (otherPdfs.isNotEmpty()) {
                TextButton(
                    onClick = { showOtherPdfs = !showOtherPdfs },
                    enabled = !busy
                ) {
                    Text(
                        if (showOtherPdfs) "Hide other PDFs"
                        else "Show other PDFs (${otherPdfs.size})",
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        }

        // Needs attention list (only truly unresolved items such as FX without billed INR)
        if (candidates.isNotEmpty()) {
            val clearCount = candidates.count { it.isClearNew }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Needs attention (${candidates.size})",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.textPrimary
                )
                if (clearCount > 1) {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            localBusy = true
                            scope.launch {
                                runCatching {
                                    check(Store.open(context).ledger() === ledger)
                                    val toAdd = candidates.filter { it.isClearNew }
                                    var added = 0
                                    for (c in toAdd) {
                                        val inserted = ledger.addMailIfAbsent(
                                            c.entry,
                                            SmsReceipt(c.receiptSourceId, false, c.sourceLabel, c.entry.created)
                                        )
                                        if (inserted) added++
                                        index.removeReview(c.receiptSourceId)
                                    }
                                    LedgerJobs.scheduleSync(context)
                                    candidates = candidates.filterNot { it.isClearNew }
                                    isError = false
                                    status = "Added ${transactionCount(added)}. ${candidates.size} remaining for review."
                                }.onFailure { finishError("Could not save selected entries.") }
                                localBusy = false
                            }
                        }
                    ) { Text("Add $clearCount new") }
                }
            }
            candidates.forEach { c ->
                val e = c.entry
                val badgeColor = when {
                    c.isFxReconciled -> palette.income
                    c.isAmbiguous || c.isFxReview -> palette.warning
                    c.isRefund -> palette.income
                    e.kind == "Transfer" -> palette.transfer
                    else -> scheme.primary
                }
                val badgeText = when {
                    c.isFxReconciled -> "FX billed INR"
                    c.isFxReview -> "FX review"
                    c.isAmbiguous -> "Check duplicate"
                    c.isRefund -> "Refund"
                    e.kind == "Transfer" -> "Transfer"
                    else -> "New"
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.glassSubtleFill,
                    border = BorderStroke(0.7.dp, badgeColor.copy(alpha = 0.34f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(e.name, style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                                Text(
                                    "${e.day} · ${e.category} · ${c.sourceLabel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                            Text(
                                if (e.paise > 0L) money(e.paise) else (c.originalCurrency ?: "FX"),
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                color = palette.textPrimary
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(badgeText, active = true, activeColor = badgeColor)
                            Spacer(Modifier.weight(1f))
                            TextButton(
                                onClick = { scope.launch { index.removeReview(c.receiptSourceId); candidates = candidates - c } },
                                enabled = !busy
                            ) { Text("Skip") }
                            if (!c.isFxReview) {
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        localBusy = true
                                        scope.launch {
                                            runCatching {
                                                check(Store.open(context).ledger() === ledger)
                                                val receipt = SmsReceipt(c.receiptSourceId, false, c.sourceLabel, e.created)
                                                val result = if (c.isFxReconciled) {
                                                    ledger.reconcileFxStatementEntry(e, receipt, c.matchedSmsIds)
                                                    "Currency adjustment processed."
                                                } else if (ledger.addMailIfAbsent(e, receipt)) {
                                                    "Added to ledger."
                                                } else {
                                                    "Already processed."
                                                }
                                                LedgerJobs.scheduleSync(context)
                                                index.removeReview(c.receiptSourceId)
                                                candidates = candidates - c
                                                isError = false
                                                status = "$result ${candidates.size} remaining."
                                            }.onFailure { finishError("Could not save this entry.") }
                                            localBusy = false
                                        }
                                    }
                                ) {
                                    Text(when {
                                        c.isFxReconciled -> "Apply INR"
                                        c.isAmbiguous -> "Add anyway"
                                        else -> "Add"
                                    })
                                }
                            }
                        }
                        if (c.isAmbiguous || c.isFxReview || c.isFxReconciled) {
                            Text(c.matchReason, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        if (skippedDuplicates.isNotEmpty()) {
            TextButton(
                onClick = { showSkippedDuplicates = !showSkippedDuplicates },
                enabled = !busy
            ) {
                Text(
                    if (showSkippedDuplicates) "Hide possible duplicates"
                    else "Show possible duplicates (${skippedDuplicates.size})",
                    color = scheme.onSurfaceVariant
                )
            }
            AnimatedVisibility(showSkippedDuplicates) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    skippedDuplicates.forEach { c ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.glassSubtleFill,
                            border = BorderStroke(0.6.dp, palette.divider),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(c.entry.name, style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                                    Text("${c.entry.day} · ${c.matchReason}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                                }
                                Text(money(c.entry.paise), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        if (lastSyncMs > 0L || hasHistoryCursor || GmailSyncState.connectedEmail(context) != null) {
            TextButton({ confirmDisconnect = true }, enabled = !busy) {
                Text("Disconnect Gmail", color = scheme.error)
            }
        }
    }

    if (confirmDisconnect) LiquidGlassDialog(
        onDismissRequest = { confirmDisconnect = false },
        title = "Disconnect Gmail?",
        content = {
            Text("This clears the local email index and stops background checks. Imported transactions stay in your ledger. Revoke Gmail access in your Google Account settings.")
        },
        actions = {
            TextButton({ confirmDisconnect = false }) { Text("Cancel") }
            TextButton(enabled = !busy, onClick = {
                confirmDisconnect = false
                localBusy = true
                scope.launch {
                    try {
                        GmailSyncState.clear(context)
                        automatic = false
                        autoPdf = false
                        lookbackDays = GmailSyncState.lookbackDays(context)
                        queryMode = GmailSyncState.queryMode(context)
                        lastStats = null
                        lastSyncMs = 0L
                        hasHistoryCursor = false
                        candidates = emptyList()
                        skippedDuplicates = emptyList()
                        showSkippedDuplicates = false
                        showOtherPdfs = false
                        statements = emptyList()
                        cachedToken = null
                        isError = false
                        model.status = ""
                        status = "Gmail disconnected."
                    } catch (_: Exception) {
                        finishError("Could not clear local Gmail data.")
                    } finally {
                        localBusy = false
                    }
                }
            }) { Text("Disconnect", color = scheme.error) }
        }
    )

    unlockTarget?.let { stmt ->
        val issuer = stmt.attachment.issuer
        var saveLocally by remember(stmt) { mutableStateOf(false) }
        var emailHint by remember(stmt) { mutableStateOf(unlockEmailHint) }
        var openHint by remember(stmt) { mutableStateOf("") }
        LaunchedEffect(stmt, cachedToken) {
            if (emailHint != null) return@LaunchedEffect
            val token = cachedToken ?: return@LaunchedEffect
            emailHint = withContext(Dispatchers.IO) {
                fetchStatementInstructionHint(HttpGmailTransport(token), stmt.attachment.messageId)
            }
        }
        LiquidGlassDialog(
            onDismissRequest = { if (!busy) { pdfPassword = ""; unlockTarget = null } },
            title = "Unlock PDF statement",
            icon = { FeatureBadge("pdf", palette.warning) },
            content = {
                Text(
                    listOfNotNull(issuer, stmt.attachment.filename).joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.textPrimary
                )
                Text(
                    if (stmt.attachment.instructions) "See the original email for password instructions. Your password stays on this device."
                    else "Enter the PDF password supplied by your bank. It stays on this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                emailHint?.let { hintText ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.glassSubtleFill,
                        border = BorderStroke(0.8.dp, palette.divider),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Email hint (in memory only)", style = MaterialTheme.typography.labelSmall, color = palette.warning)
                            Text(hintText, style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
                        }
                    }
                }
                var showPassword by remember(stmt.attachment.storageId()) { mutableStateOf(false) }
                InsetField(
                    value = pdfPassword,
                    onValueChange = { pdfPassword = it; unlockError = "" },
                    label = "Statement password",
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { showPassword = !showPassword }) {
                            Text(if (showPassword) "Hide" else "Show")
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                )
                unlockSuggestedPw?.let { suggested ->
                    TextButton(
                        enabled = !busy,
                        onClick = { pdfPassword = suggested; unlockError = "" },
                    ) { Text("Use suggested format") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({
                        val searchTerm = stmt.attachment.filename.ifBlank { issuer ?: "statement" }
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Statement", searchTerm))
                        val gmailIntent = context.packageManager.getLaunchIntentForPackage("com.google.android.gm")
                        if (gmailIntent != null) {
                            runCatching { context.startActivity(gmailIntent) }
                                .onSuccess { openHint = "Opened Gmail · filename copied for search" }
                                .onFailure { unlockError = "Could not open Gmail app." }
                        } else {
                            val url = android.net.Uri.Builder().scheme("https").authority("mail.google.com")
                                .path("/mail/u/0/").fragment("all/" + stmt.attachment.messageId).build()
                            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, url)) }
                                .onFailure { unlockError = "Open the original statement email in Gmail." }
                        }
                    }) { Text("Open in Gmail") }
                    TextButton({
                        val url = android.net.Uri.Builder().scheme("https").authority("mail.google.com")
                            .path("/mail/u/0/").fragment("all/" + stmt.attachment.messageId).build()
                        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, url)) }
                            .onFailure { unlockError = "Could not open browser." }
                    }) { Text("Browser") }
                }
                if (openHint.isNotBlank()) {
                    Text(openHint, style = MaterialTheme.typography.bodySmall, color = palette.income)
                }
                if (issuer != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(saveLocally, { saveLocally = it }, enabled = !busy)
                    val label = stmt.attachment.statementSuffix?.let { "$issuer ••$it" } ?: issuer
                    Text("Remember for $label on this device", style = MaterialTheme.typography.bodyMedium)
                }
                if (activeJob != null) {
                    Text("Reading statement…", style = MaterialTheme.typography.bodyMedium)
                    MailProgressTrack(null)
                }
                if (unlockError.isNotBlank()) {
                    Text(unlockError, style = MaterialTheme.typography.bodySmall, color = scheme.error)
                }
            },
            actions = {
                TextButton({
                    activeJob?.cancel()
                    pdfPassword = ""
                    unlockTarget = null
                }) { Text(if (activeJob == null) "Cancel" else "Cancel scan") }
                if (activeJob == null) LiquidActionPill(
                    enabled = !busy && pdfPassword.isNotEmpty() && cachedToken != null,
                    onClick = {
                        val token = cachedToken ?: return@LiquidActionPill
                        val pw = pdfPassword
                        pdfPassword = ""
                        scanPdf(stmt, token, pw, saveLocally)
                    }
                ) { Text("Unlock") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GmailStatsGrid(stats: GmailImportStats) {
    val palette = LocalBudgifyPalette.current
    val scheme = MaterialTheme.colorScheme
    val items = buildList {
        add("Financial" to stats.financialEmailsIdentified)
        add("Matched" to stats.existingMatches)
        add("New matches" to stats.newTransactionsDiscovered)
        add("Flagged" to stats.transactionsRequiringReview)
        if (stats.statementAttachmentsFound > 0) add("PDFs" to stats.statementAttachmentsFound)
        if (stats.fxReconciledCount > 0) add("FX fixed" to stats.fxReconciledCount)
        if (stats.parsingFailures > 0) add("Errors" to stats.parsingFailures)
        stats.statementStates.forEach { (state, count) ->
            if (count > 0 && state != StatementAttachmentState.NOT_SCANNED) {
                val label = when (state) {
                    StatementAttachmentState.PARSED -> "PDF parsed"
                    StatementAttachmentState.PASSWORD_REQUIRED,
                    StatementAttachmentState.WRONG_PASSWORD -> "PDF locked"
                    StatementAttachmentState.UNSUPPORTED_ENCRYPTION -> "Unsupported encryption"
                    StatementAttachmentState.SCANNED_OR_IMAGE_ONLY -> "PDF scanned"
                    StatementAttachmentState.TOO_LARGE -> "PDF large"
                    StatementAttachmentState.MALFORMED -> "PDF invalid"
                    StatementAttachmentState.FETCH_FAILED -> "PDF fetch err"
                    StatementAttachmentState.NOT_SCANNED -> "PDF queued"
                }
                add(label to count)
            }
        }
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items.forEach { (label, count) ->
            Row(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.glassSubtleFill)
                    .border(0.6.dp, palette.divider, RoundedCornerShape(10.dp))
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(count.toString(), style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"), color = palette.textPrimary)
                Text(label, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}

private fun emailCount(count: Int) = if (count == 1) "1 email" else "$count emails"

private fun transactionCount(count: Int) =
    if (count == 1) "1 transaction" else "$count transactions"

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MailScanProgress(scan: GmailScanProgress, cancel: (() -> Unit)?) {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(cancel != null) { requester.bringIntoView() }
    GlassPanel(Modifier.fillMaxWidth().bringIntoViewRequester(requester)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val fraction = scan.total.takeIf { it > 0 }?.let { scan.processed.toFloat() / it }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(scan.stage, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (fraction != null) Text("${(fraction * 100).toInt()}%",
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
            }
            MailProgressTrack(fraction)
            if (scan.transactionsFound != null && scan.total > 0) {
                val summary = if (scan.processed == scan.downloaded) {
                    "${scan.processed} of ${emailCount(scan.total)} reviewed"
                } else {
                    "${scan.processed} of ${emailCount(scan.total)} checked · ${scan.processed - scan.downloaded} unavailable"
                }
                Text(summary, style = MaterialTheme.typography.bodyMedium)
                Text("${transactionCount(scan.transactionsFound)} found · ${scan.skippedDuplicates} duplicates skipped",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            if (cancel != null) GlassSecondaryPill(cancel, Modifier.fillMaxWidth()) { Text("Cancel scan") }
        }
    }
}
