package com.onesplit.app.ui.groups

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
import com.onesplit.app.data.Group
import com.onesplit.app.data.GroupKind
import com.onesplit.app.data.Person
import com.onesplit.app.data.Prefs
import com.onesplit.app.data.Repository
import com.onesplit.app.databinding.ContentGroupEditBinding
import com.onesplit.app.databinding.RowCheckBinding
import com.onesplit.app.ui.Avatar
import com.onesplit.app.ui.FormScreen
import com.onesplit.app.ui.choose
import com.onesplit.app.ui.label
import com.onesplit.app.ui.model
import com.onesplit.app.ui.observe
import com.onesplit.app.ui.onText
import com.onesplit.app.ui.setTextIfChanged
import com.onesplit.app.ui.showIf
import com.onesplit.app.ui.toast
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Currency

/** The fields live in [SavedStateHandle] so that they outlast both rotation and process death. */
class GroupEditModel(private val repository: Repository, prefs: Prefs, private val saved: SavedStateHandle, val id: Long) : ViewModel() {
    val name = saved.getMutableStateFlow("name", "")
    val kind = saved.getMutableStateFlow("kind", GroupKind.FRIENDS)
    val currency = saved.getMutableStateFlow("currency", prefs.currency)
    val simplify = saved.getMutableStateFlow("simplify", true)
    val members = saved.getMutableStateFlow("members", longArrayOf())
    val people = combine(repository.ledger.filterNotNull(), members) { ledger, chosen ->
        ledger.people.map { it to (it.isMe || it.id in chosen) }
    }
    private val fields = combine(name, kind, currency, simplify, members) { name, kind, currency, simplify, members ->
        listOf(name, kind, currency, simplify, members.sorted()).toString()
    }
    val changed = combine(fields, saved.getStateFlow<String?>("original", null)) { now, original -> original != null && now != original }
    val hasExpenses get() = id != 0L && repository.ledger.value?.expenses(id).orEmpty().isNotEmpty()

    init {
        if (id == 0L && saved.get<String>("original") == null) viewModelScope.launch { saved["original"] = fields.first() }
        if (id != 0L && saved.get<String>("original") == null) viewModelScope.launch {
            val ledger = repository.snapshot()
            val group = ledger.group[id] ?: return@launch
            name.value = group.name
            kind.value = group.kind
            currency.value = group.currency
            simplify.value = group.simplify
            members.value = ledger.members(id).map { it.id }.toLongArray()
            saved["original"] = fields.first()
        }
    }

    /** Returns false for a member who cannot be removed because they are not settled up. */
    fun toggle(person: Person): Boolean {
        val current = members.value
        if (person.id !in current) {
            members.value = current + person.id
            return true
        }
        if (id != 0L && (repository.ledger.value?.net(id)?.get(person.id) ?: 0L) != 0L) return false
        members.value = current.filter { it != person.id }.toLongArray()
        return true
    }

    fun select(personId: Long) {
        members.value += personId
    }

    suspend fun save(): Long {
        val old = if (id == 0L) null else repository.group(id)
        val me = repository.snapshot().me!!.id
        val group = (old ?: Group(name = "", currency = "", createdAt = 0))
            .copy(name = name.value.trim(), kind = kind.value, currency = currency.value, simplify = simplify.value)
        return repository.saveGroup(group, (members.value.toList() + me).distinct())
    }
}

class GroupEditFragment : FormScreen() {
    private val id get() = requireArguments().getLong("id")
    private val model by model { app, handle -> GroupEditModel(app.repository, app.prefs, handle, id) }
    private var binding: ContentGroupEditBinding? = null
    override val changed get() = model.changed

    override fun createContent(inflater: LayoutInflater, parent: FrameLayout): View =
        ContentGroupEditBinding.inflate(inflater, parent, false).also { binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(if (id == 0L) R.string.new_group else R.string.edit_group))
        val binding = binding!!
        binding.name.onText { model.name.value = it }
        binding.kindRow.setOnClickListener {
            choose(R.string.group_type, GroupKind.entries, model.kind.value, { getString(it.label) }) { model.kind.value = it }
        }
        binding.currencyRow.setOnClickListener {
            if (model.hasExpenses) return@setOnClickListener requireContext().toast(R.string.currency_locked)
            choose(R.string.currency, Prefs.CURRENCIES, model.currency.value, ::currencyName) { model.currency.value = it }
        }
        binding.simplifyRow.setOnClickListener { model.simplify.value = !model.simplify.value }
        binding.addPersonRow.setOnClickListener {
            PersonDialog.show(this, null) { model.select(it) }
        }
        observe(model.name) { binding.name.setTextIfChanged(it) }
        observe(model.kind) { binding.kind.setText(it.label) }
        observe(model.currency) { binding.currency.text = currencyName(it) }
        observe(model.simplify) { binding.simplify.isChecked = it }
        observe(model.people, ::showPeople)
    }

    private fun showPeople(people: List<Pair<Person, Boolean>>) {
        val list = binding!!.people
        while (list.childCount > people.size) list.removeViewAt(list.childCount - 1)
        while (list.childCount < people.size) list.addView(RowCheckBinding.inflate(layoutInflater, list, false).root)
        people.forEachIndexed { i, (person, checked) ->
            RowCheckBinding.bind(list.getChildAt(i)).run {
                avatar.avatar = Avatar.of(person)
                title.text = if (person.isMe) getString(R.string.name_you, person.name) else person.name
                check.isChecked = checked
                root.isEnabled = !person.isMe
                check.isEnabled = !person.isMe
                divider.showIf(i < people.lastIndex)
                root.setOnClickListener { if (!model.toggle(person)) requireContext().toast(R.string.member_not_settled) }
            }
        }
    }

    override fun save() {
        if (model.name.value.isBlank()) return requireContext().toast(R.string.enter_group_name)
        main.lifecycleScope.launch {
            val saved = model.save()
            if (!isAdded) return@launch
            if (id == 0L) main.openInstead(GroupDetailFragment.of(saved)) else main.back()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
    }

    companion object {
        fun of(id: Long) = GroupEditFragment().apply { arguments = bundleOf("id" to id) }
        fun currencyName(code: String): String = "$code · ${Currency.getInstance(code).displayName}"
    }
}
