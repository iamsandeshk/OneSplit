package com.onesplit.app.domain

/** [from] should pay [to]. */
data class Transfer(val from: Long, val to: Long, val amount: Long)

/** An expense or a settlement, reduced to who put money in and who it was for. */
data class LedgerEntry(val paid: Map<Long, Long>, val owed: Map<Long, Long>) {
    companion object {
        fun settlement(from: Long, to: Long, amount: Long) =
            LedgerEntry(mapOf(from to amount), mapOf(to to amount))
    }
}

object Balances {

    /** Positive: the person is owed money. Negative: they owe. Always sums to zero. */
    fun net(entries: Iterable<LedgerEntry>): Map<Long, Long> {
        val net = LinkedHashMap<Long, Long>()
        for (entry in entries) {
            entry.paid.forEach { (person, amount) -> net.merge(person, amount, Long::plus) }
            entry.owed.forEach { (person, amount) -> net.merge(person, -amount, Long::plus) }
        }
        return net
    }

    /**
     * Fewest-payments settlement. Pairs that cancel exactly are matched first, then the largest
     * debtor pays the largest creditor until nothing is left: at most n - 1 payments for n people.
     */
    fun simplify(net: Map<Long, Long>): List<Transfer> {
        val left = net.filterValues { it != 0L }.toMutableMap()
        val transfers = mutableListOf<Transfer>()
        fun pay(from: Long, to: Long, amount: Long) {
            transfers += Transfer(from, to, amount)
            for ((person, change) in listOf(from to amount, to to -amount)) {
                val now = left.getValue(person) + change
                if (now == 0L) left.remove(person) else left[person] = now
            }
        }
        for (debtor in left.keys.toList()) {
            val debt = left[debtor]?.takeIf { it < 0 } ?: continue
            val match = left.entries.firstOrNull { it.value == -debt }?.key ?: continue
            pay(debtor, match, -debt)
        }
        while (left.isNotEmpty()) {
            val debtor = left.minBy { it.value }
            val creditor = left.maxBy { it.value }
            if (debtor.value >= 0 || creditor.value <= 0) break
            pay(debtor.key, creditor.key, minOf(-debtor.value, creditor.value))
        }
        return transfers
    }

    /** Who owes whom without rerouting debts through other people. */
    fun direct(entries: Iterable<LedgerEntry>): List<Transfer> {
        // Keyed by (lower id, higher id); positive means the lower id owes the higher.
        val pairs = LinkedHashMap<Pair<Long, Long>, Long>()
        for (entry in entries) {
            for (t in simplify(net(listOf(entry)))) {
                val key = minOf(t.from, t.to) to maxOf(t.from, t.to)
                pairs.merge(key, if (t.from == key.first) t.amount else -t.amount, Long::plus)
            }
        }
        return pairs.mapNotNull { (key, amount) ->
            when {
                amount > 0 -> Transfer(key.first, key.second, amount)
                amount < 0 -> Transfer(key.second, key.first, -amount)
                else -> null
            }
        }
    }
}
