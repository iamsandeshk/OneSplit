package com.onesplit.app.ui.groups

import android.os.Bundle
import android.view.View
import com.onesplit.app.R
import com.onesplit.app.app
import com.onesplit.app.data.Group
import com.onesplit.app.data.Ledger
import com.onesplit.app.data.pinned
import com.onesplit.app.domain.Money
import com.onesplit.app.ui.Avatar
import com.onesplit.app.ui.ListScreen
import com.onesplit.app.ui.Row
import com.onesplit.app.ui.Tone
import com.onesplit.app.ui.choose
import com.onesplit.app.ui.click
import com.onesplit.app.ui.icon
import com.onesplit.app.ui.observe
import com.onesplit.app.ui.toast
import com.onesplit.app.ui.tone
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.abs

class GroupsFragment : ListScreen() {
    override val isTab = true
    override val hasFab = true

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(R.string.groups))
        showFab(R.string.new_group) { main.open(GroupEditFragment.of(0)) }
        val app = requireContext().app
        observe(app.repository.ledger.filterNotNull().combine(app.prefs.watch { pinnedGroup }, ::Pair)) { (ledger, pin) -> show(ledger, ledger.pinned(pin)) }
    }

    private fun show(ledger: Ledger, pinned: Group?) {
        val (archived, active) = ledger.groups.partition { it.archived }
        setTitle(getString(R.string.groups), resources.getQuantityString(R.plurals.groups_count, active.size, active.size).takeIf { active.isNotEmpty() })
        adapter.submit(buildList {
            if (ledger.groups.isEmpty()) {
                add(Row.Empty(R.drawable.ic_groups, getString(R.string.no_groups), getString(R.string.no_groups_hint), getString(R.string.new_group), click { main.open(GroupEditFragment.of(0)) }))
            }
            if (active.isNotEmpty()) {
                add(Row.Item(
                    "pin", getString(R.string.pinned_group), getString(if (pinned == null) R.string.pin_hint else R.string.pinned_hint),
                    Avatar(icon = R.drawable.ic_pin), end = pinned?.name ?: getString(R.string.none), tone = Tone.ACCENT, alone = true,
                    onClick = click {
                        choose(R.string.pinned_group, listOf(null) + active, pinned, { it?.name ?: getString(R.string.none) }) { pin(it) }
                    },
                ))
            }
            active.sortedByDescending { group -> ledger.expenses(group.id).firstOrNull()?.createdAt ?: group.createdAt }
                .mapTo(this) { row(ledger, it) }
            if (archived.isNotEmpty()) {
                add(Row.Header(getString(R.string.archived)))
                archived.mapTo(this) { row(ledger, it) }
            }
        })
    }

    private fun pin(group: Group?) {
        requireContext().app.prefs.pinnedGroup = group?.id ?: 0
    }

    private fun togglePin(group: Group) {
        val app = requireContext().app
        val pinned = app.prefs.pinnedGroup == group.id
        pin(group.takeIf { !pinned })
        app.toast(if (pinned) R.string.group_unpinned else R.string.group_pinned)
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
            onLongClick = if (group.archived) null else click { togglePin(group) },
        )
    }
}
