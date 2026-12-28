package com.onesplit.app.data

import com.onesplit.app.domain.Balances
import com.onesplit.app.domain.LedgerEntry
import com.onesplit.app.domain.Transfer

/** An immutable picture of all the data, with balances worked out from it on demand. */
class Ledger(
    val people: List<Person> = emptyList(),
    val groups: List<Group> = emptyList(),
    members: List<GroupMember> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    shares: List<ExpenseShare> = emptyList(),
    val settlements: List<Settlement> = emptyList(),
    val accounts: List<Account> = emptyList(),
) {
    val person: Map<Long, Person> = people.associateBy { it.id }
    val me: Person? = people.firstOrNull { it.isMe }
    val account: Map<Long, Account> = accounts.associateBy { it.id }
    val group: Map<Long, Group> = groups.associateBy { it.id }
    val expense: Map<Long, Expense> by lazy { expenses.associateBy { it.id } }
    val sharesOf: Map<Long, List<ExpenseShare>> = shares.groupBy { it.expenseId }
    private val memberIds = members.groupBy({ it.groupId }, { it.personId })
    private val expensesOf = expenses.groupBy { it.groupId }
    private val settlementsOf = settlements.groupBy { it.groupId }
    private val nets = HashMap<Long, Map<Long, Long>>()

    fun members(groupId: Long): List<Person> {
        val ids = memberIds[groupId].orEmpty().toSet()
        return people.filter { it.id in ids }
    }

    fun expenses(groupId: Long?): List<Expense> = expensesOf[groupId].orEmpty()
    fun settlements(groupId: Long): List<Settlement> = settlementsOf[groupId].orEmpty()
    fun name(personId: Long): String = person[personId]?.name.orEmpty()

    private fun entries(groupId: Long): List<LedgerEntry> =
        expenses(groupId).sortedBy { it.id }.map { expense ->
            val shares = sharesOf[expense.id].orEmpty()
            LedgerEntry(shares.associate { it.personId to it.paid }, shares.associate { it.personId to it.owed })
        } + settlements(groupId).map { LedgerEntry.settlement(it.fromId, it.toId, it.amount) }

    /** Net position of everyone in the group. Positive means they are owed money. */
    fun net(groupId: Long): Map<Long, Long> =
        synchronized(nets) { nets.getOrPut(groupId) { Balances.net(entries(groupId)) } }

    /** The payments that would settle the group. */
    fun transfers(group: Group): List<Transfer> =
        if (group.simplify) Balances.simplify(net(group.id)) else Balances.direct(entries(group.id))

    fun myNet(groupId: Long): Long = me?.let { net(groupId)[it.id] } ?: 0

    /** What I owe and am owed across active groups, by currency. */
    fun myTotals(): Map<String, Totals> {
        val result = LinkedHashMap<String, Totals>()
        val myId = me?.id ?: return result
        for (group in groups.filter { !it.archived }) {
            for (t in transfers(group)) {
                val old = result[group.currency] ?: Totals()
                if (t.to == myId) result[group.currency] = old.copy(owed = old.owed + t.amount)
                if (t.from == myId) result[group.currency] = old.copy(owe = old.owe + t.amount)
            }
        }
        return result
    }

    /** My own spending: all of a personal expense, or my part of a shared one. */
    fun mySpend(expense: Expense): Long =
        if (expense.groupId == null) expense.total
        else sharesOf[expense.id]?.firstOrNull { it.personId == me?.id }?.owed ?: 0

    /** What the expense took out of the account it was paid from: only what the user paid themselves. */
    fun accountChange(expense: Expense): Long =
        -(sharesOf[expense.id]?.firstOrNull { it.personId == me?.id }?.paid ?: 0)

    fun accountChange(settlement: Settlement): Long = when (me?.id) {
        settlement.toId -> settlement.amount
        settlement.fromId -> -settlement.amount
        else -> 0
    }

    private val balances by lazy {
        val changes = HashMap<Long, Long>()
        for (e in expenses) if (e.accountId != null) changes.merge(e.accountId, accountChange(e), Long::plus)
        for (s in settlements) if (s.accountId != null) changes.merge(s.accountId, accountChange(s), Long::plus)
        accounts.associate { it.id to it.opening + (changes[it.id] ?: 0) }
    }

    fun balance(accountId: Long): Long = balances[accountId] ?: 0

    data class Totals(val owed: Long = 0, val owe: Long = 0) {
        val net get() = owed - owe
    }
}
