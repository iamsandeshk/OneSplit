package com.onesplit.app.data

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import com.onesplit.app.domain.BillItem
import com.onesplit.app.domain.Recurrence
import com.onesplit.app.domain.Frequency
import com.onesplit.app.domain.SplitCalculator
import com.onesplit.app.domain.SplitMode
import com.onesplit.app.domain.SplitResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.Json
import java.time.LocalDate

class Repository(private val db: AppDatabase, scope: CoroutineScope, private val now: () -> Long = System::currentTimeMillis) {
    private val dao = db.dao()
    private val json = Json { ignoreUnknownKeys = true }

    /** Null until the first load finishes. */
    val ledger: StateFlow<Ledger?> = combine(
        combine(dao.people(), dao.groups(), dao.members(), ::Triple),
        combine(dao.expenses(), dao.shares(), dao.settlements(), ::Triple),
        dao.accounts(),
    ) { (people, groups, members), (expenses, shares, settlements), accounts ->
        Ledger(people, groups, members, expenses, shares, settlements, accounts)
    }.conflate().flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, null)

    val activity = dao.activity()
    val recurring = dao.recurring()
    val reminders = dao.reminders()

    suspend fun ensureMe(name: String) {
        db.withTransaction { if (dao.me() == null) dao.insert(Person(name = name, isMe = true)) }
    }

    suspend fun savePerson(person: Person): Long =
        if (person.id == 0L) dao.insert(person.copy(color = dao.peopleCount())) else {
            dao.update(person)
            person.id
        }

    /** Returns false, changing nothing, if the person is part of any group or expense. */
    suspend fun deletePerson(person: Person): Boolean = db.withTransaction {
        if (person.isMe || dao.isPersonUsed(person.id)) false else {
            dao.delete(person)
            true
        }
    }

    suspend fun saveAccount(account: Account): Long =
        if (account.id == 0L) dao.insert(account) else {
            dao.update(account)
            account.id
        }

    /** What was paid from it stays, no longer linked to an account. */
    suspend fun deleteAccount(id: Long) = dao.deleteAccount(id)

    suspend fun account(id: Long) = dao.account(id)

    /** Drops an account that has been deleted, is in another currency, or that no money of the user's went through. */
    private suspend fun usableAccount(id: Long?, currency: String, mine: Boolean): Long? =
        id?.takeIf { mine }?.let { dao.account(it) }?.takeIf { it.currency == currency }?.id

    suspend fun saveGroup(group: Group, memberIds: List<Long>): Long = db.withTransaction {
        val isNew = group.id == 0L
        val id = if (isNew) dao.insert(group.copy(createdAt = now())) else {
            dao.update(group)
            group.id
        }
        dao.removeOtherMembers(id, memberIds)
        dao.insertMembers(memberIds.map { GroupMember(id, it) })
        if (isNew) log(EventType.GROUP_CREATED, group.name, group.name, id)
        id
    }

    suspend fun deleteGroup(id: Long) = dao.deleteGroup(id)

    /**
     * Saves an expense after recalculating the split, so what is stored always adds up whatever
     * the screen showed. Throws [IllegalArgumentException] if the draft is not complete.
     */
    suspend fun saveExpense(draft: ExpenseDraft, event: EventType? = null): Long = db.withTransaction {
        val result = calculate(draft)
        require(result.error == null) { "split: ${result.error}" }
        val total = result.totals.total
        val paid = payments(draft, total)
        require(paid.values.sum() == total) { "payments do not add up" }

        val old = if (draft.id == 0L) null else dao.expense(draft.id)
        val expense = Expense(
            id = old?.id ?: 0,
            groupId = draft.groupId,
            title = draft.title.trim(),
            category = draft.category,
            currency = draft.currency,
            subtotal = result.totals.subtotal,
            total = total,
            charges = ExpenseCharges.of(draft.charges),
            splitMode = draft.splitMode,
            date = draft.date,
            notes = draft.notes.trim(),
            recurringId = draft.recurringId ?: old?.recurringId,
            createdAt = old?.createdAt ?: now(),
            accountId = usableAccount(draft.accountId, draft.currency, (paid[dao.me()?.id] ?: 0) > 0),
        )
        val id = if (old == null) dao.insert(expense) else {
            dao.update(expense)
            dao.deleteShares(old.id)
            dao.deleteItems(old.id)
            old.id
        }
        dao.insertShares((draft.people + paid.keys + result.owed.keys).distinct().map { person ->
            ExpenseShare(
                expenseId = id,
                personId = person,
                paid = paid[person] ?: 0,
                owed = result.owed[person] ?: 0,
                included = person in draft.people,
                input = draft.inputs[person] ?: 0,
                givenTo = draft.gives[person].takeIf { person in draft.people },
            )
        })
        if (draft.splitMode == SplitMode.ITEMS) {
            dao.insertItems(draft.items.map {
                ExpenseItem(0, id, it.name, it.quantity, it.unitPrice, it.people.joinToString(","))
            })
        }
        val type = event ?: if (old == null) EventType.EXPENSE_ADDED else EventType.EXPENSE_EDITED
        log(type, expense.title, groupName(expense.groupId), expense.groupId, id, total, expense.currency)
        id
    }

    suspend fun deleteExpense(id: Long) = db.withTransaction {
        val expense = dao.expense(id) ?: return@withTransaction
        dao.deleteExpense(id)
        log(EventType.EXPENSE_DELETED, expense.title, groupName(expense.groupId), expense.groupId, null, expense.total, expense.currency)
    }

    suspend fun items(expenseId: Long): List<ExpenseItem> = dao.items(expenseId)

    /** The stored expense turned back into what was typed, for editing or repeating. */
    suspend fun draftOf(expenseId: Long): ExpenseDraft? {
        val expense = dao.expense(expenseId) ?: return null
        val shares = dao.shares(expenseId)
        val payers = shares.filter { it.paid > 0 }
        return ExpenseDraft(
            id = expense.id,
            groupId = expense.groupId,
            title = expense.title,
            category = expense.category,
            currency = expense.currency,
            subtotal = expense.subtotal,
            charges = expense.charges.toDomain(),
            splitMode = expense.splitMode,
            people = shares.filter { it.included }.map { it.personId },
            inputs = shares.associate { it.personId to it.input },
            items = dao.items(expenseId).map { DraftItem(it.name, it.quantity, it.unitPrice, it.peopleIds()) },
            payers = if (payers.size == 1) mapOf(payers[0].personId to 0L) else payers.associate { it.personId to it.paid },
            date = expense.date,
            notes = expense.notes,
            recurringId = expense.recurringId,
            accountId = expense.accountId,
            gives = shares.mapNotNull { s -> s.givenTo?.let { s.personId to it } }.toMap(),
        )
    }

    suspend fun settle(settlement: Settlement): Long = db.withTransaction {
        require(settlement.amount > 0 && settlement.fromId != settlement.toId)
        val mine = dao.me()?.id.let { it == settlement.fromId || it == settlement.toId }
        val account = usableAccount(settlement.accountId, settlement.currency, mine)
        val id = dao.insert(settlement.copy(createdAt = now(), accountId = account))
        val names = "${dao.person(settlement.fromId)?.name} → ${dao.person(settlement.toId)?.name}"
        log(EventType.SETTLED, names, groupName(settlement.groupId), settlement.groupId, null, settlement.amount, settlement.currency)
        id
    }

    suspend fun deleteSettlement(id: Long) = db.withTransaction {
        val old = dao.settlement(id) ?: return@withTransaction
        dao.deleteSettlement(id)
        val names = "${dao.person(old.fromId)?.name} → ${dao.person(old.toId)?.name}"
        log(EventType.SETTLEMENT_DELETED, names, groupName(old.groupId), old.groupId, null, old.amount, old.currency)
    }

    // Recurring expenses

    /** Repeats an expense that has just been saved. The saved one counts as the first occurrence. */
    suspend fun startRecurring(expenseId: Long, frequency: Frequency, interval: Int) = db.withTransaction {
        val draft = requireNotNull(draftOf(expenseId))
        val expense = requireNotNull(dao.expense(expenseId))
        val id = dao.insert(
            Recurring(
                groupId = draft.groupId, title = expense.title, total = expense.total, currency = expense.currency,
                category = expense.category, frequency = frequency, interval = interval, startDate = draft.date, done = 1,
                template = json.encodeToString(ExpenseDraft.serializer(), draft.copy(id = 0)),
            )
        )
        dao.update(expense.copy(recurringId = id))
    }

    fun nextDate(rule: Recurring): LocalDate =
        Recurrence.occurrence(LocalDate.ofEpochDay(rule.startDate), rule.frequency, rule.interval, rule.done)

    suspend fun setRecurringActive(rule: Recurring, active: Boolean, today: LocalDate) {
        var done = rule.done
        // Resuming must not backfill everything missed while the rule was paused.
        if (active) while (nextDate(rule.copy(done = done)) < today) done++
        dao.update(rule.copy(active = active, done = done))
    }

    suspend fun deleteRecurring(id: Long) = dao.deleteRecurring(id)

    /**
     * Adds every occurrence due up to [today], including ones missed while the phone was off.
     * Each is added in the same transaction that counts it, so a crash cannot add one twice.
     */
    suspend fun addDueRecurring(today: LocalDate): List<Expense> {
        val added = mutableListOf<Expense>()
        for (rule in dao.activeRecurring()) {
            while (true) {
                val expense = try {
                    addNextOccurrence(rule.id, today)
                } catch (e: IllegalArgumentException) {
                    null.also { dao.update(rule.copy(active = false)) }
                } catch (e: SQLiteConstraintException) {
                    // Someone in the template has since been deleted. Pause it for the user to redo.
                    null.also { dao.update(rule.copy(active = false)) }
                } ?: break
                added += expense
            }
        }
        return added
    }

    private suspend fun addNextOccurrence(ruleId: Long, today: LocalDate): Expense? = db.withTransaction {
        val current = dao.recurring(ruleId)?.takeIf { it.active } ?: return@withTransaction null
        val date = nextDate(current)
        if (date > today) return@withTransaction null
        val draft = json.decodeFromString(ExpenseDraft.serializer(), current.template)
        val id = saveExpense(draft.copy(date = date.toEpochDay(), recurringId = current.id), EventType.EXPENSE_RECURRED)
        dao.update(current.copy(done = current.done + 1))
        dao.expense(id)
    }

    // Reminders

    suspend fun addReminder(reminder: Reminder): Long = dao.insert(reminder)
    suspend fun reminder(id: Long): Reminder? = dao.reminder(id)
    suspend fun updateReminder(reminder: Reminder) = dao.update(reminder)
    suspend fun deleteReminder(id: Long) = dao.deleteReminder(id)

    /** What the user and [Reminder.personId] owe each other in that group. Positive: they owe the user. */
    suspend fun owedForReminder(reminder: Reminder): Pair<Long, String>? {
        val ledger = snapshot()
        val group = ledger.group[reminder.groupId] ?: return null
        val me = ledger.me ?: return null
        val amount = ledger.transfers(group).sumOf {
            when {
                it.from == reminder.personId && it.to == me.id -> it.amount
                it.from == me.id && it.to == reminder.personId -> -it.amount
                else -> 0L
            }
        }
        return amount to group.currency
    }

    suspend fun person(id: Long) = dao.person(id)
    suspend fun group(id: Long) = dao.group(id)

    suspend fun snapshot() = db.withTransaction {
        Ledger(dao.allPeople(), dao.allGroups(), dao.allMembers(), dao.allExpenses(), dao.allShares(), dao.allSettlements(), dao.allAccounts())
    }

    suspend fun clearActivity() = dao.clearActivity()

    // Backup

    suspend fun export(): Backup = db.withTransaction {
        Backup(
            createdAt = now(), people = dao.allPeople(), groups = dao.allGroups(), members = dao.allMembers(),
            expenses = dao.allExpenses(), shares = dao.allShares(), items = dao.allItems(),
            settlements = dao.allSettlements(), recurring = dao.allRecurring(), reminders = dao.allReminders(),
            activity = dao.allActivity(), accounts = dao.allAccounts(),
        )
    }

    /** Replaces everything. If any row is rejected the transaction rolls back and nothing changes. */
    suspend fun import(backup: Backup) = db.withTransaction {
        dao.clearActivity(); dao.clearReminders(); dao.clearRecurring(); dao.clearItems(); dao.clearShares()
        dao.clearSettlements(); dao.clearExpenses(); dao.clearMembers(); dao.clearGroups(); dao.clearPeople()
        dao.clearAccounts()
        dao.insertAccounts(backup.accounts)
        dao.insertPeople(backup.people)
        dao.insertGroups(backup.groups)
        dao.insertMembers(backup.members)
        dao.insertExpenses(backup.expenses)
        dao.insertShares(backup.shares)
        dao.insertItems(backup.items)
        dao.insertSettlements(backup.settlements)
        dao.insertRecurring(backup.recurring)
        dao.insertReminders(backup.reminders)
        dao.insertActivity(backup.activity)
    }

    private suspend fun groupName(id: Long?) = id?.let { dao.group(it)?.name }.orEmpty()

    private suspend fun log(
        type: EventType, title: String, groupName: String, groupId: Long?, expenseId: Long? = null,
        amount: Long = 0, currency: String = "",
    ) = dao.insert(
        ActivityEvent(0, type, title, groupName, groupId, expenseId, amount, currency, now())
    )

    companion object {
        fun calculate(draft: ExpenseDraft): SplitResult = SplitCalculator.split(
            mode = draft.splitMode,
            subtotal = draft.subtotal,
            people = draft.people,
            values = draft.inputs,
            items = draft.items.map { BillItem(it.name, it.quantity, it.unitPrice, it.people) },
            charges = draft.charges,
            gives = draft.gives,
        )

        /** A single payer covers the whole bill; several payers keep the amounts entered. */
        fun payments(draft: ExpenseDraft, total: Long): Map<Long, Long> =
            if (draft.payers.size == 1) mapOf(draft.payers.keys.first() to total)
            else draft.payers.filterValues { it > 0 }
    }
}
