package com.onesplit.app.ui.more

import android.os.Bundle
import android.view.View
import com.onesplit.app.R
import com.onesplit.app.ui.Avatar
import com.onesplit.app.ui.ListScreen
import com.onesplit.app.ui.Row
import com.onesplit.app.ui.click
import com.onesplit.app.ui.expense.RecurringFragment
import com.onesplit.app.ui.groups.PeopleFragment
import com.onesplit.app.ui.stats.StatsFragment

class MoreFragment : ListScreen() {
    override val isTab = true

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(R.string.more))
        adapter.submit(listOf(
            row(R.string.people, R.string.people_hint, R.drawable.ic_person, 0) { main.open(PeopleFragment()) },
            row(R.string.groups, R.string.groups_hint, R.drawable.ic_groups, 1) { main.selectTab(R.id.tab_groups) },
            row(R.string.accounts, R.string.accounts_hint, R.drawable.ic_wallet, 2) { main.open(AccountsFragment()) },
            row(R.string.statistics, R.string.statistics_hint, R.drawable.ic_chart, 4) { main.open(StatsFragment.of(null)) },
            row(R.string.recurring, R.string.recurring_hint, R.drawable.ic_repeat, 3) { main.open(RecurringFragment()) },
        ))
    }

    private fun row(title: Int, hint: Int, icon: Int, hue: Int, open: () -> Unit) =
        Row.Item(title, getString(title), getString(hint), Avatar(icon = icon, hue = hue), onClick = click(open))
}
