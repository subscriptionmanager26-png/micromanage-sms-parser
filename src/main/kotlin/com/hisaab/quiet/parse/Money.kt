package com.hisaab.quiet.parse

import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

object Money {
    private val inr: NumberFormat = NumberFormat.getNumberInstance(Locale("en", "IN")).apply {
        maximumFractionDigits = 2; minimumFractionDigits = 0
    }

    /** 123456 paise -> "₹1,234.56"; whole rupees drop decimals: 50000 -> "₹500". */
    fun format(paise: Long, showSign: Boolean = false): String {
        val sign = if (paise < 0) "-" else if (showSign && paise > 0) "+" else ""
        return sign + "₹" + inr.format(abs(paise) / 100.0)
    }

    /** Whole rupees, for insight text: 6825446 -> "₹68,254". */
    fun rounded(paise: Long): String = format(Math.round(paise / 100.0) * 100)

    /** Compact: ₹1.2L, ₹45.3K, ₹999 */
    fun compact(paise: Long): String {
        val r = abs(paise) / 100.0
        val s = when {
            r >= 1_00_00_000 -> String.format(Locale.US, "%.1fCr", r / 1_00_00_000)
            r >= 1_00_000 -> String.format(Locale.US, "%.1fL", r / 1_00_000)
            r >= 1_000 -> String.format(Locale.US, "%.1fK", r / 1_000)
            else -> r.roundToLong().toString()
        }
        return (if (paise < 0) "-₹" else "₹") + s
    }

    /** "1,234.50" / "Rs. 1234" / "INR 1,234" -> paise. Returns null if unparseable. */
    fun parse(text: String): Long? {
        val cleaned = text.replacePart(SmsRules.regex("(?i)(rs\\.?|inr|₹)"), "").replace(",", "").trim()
        return cleaned.toBigDecimalOrNull()?.movePointRight(2)?.toLong()
    }
}

object Dates {
    val zone: ZoneId = ZoneId.systemDefault()
    fun startOfDay(d: LocalDate = LocalDate.now()): Long = d.atStartOfDay(zone).toInstant().toEpochMilli()
    fun daysAgo(n: Long): Long = startOfDay(LocalDate.now().minusDays(n))
    fun now(): Long = System.currentTimeMillis()
}
