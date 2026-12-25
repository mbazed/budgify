package com.mbazed.budgify

import android.accounts.Account
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private val gmailSyncDateFmt = DateTimeFormatter.ofPattern("d MMM, HH:mm")

@Composable
internal fun GmailReview(email: String) {
    val context = LocalContext.current
    val client = remember { Identity.getAuthorizationClient(context) }
    val scope = rememberCoroutineScope()
    val ledger = remember { Store.open(context).ledger() }

    var lookbackDays by remember { mutableIntStateOf(GmailSyncState.lookbackDays(context)) }
    var queryMode by remember { mutableStateOf(GmailSyncState.queryMode(context)) }
    var lastStats by remember { mutableStateOf(GmailSyncState.lastStats(context)) }
    var lastSyncMs by remember { mutableLongStateOf(GmailSyncState.lastSyncMs(context)) }
    var hasHistoryCursor by remember { mutableStateOf(GmailSyncState.historyId(context) != null) }

    var busy by remember { mutableStateOf(false) }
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
    var statements by remember { mutableStateOf<List<GmailStatementItem>>(emptyList()) }
    var unlockTarget by remember { mutableStateOf<GmailStatementItem?>(null) }
    var pdfPassword by remember { mutableStateOf("") }
    var unlockError by remember { mutableStateOf("") }

    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }

    fun finishError(message: String) {
        busy = false
        progress = null
        isError = true
        status = message
    }

    fun runScan(token: String?, fullRescan: Boolean) {
        if (token.isNullOrBlank()) return finishError("Gmail authorization was cancelled or unavailable.")
        cachedToken = token
        busy = true
        isError = false
        progress = GmailScanProgress("Starting Gmail scan…")
        status = ""
        val job = scope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    check(Store.open(context).ledger() === ledger)
                    val existing = ledger.allEntries()
                    val accepted = ledger.acceptedReceipts()
                    val heldIds = ledger.heldReceipts().mapTo(hashSetOf()) { it.sourceId }
                    scanGmail(
                        transport = HttpGmailTransport(token),
                        expectedEmail = email,
                        existingEntries = existing,
                        acceptedReceipts = accepted,
                        heldReviewIds = heldIds,
                        lookbackDays = lookbackDays,
                        queryMode = queryMode,
                        startHistoryId = if (fullRescan) null else GmailSyncState.historyId(context),
                        parallelFetchCount = GMAIL_PARALLEL_FETCH_COUNT,
                        autoDownloadStatements = false,
                        onProgress = { p -> mainHandler.post { progress = p } },
                    )
                }
                GmailSyncState.saveScan(context, email, outcome.nextHistoryId, lookbackDays, outcome.stats)
                lastStats = outcome.stats
                lastSyncMs = GmailSyncState.lastSyncMs(context)
                hasHistoryCursor = !outcome.nextHistoryId.isNullOrBlank() || GmailSyncState.historyId(context) != null
                candidates = outcome.candidates
                statements = outcome.statements
                when {
                    outcome.stats.lastError != null -> {
                        isError = true
                        status = outcome.stats.lastError
                    }
                    outcome.candidates.isEmpty() -> {
                        isError = false
                        status = outcome.stats.describeEmpty()
                    }
                    else -> {
                        isError = false
                        status = "Found ${outcome.candidates.size} candidate(s) to review. Nothing is added until you approve."
                    }
                }
            } catch (cancel: CancellationException) {
                isError = false
                status = "Gmail scan cancelled."
                throw cancel
            } catch (err: GmailApiException) {
                finishError(err.message ?: "Gmail request failed.")
            } catch (_: Exception) {
                finishError("Could not complete Gmail check. Try again.")
            } finally {
                busy = false
                progress = null
                activeJob = null
            }
        }
        activeJob = job
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        runCatching { client.getAuthorizationResultFromIntent(res.data).accessToken }
            .onSuccess { runScan(it, forceFullScan) }
            .onFailure { finishError("Gmail access was not granted.") }
    }

    fun startAuthorization(fullRescan: Boolean) {
        forceFullScan = fullRescan
        busy = true
        isError = false
        status = ""
        progress = GmailScanProgress("Checking Gmail permission…")
        val request = AuthorizationRequest.builder()
            .setAccount(Account(email, "com.google"))
            .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/gmail.readonly")))
            .build()
        client.authorize(request).addOnSuccessListener { result ->
            if (!scope.coroutineContext.isActive) return@addOnSuccessListener
            if (result.hasResolution()) {
                val intent = result.pendingIntent ?: return@addOnSuccessListener finishError("Gmail consent prompt unavailable.")
                consent.launch(IntentSenderRequest.Builder(intent).build())
            } else {
                runScan(result.accessToken, fullRescan)
            }
        }.addOnFailureListener {
            finishError("Gmail authorization unavailable on this device.")
        }
    }

    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FeatureBadge("mail", scheme.secondary, size = 38.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Optional Gmail import", style = MaterialTheme.typography.titleMedium, color = Color.White)
                StatusPill(
                    label = when {
                        busy -> "Scanning"
                        lastSyncMs > 0L -> "Synced ${Instant.ofEpochMilli(lastSyncMs).atZone(ZoneId.systemDefault()).format(gmailSyncDateFmt)}"
                        else -> "Read-only · Local"
                    },
                    active = lastSyncMs > 0L && !busy,
                    activeColor = Color(0xFF4BE3B0)
                )
            }
        }
        Text(
            "Reads full payment emails and PDF statements locally on this phone using read-only access. " +
                "Raw emails and PDF passwords are never saved or uploaded. Only transactions you approve sync.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )

        // Lookback window selector pills
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("Window:", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            listOf(30, 90, 180).forEach { days ->
                val selected = lookbackDays == days
                Surface(
                    onClick = {
                        lookbackDays = days
                        GmailSyncState.setLookbackDays(context, days)
                    },
                    enabled = !busy,
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) Color.White else Color.White.copy(alpha = 0.06f),
                    border = BorderStroke(0.8.dp, if (selected) Color.White else Color.White.copy(alpha = 0.14f)),
                ) {
                    Text(
                        "${days}d",
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        color = if (selected) Color(0xFF0A0A12) else Color.White,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        // Source filter selector pills (Banks & alerts reduces noise vs broad receipts)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("Source:", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            listOf(
                GmailQueryMode.BANKS_AND_ALERTS to "Banks & alerts",
                GmailQueryMode.INCLUDE_RECEIPTS to "All receipts",
            ).forEach { (mode, label) ->
                val selected = queryMode == mode
                Surface(
                    onClick = {
                        queryMode = mode
                        GmailSyncState.setQueryMode(context, mode)
                    },
                    enabled = !busy,
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) Color.White else Color.White.copy(alpha = 0.06f),
                    border = BorderStroke(0.8.dp, if (selected) Color.White else Color.White.copy(alpha = 0.14f)),
                ) {
                    Text(
                        label,
                        Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        color = if (selected) Color(0xFF0A0A12) else Color.White,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        // Primary actions
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { startAuthorization(fullRescan = false) },
                enabled = !busy,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
            ) {
                Text(if (hasHistoryCursor) "Sync new" else "Check Gmail")
            }
            if (hasHistoryCursor && !busy) {
                OutlinedButton(
                    onClick = { startAuthorization(fullRescan = true) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Full ${lookbackDays}d")
                }
            }
            if (busy && activeJob != null) {
                OutlinedButton(
                    onClick = { activeJob?.cancel() },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        }

        AnimatedVisibility(busy && progress != null) {
            progress?.let { p ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(p.stage, style = MaterialTheme.typography.labelMedium, color = Color.White)
                    if (p.total > 0) {
                        LinearProgressIndicator(
                            progress = { (p.processed.toFloat() / p.total.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
        }

        if (status.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isError) scheme.errorContainer.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.06f),
                border = BorderStroke(0.8.dp, if (isError) scheme.error.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.14f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    status,
                    Modifier.padding(10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isError) scheme.onErrorContainer else Color.White
                )
            }
        }

        // Privacy-safe diagnostics counts
        lastStats?.let { stats ->
            GmailStatsGrid(stats)
        }

        // Statement PDF attachments list
        if (statements.isNotEmpty()) {
            Text("PDF Statements (${statements.size})", style = MaterialTheme.typography.titleSmall, color = Color.White)
            statements.forEach { stmt ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White.copy(alpha = 0.05f),
                    border = BorderStroke(0.7.dp, Color.White.copy(alpha = 0.12f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FeatureBadge("pdf", Color(0xFFFFC857), size = 34.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stmt.attachment.filename, style = MaterialTheme.typography.labelLarge, color = Color.White)
                            Text(stmt.detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                        if (stmt.state == StatementAttachmentState.NOT_SCANNED) {
                            TextButton(
                                enabled = !busy && cachedToken != null,
                                onClick = {
                                    val token = cachedToken ?: return@TextButton
                                    busy = true
                                    scope.launch {
                                        try {
                                            val res = withContext(Dispatchers.IO) {
                                                processStatementAttachment(
                                                    transport = HttpGmailTransport(token),
                                                    attachment = stmt.attachment,
                                                    emailDateMs = stmt.emailDateMs,
                                                    password = null,
                                                )
                                            }
                                            statements = statements.map { if (it.attachment == stmt.attachment) res.item else it }
                                            when (res.item.state) {
                                                StatementAttachmentState.PARSED -> {
                                                    val (pool, existingEntryIds, existingReceiptIds) = withContext(Dispatchers.IO) {
                                                        val entries = ledger.allEntries()
                                                        val accepted = ledger.acceptedReceipts()
                                                        Triple(
                                                            buildExistingMailTxPool(entries, accepted).toMutableList(),
                                                            entries.mapTo(hashSetOf()) { it.id },
                                                            accepted.mapTo(hashSetOf()) { it.sourceId },
                                                        )
                                                    }
                                                    val existingCandidateIds = candidates.mapTo(hashSetOf()) { it.entry.id }
                                                    val newOnes = mutableListOf<GmailCandidate>()
                                                    res.lines.forEachIndexed { idx, line ->
                                                        val receiptId = "stmt:${stmt.attachment.messageId}:${stmt.attachment.filename.hashCode()}:$idx:${line.tx.date}:${line.tx.paise}"
                                                        val entryId = UUID.nameUUIDFromBytes(receiptId.toByteArray(Charsets.UTF_8)).toString()
                                                        if (receiptId in existingReceiptIds || entryId in existingEntryIds || entryId in existingCandidateIds) {
                                                            return@forEachIndexed
                                                        }
                                                        val decision = MailMatchPlanner.plan(listOf(line.tx), pool).decisions.single()
                                                        if (decision.status != MailMatchStatus.EXACT_DUPLICATE &&
                                                            decision.status != MailMatchStatus.STATEMENT_TOTAL_EXCLUDED
                                                        ) {
                                                            val kind = when (line.tx.kind) {
                                                                MailTxKind.DEBIT -> "Expense"
                                                                MailTxKind.CREDIT, MailTxKind.REFUND -> "Income"
                                                                MailTxKind.TRANSFER -> "Transfer"
                                                                MailTxKind.STATEMENT_TOTAL -> return@forEachIndexed
                                                            }
                                                            existingCandidateIds += entryId
                                                            pool += line.tx.copy(sourceId = entryId)
                                                            newOnes += GmailCandidate(
                                                                entry = Entry(
                                                                    id = entryId,
                                                                    name = line.displayName.take(80),
                                                                    paise = line.tx.paise,
                                                                    kind = kind,
                                                                    category = if (kind == "Expense") line.category else kind,
                                                                    day = line.tx.date.toString(),
                                                                    created = stmt.emailDateMs,
                                                                ),
                                                                receiptSourceId = receiptId,
                                                                matchStatus = decision.status,
                                                                matchReason = decision.reason,
                                                                matchedSmsIds = decision.matchedSmsIds,
                                                                sourceLabel = "PDF Statement",
                                                                isRefund = line.isRefund,
                                                                originalCurrency = line.tx.originalCurrency,
                                                                originalMinorUnits = line.tx.originalMinorUnits,
                                                            )
                                                        }
                                                    }
                                                    candidates = candidates + newOnes
                                                    isError = false
                                                    status = "Extracted ${res.lines.size} statement line(s); ${newOnes.size} new candidate(s) ready."
                                                }
                                                StatementAttachmentState.PASSWORD_REQUIRED -> {
                                                    pdfPassword = ""
                                                    unlockError = ""
                                                    unlockTarget = res.item
                                                }
                                                else -> {
                                                    isError = true
                                                    status = res.item.detail
                                                }
                                            }
                                        } catch (cancel: CancellationException) {
                                            throw cancel
                                        } catch (_: Exception) {
                                            finishError("Could not scan PDF attachment.")
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            ) { Text("Scan PDF") }
                        } else if (stmt.state == StatementAttachmentState.PASSWORD_REQUIRED ||
                            stmt.state == StatementAttachmentState.WRONG_PASSWORD
                        ) {
                            TextButton(
                                onClick = {
                                    pdfPassword = ""
                                    unlockError = ""
                                    unlockTarget = stmt
                                },
                                enabled = !busy && cachedToken != null
                            ) { Text("Unlock") }
                        }
                    }
                }
            }
        }

        // Candidates review list
        if (candidates.isNotEmpty()) {
            val clearCount = candidates.count { it.isClearNew }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Candidates (${candidates.size})",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White
                )
                if (clearCount > 1) {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            scope.launch {
                                runCatching {
                                    check(Store.open(context).ledger() === ledger)
                                    val toAdd = candidates.filter { it.isClearNew }
                                    for (c in toAdd) {
                                        ledger.addMailIfAbsent(
                                            c.entry,
                                            SmsReceipt(c.receiptSourceId, false, c.sourceLabel, c.entry.created)
                                        )
                                    }
                                    LedgerJobs.scheduleSync(context)
                                    candidates = candidates.filterNot { it.isClearNew }
                                    status = "Added ${toAdd.size} transaction(s). ${candidates.size} remaining for review."
                                }.onFailure { finishError("Could not save selected entries.") }
                                busy = false
                            }
                        }
                    ) { Text("Add $clearCount new") }
                }
            }
            candidates.forEach { c ->
                val e = c.entry
                val badgeColor = when {
                    c.isFxReconciled -> Color(0xFF4BE3B0)
                    c.isAmbiguous || c.isFxReview -> Color(0xFFFFC857)
                    c.isRefund -> Color(0xFF4BE3B0)
                    e.kind == "Transfer" -> Color(0xFF8DA6FF)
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
                    color = Color.White.copy(alpha = 0.045f),
                    border = BorderStroke(0.7.dp, badgeColor.copy(alpha = 0.30f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(e.name, style = MaterialTheme.typography.titleSmall, color = Color.White)
                                Text(
                                    "${e.day} · ${e.category} · ${c.sourceLabel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                            Text(
                                if (e.paise > 0L) money(e.paise) else (c.originalCurrency ?: "FX"),
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                color = Color.White
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(badgeText, active = true, activeColor = badgeColor)
                            Spacer(Modifier.weight(1f))
                            TextButton(
                                onClick = { candidates = candidates - c },
                                enabled = !busy
                            ) { Text("Skip") }
                            if (!c.isFxReview) {
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        busy = true
                                        scope.launch {
                                            runCatching {
                                                check(Store.open(context).ledger() === ledger)
                                                val receipt = SmsReceipt(c.receiptSourceId, false, c.sourceLabel, e.created)
                                                if (c.isFxReconciled) {
                                                    ledger.reconcileFxStatementEntry(e, receipt, c.matchedSmsIds)
                                                } else {
                                                    ledger.addMailIfAbsent(e, receipt)
                                                }
                                                LedgerJobs.scheduleSync(context)
                                                candidates = candidates - c
                                                status = "Added to ledger. ${candidates.size} remaining."
                                            }.onFailure { finishError("Could not save this entry.") }
                                            busy = false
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

        if (lastSyncMs > 0L || hasHistoryCursor) {
            TextButton(
                enabled = !busy,
                onClick = {
                    GmailSyncState.clear(context)
                    lastStats = null
                    lastSyncMs = 0L
                    hasHistoryCursor = false
                    candidates = emptyList()
                    statements = emptyList()
                    cachedToken = null
                    isError = false
                    status = "Local Gmail sync cursor cleared. Revoke read-only access anytime in Google Account settings."
                }
            ) { Text("Disconnect Gmail sync", color = scheme.onSurfaceVariant) }
        }
    }

    // In-memory password unlock dialog for encrypted PDF statements (never saved/logged)
    unlockTarget?.let { stmt ->
        LiquidGlassDialog(
            onDismissRequest = { if (!busy) unlockTarget = null },
            title = "Unlock PDF statement",
            icon = { FeatureBadge("pdf", Color(0xFFFFC857)) },
            content = {
                Text(
                    stmt.attachment.filename,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White
                )
                Text(
                    "Your password is used strictly in memory on this phone to extract transactions and is never stored or uploaded.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pdfPassword,
                    onValueChange = { pdfPassword = it; unlockError = "" },
                    label = { Text("Statement password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    shape = RoundedCornerShape(16.dp),
                    colors = glassFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                )
                if (unlockError.isNotBlank()) {
                    Text(unlockError, style = MaterialTheme.typography.bodySmall, color = scheme.error)
                }
            },
            actions = {
                TextButton({ unlockTarget = null }, enabled = !busy) { Text("Cancel") }
                Button(
                    enabled = !busy && pdfPassword.isNotEmpty() && cachedToken != null,
                    onClick = {
                        val token = cachedToken ?: return@Button
                        val pw = pdfPassword
                        pdfPassword = ""
                        busy = true
                        scope.launch {
                            try {
                                val res = withContext(Dispatchers.IO) {
                                    processStatementAttachment(
                                        transport = HttpGmailTransport(token),
                                        attachment = stmt.attachment,
                                        emailDateMs = stmt.emailDateMs,
                                        password = pw,
                                    )
                                }
                                statements = statements.map { if (it.attachment == stmt.attachment) res.item else it }
                                if (res.item.state == StatementAttachmentState.PARSED) {
                                    val (pool, existingEntryIds, existingReceiptIds) = withContext(Dispatchers.IO) {
                                        val entries = ledger.allEntries()
                                        val accepted = ledger.acceptedReceipts()
                                        Triple(
                                            buildExistingMailTxPool(entries, accepted).toMutableList(),
                                            entries.mapTo(hashSetOf()) { it.id },
                                            accepted.mapTo(hashSetOf()) { it.sourceId },
                                        )
                                    }
                                    val existingCandidateIds = candidates.mapTo(hashSetOf()) { it.entry.id }
                                    val newOnes = mutableListOf<GmailCandidate>()
                                    res.lines.forEachIndexed { idx, line ->
                                        val receiptId = "stmt:${stmt.attachment.messageId}:${stmt.attachment.filename.hashCode()}:$idx:${line.tx.date}:${line.tx.paise}"
                                        val entryId = UUID.nameUUIDFromBytes(receiptId.toByteArray(Charsets.UTF_8)).toString()
                                        if (receiptId in existingReceiptIds || entryId in existingEntryIds || entryId in existingCandidateIds) {
                                            return@forEachIndexed
                                        }
                                        val decision = MailMatchPlanner.plan(listOf(line.tx), pool).decisions.single()
                                        if (decision.status != MailMatchStatus.EXACT_DUPLICATE &&
                                            decision.status != MailMatchStatus.STATEMENT_TOTAL_EXCLUDED
                                        ) {
                                            val kind = when (line.tx.kind) {
                                                MailTxKind.DEBIT -> "Expense"
                                                MailTxKind.CREDIT, MailTxKind.REFUND -> "Income"
                                                MailTxKind.TRANSFER -> "Transfer"
                                                MailTxKind.STATEMENT_TOTAL -> return@forEachIndexed
                                            }
                                            existingCandidateIds += entryId
                                            pool += line.tx.copy(sourceId = entryId)
                                            newOnes += GmailCandidate(
                                                entry = Entry(
                                                    id = entryId,
                                                    name = line.displayName.take(80),
                                                    paise = line.tx.paise,
                                                    kind = kind,
                                                    category = if (kind == "Expense") line.category else kind,
                                                    day = line.tx.date.toString(),
                                                    created = stmt.emailDateMs,
                                                ),
                                                receiptSourceId = receiptId,
                                                matchStatus = decision.status,
                                                matchReason = decision.reason,
                                                matchedSmsIds = decision.matchedSmsIds,
                                                sourceLabel = "PDF Statement",
                                                isRefund = line.isRefund,
                                                originalCurrency = line.tx.originalCurrency,
                                                originalMinorUnits = line.tx.originalMinorUnits,
                                            )
                                        }
                                    }
                                    candidates = candidates + newOnes
                                    unlockTarget = null
                                    isError = false
                                    status = "Extracted ${res.lines.size} statement line(s); ${newOnes.size} new candidate(s) ready."
                                } else {
                                    unlockError = res.item.detail
                                }
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (_: Exception) {
                                unlockError = "Could not unlock PDF. Try again."
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text("Unlock") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GmailStatsGrid(stats: GmailImportStats) {
    val scheme = MaterialTheme.colorScheme
    val items = buildList {
        add("Scanned" to stats.emailsScanned)
        add("Financial" to stats.financialEmailsIdentified)
        add("Extracted" to stats.transactionsExtracted)
        add("Matched" to stats.existingMatches)
        add("Duplicates" to stats.duplicatesSkipped)
        add("New" to stats.newTransactionsDiscovered)
        add("Review" to stats.transactionsRequiringReview)
        if (stats.statementAttachmentsFound > 0) add("PDFs" to stats.statementAttachmentsFound)
        if (stats.fxReconciledCount > 0) add("FX fixed" to stats.fxReconciledCount)
        if (stats.parsingFailures > 0) add("Errors" to stats.parsingFailures)
        stats.statementStates.forEach { (state, count) ->
            if (count > 0 && state != StatementAttachmentState.NOT_SCANNED) {
                val label = when (state) {
                    StatementAttachmentState.PARSED -> "PDF parsed"
                    StatementAttachmentState.PASSWORD_REQUIRED,
                    StatementAttachmentState.WRONG_PASSWORD -> "PDF locked"
                    StatementAttachmentState.UNSUPPORTED_ENCRYPTION -> "PDF AES-256"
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
                    .background(Color.White.copy(alpha = 0.055f))
                    .border(0.6.dp, Color.White.copy(alpha = 0.11f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(count.toString(), style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"), color = Color.White)
                Text(label, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}
