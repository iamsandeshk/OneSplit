package com.onesplit.app.domain

import java.time.LocalDate

enum class Frequency { DAILY, WEEKLY, MONTHLY, YEARLY }

object Recurrence {
    /**
     * The [n]th date counted from [start], where 0 is [start] itself. Counting from the start keeps
     * a rule set up on the 31st on the last day of short months without drifting to the 28th.
     */
    fun occurrence(start: LocalDate, frequency: Frequency, interval: Int, n: Int): LocalDate {
        val steps = interval.toLong() * n
        return when (frequency) {
            Frequency.DAILY -> start.plusDays(steps)
            Frequency.WEEKLY -> start.plusWeeks(steps)
            Frequency.MONTHLY -> start.plusMonths(steps)
            Frequency.YEARLY -> start.plusYears(steps)
        }
    }
}
