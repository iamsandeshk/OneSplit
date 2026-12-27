package com.onesplit.app.domain

import android.icu.text.NumberFormat
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.util.Currency
import java.util.Locale

/** Amounts are whole minor units (paise, cents) in a Long, so arithmetic on them is exact. */
object Money {

    fun digits(currency: String): Int =
        runCatching { Currency.getInstance(currency).defaultFractionDigits }.getOrDefault(2).coerceAtLeast(0)

    fun format(minor: Long, currency: String, locale: Locale = localeFor(currency)): String {
        val digits = digits(currency)
        // ICU's, because java.text cannot be relied on for lakh grouping.
        val format = NumberFormat.getCurrencyInstance(locale)
        runCatching { format.currency = android.icu.util.Currency.getInstance(currency) }
        val whole = BigInteger.valueOf(minor).mod(BigInteger.TEN.pow(digits)).signum() == 0
        format.maximumFractionDigits = digits
        format.minimumFractionDigits = if (whole) 0 else digits
        return format.format(BigDecimal.valueOf(minor, digits))
    }

    /** Plain number for text fields and CSV: no grouping, no symbol. */
    fun plain(minor: Long, currency: String): String {
        val value = BigDecimal.valueOf(minor, digits(currency))
        return if (value.signum() == 0) "0" else value.stripTrailingZeros().let {
            if (it.scale() <= 0) it.setScale(0) else value
        }.toPlainString()
    }

    /** Parses what a person types. Returns null for anything that is not a non-negative number. */
    fun parse(text: String, currency: String): Long? = parseScaled(text, digits(currency))

    /** Percentages and share counts are held in hundredths: "12.5" is 1250. */
    fun parseHundredths(text: String): Long? = parseScaled(text, 2)

    fun formatHundredths(value: Long): String =
        BigDecimal.valueOf(value, 2).stripTrailingZeros().let { if (it.scale() < 0) it.setScale(0) else it }.toPlainString()

    private fun parseScaled(text: String, digits: Int): Long? {
        val cleaned = text.trim().replace(",", "").replace(" ", "")
        if (cleaned.isEmpty() || !cleaned.matches(Regex("""\d*\.?\d*""")) || cleaned == ".") return null
        val scaled = BigDecimal(cleaned).setScale(digits, RoundingMode.HALF_UP).movePointRight(digits)
        return if (scaled > MAX) null else scaled.toLong()
    }

    /** Far above any real bill, and far enough below Long.MAX_VALUE that sums cannot overflow. */
    private val MAX = BigDecimal("1000000000000000")

    /** Rupees read as 1,00,000 everywhere; other currencies follow the device. */
    private fun localeFor(currency: String): Locale =
        if (currency == "INR") Locale.forLanguageTag("en-IN") else Locale.getDefault()

    fun percentOf(amount: Long, hundredths: Long): Long =
        BigDecimal.valueOf(amount).multiply(BigDecimal.valueOf(hundredths))
            .divide(BigDecimal(10_000), 0, RoundingMode.HALF_UP).toLong()

    /**
     * Splits [total] in proportion to [weights] so that the parts always add up to [total].
     * Everyone gets their rounded-down part, then the leftover units go to the largest remainders;
     * ties go to whoever is listed first.
     */
    fun allocate(total: Long, weights: List<Long>): List<Long> {
        require(total >= 0) { "total must not be negative" }
        require(weights.all { it >= 0 }) { "weights must not be negative" }
        val sum = weights.fold(BigInteger.ZERO) { acc, w -> acc + BigInteger.valueOf(w) }
        if (sum.signum() == 0) return weights.map { 0L }
        val parts = weights.map { (BigInteger.valueOf(total) * BigInteger.valueOf(it)).divideAndRemainder(sum) }
        val result = parts.map { it[0].toLong() }.toLongArray()
        val leftover = (total - result.sum()).toInt()
        parts.indices.sortedByDescending { parts[it][1] }.take(leftover).forEach { result[it]++ }
        return result.toList()
    }
}
