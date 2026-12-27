package com.onesplit.app.ui.activity

import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.widget.SearchView
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import com.onesplit.app.R
import com.onesplit.app.app
import com.onesplit.app.data.ActivityEvent
import com.onesplit.app.data.EventType
import com.onesplit.app.data.Ledger
import com.onesplit.app.data.Repository
import com.onesplit.app.databinding.ContentActivityBinding
import com.onesplit.app.domain.Money
import com.onesplit.app.ui.Avatar
import com.onesplit.app.ui.Row
import com.onesplit.app.ui.RowAdapter
import com.onesplit.app.ui.ScreenFragment
import com.onesplit.app.ui.click
import com.onesplit.app.ui.confirm
import com.onesplit.app.ui.expense.ExpenseDetailFragment
import com.onesplit.app.ui.groups.GroupDetailFragment
import com.onesplit.app.ui.model
import com.onesplit.app.ui.observe
import com.onesplit.app.ui.padForBottomInsets
import com.onesplit.app.ui.relativeDay
import com.onesplit.app.ui.setUpRows
import com.onesplit.app.ui.stats.StatsFragment
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ActivityModel(repository: Repository, saved: SavedStateHandle) : ViewModel() {
    enum class Filter(val label: Int, vararg val types: EventType) {
        ALL(R.string.all, *EventType.entries.toTypedArray()),
        EXPENSES(R.string.expenses, EventType.EXPENSE_ADDED, EventType.EXPENSE_EDITED, EventType.EXPENSE_DELETED, EventType.EXPENSE_RECURRED),
        PAYMENTS(R.string.payments, EventType.SETTLED, EventType.SETTLEMENT_DELETED),
        GROUPS(R.string.groups, EventType.GROUP_CREATED),
    }

    data class State(val ledger: Ledger, val events: List<ActivityEvent>, val any: Boolean)

    val query = saved.getMutableStateFlow("query", "")
    val filter = saved.getMutableStateFlow("filter", Filter.ALL)
    val state = combine(repository.ledger.filterNotNull(), repository.activity, query, filter) { ledger, events, query, filter ->
        val words = query.trim()
        State(ledger, events.filter { event ->
            event.type in filter.types && (words.isEmpty() || event.title.contains(words, true) || event.groupName.contains(words, true))
        }, events.isNotEmpty())
    }
}

class ActivityFragment : ScreenFragment() {
    override val isTab = true
    override val menu = R.menu.activity
    private val model by model { app, handle -> ActivityModel(app.repository, handle) }
    private var binding: ContentActivityBinding? = null
    private val adapter = RowAdapter().apply {
        stateRestorationPolicy = RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    override fun createContent(inflater: LayoutInflater, parent: FrameLayout): View {
        val b = ContentActivityBinding.inflate(inflater, parent, false).also { binding = it }
        b.list.setUpRows(adapter)
        b.list.padForBottomInsets(isTab = true)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(R.string.activity))
        val b = binding!!
        b.tabs.seslSetSubTabStyle()
        // Equal widths would cut the longest label short on a small phone.
        if (resources.configuration.screenWidthDp < 360) b.tabs.tabMode = TabLayout.MODE_SCROLLABLE
        for (filter in ActivityModel.Filter.entries) b.tabs.addTab(b.tabs.newTab().setText(filter.label), filter == model.filter.value)
        b.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) { model.filter.value = ActivityModel.Filter.entries[tab.position] }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        b.search.findViewById<TextView>(androidx.appcompat.R.id.search_src_text).run {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.DEFAULT
        }
        b.search.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String) = false.also { b.search.clearFocus() }
            override fun onQueryTextChange(text: String) = true.also { model.query.value = text }
        })
        observe(model.state, ::show)
    }

    override fun onMenuItem(item: MenuItem): Boolean {
        if (item.itemId == R.id.statistics) main.open(StatsFragment.of(null))
        else confirm(R.string.clear_history, R.string.clear_history_message, R.string.clear) {
            main.lifecycleScope.launch { requireContext().app.repository.clearActivity() }
        }
        return true
    }

    private fun show(state: ActivityModel.State) {
        adapter.submit(buildList {
            if (state.events.isEmpty()) add(
                if (state.any) Row.Empty(R.drawable.ic_search, getString(R.string.no_results), getString(R.string.no_results_hint))
                else Row.Empty(R.drawable.ic_activity, getString(R.string.no_activity), getString(R.string.no_activity_hint))
            )
            state.events.groupBy { Instant.ofEpochMilli(it.at).atZone(ZoneId.systemDefault()).toLocalDate() }.forEach { (day, events) ->
                add(Row.Header(requireContext().relativeDay(day, LocalDate.now())))
                events.mapTo(this) { row(state.ledger, it) }
            }
        })
    }

    private fun row(ledger: Ledger, event: ActivityEvent): Row {
        val (label, icon, hue) = when (event.type) {
            EventType.EXPENSE_ADDED -> Triple(R.string.event_added, R.drawable.ic_add, 0)
            EventType.EXPENSE_EDITED -> Triple(R.string.event_edited, R.drawable.ic_edit, 1)
            EventType.EXPENSE_DELETED -> Triple(R.string.event_deleted, R.drawable.ic_delete, 6)
            EventType.EXPENSE_RECURRED -> Triple(R.string.event_recurred, R.drawable.ic_repeat, 5)
            EventType.SETTLED -> Triple(R.string.event_settled, R.drawable.ic_settle, 2)
            EventType.SETTLEMENT_DELETED -> Triple(R.string.event_settlement_deleted, R.drawable.ic_delete, 6)
            EventType.GROUP_CREATED -> Triple(R.string.event_group, R.drawable.ic_groups, 4)
        }
        val open = when {
            event.expenseId in ledger.expense -> click { main.open(ExpenseDetailFragment.of(event.expenseId!!)) }
            event.groupId in ledger.group -> click { main.open(GroupDetailFragment.of(event.groupId!!)) }
            else -> null
        }
        val where = event.groupName.takeIf { event.type != EventType.GROUP_CREATED }.orEmpty()
            .ifEmpty { if (event.groupId == null) getString(R.string.personal) else "" }
        return Row.Item(
            event.id, event.title, listOf(getString(label), where).filter { it.isNotEmpty() }.joinToString(" · "),
            Avatar(icon = icon, hue = hue), if (event.amount == 0L) null else Money.format(event.amount, event.currency), onClick = open,
        )
    }

    override fun onDestroyView() {
        binding?.list?.adapter = null
        binding = null
        super.onDestroyView()
    }
}
