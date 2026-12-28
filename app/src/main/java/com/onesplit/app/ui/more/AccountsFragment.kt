package com.onesplit.app.ui.more

import android.os.Bundle
import android.view.MenuItem
import android.view.View
import androidx.core.os.bundleOf
import androidx.lifecycle.lifecycleScope
import com.onesplit.app.R
import com.onesplit.app.app
import com.onesplit.app.data.Expense
import com.onesplit.app.data.Ledger
import com.onesplit.app.data.Settlement
import com.onesplit.app.databinding.RowTotalBinding
import com.onesplit.app.domain.Money
import com.onesplit.app.ui.Avatar
import com.onesplit.app.ui.Click
import com.onesplit.app.ui.ListScreen
import com.onesplit.app.ui.Row
import com.onesplit.app.ui.Tone
import com.onesplit.app.ui.click
import com.onesplit.app.ui.confirm
import com.onesplit.app.ui.expense.ExpenseDetailFragment
import com.onesplit.app.ui.groups.GroupDetailFragment
import com.onesplit.app.ui.label
import com.onesplit.app.ui.observe
import com.onesplit.app.ui.relativeDay
import com.onesplit.app.ui.toneColor
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.time.LocalDate

class AccountsFragment : ListScreen() {
    override val menu = R.menu.add

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        screen.toolbar.menu.findItem(R.id.add).setTitle(R.string.add_account)
        setTitle(getString(R.string.accounts))
        observe(requireContext().app.repository.ledger.filterNotNull()) { ledger ->
            adapter.submit(
                if (ledger.accounts.isEmpty()) listOf(Row.Empty(R.drawable.ic_wallet, getString(R.string.no_accounts), getString(R.string.no_accounts_hint)))
                else ledger.accounts.map { account ->
                    val balance = ledger.balance(account.id)
                    Row.Item(
                        account.id, account.name, getString(account.kind.label), Avatar.of(account), Money.format(balance, account.currency),
                        tone = if (balance < 0) Tone.NEGATIVE else Tone.NORMAL,
                        onClick = click { main.open(AccountFragment.of(account.id)) },
                    )
                }
            )
        }
    }

    override fun onMenuItem(item: MenuItem): Boolean {
        main.open(AccountEditFragment.of(0))
        return true
    }
}

/** One account: its balance, and everything that went through it. */
class AccountFragment : ListScreen() {
    override val menu = R.menu.expense
    private val id get() = requireArguments().getLong("id")
    private val repository get() = requireContext().app.repository

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        observe(repository.ledger.filterNotNull(), ::show)
    }

    override fun onMenuItem(item: MenuItem): Boolean {
        if (item.itemId == R.id.edit) main.open(AccountEditFragment.of(id))
        else confirm(R.string.delete_account, R.string.delete_account_message, R.string.delete) {
            main.lifecycleScope.launch { repository.deleteAccount(id) }
        }
        return true
    }

    private fun show(ledger: Ledger) {
        val account = ledger.account[id] ?: return main.back()
        val balance = ledger.balance(id)
        setTitle(account.name)
        val moves = (ledger.expenses.filter { it.accountId == id }.map { Triple(it.date, it.createdAt, expense(ledger, it)) } +
            ledger.settlements.filter { it.accountId == id }.map { Triple(it.date, it.createdAt, payment(ledger, it)) })
            .sortedWith(compareByDescending<Triple<Long, Long, Row.Item>> { it.first }.thenByDescending { it.second })
        adapter.submit(buildList {
            add(Row.Custom("total", R.layout.row_total, listOf(account, balance), bind = Click { view ->
                RowTotalBinding.bind(view).run {
                    label.text = getString(R.string.account_balance, getString(account.kind.label))
                    amount.text = Money.format(balance, account.currency)
                    amount.setTextColor(view.context.toneColor(if (balance < 0) Tone.NEGATIVE else Tone.NORMAL))
                    avatar.avatar = Avatar.of(account)
                }
            }))
            add(Row.Header(getString(R.string.account_history)))
            moves.mapTo(this) { it.third }
            add(Row.Item("opening", getString(R.string.opening_balance), end = Money.format(account.opening, account.currency)))
        })
    }

    private fun day(date: Long) = requireContext().relativeDay(LocalDate.ofEpochDay(date))

    private fun expense(ledger: Ledger, expense: Expense) = Row.Item(
        "expense:${expense.id}", expense.title,
        "${expense.groupId?.let { ledger.group[it]?.name } ?: getString(R.string.personal)} · ${day(expense.date)}",
        Avatar.of(expense.category), Money.format(ledger.accountChange(expense), expense.currency),
        onClick = click { main.open(ExpenseDetailFragment.of(expense.id)) },
    )

    private fun payment(ledger: Ledger, payment: Settlement): Row.Item {
        val change = ledger.accountChange(payment)
        return Row.Item(
            "payment:${payment.id}",
            if (change > 0) getString(R.string.person_paid_you, ledger.name(payment.fromId)) else getString(R.string.you_paid, ledger.name(payment.toId)),
            "${ledger.group[payment.groupId]?.name.orEmpty()} · ${day(payment.date)}",
            Avatar(icon = R.drawable.ic_settle, hue = 2), (if (change > 0) "+" else "") + Money.format(change, payment.currency),
            tone = if (change > 0) Tone.POSITIVE else Tone.NORMAL,
            onClick = click { main.open(GroupDetailFragment.of(payment.groupId, true)) },
        )
    }

    companion object {
        fun of(id: Long) = AccountFragment().apply { arguments = bundleOf("id" to id) }
    }
}
