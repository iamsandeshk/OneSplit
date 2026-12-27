package com.onesplit.app.ui.home

import android.os.Bundle
import android.view.View
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onesplit.app.R
import com.onesplit.app.data.Ledger
import com.onesplit.app.data.Prefs
import com.onesplit.app.data.Recurring
import com.onesplit.app.data.Reminder
import com.onesplit.app.data.Repository
import com.onesplit.app.databinding.RowBalanceBinding
import com.onesplit.app.databinding.RowBudgetBinding
import com.onesplit.app.databinding.RowShortcutsBinding
import com.onesplit.app.domain.Money
import com.onesplit.app.ui.Avatar
import com.onesplit.app.ui.Click
import com.onesplit.app.ui.ListScreen
import com.onesplit.app.ui.Row
import com.onesplit.app.ui.Tone
import com.onesplit.app.ui.balanceText
import com.onesplit.app.ui.click
import com.onesplit.app.ui.expense.ExpenseDetailFragment
import com.onesplit.app.ui.expense.ExpenseEditFragment
import com.onesplit.app.ui.expense.PersonalFragment
import com.onesplit.app.ui.expense.RecurringFragment
import com.onesplit.app.ui.expense.RemindersFragment
import com.onesplit.app.ui.expenseRow
import com.onesplit.app.ui.label
import com.onesplit.app.ui.model
import com.onesplit.app.ui.observe
import com.onesplit.app.ui.relativeDay
import com.onesplit.app.ui.scan.ScanFragment
import com.onesplit.app.ui.showIf
import com.onesplit.app.ui.stats.StatsFragment
import com.onesplit.app.ui.toneColor
import com.onesplit.app.ui.tone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class HomeModel(private val repository: Repository, private val prefs: Prefs) : ViewModel() {
    data class Upcoming(val rule: Recurring?, val reminder: Reminder?, val date: LocalDate)
    data class State(
        val ledger: Ledger,
        val balances: List<Pair<String, Ledger.Totals>>,
        val spent: Long,
        val budget: Long,
        val currency: String,
        val upcoming: List<Upcoming>,
    )

    private val settings = MutableStateFlow(prefs.monthlyBudget to prefs.currency)

    /** The budget and currency live in preferences, which can change while this tab is hidden. */
    fun refresh() {
        settings.value = prefs.monthlyBudget to prefs.currency
    }

    val state = combine(repository.ledger.filterNotNull(), repository.recurring, repository.reminders, settings) {
            ledger, recurring, reminders, (budget, currency) ->
        val month = YearMonth.now()
        val days = month.atDay(1).toEpochDay()..month.atEndOfMonth().toEpochDay()
        State(
            ledger,
            ledger.myTotals().toList().ifEmpty { listOf(currency to Ledger.Totals()) },
            ledger.expenses.filter { it.currency == currency && it.date in days }.sumOf(ledger::mySpend),
            budget, currency,
            (recurring.filter { it.active }.map { Upcoming(it, null, repository.nextDate(it)) } +
                reminders.map { Upcoming(null, it, Instant.ofEpochMilli(it.dueAt).atZone(ZoneId.systemDefault()).toLocalDate()) })
                .sortedBy { it.date }.take(3),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
}

class HomeFragment : ListScreen() {
    override val isTab = true
    override val hasFab = true
    private val model by model { app, _ -> HomeModel(app.repository, app.prefs) }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(R.string.app_name))
        showFab(R.string.add_expense) { main.open(ExpenseEditFragment.new(null)) }
        observe(model.state) { if (it != null) show(it) }
    }

    override fun onStart() {
        super.onStart()
        model.refresh()
    }

    private fun show(state: HomeModel.State) {
        val context = requireContext()
        val (currency, totals) = state.balances.first()
        setTitle(getString(R.string.app_name), balanceText(context, totals.net, currency))
        adapter.submit(buildList {
            for ((code, total) in state.balances) add(balance(code, total))
            add(shortcuts())
            add(Row.Header(getString(R.string.this_month)))
            add(budget(state))
            if (state.upcoming.isNotEmpty()) {
                add(Row.Header(getString(R.string.coming_up)))
                for (item in state.upcoming) add(upcoming(state.ledger, item))
            }
            val recent = state.ledger.expenses.take(8)
            if (recent.isEmpty()) {
                add(Row.Empty(R.drawable.ic_receipt, getString(R.string.no_expenses), getString(R.string.no_expenses_hint)))
            } else {
                add(Row.Header(getString(R.string.recent)))
                recent.mapTo(this) { expense ->
                    expenseRow(context, state.ledger, expense, showGroup = true) { main.open(ExpenseDetailFragment.of(it.id)) }
                }
            }
        })
    }

    private fun balance(currency: String, total: Ledger.Totals) = Row.Custom("balance:$currency", R.layout.row_balance, total, bind = Click { view ->
        RowBalanceBinding.bind(view).run {
            label.setText(if (total.net > 0) R.string.overall_owed else if (total.net < 0) R.string.overall_owe else R.string.overall_even)
            amount.text = Money.format(kotlin.math.abs(total.net), currency)
            amount.setTextColor(view.context.toneColor(if (total.net == 0L) Tone.NORMAL else tone(total.net)))
            owed.text = Money.format(total.owed, currency)
            owe.text = Money.format(total.owe, currency)
        }
    })

    private fun shortcuts() = Row.Custom("shortcuts", R.layout.row_shortcuts, null, bind = Click { view ->
        RowShortcutsBinding.bind(view).run {
            icon0.avatar = Avatar(icon = R.drawable.ic_camera, hue = 0)
            icon1.avatar = Avatar(icon = R.drawable.ic_wallet, hue = 2)
            icon2.avatar = Avatar(icon = R.drawable.ic_chart, hue = 4)
            icon3.avatar = Avatar(icon = R.drawable.ic_repeat, hue = 1)
            scan.setOnClickListener { main.open(ScanFragment.new(null)) }
            personal.setOnClickListener { main.open(PersonalFragment()) }
            stats.setOnClickListener { main.open(StatsFragment.of(null)) }
            recurring.setOnClickListener { main.open(RecurringFragment()) }
        }
    })

    private fun budget(state: HomeModel.State): Row {
        val content = Triple(state.spent, state.budget, state.currency)
        return Row.Custom("budget", R.layout.row_budget, content, bind = Click { view ->
            bindBudget(RowBudgetBinding.bind(view), state.spent, state.budget, state.currency)
            view.setOnClickListener { main.open(PersonalFragment()) }
        })
    }

    private fun upcoming(ledger: Ledger, item: HomeModel.Upcoming): Row {
        val date = requireContext().relativeDay(item.date)
        item.rule?.let { rule ->
            return Row.Item(
                "rule:${rule.id}", rule.title, "$date · ${getString(rule.frequency.label)}", Avatar.of(rule.category),
                Money.format(rule.total, rule.currency), onClick = click { main.open(RecurringFragment()) },
            )
        }
        val reminder = item.reminder!!
        return Row.Item(
            "reminder:${reminder.id}", getString(R.string.settle_with, ledger.name(reminder.personId)),
            "$date · ${ledger.group[reminder.groupId]?.name.orEmpty()}", Avatar(icon = R.drawable.ic_bell, hue = 1),
            onClick = click { main.open(RemindersFragment()) },
        )
    }

    companion object {
        fun bindBudget(binding: RowBudgetBinding, spent: Long, budget: Long, currency: String) = binding.run {
            val context = root.context
            amount.text = Money.format(spent, currency)
            progress.showIf(budget > 0)
            progress.progress = if (budget > 0) (spent.toDouble() / budget * 1000).toInt().coerceIn(0, 1000) else 0
            status.text = when {
                budget <= 0 -> context.getString(R.string.your_share_of_spending)
                spent > budget -> context.getString(R.string.over_budget, Money.format(spent - budget, currency), Money.format(budget, currency))
                else -> context.getString(R.string.left_of_budget, Money.format(budget - spent, currency), Money.format(budget, currency))
            }
            status.setTextColor(context.toneColor(if (budget in 1 until spent) Tone.NEGATIVE else Tone.MUTED))
        }
    }
}
