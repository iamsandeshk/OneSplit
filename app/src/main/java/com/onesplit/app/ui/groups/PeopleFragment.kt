package com.onesplit.app.ui.groups

import android.os.Bundle
import android.view.MenuItem
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.onesplit.app.R
import com.onesplit.app.app
import com.onesplit.app.data.Person
import com.onesplit.app.databinding.DialogPersonBinding
import com.onesplit.app.domain.Upi
import com.onesplit.app.ui.Avatar
import com.onesplit.app.ui.ListScreen
import com.onesplit.app.ui.Row
import com.onesplit.app.ui.click
import com.onesplit.app.ui.observe
import com.onesplit.app.ui.setOrHide
import com.onesplit.app.ui.toast
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

class PeopleFragment : ListScreen() {
    override val menu = R.menu.add

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(R.string.people))
        observe(requireContext().app.repository.ledger.filterNotNull()) { ledger ->
            adapter.submit(ledger.people.map { person ->
                Row.Item(
                    person.id, if (person.isMe) getString(R.string.name_you, person.name) else person.name,
                    person.upiId.ifEmpty { getString(R.string.no_upi_id) }, Avatar.of(person),
                    onClick = click { PersonDialog.show(this, person) {} },
                )
            })
        }
    }

    override fun onMenuItem(item: MenuItem): Boolean {
        PersonDialog.show(this, null) {}
        return true
    }
}

object PersonDialog {
    /** Adds a person, or edits [person]. [onSaved] gets their id. */
    fun show(fragment: Fragment, person: Person?, onSaved: (Long) -> Unit) {
        val context = fragment.requireContext()
        val repository = context.app.repository
        val scope = fragment.requireActivity().lifecycleScope
        val binding = DialogPersonBinding.inflate(fragment.layoutInflater)
        binding.name.setText(person?.name)
        binding.upi.setText(person?.upiId)
        val builder = AlertDialog.Builder(context)
            .setTitle(if (person == null) R.string.add_person else R.string.edit_person)
            .setView(binding.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save, null)
        if (person != null && !person.isMe) builder.setNeutralButton(R.string.delete) { _, _ ->
            scope.launch { if (!repository.deletePerson(person)) context.toast(R.string.person_in_use) }
        }
        val dialog = builder.show()
        if (person == null) binding.name.requestFocus()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = binding.name.text.toString().trim()
            val upi = binding.upi.text.toString().trim()
            val problem = when {
                name.isEmpty() -> R.string.enter_name
                upi.isNotEmpty() && !Upi.isValidId(upi) -> R.string.invalid_upi
                else -> null
            }
            if (problem != null) return@setOnClickListener binding.error.setOrHide(context.getString(problem))
            dialog.dismiss()
            scope.launch {
                val id = repository.savePerson((person ?: Person(name = "")).copy(name = name, upiId = upi))
                onSaved(id)
            }
        }
    }
}
