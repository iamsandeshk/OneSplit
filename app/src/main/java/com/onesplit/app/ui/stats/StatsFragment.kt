package com.onesplit.app.ui.stats

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.onesplit.app.R
import com.onesplit.app.data.Category
import com.onesplit.app.data.Expense
import com.onesplit.app.data.Ledger
import com.onesplit.app.data.Prefs
import com.onesplit.app.data.Repository
import com.onesplit.app.databinding.RowChartBinding
import com.onesplit.app.databinding.RowShareBinding
import com.onesplit.app.domain.Money
import com.onesplit.app.domain.Statistics
import com.onesplit.app.ui.Avatar
import com.onesplit.app.ui.Click
import com.onesplit.app.ui.ListScreen
import com.onesplit.app.ui.Row
import com.onesplit.app.ui.label
import com.onesplit.app.ui.model
import com.onesplit.app.ui.observe
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** A group's whole spending, or the user's own part of everything when [groupId] is null. */
class StatsModel(repository: Repository, prefs: Prefs, saved: SavedStateHandle, private val groupId: Long?) : ViewModel() {
    data class State(
        val name: String?, val currency: String, val months: List<Pair<YearMonth, Long>>, val month: YearMonth, val total: Long,
        val categories: List<Pair<Category, Long>>,
        /** For a group: whose spending it was, and who paid for it. */
        val spenders: List<Pair<Long, Long>>, val payers: List<Pair<Long, Long>>, val ledger: Ledger,
    )

    /** How many months before the current one is selected. */
    val back = saved.getMutableStateFlow("back", 0)

    val state = combine(repository.ledger.filterNotNull(), back) { ledger, back ->
        val group = groupId?.let { ledger.group[it] }
        val currency = group?.currency ?: prefs.currency
        fun amount(e: Expense) = if (group == null) ledger.mySpend(e) else e.total
        val expenses = (if (group == null) ledger.expenses else ledger.expenses(group.id)).filter { it.currency == currency }
        val now = YearMonth.now()
        val month = now.minusMonths(back.toLong())
        val chosen = expenses.filter { YearMonth.from(LocalDate.ofEpochDay(it.date)) == month }
        val shares = if (group == null) emptyList() else chosen.flatMap { ledger.sharesOf[it.id].orEmpty() }
        State(
            group?.name, currency, Statistics.byMonth(expenses.map { LocalDate.ofEpochDay(it.date) to amount(it) }, now, MONTHS),
            month, chosen.sumOf(::amount), Statistics.ranked(chosen.map { it.category to amount(it) }),
            Statistics.ranked(shares.map { it.personId to it.owed }), Statistics.ranked(shares.map { it.personId to it.paid }), ledger,
        )
    }

    companion object {
        const val MONTHS = 6
    }
}

class StatsFragment : ListScreen() {
    private val model by model { app, handle ->
        StatsModel(app.repository, app.prefs, handle, requireArguments().getLong("group").takeIf { it != 0L })
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(R.string.statistics))
        observe(model.state, ::show)
    }

    private fun show(s: StatsModel.State) {
        setTitle(getString(R.string.statistics), s.name ?: getString(R.string.your_share_of_spending))
        val short = DateTimeFormatter.ofPattern("LLL")
        val long = DateTimeFormatter.ofPattern("LLLL yyyy")
        val bars = s.months.map { (month, value) ->
            val money = Money.format(value, s.currency)
            MonthChart.Bar(month.format(short), value, money, "${month.format(long)}, $money")
        }
        val selected = s.months.indexOfFirst { it.first == s.month }
        adapter.submit(buildList {
            add(Row.Custom("chart", R.layout.row_chart, bars to selected, bind = Click { view ->
                RowChartBinding.bind(view).run {
                    month.text = s.month.format(long)
                    total.text = Money.format(s.total, s.currency)
                    chart.show(bars, selected)
                    chart.onSelect = { model.back.value = bars.lastIndex - it }
                }
            }))
            if (s.total == 0L) add(Row.Empty(R.drawable.ic_chart, getString(R.string.nothing_spent), getString(R.string.no_stats_hint)))
            if (s.categories.isNotEmpty()) add(Row.Header(getString(R.string.by_category)))
            for ((category, value) in s.categories) add(share("category:$category", getString(category.label), Avatar.of(category), value, s))
            for ((title, list) in listOf(R.string.by_person to s.spenders, R.string.who_paid to s.payers)) {
                if (list.isEmpty()) continue
                add(Row.Header(getString(title)))
                for ((person, value) in list) {
                    val name = if (person == s.ledger.me?.id) getString(R.string.you) else s.ledger.name(person)
                    add(share("$title:$person", name, Avatar.of(s.ledger.person[person]), value, s))
                }
            }
        })
    }

    private fun share(key: String, title: String, avatar: Avatar, value: Long, s: StatsModel.State): Row {
        val part = value.toDouble() / s.total
        return Row.Custom(key, R.layout.row_share, listOf(title, avatar, value, s.total), joins = true, bind = Click { view ->
            RowShareBinding.bind(view).let {
                it.avatar.avatar = avatar
                it.title.text = title
                it.amount.text = Money.format(value, s.currency)
                it.percent.text = getString(R.string.percent_value, (part * 100).let { p -> if (p < 1) "<1" else "%.0f".format(p) })
                it.bar.progress = (part * 1000).toInt()
            }
        })
    }

    companion object {
        fun of(groupId: Long?) = StatsFragment().apply { arguments = bundleOf("group" to (groupId ?: 0L)) }
    }
}
