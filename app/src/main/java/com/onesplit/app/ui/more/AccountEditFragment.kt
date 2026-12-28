package com.onesplit.app.ui.more

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.core.os.bundleOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.onesplit.app.R
import com.onesplit.app.data.Account
import com.onesplit.app.data.AccountKind
import com.onesplit.app.data.Prefs
import com.onesplit.app.data.Repository
import com.onesplit.app.databinding.ContentAccountEditBinding
import com.onesplit.app.domain.Money
import com.onesplit.app.ui.FormScreen
import com.onesplit.app.ui.choose
import com.onesplit.app.ui.groups.GroupEditFragment.Companion.currencyName
import com.onesplit.app.ui.label
import com.onesplit.app.ui.model
import com.onesplit.app.ui.observe
import com.onesplit.app.ui.onText
import com.onesplit.app.ui.setTextIfChanged
import com.onesplit.app.ui.toast
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

/** The balance stays as typed until it is saved, so that changing the currency keeps the digits. */
class AccountEditModel(private val repository: Repository, prefs: Prefs, private val saved: SavedStateHandle, val id: Long) : ViewModel() {
    val name = saved.getMutableStateFlow("name", "")
    val kind = saved.getMutableStateFlow("kind", AccountKind.BANK)
    val currency = saved.getMutableStateFlow("currency", prefs.currency)
    val opening = saved.getMutableStateFlow("opening", "")
    private val fields = combine(name, kind, currency, opening) { name, kind, currency, opening -> listOf(name, kind, currency, opening).toString() }
    val changed = combine(fields, saved.getStateFlow<String?>("original", null)) { now, original -> original != null && now != original }

    init {
        if (saved.get<String>("original") == null) viewModelScope.launch {
            if (id != 0L) {
                val account = repository.account(id) ?: return@launch
                name.value = account.name
                kind.value = account.kind
                currency.value = account.currency
                opening.value = if (account.opening == 0L) "" else Money.plain(abs(account.opening), account.currency)
            }
            saved["original"] = fields.first()
        }
    }

    /** Null if what was typed is not an amount. A card holds what is owed on it, so it counts down. */
    fun openingAmount(): Long? {
        val amount = if (opening.value.isBlank()) 0 else Money.parse(opening.value, currency.value) ?: return null
        return if (kind.value == AccountKind.CARD) -amount else amount
    }

    private var saving = false

    /** Returns false if it was already being saved, so a double tap cannot add it twice. */
    suspend fun save(opening: Long): Boolean {
        if (saving) return false
        saving = true
        repository.saveAccount(Account(id, name.value.trim(), kind.value, currency.value, opening))
        return true
    }
}

class AccountEditFragment : FormScreen() {
    private val id get() = requireArguments().getLong("id")
    private val model by model { app, handle -> AccountEditModel(app.repository, app.prefs, handle, id) }
    private var binding: ContentAccountEditBinding? = null
    override val changed get() = model.changed

    override fun createContent(inflater: LayoutInflater, parent: FrameLayout): View =
        ContentAccountEditBinding.inflate(inflater, parent, false).also { binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(if (id == 0L) R.string.add_account else R.string.edit_account))
        val b = binding!!
        b.name.onText { model.name.value = it }
        b.opening.onText { model.opening.value = it }
        b.kindRow.setOnClickListener {
            choose(R.string.group_type, AccountKind.entries, model.kind.value, { getString(it.label) }) { model.kind.value = it }
        }
        b.currencyRow.setOnClickListener {
            // What is already linked to it is in this currency.
            if (id != 0L) return@setOnClickListener requireContext().toast(R.string.account_currency_locked)
            choose(R.string.currency, Prefs.CURRENCIES, model.currency.value, ::currencyName) { model.currency.value = it }
        }
        observe(model.name) { b.name.setTextIfChanged(it) }
        observe(model.opening) { b.opening.setTextIfChanged(it) }
        observe(model.kind) {
            b.kind.setText(it.label)
            b.openingLabel.setText(if (it == AccountKind.CARD) R.string.opening_owed else R.string.opening_balance)
        }
        observe(model.currency) { b.currency.text = currencyName(it) }
    }

    override fun save() {
        if (model.name.value.isBlank()) return requireContext().toast(R.string.enter_account_name)
        val opening = model.openingAmount() ?: return requireContext().toast(R.string.enter_amount)
        val activity = main
        activity.lifecycleScope.launch { if (model.save(opening) && isAdded) activity.back() }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
    }

    companion object {
        fun of(id: Long) = AccountEditFragment().apply { arguments = bundleOf("id" to id) }
    }
}
