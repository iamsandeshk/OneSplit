package com.onesplit.app.ui.groups

import android.os.Bundle
import android.view.MenuItem
import android.view.View
import com.onesplit.app.R
import com.onesplit.app.app
import com.onesplit.app.data.Group
import com.onesplit.app.data.Ledger
import com.onesplit.app.domain.Money
import com.onesplit.app.ui.Avatar
import com.onesplit.app.ui.ListScreen
import com.onesplit.app.ui.Row
import com.onesplit.app.ui.click
import com.onesplit.app.ui.icon
import com.onesplit.app.ui.observe
import com.onesplit.app.ui.tone
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.abs

class GroupsFragment : ListScreen() {
    override val isTab = true
    override val menu = R.menu.groups

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(R.string.groups))
        observe(requireContext().app.repository.ledger.filterNotNull(), ::show)
    }

    override fun onMenuItem(item: MenuItem): Boolean {
        main.open(if (item.itemId == R.id.people) PeopleFragment() else GroupEditFragment.of(0))
        return true
    }

    private fun show(ledger: Ledger) {
        val (archived, active) = ledger.groups.partition { it.archived }
        setTitle(getString(R.string.groups), resources.getQuantityString(R.plurals.groups_count, active.size, active.size).takeIf { active.isNotEmpty() })
        adapter.submit(buildList {
            if (ledger.groups.isEmpty()) {
                add(Row.Empty(R.drawable.ic_groups, getString(R.string.no_groups), getString(R.string.no_groups_hint)))
            }
            active.sortedByDescending { group -> ledger.expenses(group.id).firstOrNull()?.createdAt ?: group.createdAt }
                .mapTo(this) { row(ledger, it) }
            if (archived.isNotEmpty()) {
                add(Row.Header(getString(R.string.archived)))
                archived.mapTo(this) { row(ledger, it) }
            }
        })
    }

    private fun row(ledger: Ledger, group: Group): Row {
        val net = ledger.myNet(group.id)
        val names = ledger.members(group.id).filter { !it.isMe }.joinToString { it.name }
        return Row.Item(
            "group:${group.id}", group.name, names.ifEmpty { getString(R.string.only_you) },
            Avatar(icon = group.kind.icon, hue = group.kind.ordinal),
            end = if (net == 0L) null else Money.format(abs(net), group.currency),
            endSub = getString(if (net > 0) R.string.you_are_owed else if (net < 0) R.string.you_owe else R.string.settled_up),
            tone = tone(net),
            onClick = click { main.open(GroupDetailFragment.of(group.id)) },
        )
    }
}
