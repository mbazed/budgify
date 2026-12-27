package com.mbazed.budgify

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.util.UUID

internal const val MAIL_PARSER_VERSION = 1
internal const val MAX_MAIL_ATTEMPTS = 3

@Entity(tableName = "messages")
internal data class MailRecord(
    @PrimaryKey val id: String,
    val result: String,
    val version: Int = MAIL_PARSER_VERSION,
    val attempts: Int = 0,
    val checkedAt: Long = System.currentTimeMillis()
)

internal fun MailRecord.skip(retry: Boolean): Boolean =
    version == MAIL_PARSER_VERSION && (result != "FAILED" || (!retry && attempts >= MAX_MAIL_ATTEMPTS))

internal fun EmailAttachmentRef.passwordSlot(): String? = issuer?.let { bank ->
    when {
        statementSuffix != null -> "$bank:$statementSuffix"
        Regex("""(?i)(?:^|[^a-z0-9])(?:account|savings)(?:[^a-z0-9]|$)""").containsMatchIn(filename) &&
            !Regex("""(?i)(?:^|[^a-z0-9])card(?:[^a-z0-9]|$)""").containsMatchIn(filename) -> "$bank:account"
        else -> bank
    }
}

internal fun EmailAttachmentRef.storageId() = "$messageId:" + (attachmentId ?: "inline:$filename:$sizeBytes")

@Entity(tableName = "statements")
internal data class StatementRecord(
    @PrimaryKey val id: String,
    val message: String, val attachmentId: String?, val filename: String, val bytes: Int,
    val issuer: String?, val instructions: Boolean, val received: Long,
    val state: String, val lines: Int, val suffix: String?
) {
    fun item(): GmailStatementItem {
        val status = StatementAttachmentState.valueOf(state)
        val date = java.time.Instant.ofEpochMilli(received).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        val label = when (status) {
            StatementAttachmentState.PARSED -> "$lines items processed"
            StatementAttachmentState.NOT_SCANNED -> "Ready to scan"
            StatementAttachmentState.PASSWORD_REQUIRED, StatementAttachmentState.WRONG_PASSWORD -> "Password required"
            else -> state.lowercase().replace('_', ' ')
        }
        return GmailStatementItem(EmailAttachmentRef(message, attachmentId, null, filename,
            "application/pdf", bytes, issuer, instructions, suffix), received, status, "$date · $label", issuer, linesExtracted = lines)
    }
}

internal fun GmailStatementItem.record() = StatementRecord(
    attachment.storageId(), attachment.messageId, attachment.attachmentId, attachment.filename,
    attachment.sizeBytes, attachment.issuer, attachment.instructions, emailDateMs, state.name, linesExtracted, attachment.statementSuffix
)

// Keep only derived review data. Reopening Gmail must not require rereading the source email.
@Entity(tableName = "review")
internal data class MailReviewRow(
    @PrimaryKey val receipt: String, val id: String, val name: String, val paise: Long, val kind: String,
    val category: String, val day: String, val created: Long, val kindOfMatch: String,
    val reason: String, val source: String, val refund: Boolean, val currency: String?, val minor: Long?
) {
    fun candidate() = GmailCandidate(Entry(id, name, paise, kind, category, day, created), receipt, MailMatchStatus.valueOf(kindOfMatch), reason,
        emptyList(), source, refund, currency, minor)
}

internal fun GmailCandidate.reviewRow() = MailReviewRow(receiptSourceId,
    entry.id, entry.name, entry.paise, entry.kind, entry.category, entry.day, entry.created, matchStatus.name,
    matchReason, sourceLabel, isRefund, originalCurrency, originalMinorUnits)

@Dao
internal abstract class MailIndex {
    @Query("SELECT * FROM messages") abstract suspend fun records(): List<MailRecord>
    @Query("SELECT COUNT(*) FROM messages WHERE result='FAILED'") abstract fun failures(): Flow<Int>
    @Query("SELECT * FROM statements ORDER BY received DESC") abstract suspend fun statements(): List<StatementRecord>
    @Query("SELECT * FROM review ORDER BY created DESC") abstract suspend fun reviews(): List<MailReviewRow>
    @Query("DELETE FROM review WHERE receipt=:id") abstract suspend fun removeReview(id: String)
    @Upsert abstract suspend fun putReviews(rows: List<MailReviewRow>)
    @Upsert abstract suspend fun putMessages(rows: List<MailRecord>)
    @Upsert abstract suspend fun putStatements(rows: List<StatementRecord>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun discover(rows: List<StatementRecord>)
    @Query("DELETE FROM messages") abstract suspend fun invalidate()
    @Query("DELETE FROM statements") abstract suspend fun removeStatements()
    @Query("DELETE FROM review") abstract suspend fun removeReviews()

    @Transaction open suspend fun reset() {
        invalidate()
        removeStatements()
        removeReviews()
    }

    @Transaction open suspend fun checkpoint(messages: List<MailRecord>, pdfs: List<StatementRecord>, review: List<MailReviewRow>) {
        discover(pdfs.filter { it.state == StatementAttachmentState.NOT_SCANNED.name })
        putStatements(pdfs.filter { it.state != StatementAttachmentState.NOT_SCANNED.name })
        putReviews(review)
        putMessages(messages)
    }
}

@Database(entities = [MailRecord::class, StatementRecord::class, MailReviewRow::class], version = 1, exportSchema = false)
internal abstract class MailCache : RoomDatabase() {
    abstract fun index(): MailIndex
    companion object {
        private val stores = mutableMapOf<String, MailCache>()
        @Synchronized fun open(context: Context, email: String): MailIndex {
            val owner = checkNotNull(accountScope(context).owner)
            require(email.isNotBlank())
            val id = UUID.nameUUIDFromBytes("$owner:${email.trim().lowercase()}".toByteArray())
            return stores.getOrPut(id.toString()) {
                Room.databaseBuilder(context.applicationContext, MailCache::class.java, "gmail-$id.db").build()
            }.index()
        }
    }
}
