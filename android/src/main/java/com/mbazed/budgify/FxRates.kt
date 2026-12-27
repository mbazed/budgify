package com.mbazed.budgify

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

internal fun interface FxRateTransport {
    fun get(url: String): String
}

internal class HttpFxRateTransport : FxRateTransport {
    override fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 8_000
            conn.readTimeout = 10_000
            val code = conn.responseCode
            if (code !in 200..299) {
                throw java.io.IOException("FX endpoint returned HTTP $code")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}

internal val SUPPORTED_ECB_CURRENCIES = setOf("USD", "EUR", "GBP", "SGD", "AUD", "CAD", "JPY")
internal val USD_PEGGED_PER_USD = mapOf(
    "AED" to 3.6725,
    "SAR" to 3.75,
    "QAR" to 3.64,
)
internal val SUPPORTED_FX_CURRENCIES = SUPPORTED_ECB_CURRENCIES + USD_PEGGED_PER_USD.keys

internal fun parseFrankfurterInrRate(json: String): Double? = runCatching {
    val rate = JSONObject(json).optJSONObject("rates")?.optDouble("INR") ?: return null
    if (rate.isNaN() || rate.isInfinite() || rate <= 0.0) null else rate
}.getOrNull()

internal fun convertMinorUnitsToInrPaise(minorUnits: Long, currency: String, rateToInr: Double): Long? {
    if (minorUnits <= 0L || rateToInr.isNaN() || rateToInr.isInfinite() || rateToInr <= 0.0) return null
    val cur = currency.trim().uppercase(Locale.ROOT)
    val scale = if (cur == "JPY") 0 else 2
    val major = BigDecimal.valueOf(minorUnits, scale)
    val inrPaise = major
        .multiply(BigDecimal.valueOf(rateToInr))
        .multiply(BigDecimal.valueOf(100L))
        .setScale(0, RoundingMode.HALF_UP)
        .toLong()
    return inrPaise.takeIf { it > 0L }
}

internal fun formatForeignAmount(minorUnits: Long, currency: String): String {
    val cur = currency.trim().uppercase(Locale.ROOT)
    val scale = if (cur == "JPY") 0 else 2
    val amount = BigDecimal.valueOf(minorUnits, scale).toPlainString()
    return "$cur $amount"
}

internal object FxRates {
    private const val PREFS_NAME = "fx_rates_cache"
    private val memoryCache = ConcurrentHashMap<String, Double>()

    internal fun clearMemoryCacheForTest() {
        memoryCache.clear()
    }

    internal suspend fun convertToEstimatedInr(
        context: Context?,
        day: String,
        currency: String,
        minorUnits: Long,
        transport: FxRateTransport = HttpFxRateTransport(),
    ): Long? {
        val cur = currency.trim().uppercase(Locale.ROOT)
        if (cur !in SUPPORTED_FX_CURRENCIES || minorUnits <= 0L) return null
        val pegPerUsd = USD_PEGGED_PER_USD[cur]
        val lookupCur = if (pegPerUsd != null) "USD" else cur
        val today = LocalDate.now()
        val parsedDate = runCatching { LocalDate.parse(day) }.getOrNull()
        val dateSegment = if (parsedDate == null || parsedDate.isAfter(today)) "latest" else parsedDate.toString()
        val cacheKey = "$dateSegment:$lookupCur"

        var rate = memoryCache[cacheKey]
        if (rate == null && context != null) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val saved = prefs.getString(cacheKey, null)?.toDoubleOrNull()
            if (saved != null && saved > 0.0) {
                rate = saved
                memoryCache[cacheKey] = saved
            }
        }
        if (rate == null) {
            val url = "https://api.frankfurter.dev/v1/$dateSegment?base=$lookupCur&symbols=INR"
            val fetched = try {
                withContext(Dispatchers.IO) {
                    parseFrankfurterInrRate(transport.get(url))
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            } ?: return null
            rate = fetched
            memoryCache[cacheKey] = fetched
            if (context != null) {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putString(cacheKey, fetched.toString()).apply()
            }
        }
        val effectiveRate = if (pegPerUsd != null) rate / pegPerUsd else rate
        return convertMinorUnitsToInrPaise(minorUnits, cur, effectiveRate)
    }
}
