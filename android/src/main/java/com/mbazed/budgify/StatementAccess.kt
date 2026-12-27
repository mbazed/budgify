package com.mbazed.budgify

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

internal fun validBirthDate(digits: String, today: LocalDate): Boolean {
    if (digits.length != 8 || digits.any { it !in '0'..'9' }) return false
    val year = digits.substring(4).toInt()
    if (year == 0) return false
    val date = runCatching {
        LocalDate.of(year, digits.substring(2, 4).toInt(), digits.substring(0, 2).toInt())
    }.getOrNull() ?: return false
    return date <= today
}

// Keep only digits in editing state. A selection inside either separator maps
// to the adjacent digit boundary, so deletion never gets stuck on a slash.
internal object BirthDateFormat : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val display = buildString {
            text.text.forEachIndexed { index, char ->
                if (index == 2 || index == 4) append(" / ")
                append(char)
            }
        }
        return TransformedText(AnnotatedString(display), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = when {
                offset > 4 -> offset + 6
                offset > 2 -> offset + 3
                else -> offset
            }

            override fun transformedToOriginal(offset: Int) = when {
                offset >= 10 -> offset - 6
                offset >= 7 -> 4
                offset >= 5 -> offset - 3
                offset >= 2 -> 2
                else -> offset
            }
        })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StatementAccessSheet(cloud: Cloud, onClose: () -> Unit) {
    val context = LocalContext.current
    val vault = remember(cloud) { StatementUnlockProfile(context) }
    val scope = rememberCoroutineScope()
    var original by remember { mutableStateOf(UnlockHintsProfile()) }
    var draft by remember { mutableStateOf(original) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }
    var showStorage by remember { mutableStateOf(false) }
    var configured by remember { mutableStateOf(vault.configured) }
    val scheme = MaterialTheme.colorScheme
    LaunchedEffect(cloud) {
        val local = withContext(Dispatchers.IO) { runCatching { vault.readProfile() }.getOrNull() }
        val pending = withContext(Dispatchers.IO) { vault.pendingSync }
        original = local ?: UnlockHintsProfile()
        draft = original
        loading = false
        when (pending) {
            StatementSyncPending.CLEAR -> {
                try {
                    cloud.syncUnlockHints(clear = true)
                    withContext(Dispatchers.IO) { vault.clearPendingSync() }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    problem = "Cleared on this device. Your account will update automatically once back online."
                }
            }
            StatementSyncPending.UPSERT -> {
                try {
                    cloud.syncUnlockHints(local ?: UnlockHintsProfile())
                    withContext(Dispatchers.IO) { vault.clearPendingSync() }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    problem = "Saved on this device. Will sync with your account automatically once back online."
                }
            }
            StatementSyncPending.NONE -> {
                val remote = try {
                    cloud.syncUnlockHints()
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    problem = "Couldn’t check your account. Showing details saved on this device."
                    null
                }
                if (remote != null && remote != local && draft == original && !busy) {
                    original = remote
                    draft = remote
                    withContext(Dispatchers.IO) { runCatching { vault.saveProfile(remote, markPending = false) } }
                    configured = vault.configured
                }
            }
        }
    }

    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { next ->
        when {
            next != SheetValue.Hidden -> true
            busy -> false
            draft != original -> { confirmation = "Discard changes?"; false }
            else -> true
        }
    })
    fun close() {
        if (busy) return
        if (draft != original) {
            confirmation = "Discard changes?"
            return
        }
        scope.launch {
            state.hide()
            if (!state.isVisible) onClose()
        }
    }
    val missingDetails = draft.isEmpty && original.isEmpty
    val invalidDate = draft.dobDdMmYyyy.isNotBlank() && !validBirthDate(draft.dobDdMmYyyy, LocalDate.now())
    val invalidCard = draft.cardLast4.length in 1..3
    fun persist(clear: Boolean) {
        if (busy) return
        submitted = !clear
        if (!clear && (missingDetails || invalidDate || invalidCard)) return
        busy = true
        problem = ""
        val updated = if (clear) UnlockHintsProfile() else draft.copy(cardName = draft.cardName.trim())
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (clear) vault.clear(markPending = true) else vault.saveProfile(updated, markPending = true)
                }
                configured = vault.configured
                original = updated
                draft = updated
                try {
                    if (clear) cloud.syncUnlockHints(clear = true) else cloud.syncUnlockHints(updated)
                    withContext(Dispatchers.IO) { vault.clearPendingSync() }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    LedgerJobs.scheduleSync(context)
                    problem = if (clear) "Cleared on this device. Your account will update automatically once back online."
                        else "Saved on this device. Will sync with your account automatically once back online."
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                problem = "Couldn’t update details on this device. Try again."
            } finally {
                busy = false
            }
            if (problem.isEmpty()) close()
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (!busy) {
                if (draft != original) {
                    confirmation = "Discard changes?"
                    scope.launch { state.show() }
                } else {
                    onClose()
                }
            }
        },
        sheetState = state, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = scheme.surface.copy(alpha = 1f), contentColor = scheme.onSurface,
        scrimColor = Color.Black.copy(alpha = 0.64f), dragHandle = null,
        modifier = Modifier.statusBarsPadding()
    ) {
        ModalDiffusion()
        val focus = LocalFocusManager.current
        val next = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) })
        Column(
            Modifier.fillMaxWidth().imePadding()
                .background(Brush.verticalGradient(listOf(scheme.primary.copy(alpha = 0.08f), Color.Transparent)))
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp)
                .background(scheme.onSurfaceVariant.copy(alpha = 0.45f), RoundedCornerShape(4.dp)))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Statement access", Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = { close() }, enabled = !busy,
                    modifier = Modifier.semantics { contentDescription = "Cancel" }) {
                    CloseGlyph(scheme.onSurface, size = 18.dp)
                }
            }
            Text("Enter the details your bank uses to open protected statements automatically.",
                color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            if (loading) {
                MailProgressTrack(null)
                return@Column
            }
            val nameError = submitted && missingDetails
            val dateError = (submitted || draft.dobDdMmYyyy.length == 8) && invalidDate
            InsetField(
                value = draft.cardName,
                onValueChange = { draft = draft.copy(cardName = it.take(80)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true, enabled = !busy,
                label = "Name on card", isError = nameError,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Next), keyboardActions = next
            )
            if (nameError) AccessError("Enter at least one detail to save.")
            InsetField(
                value = draft.dobDdMmYyyy,
                onValueChange = { value ->
                    val digits = value.filter { it in '0'..'9' }
                    if (digits.length <= 8) draft = draft.copy(dobDdMmYyyy = digits)
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true, enabled = !busy,
                label = "Date of birth", placeholder = { Text("DD / MM / YYYY") },
                visualTransformation = BirthDateFormat, isError = dateError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next), keyboardActions = next
            )
            if (dateError) AccessError("Enter a valid date on or before today in DD / MM / YYYY format.")
            InsetField(
                value = draft.cardLast4,
                onValueChange = { value ->
                    val digits = value.filter { it in '0'..'9' }
                    if (digits.length <= 4) draft = draft.copy(cardLast4 = digits)
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true, enabled = !busy,
                label = "Last 4 digits of card (optional)",
                isError = submitted && invalidCard,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() })
            )
            if (submitted && invalidCard) AccessError("Enter four digits or leave this field blank.")
            Text("Your details sync to your account. Budgify can remember successful PDF passwords on this device only.",
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            TextButton(onClick = { showStorage = !showStorage }) {
                ShieldLockGlyph(scheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(if (showStorage) "Hide storage details" else "How your details are stored")
            }
            if (showStorage) Text(
                "Budgify encrypts your details and saved passwords on this device using Android Keystore. " +
                    "Your name, birth date and optional last four digits are also saved to your account profile for use on other devices.",
                style = MaterialTheme.typography.bodyMedium
            )
            if (problem.isNotEmpty()) AccessError(problem)
            LiquidActionPill(onClick = { focus.clearFocus(); persist(false) },
                modifier = Modifier.fillMaxWidth(), enabled = !busy) {
                Text(when {
                    busy -> "Updating…"
                    draft.isEmpty && !original.isEmpty -> "Remove details"
                    else -> "Save details"
                })
            }
            TextButton(onClick = { close() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
            if (configured) TextButton(onClick = { confirmation = "Clear all?" },
                enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("Clear all", color = scheme.error)
            }
        }
    }
    if (confirmation.isNotEmpty()) {
        val clear = confirmation == "Clear all?"
        fun cancelConfirmation() {
            confirmation = ""
            scope.launch { state.show() }
        }
        LiquidGlassDialog(onDismissRequest = { cancelConfirmation() }, title = confirmation, content = {
            Text(if (clear) "Remove your statement details from your account and erase saved PDF passwords on this device?"
                else "Your changes haven’t been saved.")
        }, actions = {
            TextButton({ cancelConfirmation() }) { Text("Cancel") }
            TextButton({
                confirmation = ""
                if (clear) persist(true) else {
                    draft = original
                    close()
                }
            }) { Text(if (clear) "Clear all" else "Discard", color = scheme.error) }
        })
    }
}

@Composable
private fun AccessError(message: String) {
    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}
