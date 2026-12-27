package com.mbazed.budgify

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

// Retain foreground work across rotations and navigation. Tokens live only in the
// running coroutine. Results exposed to the UI contain aggregate counts only.
internal class GmailScanModel : ViewModel() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val progress = MutableStateFlow<GmailScanProgress?>(null)
    var running by mutableStateOf<Job?>(null)
        private set
    var status by mutableStateOf("")
    var error by mutableStateOf(false)
    var finishedAt by mutableLongStateOf(0L)

    override fun onCleared() { scope.cancel() }

    fun start(context: Context, ledger: Ledger, email: String, token: String,
              full: Boolean, retry: Boolean, rebuild: Boolean) {
        if (running != null || MailSync.runningBackgroundScan.value != null) return
        status = ""
        error = false
        progress.value = GmailScanProgress("Starting Gmail scan…")
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = withContext(Dispatchers.IO) {
                    MailSync.sync(context, ledger, email, HttpGmailTransport(token), full, retry, rebuild) {
                        progress.value = it
                    }
                }
                val stats = result.outcome.stats
                val summary = buildList {
                    add("${result.added} imported")
                    if (result.fxApplied > 0) add("${result.fxApplied} currency adjustments")
                    if (result.remainingReview.isNotEmpty()) add("${result.remainingReview.size} awaiting review")
                }.joinToString(" · ")
                error = stats.lastError != null
                status = when {
                    stats.lastError != null -> "$summary\n${stats.lastError}"
                    stats.partialResult -> "$summary\nBatch saved. Continue to check the remaining emails."
                    stats.emailsScanned == 0 && result.added + result.fxApplied == 0 -> stats.describeEmpty()
                    else -> summary
                }
            } catch (cancel: CancellationException) {
                status = "Scan stopped. Completed batches were saved."
                throw cancel
            } catch (failure: GmailApiException) {
                error = true
                status = failure.message ?: "Gmail request failed. Try again."
            } catch (_: Exception) {
                error = true
                status = "Couldn't finish scanning. Check your connection and try again."
            } finally {
                finishedAt = System.currentTimeMillis()
                progress.value = null
                running = null
            }
        }
        running = job
        job.start()
    }
}

@Composable
internal fun rememberMailScan(): GmailScanModel {
    val activity = LocalActivity.current as ComponentActivity
    val owner = accountScope(LocalContext.current)
    return remember(activity, owner) {
        ViewModelProvider(activity)["mail-${owner.gmailPrefs}", GmailScanModel::class.java]
    }
}

@Composable
internal fun gmailScanActive(): Boolean {
    val background by MailSync.runningBackgroundScan.collectAsState()
    return rememberMailScan().running != null || background?.owner == accountScope(LocalContext.current)
}
