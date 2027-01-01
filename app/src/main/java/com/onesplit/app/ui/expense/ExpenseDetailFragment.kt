package com.onesplit.app.ui.expense

import android.os.Bundle
import android.view.MenuItem
import android.view.View
import androidx.core.os.bundleOf
import androidx.lifecycle.lifecycleScope
import com.onesplit.app.R
import com.onesplit.app.app
import com.onesplit.app.data.ExpenseItem
import com.onesplit.app.data.Ledger
import com.onesplit.app.databinding.RowTotalBinding
import com.onesplit.app.domain.Adjustment
import com.onesplit.app.domain.Money
import com.onesplit.app.domain.SplitCalculator
import com.onesplit.app.domain.SplitMode
import com.onesplit.app.ui.Avatar
import com.onesplit.app.ui.Click
import com.onesplit.app.ui.ListScreen
import com.onesplit.app.ui.Row
import com.onesplit.app.ui.click
import com.onesplit.app.ui.confirm
import com.onesplit.app.ui.icon
import com.onesplit.app.ui.label
import com.onesplit.app.ui.more.AccountFragment
import com.onesplit.app.ui.observe
import com.onesplit.app.ui.relativeDay
import java.time.LocalDate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class ExpenseDetailFragment : ListScreen() {
    override val menu = R.menu.expense
    private val id get() = requireArguments().getLong("id")
    private val repository get() = requireContext().app.repository

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        observe(repository.ledger.filterNotNull().map { it to repository.items(id) }) { (ledger, items) -> show(ledger, items) }
    }

    override fun onMenuItem(item: MenuItem): Boolean {
        if (item.itemId == R.id.edit) main.open(ExpenseEditFragment.edit(id))
        else confirm(R.string.delete_expense, R.string.delete_expense_message, R.string.delete) {
            main.lifecycleScope.launch { repository.deleteExpense(id) }
        }
        return true
    }

    private fun show(ledger: Ledger, items: List<ExpenseItem>) {
        val expense = ledger.expense[id] ?: return main.back()
        fun money(amount: Long) = Money.format(amount, expense.currency)
        fun name(person: Long) = if (person == ledger.me?.id) getString(R.string.you) else ledger.name(person)
        setTitle(expense.title, money(expense.total))
        val shares = ledger.sharesOf[id].orEmpty()
        val group = expense.groupId?.let { ledger.group[it] }
        adapter.submit(buildList {
            val summary = "${getString(expense.category.label)} · ${requireContext().relativeDay(LocalDate.ofEpochDay(expense.date))}"
            add(Row.Custom("total", R.layout.row_total, listOf(summary, expense.total, expense.category), bind = Click { view ->
                RowTotalBinding.bind(view).run {
                    label.text = summary
                    amount.text = money(expense.total)
                    avatar.avatar = Avatar.of(expense.category)
                }
            }))
            add(Row.Item("group", group?.name ?: getString(R.string.personal), avatar = Avatar(icon = group?.kind?.icon ?: R.drawable.ic_person, hue = group?.kind?.ordinal ?: 0)))
            expense.accountId?.let { ledger.account[it] }?.let { account ->
                add(Row.Item("account", account.name, getString(R.string.paid_from), Avatar.of(account), onClick = click { main.open(AccountFragment.of(account.id)) }))
            }
            if (group != null) {
                add(Row.Header(getString(R.string.paid_by)))
                shares.filter { it.paid > 0 }.mapTo(this) {
                    Row.Item("paid:${it.personId}", name(it.personId), avatar = Avatar.of(ledger.person[it.personId]), end = money(it.paid))
                }
                add(Row.Header(if (expense.splitMode == SplitMode.GIVEN) getString(R.string.split_given) else getString(R.string.split_heading, getString(expense.splitMode.label).lowercase())))
                fun inSentence(person: Long) = name(person).let { if (person == ledger.me?.id) it.lowercase() else it }
                shares.filter { it.included || it.owed > 0 }.mapTo(this) {
                    val from = shares.filter { other -> other.givenTo == it.personId }
                    val given = it.givenTo?.let { to -> getString(R.string.given_to, inSentence(to)) }
                        ?: from.takeIf { from.isNotEmpty() }?.let { getString(R.string.includes_share_of, from.joinToString { f -> inSentence(f.personId) }) }
                    Row.Item("owed:${it.personId}", name(it.personId), given, avatar = Avatar.of(ledger.person[it.personId]), end = money(it.owed))
                }
            }
            if (items.isNotEmpty()) {
                add(Row.Header(getString(R.string.items)))
                items.mapTo(this) { item ->
                    Row.Item(
                        "item:${item.id}", if (item.quantity > 1) "${item.quantity} × ${item.name}" else item.name,
                        item.peopleIds().takeIf { group != null }?.joinToString { name(it) }, end = money(item.unitPrice * item.quantity),
                    )
                }
            }
            val charges = expense.charges.toDomain()
            if (!charges.isEmpty) {
                val totals = SplitCalculator.totals(expense.subtotal, charges)
                add(Row.Header(getString(R.string.bill)))
                add(Row.Item("subtotal", getString(R.string.subtotal), end = money(totals.subtotal)))
                fun charge(label: Int, value: Adjustment, amount: String) {
                    if (!value.isZero) add(Row.Item("charge:$label", getString(label), if (value.percent) "${Money.formatHundredths(value.value)}%" else null, end = amount))
                }
                charge(R.string.discount, charges.discount, "−" + money(totals.discount))
                charge(R.string.service_charge, charges.service, money(totals.service))
                charge(R.string.tax, charges.tax, money(totals.tax))
                charge(R.string.tip, charges.tip, money(totals.tip))
                add(Row.Item("grand", getString(R.string.total), end = money(totals.total)))
            }
            if (expense.notes.isNotEmpty()) {
                add(Row.Header(getString(R.string.notes)))
                add(Row.Item("notes", expense.notes))
            }
        })
    }

    companion object {
        fun of(id: Long) = ExpenseDetailFragment().apply { arguments = bundleOf("id" to id) }
    }
}
