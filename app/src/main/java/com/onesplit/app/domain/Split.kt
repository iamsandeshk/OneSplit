package com.onesplit.app.domain

import kotlinx.serialization.Serializable

/** [GIVEN] is not a split at all: the money was given to one person, who owes all of it. */
enum class SplitMode { EQUAL, EXACT, PERCENT, SHARES, ITEMS, GIVEN }

/** A charge or reduction on a bill: a fixed amount in minor units, or hundredths of a percent. */
@Serializable
data class Adjustment(val percent: Boolean = true, val value: Long = 0) {
    fun on(base: Long): Long = if (percent) Money.percentOf(base, value) else value
    val isZero get() = value == 0L

    companion object {
        val NONE = Adjustment()
    }
}

@Serializable
data class Charges(
    val discount: Adjustment = Adjustment.NONE,
    val service: Adjustment = Adjustment.NONE,
    val tax: Adjustment = Adjustment.NONE,
    val tip: Adjustment = Adjustment.NONE,
) {
    val isEmpty get() = discount.isZero && service.isZero && tax.isZero && tip.isZero
}

data class BillTotals(
    val subtotal: Long,
    val discount: Long,
    val service: Long,
    val tax: Long,
    val tip: Long,
) {
    val total get() = subtotal - discount + service + tax + tip
}

data class BillItem(val name: String, val quantity: Int, val unitPrice: Long, val people: Set<Long>) {
    val amount get() = Math.multiplyExact(unitPrice, quantity.toLong())
}

enum class SplitError { NO_AMOUNT, NO_PEOPLE, NOT_ONE_PERSON, EXACT_MISMATCH, PERCENT_MISMATCH, NO_SHARES, NO_ITEMS, ITEM_UNASSIGNED }

data class SplitResult(
    val totals: BillTotals,
    /** What each person owes once discount, service charge, tax and tip are included. */
    val owed: Map<Long, Long>,
    /** What each person's part of the bill came to before those were applied. */
    val base: Map<Long, Long>,
    /** What each person's own part came to, before anyone gave theirs to someone else. */
    val own: Map<Long, Long> = owed,
    val error: SplitError? = null,
    /** For the two mismatch errors: how much is left to assign. Negative when over. */
    val remaining: Long = 0,
)

object SplitCalculator {

    /**
     * Discount comes off first, service charge is worked out on what remains, and tax is charged on
     * both, which is how GST applies to a restaurant bill. Tip is on the discounted bill, untaxed.
     */
    fun totals(subtotal: Long, charges: Charges): BillTotals {
        val discount = charges.discount.on(subtotal).coerceIn(0, subtotal)
        val net = subtotal - discount
        val service = charges.service.on(net)
        val tax = charges.tax.on(net + service)
        val tip = charges.tip.on(net)
        return BillTotals(subtotal, discount, service, tax, tip)
    }

    /**
     * @param values exact amounts in minor units, percentages in hundredths, or shares in
     *   hundredths, depending on [mode]. Ignored in the other modes.
     * @param gives who hands their whole part to whom. The other person then owes it as well.
     */
    fun split(
        mode: SplitMode,
        subtotal: Long,
        people: List<Long>,
        values: Map<Long, Long> = emptyMap(),
        items: List<BillItem> = emptyList(),
        charges: Charges = Charges(),
        gives: Map<Long, Long> = emptyMap(),
    ): SplitResult {
        val base = if (mode == SplitMode.ITEMS) items.sumOf { it.amount } else subtotal
        val totals = totals(base, charges)
        fun fail(error: SplitError, remaining: Long = 0) =
            SplitResult(totals, emptyMap(), emptyMap(), error = error, remaining = remaining)

        if (mode == SplitMode.ITEMS && items.isEmpty()) return fail(SplitError.NO_ITEMS)
        if (base <= 0) return fail(SplitError.NO_AMOUNT)
        if (mode == SplitMode.GIVEN && people.size != 1) return fail(SplitError.NOT_ONE_PERSON)
        if (people.isEmpty()) return fail(SplitError.NO_PEOPLE)

        val weights: List<Long> = when (mode) {
            SplitMode.EQUAL, SplitMode.GIVEN -> people.map { 1L }
            SplitMode.EXACT -> people.map { values[it] ?: 0 }.also {
                val left = base - it.sum()
                if (left != 0L) return fail(SplitError.EXACT_MISMATCH, left)
            }
            SplitMode.PERCENT -> people.map { values[it] ?: 0 }.also {
                val left = 10_000 - it.sum()
                if (left != 0L) return fail(SplitError.PERCENT_MISMATCH, left)
            }
            SplitMode.SHARES -> people.map { values[it] ?: 0 }.also {
                if (it.sum() == 0L) return fail(SplitError.NO_SHARES)
            }
            SplitMode.ITEMS -> {
                val perPerson = LinkedHashMap<Long, Long>().apply { people.forEach { put(it, 0) } }
                for (item in items) {
                    val eaters = people.filter { it in item.people }
                    if (eaters.isEmpty()) return fail(SplitError.ITEM_UNASSIGNED)
                    Money.allocate(item.amount, eaters.map { 1L }).forEachIndexed { i, part ->
                        perPerson[eaters[i]] = perPerson.getValue(eaters[i]) + part
                    }
                }
                perPerson.values.toList()
            }
        }
        // Discount and charges follow the same proportions as the bill itself, so allocating the
        // final total once by those weights shares them out fairly and leaves nothing unaccounted.
        val own = people.zip(Money.allocate(totals.total, weights)).toMap()
        val owed = own.mapValuesTo(LinkedHashMap()) { 0L }
        for ((person, part) in own) owed.merge(gives[person] ?: person, part, Long::plus)
        return SplitResult(
            totals,
            owed = owed,
            own = own,
            base = people.zip(Money.allocate(base, weights)).toMap(),
        )
    }
}
