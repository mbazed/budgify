package com.mbazed.budgify

import androidx.room.*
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

@Dao
interface Ledger {
    @Query("SELECT * FROM entries ORDER BY day DESC, created DESC")
    fun observe(): Flow<List<Entry>>
    @Upsert suspend fun save(entry: Entry)
    @Delete suspend fun remove(entry: Entry)
}

@Database(entities = [Entry::class], version = 1, exportSchema = false)
abstract class Store : RoomDatabase() {
    abstract fun ledger(): Ledger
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
