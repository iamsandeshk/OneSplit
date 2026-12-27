package com.onesplit.app.domain

import java.time.LocalDate
import java.time.YearMonth

object Statistics {
    /** Totals for the [count] months ending with [last], oldest first, including empty ones. */
    fun byMonth(spending: List<Pair<LocalDate, Long>>, last: YearMonth, count: Int): List<Pair<YearMonth, Long>> {
        val totals = spending.groupBy({ YearMonth.from(it.first) }, { it.second }).mapValues { it.value.sum() }
        return (count - 1 downTo 0).map { back -> last.minusMonths(back.toLong()).let { it to (totals[it] ?: 0) } }
    }

    fun <K> ranked(amounts: List<Pair<K, Long>>): List<Pair<K, Long>> =
        amounts.groupBy({ it.first }, { it.second }).map { it.key to it.value.sum() }.filter { it.second > 0 }.sortedByDescending { it.second }
}
