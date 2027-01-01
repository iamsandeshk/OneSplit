package com.onesplit.app.ui.expense

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.onesplit.app.R
import com.onesplit.app.data.Category
import com.onesplit.app.data.ExpenseDraft
import com.onesplit.app.databinding.ContentExpenseEditBinding
import com.onesplit.app.databinding.RowLineBinding
import com.onesplit.app.databinding.RowSplitBinding
import com.onesplit.app.domain.Adjustment
import com.onesplit.app.domain.Frequency
import com.onesplit.app.domain.Money
import com.onesplit.app.domain.SplitError
import com.onesplit.app.domain.SplitMode
import com.onesplit.app.ui.Avatar
import com.onesplit.app.ui.FormScreen
import com.onesplit.app.ui.Tone
import com.onesplit.app.ui.choose
import com.onesplit.app.ui.label
import com.onesplit.app.ui.model
import com.onesplit.app.ui.observe
import com.onesplit.app.ui.onText
import com.onesplit.app.ui.pickDate
import com.onesplit.app.ui.relativeDay
import com.onesplit.app.ui.setTextIfChanged
import com.onesplit.app.ui.showIf
import com.onesplit.app.ui.toast
import com.onesplit.app.ui.toneColor
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.time.LocalDate

class ExpenseEditFragment : FormScreen() {
    private val id get() = requireArguments().getLong(ID)
    val model by model { app, handle ->
        val args = requireArguments()
        ExpenseEditModel(app.repository, app.prefs, handle, id, args.getLong(GROUP).takeIf { it != 0L }, args.getString(DRAFT))
    }
    private var binding: ContentExpenseEditBinding? = null
    override val changed get() = model.changed

    override fun createContent(inflater: LayoutInflater, parent: FrameLayout): View =
        ContentExpenseEditBinding.inflate(inflater, parent, false).also { binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(if (id == 0L) R.string.add_expense else R.string.edit_expense))
        val b = binding!!
        if (id == 0L && savedInstanceState == null && requireArguments().getString(DRAFT) == null) {
            b.amount.requestFocus()
            b.amount.post { WindowCompat.getInsetsController(main.window, b.amount).show(WindowInsetsCompat.Type.ime()) }
        }
        b.amount.onText { text ->
            model.edit { if (splitMode == SplitMode.ITEMS) this else copy(subtotal = Money.parse(text, currency) ?: 0) }
        }
        b.name.onText { model.edit { copy(title = it) } }
        b.notes.onText { model.edit { copy(notes = it) } }
        b.groupRow.setOnClickListener { chooseGroup() }
        b.categoryRow.setOnClickListener { withState { s ->
            choose(R.string.category, Category.entries, s.draft.category, { getString(it.label) }) { model.edit { copy(category = it) } }
        } }
        b.dateRow.setOnClickListener { withState { s ->
            pickDate(LocalDate.ofEpochDay(s.draft.date)) { model.edit { copy(date = it.toEpochDay()) } }
        } }
        b.accountRow.setOnClickListener { withState { s ->
            choose(R.string.account, listOf(null) + s.accounts, s.accounts.find { it.id == s.draft.accountId }, { it?.name ?: getString(R.string.none) }) {
                model.edit { copy(accountId = it?.id) }
            }
        } }
        b.payerRow.setOnClickListener { choosePayer() }
        b.modeRow.setOnClickListener { withState { s ->
            choose(R.string.split, SplitMode.entries, s.draft.splitMode, { getString(it.label) }, model::setMode)
        } }
        b.giveRow.setOnClickListener { chooseGiver() }
        b.addItem.setOnClickListener { ItemSheet.of(-1).show(childFragmentManager, null) }
        b.repeatRow.setOnClickListener { withState { s ->
            choose(R.string.repeat, listOf(null) + Frequency.entries, s.repeat, { getString(it?.label ?: R.string.never) }, model::setRepeat)
        } }
        b.repeatRow.showIf(id == 0L)
        b.repeatDivider.showIf(id == 0L)
        b.discountRow.setOnClickListener { withState { s ->
            ChargeDialog.show(this, R.string.discount, s.draft.charges.discount, s.draft.currency, listOf(5, 10, 15, 20, 50)) {
                model.setCharges { copy(discount = it) }
            }
        } }
        b.serviceRow.setOnClickListener { withState { s ->
            ChargeDialog.show(this, R.string.service_charge, s.draft.charges.service, s.draft.currency, listOf(5, 10, 15)) {
                model.setCharges { copy(service = it) }
            }
        } }
        b.taxRow.setOnClickListener { withState { s ->
            ChargeDialog.show(this, R.string.tax, s.draft.charges.tax, s.draft.currency, listOf(5, 12, 18, 28, 40)) {
                model.setCharges { copy(tax = it) }
            }
        } }
        b.tipRow.setOnClickListener { withState { s ->
            ChargeDialog.show(this, R.string.tip, s.draft.charges.tip, s.draft.currency, listOf(5, 10, 15, 20)) {
                model.setCharges { copy(tip = it) }
            }
        } }
        observe(model.state.filterNotNull(), ::show)
    }

    private fun withState(action: (ExpenseEditModel.State) -> Unit) = model.state.value?.let(action) ?: Unit

    private fun chooseGroup() = withState { s ->
        val groups = s.ledger.groups.filter { !it.archived || it.id == s.draft.groupId }
        choose(R.string.group, listOf(null) + groups, groups.find { it.id == s.draft.groupId }, { it?.name ?: getString(R.string.personal) }) {
            model.setGroup(it?.id)
        }
    }

    private fun choosePayer() = withState { s ->
        val options: List<Long?> = s.candidates + null
        choose(R.string.paid_by, options, s.draft.payers.keys.singleOrNull(), { it?.let { id -> personName(s, id) } ?: getString(R.string.several_people) }) {
            if (it == null) PayersSheet().show(childFragmentManager, null) else model.edit { copy(payers = mapOf(it to 0L)) }
        }
    }

    private fun chooseGiver() = withState { s ->
        choose(R.string.whose_share, s.draft.people, null, { person ->
            s.draft.gives[person]?.let { getString(R.string.gives_to, personName(s, person), personName(s, it)) } ?: personName(s, person)
        }) { giver ->
            // Someone who has given their own part away cannot take one on.
            val takers = s.candidates.filter { it != giver && it !in s.draft.gives }
            choose(R.string.give_share_to, listOf(null) + takers, s.draft.gives[giver], { it?.let { id -> personName(s, id) } ?: getString(R.string.nobody) }) {
                model.give(giver, it)
            }
        }
    }

    private fun personName(s: ExpenseEditModel.State, id: Long) = if (id == s.ledger.me?.id) getString(R.string.you) else s.ledger.name(id)

    private fun String.inSentence() = if (this == getString(R.string.you)) lowercase() else this

    private fun show(s: ExpenseEditModel.State) {
        val b = binding!!
        val draft = s.draft
        val byItem = draft.splitMode == SplitMode.ITEMS
        fun money(amount: Long) = Money.format(amount, draft.currency)

        b.currency.text = draft.currency
        b.amount.isEnabled = !byItem
        val amount = s.result.totals.subtotal
        // Leave what is being typed alone: "12." and "12" are the same amount.
        if ((Money.parse(b.amount.text.toString(), draft.currency) ?: 0) != amount) {
            b.amount.setText(if (amount == 0L) "" else Money.plain(amount, draft.currency))
        }
        b.name.setTextIfChanged(draft.title)
        b.notes.setTextIfChanged(draft.notes)
        b.group.text = draft.groupId?.let { s.ledger.group[it]?.name } ?: getString(R.string.personal)
        b.category.setText(draft.category.label)
        b.date.text = requireContext().relativeDay(LocalDate.ofEpochDay(draft.date))
        b.account.text = s.accounts.find { it.id == draft.accountId }?.name ?: getString(R.string.none)
        b.accountRow.showIf(s.accounts.isNotEmpty())
        b.accountDivider.showIf(s.accounts.isNotEmpty())
        b.repeat.setText(s.repeat?.label ?: R.string.never)

        val shared = draft.groupId != null
        b.splitSection.showIf(shared)
        b.payer.text = draft.payers.keys.singleOrNull()?.let { personName(s, it) }
            ?: getString(R.string.people_count, draft.payers.size)
        b.mode.setText(draft.splitMode.label)
        showPeople(s)
        // Only for expenses that already have one; a whole amount is given by choosing so as the split.
        b.giveRow.showIf(draft.gives.isNotEmpty())
        b.giveDivider.showIf(draft.gives.isNotEmpty())
        b.give.text = when (draft.gives.size) {
            0 -> getString(R.string.none)
            1 -> draft.gives.entries.single().let { (from, to) -> getString(R.string.gives_to, personName(s, from), personName(s, to)) }
            else -> getString(R.string.people_count, draft.gives.size)
        }
        b.itemsSection.showIf(byItem)
        if (byItem) showItems(s)

        val totals = s.result.totals
        fun charge(view: TextView, value: Adjustment, amount: Long, minus: Boolean = false) {
            view.text = when {
                value.isZero -> getString(R.string.none)
                value.percent -> "${Money.formatHundredths(value.value)}% · ${if (minus) "−" else ""}${money(amount)}"
                else -> "${if (minus) "−" else ""}${money(amount)}"
            }
        }
        charge(b.discount, draft.charges.discount, totals.discount, minus = true)
        charge(b.service, draft.charges.service, totals.service)
        charge(b.tax, draft.charges.tax, totals.tax)
        charge(b.tip, draft.charges.tip, totals.tip)
        b.total.text = money(totals.total)
        val problem = problem(s)?.takeIf { amount > 0 }
        b.problem.text = problem
        b.problem.showIf(problem != null)
    }

    private fun problem(s: ExpenseEditModel.State): String? {
        val left = s.result.remaining
        fun money(value: Long) = Money.format(kotlin.math.abs(value), s.draft.currency)
        return when (s.result.error) {
            SplitError.NO_AMOUNT -> getString(R.string.enter_amount)
            SplitError.NOT_ONE_PERSON ->
                getString(if (s.draft.payers.keys.singleOrNull() == s.ledger.me?.id) R.string.choose_given else R.string.choose_given_other)
            SplitError.NO_PEOPLE -> getString(R.string.choose_people)
            SplitError.EXACT_MISMATCH -> getString(if (left > 0) R.string.left_to_assign else R.string.over_assigned, money(left))
            SplitError.PERCENT_MISMATCH ->
                getString(if (left > 0) R.string.left_to_assign else R.string.over_assigned, "${Money.formatHundredths(kotlin.math.abs(left))}%")
            SplitError.NO_SHARES -> getString(R.string.enter_shares)
            SplitError.NO_ITEMS -> getString(R.string.add_items)
            SplitError.ITEM_UNASSIGNED -> getString(R.string.item_unassigned)
            null -> when {
                s.unpaid > 0 -> getString(R.string.unpaid_left, money(s.unpaid))
                s.unpaid < 0 -> getString(R.string.overpaid, money(s.unpaid))
                else -> null
            }
        }
    }

    private fun showPeople(s: ExpenseEditModel.State) {
        val list = binding!!.people
        val draft = s.draft
        val people = s.choices
        val one = draft.splitMode == SplitMode.GIVEN
        if (list.childCount != people.size) {
            list.removeAllViews()
            repeat(people.size) { list.addView(RowSplitBinding.inflate(layoutInflater, list, false).root) }
        }
        val typed = draft.splitMode in listOf(SplitMode.EXACT, SplitMode.PERCENT, SplitMode.SHARES)
        people.forEachIndexed { i, person ->
            RowSplitBinding.bind(list.getChildAt(i)).run {
                val included = person in draft.people
                avatar.avatar = Avatar.of(s.ledger.person[person])
                title.text = personName(s, person)
                val owed = s.result.owed[person]
                val taker = draft.gives[person]
                val from = draft.gives.filterValues { it == person }.keys
                subtitle.text = when {
                    owed == null -> ""
                    taker != null -> getString(R.string.share_given, Money.format(s.result.own[person] ?: 0, draft.currency), personName(s, taker).inSentence())
                    from.isEmpty() -> Money.format(owed, draft.currency)
                    else -> getString(R.string.share_includes, Money.format(owed, draft.currency), from.joinToString { personName(s, it).inSentence() })
                }
                subtitle.showIf(owed != null)
                check.showIf(draft.splitMode != SplitMode.ITEMS && !one)
                radio.showIf(one)
                radio.isChecked = included
                check.isChecked = included
                root.isClickable = draft.splitMode != SplitMode.ITEMS
                root.setOnClickListener(if (draft.splitMode == SplitMode.ITEMS) null else View.OnClickListener { model.togglePerson(person) })
                input.showIf(typed && included)
                unit.showIf(typed && included)
                unit.text = when (draft.splitMode) {
                    SplitMode.PERCENT -> "%"
                    SplitMode.SHARES -> getString(R.string.shares_unit)
                    else -> draft.currency
                }
                input.contentDescription = getString(R.string.share_for, title.text)
                divider.showIf(i < people.lastIndex)
                bindInput(input, person, draft)
            }
        }
    }

    private fun bindInput(input: EditText, person: Long, draft: ExpenseDraft) {
        val exact = draft.splitMode == SplitMode.EXACT
        fun parse(text: String) = (if (exact) Money.parse(text, draft.currency) else Money.parseHundredths(text)) ?: 0
        val value = draft.inputs[person] ?: 0
        input.setTag(R.id.input, null)
        if (parse(input.text.toString()) != value || input.tag != draft.splitMode) {
            input.setText(if (value == 0L) "" else if (exact) Money.plain(value, draft.currency) else Money.formatHundredths(value))
        }
        // One listener per field for its lifetime; the tag says what a change to it means now.
        if (input.tag == null) input.onText { text -> @Suppress("UNCHECKED_CAST") (input.getTag(R.id.input) as? (String) -> Unit)?.invoke(text) }
        input.tag = draft.splitMode
        input.setTag(R.id.input, { text: String -> model.setInput(person, parse(text)) })
    }

    private fun showItems(s: ExpenseEditModel.State) {
        val list = binding!!.items
        list.removeAllViews()
        s.draft.items.forEachIndexed { i, item ->
            RowLineBinding.inflate(layoutInflater, list, true).run {
                title.text = if (item.quantity > 1) "${item.quantity} × ${item.name}" else item.name
                end.text = Money.format(item.unitPrice * item.quantity, s.draft.currency)
                val eaters = s.draft.people.filter { it in item.people }
                subtitle.text = when {
                    s.draft.groupId == null -> null
                    eaters.isEmpty() -> getString(R.string.nobody_yet)
                    eaters.size == s.draft.people.size -> getString(R.string.everyone)
                    else -> eaters.joinToString { personName(s, it) }
                }
                subtitle.setTextColor(requireContext().toneColor(if (eaters.isEmpty()) Tone.NEGATIVE else Tone.MUTED))
                subtitle.showIf(s.draft.groupId != null)
                root.setOnClickListener { ItemSheet.of(i).show(childFragmentManager, null) }
            }
        }
    }

    override fun save() = withState { s ->
        problem(s)?.let { return@withState requireContext().toast(it) }
        val title = s.draft.title.ifBlank { getString(s.draft.category.label) }
        val activity = main
        activity.lifecycleScope.launch {
            if (model.save(title) && isAdded) activity.back()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
    }

    companion object {
        private const val ID = "id"
        private const val GROUP = "group"
        private const val DRAFT = "draft"
        fun new(groupId: Long?) = ExpenseEditFragment().apply { arguments = bundleOf(GROUP to (groupId ?: 0L)) }
        fun edit(id: Long) = ExpenseEditFragment().apply { arguments = bundleOf(ID to id) }

        /** Starts from what a receipt said. */
        fun from(draft: ExpenseDraft, groupId: Long?) = ExpenseEditFragment().apply {
            arguments = bundleOf(GROUP to (groupId ?: 0L), DRAFT to Json.encodeToString(ExpenseDraft.serializer(), draft))
        }
    }
}
