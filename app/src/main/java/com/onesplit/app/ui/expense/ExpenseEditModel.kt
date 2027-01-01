package com.onesplit.app.ui.expense

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onesplit.app.data.DraftItem
import com.onesplit.app.data.ExpenseDraft
import com.onesplit.app.data.Ledger
import com.onesplit.app.data.Prefs
import com.onesplit.app.data.Repository
import com.onesplit.app.domain.Charges
import com.onesplit.app.domain.Frequency
import com.onesplit.app.domain.Money
import com.onesplit.app.domain.SplitMode
import com.onesplit.app.domain.SplitResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.time.LocalDate

/** Holds the expense being typed. The draft is saved as JSON, so it outlasts the process too. */
class ExpenseEditModel(
    private val repository: Repository,
    private val prefs: Prefs,
    private val saved: SavedStateHandle,
    private val expenseId: Long,
    private val groupId: Long?,
    private val initial: String?,
) : ViewModel() {
    data class State(val draft: ExpenseDraft, val result: SplitResult, val ledger: Ledger, val repeat: Frequency?) {
        val total get() = result.totals.total
        val payments get() = Repository.payments(draft, total)
        /** With several payers, how much of the bill nobody has been put down for yet. */
        val unpaid get() = total - payments.values.sum()
        /** Everyone who can be in the split: the group, plus anyone who has since left it. */
        val candidates get() = (draft.groupId?.let { ledger.members(it).map { p -> p.id } } ?: listOfNotNull(ledger.me?.id))
            .plus(draft.people).plus(draft.payers.keys).distinct()
        /** Those the bill can be put down to. Nobody gives money to themselves. */
        val choices get() = if (draft.splitMode == SplitMode.GIVEN) candidates.filter { it != draft.payers.keys.singleOrNull() } else candidates
        /** The accounts it can have been paid from. None if someone else paid. */
        val accounts get() = if (ledger.me?.id in draft.payers) ledger.accounts.filter { it.currency == draft.currency } else emptyList()
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val draft = MutableStateFlow(saved.get<String>("draft")?.let(::decode))
    private val repeat = saved.getMutableStateFlow<Frequency?>("repeat", null)

    val state = combine(draft.filterNotNull(), repository.ledger.filterNotNull(), repeat) { draft, ledger, repeat ->
        State(draft, Repository.calculate(draft), ledger, repeat)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The draft as it was opened. One handed over from a scan counts as unsaved from the start. */
    val changed = combine(draft.filterNotNull(), repeat) { draft, repeat ->
        repeat != null || initial != null || draft != saved.get<String>("original")?.let(::decode)
    }

    init {
        if (draft.value == null) viewModelScope.launch {
            val ledger = repository.ledger.filterNotNull().first { it.me != null }
            val loaded = when {
                expenseId != 0L -> repository.draftOf(expenseId)
                initial != null -> withGroup(decode(initial), ledger, groupId)
                else -> withGroup(ExpenseDraft(currency = prefs.currency, date = LocalDate.now().toEpochDay()), ledger, groupId)
            }
            if (loaded != null) {
                saved["original"] = json.encodeToString(ExpenseDraft.serializer(), loaded)
                set(loaded)
            }
        }
    }

    private fun decode(text: String) = json.decodeFromString(ExpenseDraft.serializer(), text)

    private fun set(new: ExpenseDraft) {
        draft.value = new
        saved["draft"] = json.encodeToString(ExpenseDraft.serializer(), new)
    }

    fun edit(change: ExpenseDraft.() -> ExpenseDraft) {
        val old = draft.value ?: return
        var new = old.change()
        if (new.splitMode == SplitMode.GIVEN && new.payers.keys.singleOrNull() in new.people) new = new.copy(people = emptyList())
        if (new != old) set(new)
    }

    private fun withGroup(draft: ExpenseDraft, ledger: Ledger, id: Long?): ExpenseDraft {
        val me = ledger.me!!.id
        val group = id?.let { ledger.group[it] }
        val people = group?.let { ledger.members(it.id).map { p -> p.id } } ?: listOf(me)
        val currency = group?.currency ?: prefs.currency
        // Without decimals in one currency and two in the other, the digits would mean another amount.
        fun rescale(amount: Long) = Money.parse(Money.plain(amount, draft.currency), currency) ?: 0
        return draft.copy(
            groupId = group?.id, currency = currency, people = people, payers = mapOf(me to 0L), inputs = emptyMap(), gives = emptyMap(),
            splitMode = if (draft.splitMode == SplitMode.ITEMS) SplitMode.ITEMS else SplitMode.EQUAL,
            subtotal = rescale(draft.subtotal),
            items = draft.items.map { it.copy(people = people.toSet(), unitPrice = rescale(it.unitPrice)) },
        )
    }

    fun setGroup(id: Long?) {
        val ledger = state.value?.ledger ?: return
        edit { if (id == groupId) this else withGroup(this, ledger, id) }
    }

    /** Switching modes starts from an even split, so the numbers add up before anything is typed. */
    fun setMode(mode: SplitMode) = edit {
        if (mode == splitMode) return@edit this
        val everyone = groupId?.let { state.value?.ledger?.members(it)?.map { p -> p.id } } ?: people
        // The one person money was given to says nothing about who a split is between.
        val people = when {
            mode == SplitMode.GIVEN -> (everyone - payers.keys).let { if (it.size == 1) it else emptyList() }
            splitMode == SplitMode.GIVEN -> everyone
            mode == SplitMode.ITEMS -> (people + everyone).distinct()
            else -> people
        }
        val even = List(people.size) { 1L }
        val inputs = when (mode) {
            SplitMode.EXACT -> people.zip(Money.allocate(subtotal, even)).toMap()
            SplitMode.PERCENT -> people.zip(Money.allocate(10_000, even)).toMap()
            SplitMode.SHARES -> people.associateWith { 100L }
            else -> emptyMap()
        }
        copy(
            splitMode = mode, inputs = inputs,
            subtotal = if (splitMode == SplitMode.ITEMS) items.sumOf { it.unitPrice * it.quantity } else subtotal,
            people = people,
            gives = if (mode == SplitMode.GIVEN) emptyMap() else gives,
        )
    }

    fun togglePerson(id: Long) = edit {
        when {
            splitMode == SplitMode.GIVEN -> copy(people = listOf(id))
            id in people -> copy(people = people - id, inputs = inputs - id, gives = gives - id)
            splitMode == SplitMode.SHARES -> copy(people = people + id, inputs = inputs + (id to 100L))
            else -> copy(people = people + id)
        }
    }

    /** Hands all of [from]'s part to [to], along with any that had been given to them. Null takes it back. */
    fun give(from: Long, to: Long?) = edit {
        copy(gives = if (to == null) gives - from else gives.mapValues { if (it.value == from) to else it.value } + (from to to))
    }

    fun setInput(id: Long, value: Long) = edit { copy(inputs = inputs + (id to value)) }

    fun putItem(index: Int, item: DraftItem) = edit {
        copy(items = if (index in items.indices) items.toMutableList().also { it[index] = item } else items + item)
    }

    fun removeItem(index: Int) = edit { copy(items = items.filterIndexed { i, _ -> i != index }) }

    fun setCharges(change: Charges.() -> Charges) = edit { copy(charges = charges.change()) }

    fun setRepeat(value: Frequency?) {
        repeat.value = value
    }

    private var saving = false

    /** Returns false if it was already being saved, so a double tap cannot add it twice. */
    suspend fun save(title: String): Boolean {
        val state = state.value ?: return false
        if (saving) return false
        saving = true
        try {
            val id = repository.saveExpense(state.draft.copy(title = title))
            state.repeat?.let { repository.startRecurring(id, it, 1) }
            return true
        } catch (e: Exception) {
            saving = false
            throw e
        }
    }
}
