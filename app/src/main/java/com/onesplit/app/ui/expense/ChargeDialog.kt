package com.onesplit.app.ui.expense

import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import com.onesplit.app.R
import com.onesplit.app.databinding.DialogChargeBinding
import com.onesplit.app.domain.Adjustment
import com.onesplit.app.domain.Money
import com.onesplit.app.ui.children
import com.onesplit.app.ui.showIf
import android.widget.Button

/** Asks for a discount, tax or tip as a percentage (with common rates one tap away) or an amount. */
object ChargeDialog {
    fun show(fragment: Fragment, title: Int, value: Adjustment, currency: String, presets: List<Int>, onSet: (Adjustment) -> Unit) {
        val context = fragment.requireContext()
        val b = DialogChargeBinding.inflate(fragment.layoutInflater)
        b.amountOption.text = context.getString(R.string.amount_in, currency)
        b.type.check(if (value.percent) R.id.percent_option else R.id.amount_option)
        if (!value.isZero) b.field.setText(if (value.percent) Money.formatHundredths(value.value) else Money.plain(value.value, currency))
        b.presets.children().forEachIndexed { i, view ->
            val rate = presets.getOrNull(i)
            view.showIf(rate != null)
            (view as Button).text = "$rate%"
            view.setOnClickListener {
                b.type.check(R.id.percent_option)
                b.field.setText(rate.toString())
                b.field.setSelection(b.field.text.length)
            }
        }
        val dialog = AlertDialog.Builder(context).setTitle(title).setView(b.root)
            .setNeutralButton(R.string.remove) { _, _ -> onSet(Adjustment.NONE) }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val percent = b.type.checkedRadioButtonId == R.id.percent_option
            val text = b.field.text.toString()
            val number = if (text.isBlank()) 0 else if (percent) Money.parseHundredths(text) else Money.parse(text, currency)
            val bad = number == null || percent && number > 10_000
            b.error.showIf(bad)
            if (!bad) {
                onSet(Adjustment(percent, number))
                dialog.dismiss()
            }
        }
    }
}
