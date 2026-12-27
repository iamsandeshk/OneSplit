package com.onesplit.app.ui.groups

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.lifecycle.lifecycleScope
import com.google.android.material.tabs.TabLayout
import com.onesplit.app.R
import com.onesplit.app.app
import com.onesplit.app.data.Group
import com.onesplit.app.data.Ledger
import com.onesplit.app.databinding.ContentGroupBinding
import com.onesplit.app.domain.Money
import com.onesplit.app.ui.Avatar
import com.onesplit.app.ui.Row
import com.onesplit.app.ui.RowAdapter
import com.onesplit.app.ui.ScreenFragment
import com.onesplit.app.ui.Tone
import com.onesplit.app.ui.balanceText
import com.onesplit.app.ui.click
import com.onesplit.app.ui.confirm
import com.onesplit.app.ui.expense.ExpenseDetailFragment
import com.onesplit.app.ui.expense.ExpenseEditFragment
import com.onesplit.app.ui.expense.ReminderDialogs
import com.onesplit.app.ui.expenseRow
import com.onesplit.app.ui.label
import com.onesplit.app.ui.medium
import com.onesplit.app.ui.observe
import com.onesplit.app.ui.padForBottomInsets
import com.onesplit.app.ui.settle.SettleFragment
import com.onesplit.app.ui.setUpRows
import com.onesplit.app.ui.showIf
import com.onesplit.app.ui.stats.StatsFragment
import com.onesplit.app.ui.tone
import com.onesplit.app.util.Exporter
import com.onesplit.app.util.PaymentMessage
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.abs

class GroupDetailFragment : ScreenFragment() {
    override val menu = R.menu.group
    private val groupId get() = requireArguments().getLong(ID)
    private val repository get() = requireContext().app.repository
    private var binding: ContentGroupBinding? = null
    private val expenses = RowAdapter()
    private val balances = RowAdapter()
    private var group: Group? = null
    private var tab = 0

    override fun createContent(inflater: LayoutInflater, parent: FrameLayout): View {
        val binding = ContentGroupBinding.inflate(inflater, parent, false)
        this.binding = binding
        binding.expenses.setUpRows(expenses)
        binding.balances.setUpRows(balances)
        binding.expenses.padForBottomInsets()
        binding.balances.padForBottomInsets()
        return binding.root
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tab = savedInstanceState?.getInt(TAB) ?: requireArguments().getInt(TAB)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = binding!!
        binding.tabs.seslSetSubTabStyle()
        for (title in listOf(R.string.expenses, R.string.balances)) {
            binding.tabs.addTab(binding.tabs.newTab().setText(title), false)
        }
        binding.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(selected: TabLayout.Tab) = showTab(selected.position)
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        binding.tabs.getTabAt(tab)!!.select()
        showTab(tab)
        showFab(R.string.add_expense) { main.open(ExpenseEditFragment.new(groupId)) }
        observe(repository.ledger.filterNotNull(), ::show)
    }

    private fun showTab(position: Int) {
        tab = position
        binding?.expenses?.showIf(position == 0)
        binding?.balances?.showIf(position == 1)
    }

    private fun show(ledger: Ledger) {
        val group = ledger.group[groupId] ?: return main.back()
        this.group = group
        setTitle(group.name, balanceText(requireContext(), ledger.myNet(groupId), group.currency))
        screen.toolbar.menu.findItem(R.id.archive).setTitle(if (group.archived) R.string.unarchive else R.string.archive)
        expenses.submit(expenseRows(ledger))
        balances.submit(balanceRows(ledger, group))
    }

    private fun expenseRows(ledger: Ledger): List<Row> = buildList {
        val list = ledger.expenses(groupId)
        if (list.isEmpty()) add(Row.Empty(R.drawable.ic_receipt, getString(R.string.no_expenses), getString(R.string.no_group_expenses_hint)))
        val format = DateTimeFormatter.ofPattern("LLLL yyyy")
        list.groupBy { YearMonth.from(LocalDate.ofEpochDay(it.date)) }.forEach { (month, items) ->
            add(Row.Header(month.format(format)))
            items.mapTo(this) { expense ->
                expenseRow(requireContext(), ledger, expense) { main.open(ExpenseDetailFragment.of(it.id)) }
            }
        }
    }

    private fun balanceRows(ledger: Ledger, group: Group): List<Row> = buildList {
        val me = ledger.me?.id
        fun name(id: Long) = if (id == me) getString(R.string.you) else ledger.name(id)
        val transfers = ledger.transfers(group).sortedByDescending { it.from == me || it.to == me }
        add(Row.Header(getString(if (group.simplify) R.string.payments_simplified else R.string.payments_direct)))
        if (transfers.isEmpty()) add(Row.Item("even", getString(R.string.everyone_even), avatar = Avatar(icon = R.drawable.ic_check, hue = 2)))
        for (t in transfers) {
            val mine = t.from == me || t.to == me
            val title = when (me) {
                t.from -> getString(R.string.you_pay_person, ledger.name(t.to))
                t.to -> getString(R.string.person_pays_you, ledger.name(t.from))
                else -> getString(R.string.person_pays_person, ledger.name(t.from), ledger.name(t.to))
            }
            add(Row.Item(
                "transfer:${t.from}:${t.to}", title, getString(if (mine) R.string.tap_to_settle else R.string.tap_to_record),
                Avatar.of(ledger.person[if (t.from == me) t.to else t.from]), Money.format(t.amount, group.currency),
                tone = if (t.to == me) Tone.POSITIVE else if (t.from == me) Tone.NEGATIVE else Tone.NORMAL,
                onClick = click { transferActions(title, t.from, t.to, t.amount, if (mine) (if (t.from == me) t.to else t.from) else null) },
            ))
        }
        add(Row.Header(getString(R.string.members)))
        val net = ledger.net(groupId)
        // Someone removed from the group keeps showing here for as long as money is outstanding.
        val people = ledger.members(groupId) + net.filterValues { it != 0L }.keys.mapNotNull { ledger.person[it] }
        for (person in people.distinct()) {
            val amount = net[person.id] ?: 0
            add(Row.Item(
                "member:${person.id}", name(person.id), avatar = Avatar.of(person),
                end = if (amount == 0L) null else Money.format(abs(amount), group.currency),
                endSub = getString(
                    when {
                        amount > 0 -> if (person.isMe) R.string.you_are_owed else R.string.is_owed
                        amount < 0 -> if (person.isMe) R.string.you_owe else R.string.owes
                        else -> R.string.settled_up
                    }
                ),
                tone = tone(amount),
            ))
        }
        val payments = ledger.settlements(groupId)
        if (payments.isNotEmpty()) add(Row.Header(getString(R.string.payment_history)))
        for (p in payments) {
            add(Row.Item(
                "payment:${p.id}", getString(R.string.person_paid_person, name(p.fromId), name(p.toId)),
                "${LocalDate.ofEpochDay(p.date).medium()} · ${getString(p.method.label)}",
                Avatar(icon = R.drawable.ic_settle, hue = 2), Money.format(p.amount, p.currency),
                onClick = click {
                    confirm(R.string.delete_payment, R.string.delete_payment_message, R.string.delete) {
                        main.lifecycleScope.launch { repository.deleteSettlement(p.id) }
                    }
                },
            ))
        }
    }

    private fun transferActions(title: String, from: Long, to: Long, amount: Long, remindAbout: Long?) {
        val settle = { main.open(SettleFragment.of(groupId, from, to, amount)) }
        if (remindAbout == null) return settle()
        val actions = listOfNotNull<Pair<Int, () -> Unit>>(
            R.string.settle_up to settle,
            (R.string.send_message to { sendMessage(from, amount) }).takeIf { remindAbout == from },
            R.string.remind_me to { ReminderDialogs.add(this, groupId, remindAbout) },
        )
        AlertDialog.Builder(requireContext()).setTitle(title)
            .setItems(actions.map { getString(it.first) }.toTypedArray()) { _, which -> actions[which].second() }
            .show()
    }

    private fun sendMessage(to: Long, amount: Long) {
        val ledger = repository.ledger.value ?: return
        val group = group ?: return
        startActivity(Intent.createChooser(PaymentMessage.intent(requireContext(), ledger.name(to), ledger.me, amount, group.currency, group.name), null))
    }

    override fun onMenuItem(item: MenuItem): Boolean {
        val group = group ?: return false
        when (item.itemId) {
            R.id.edit -> main.open(GroupEditFragment.of(groupId))
            R.id.statistics -> main.open(StatsFragment.of(groupId))
            R.id.export_pdf -> Exporter.sharePdf(main, groupId)
            R.id.export_csv -> Exporter.shareCsv(main, groupId)
            R.id.archive -> main.lifecycleScope.launch {
                repository.saveGroup(group.copy(archived = !group.archived), repository.snapshot().members(groupId).map { it.id })
            }
            R.id.delete -> confirm(R.string.delete_group, R.string.delete_group_message, R.string.delete) {
                main.lifecycleScope.launch { repository.deleteGroup(groupId) }
            }
            else -> return false
        }
        return true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(TAB, tab)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
    }

    companion object {
        private const val ID = "id"
        private const val TAB = "tab"
        fun of(id: Long, balances: Boolean = false) = GroupDetailFragment().apply {
            arguments = bundleOf(ID to id, TAB to if (balances) 1 else 0)
        }
    }
}
