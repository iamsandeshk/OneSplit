package com.onesplit.app.ui.expense

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.onesplit.app.R
import com.onesplit.app.data.DraftItem
import com.onesplit.app.databinding.RowSplitBinding
import com.onesplit.app.databinding.SheetItemBinding
import com.onesplit.app.databinding.SheetPayersBinding
import com.onesplit.app.domain.Money
import com.onesplit.app.ui.Avatar
import com.onesplit.app.ui.observe
import com.onesplit.app.ui.onText
import com.onesplit.app.ui.showIf
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.take

/** One line of an itemised bill: what it was, what it cost, and who had it. */
class ItemSheet : BottomSheetDialogFragment() {
    private val index get() = requireArguments().getInt("index")
    private val model get() = (requireParentFragment() as ExpenseEditFragment).model
    private var people: Set<Long>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        people = savedInstanceState?.getLongArray("people")?.toSet()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        SheetItemBinding.inflate(inflater, container, false).root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = SheetItemBinding.bind(view)
        // The draft cannot change underneath the sheet, so the first value is all that is needed.
        observe(model.state.filterNotNull().take(1)) { s ->
            val item = s.draft.items.getOrNull(index)
            val shared = s.draft.groupId != null
            if (people == null) {
                people = item?.people ?: s.draft.people.toSet()
                b.name.setText(item?.name)
                b.quantity.setText((item?.quantity ?: 1).toString())
                if (item != null) b.price.setText(Money.plain(item.unitPrice, s.draft.currency))
            }
            b.title.setText(if (item == null) R.string.add_item else R.string.edit_item)
            b.price.hint = getString(R.string.price_each, s.draft.currency)
            b.delete.showIf(item != null)
            b.delete.setOnClickListener { model.removeItem(index); dismiss() }
            b.cancel.setOnClickListener { dismiss() }
            b.peopleHeader.showIf(shared)
            b.people.showIf(shared)
            if (b.people.childCount == 0) s.draft.people.forEachIndexed { i, person ->
                RowSplitBinding.inflate(layoutInflater, b.people, true).run {
                    avatar.avatar = Avatar.of(s.ledger.person[person])
                    title.text = if (person == s.ledger.me?.id) getString(R.string.you) else s.ledger.name(person)
                    check.isChecked = person in people!!
                    divider.showIf(i < s.draft.people.lastIndex)
                    root.setOnClickListener {
                        people = if (person in people!!) people!! - person else people!! + person
                        check.isChecked = person in people!!
                        b.error.showIf(false)
                    }
                }
            }
            b.done.setOnClickListener {
                val name = b.name.text.toString().trim()
                val quantity = b.quantity.text.toString().toIntOrNull() ?: 0
                val price = Money.parse(b.price.text.toString(), s.draft.currency) ?: 0
                val problem = when {
                    name.isEmpty() -> R.string.enter_item_name
                    quantity !in 1..999 -> R.string.enter_quantity
                    price <= 0 -> R.string.enter_price
                    people!!.none { it in s.draft.people } -> R.string.choose_people
                    else -> null
                }
                if (problem != null) {
                    b.error.setText(problem)
                    b.error.showIf(true)
                } else {
                    model.putItem(index, DraftItem(name, quantity, price, people!!))
                    dismiss()
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLongArray("people", people?.toLongArray())
    }

    companion object {
        fun of(index: Int) = ItemSheet().apply { arguments = bundleOf("index" to index) }
    }
}

/** How much each person put in when several people paid. */
class PayersSheet : BottomSheetDialogFragment() {
    private val model get() = (requireParentFragment() as ExpenseEditFragment).model
    private val amounts = LinkedHashMap<Long, String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ids = savedInstanceState?.getLongArray("ids") ?: return
        val texts = savedInstanceState.getStringArray("texts") ?: return
        ids.zip(texts).toMap(amounts)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        SheetPayersBinding.inflate(inflater, container, false).root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = SheetPayersBinding.bind(view)
        observe(model.state.filterNotNull().take(1)) { s ->
            val currency = s.draft.currency
            if (amounts.isEmpty()) for (person in s.candidates) {
                amounts[person] = s.payments[person]?.takeIf { it > 0 }?.let { Money.plain(it, currency) }.orEmpty()
            }
            fun parsed() = amounts.mapValues { Money.parse(it.value, currency) ?: 0 }.filterValues { it > 0 }
            fun showLeft() {
                val left = s.total - parsed().values.sum()
                b.left.text = getString(
                    if (left < 0) R.string.overpaid else R.string.unpaid_left, Money.format(kotlin.math.abs(left), currency)
                )
                b.left.visibility = if (left == 0L || s.total == 0L) View.INVISIBLE else View.VISIBLE
            }
            b.people.removeAllViews()
            s.candidates.forEachIndexed { i, person ->
                RowSplitBinding.inflate(layoutInflater, b.people, true).run {
                    avatar.avatar = Avatar.of(s.ledger.person[person])
                    title.text = if (person == s.ledger.me?.id) getString(R.string.you) else s.ledger.name(person)
                    check.showIf(false)
                    root.isClickable = false
                    unit.showIf(true)
                    unit.text = currency
                    input.showIf(true)
                    // Rows share ids; the amounts are saved here instead.
                    input.isSaveEnabled = false
                    input.setText(amounts[person])
                    input.contentDescription = getString(R.string.share_for, title.text)
                    input.onText { amounts[person] = it; showLeft() }
                    divider.showIf(i < s.candidates.lastIndex)
                }
            }
            showLeft()
            b.cancel.setOnClickListener { dismiss() }
            b.done.setOnClickListener {
                val paid = parsed()
                if (paid.isNotEmpty()) model.edit { copy(payers = if (paid.size == 1) paid.mapValues { 0L } else paid) }
                dismiss()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLongArray("ids", amounts.keys.toLongArray())
        outState.putStringArray("texts", amounts.values.toTypedArray())
    }
}
