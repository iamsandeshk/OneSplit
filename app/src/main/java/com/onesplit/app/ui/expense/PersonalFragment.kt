package com.onesplit.app.ui.expense

import android.os.Bundle
import android.view.View
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.onesplit.app.R
import com.onesplit.app.data.Ledger
import com.onesplit.app.data.Prefs
import com.onesplit.app.data.Repository
import com.onesplit.app.databinding.RowBudgetBinding
import com.onesplit.app.databinding.RowMonthBinding
import com.onesplit.app.domain.Money
import com.onesplit.app.ui.Click
import com.onesplit.app.ui.ListScreen
import com.onesplit.app.ui.Row
import com.onesplit.app.ui.Tone
import com.onesplit.app.ui.askText
import com.onesplit.app.ui.expenseRow
import com.onesplit.app.ui.home.HomeFragment
import com.onesplit.app.ui.model
import com.onesplit.app.ui.observe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import java.time.YearMonth
import java.time.format.DateTimeFormatter

class PersonalModel(repository: Repository, private val prefs: Prefs, saved: SavedStateHandle) : ViewModel() {
    data class State(val ledger: Ledger, val month: YearMonth, val budget: Long)

    /** Months before the current one. */
    val back = saved.getMutableStateFlow("back", 0)
    private val budget = MutableStateFlow(prefs.monthlyBudget)
    val currency get() = prefs.currency

    fun setBudget(value: Long) {
        prefs.monthlyBudget = value
        budget.value = value
    }

    val state = combine(repository.ledger.filterNotNull(), back, budget) { ledger, back, budget ->
        State(ledger, YearMonth.now().minusMonths(back.toLong()), budget)
    }
}

/** What the user has spent in a month: their own expenses, and their part of shared ones. */
class PersonalFragment : ListScreen() {
    override val hasFab = true
    private val model by model { app, handle -> PersonalModel(app.repository, app.prefs, handle) }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(R.string.my_spending))
        showFab(R.string.add_expense) { main.open(ExpenseEditFragment.new(null)) }
        observe(model.state, ::show)
    }

    private fun show(state: PersonalModel.State) {
        val days = state.month.atDay(1).toEpochDay()..state.month.atEndOfMonth().toEpochDay()
        val expenses = state.ledger.expenses.filter { it.date in days }
        val (personal, shared) = expenses.partition { it.groupId == null }
        val spent = expenses.filter { it.currency == model.currency }.sumOf(state.ledger::mySpend)
        val mine = shared.filter { state.ledger.mySpend(it) > 0 }
        adapter.submit(buildList {
            add(Row.Custom("month", R.layout.row_month, state.month, inCard = false, bind = Click { view ->
                RowMonthBinding.bind(view).run {
                    month.text = state.month.format(DateTimeFormatter.ofPattern("LLLL yyyy"))
                    previous.setOnClickListener { model.back.value++ }
                    next.setOnClickListener { model.back.value = (model.back.value - 1).coerceAtLeast(0) }
                    next.isEnabled = state.month < YearMonth.now()
                    next.alpha = if (next.isEnabled) 1f else 0.3f
                }
            }))
            add(Row.Custom("budget", R.layout.row_budget, Triple(spent, state.budget, model.currency), bind = Click { view ->
                HomeFragment.bindBudget(RowBudgetBinding.bind(view), spent, state.budget, model.currency)
                view.setOnClickListener { editBudget(state.budget) }
            }))
            if (expenses.isEmpty()) add(Row.Empty(R.drawable.ic_wallet, getString(R.string.nothing_spent), getString(R.string.nothing_spent_hint)))
            for ((title, list) in listOf(R.string.personal to personal, R.string.my_part_shared to mine)) {
                if (list.isEmpty()) continue
                add(Row.Header(getString(title)))
                list.mapTo(this) { expense ->
                    val row = expenseRow(requireContext(), state.ledger, expense) { main.open(ExpenseDetailFragment.of(it.id)) }
                    if (expense.groupId == null) row else row.copy(
                        subtitle = state.ledger.group[expense.groupId]?.name, tone = Tone.NORMAL,
                        end = Money.format(state.ledger.mySpend(expense), expense.currency),
                        endSub = getString(R.string.of_amount, Money.format(expense.total, expense.currency)),
                    )
                }
            }
        })
    }

    private fun editBudget(current: Long) = askText(
        R.string.monthly_budget, R.string.no_budget, if (current == 0L) "" else Money.plain(current, model.currency), number = true,
    ) { text ->
        val value = if (text.isEmpty()) 0 else Money.parse(text, model.currency)
        if (value == null) R.string.enter_amount else null.also { model.setBudget(value) }
    }
}
