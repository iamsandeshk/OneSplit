package com.onesplit.app.ui.settle

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.onesplit.app.R
import com.onesplit.app.data.Group
import com.onesplit.app.data.Ledger
import com.onesplit.app.data.PaymentMethod
import com.onesplit.app.data.Repository
import com.onesplit.app.data.Settlement
import com.onesplit.app.databinding.ContentSettleBinding
import com.onesplit.app.domain.Money
import com.onesplit.app.domain.Upi
import com.onesplit.app.ui.FormScreen
import com.onesplit.app.ui.choose
import com.onesplit.app.ui.groups.PersonDialog
import com.onesplit.app.ui.label
import com.onesplit.app.ui.model
import com.onesplit.app.ui.observe
import com.onesplit.app.ui.onText
import com.onesplit.app.ui.pickDate
import com.onesplit.app.ui.relativeDay
import com.onesplit.app.ui.setTextIfChanged
import com.onesplit.app.ui.showIf
import com.onesplit.app.ui.toast
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.time.LocalDate

class SettleModel(private val repository: Repository, saved: SavedStateHandle, val groupId: Long, from: Long, to: Long, amount: Long) : ViewModel() {
    data class State(val ledger: Ledger, val group: Group, val from: Long, val to: Long, val amount: Long, val method: PaymentMethod, val date: Long, val accountId: Long) {
        /** The user's accounts it can have gone through. None when it is between two other people. */
        val accounts get() = if (ledger.me?.id == from || ledger.me?.id == to) ledger.accounts.filter { it.currency == group.currency } else emptyList()
        val payee get() = ledger.person[to]
        /** Null when UPI cannot be used: another currency, no amount, or no UPI ID for the payee. */
        val upiLink get() = payee?.takeIf { group.currency == "INR" && amount > 0 && Upi.isValidId(it.upiId) }
            ?.let { Upi.link(it.upiId, it.name, amount, group.name) }
    }

    val from = saved.getMutableStateFlow("from", from)
    val to = saved.getMutableStateFlow("to", to)
    val amount = saved.getMutableStateFlow("amount", amount)
    val method = saved.getMutableStateFlow("method", PaymentMethod.CASH)
    val date = saved.getMutableStateFlow("date", LocalDate.now().toEpochDay())
    val account = saved.getMutableStateFlow("account", 0L)

    val state = combine(
        combine(repository.ledger.filterNotNull(), this.from, this.to, ::Triple), this.amount, method, date, account,
    ) { (ledger, from, to), amount, method, date, account ->
        ledger.group[groupId]?.let { State(ledger, it, from, to, amount, method, date, account) }
    }

    private var saving = false
    suspend fun save(currency: String): Boolean {
        if (saving) return false
        saving = true
        repository.settle(Settlement(0, groupId, from.value, to.value, amount.value, currency, method.value, date.value, 0, account.value.takeIf { it != 0L }))
        return true
    }
}

class SettleFragment : FormScreen() {
    private val model by model { app, handle ->
        requireArguments().run { SettleModel(app.repository, handle, getLong("group"), getLong("from"), getLong("to"), getLong("amount")) }
    }
    private var binding: ContentSettleBinding? = null
    private var state: SettleModel.State? = null
    private var shownQr: String? = null

    override fun createContent(inflater: LayoutInflater, parent: FrameLayout): View =
        ContentSettleBinding.inflate(inflater, parent, false).also { binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(R.string.settle_up))
        shownQr = null
        val b = binding!!
        b.fromRow.setOnClickListener { choosePerson(R.string.from) { chosen ->
            if (chosen == model.to.value) model.to.value = model.from.value
            model.from.value = chosen
        } }
        b.toRow.setOnClickListener { choosePerson(R.string.to) { chosen ->
            if (chosen == model.from.value) model.from.value = model.to.value
            model.to.value = chosen
        } }
        b.methodRow.setOnClickListener {
            choose(R.string.method, PaymentMethod.entries, model.method.value, { getString(it.label) }) { model.method.value = it }
        }
        b.accountRow.setOnClickListener { state?.let { s ->
            choose(R.string.account, listOf(null) + s.accounts, s.accounts.find { it.id == s.accountId }, { it?.name ?: getString(R.string.none) }) {
                model.account.value = it?.id ?: 0
            }
        } }
        b.dateRow.setOnClickListener { pickDate(LocalDate.ofEpochDay(model.date.value)) { model.date.value = it.toEpochDay() } }
        b.amount.onText { text -> state?.let { model.amount.value = Money.parse(text, it.group.currency) ?: 0 } }
        b.pay.setOnClickListener { pay() }
        b.addUpi.setOnClickListener { state?.payee?.let { PersonDialog.show(this, it) {} } }
        observe(model.state) { if (it == null) main.back() else show(it) }
    }

    private fun choosePerson(title: Int, onChosen: (Long) -> Unit) {
        val s = state ?: return
        val people = (s.ledger.members(s.group.id).map { it.id } + s.from + s.to).distinct()
        choose(title, people, if (title == R.string.from) s.from else s.to, { name(s, it) }, onChosen)
    }

    private fun name(s: SettleModel.State, id: Long) = if (id == s.ledger.me?.id) getString(R.string.you) else s.ledger.name(id)

    private fun show(s: SettleModel.State) {
        state = s
        val b = binding!!
        val currency = s.group.currency
        b.currency.text = currency
        if ((Money.parse(b.amount.text.toString(), currency) ?: 0) != s.amount) {
            b.amount.setTextIfChanged(if (s.amount == 0L) "" else Money.plain(s.amount, currency))
        }
        b.from.text = name(s, s.from)
        b.to.text = name(s, s.to)
        b.method.setText(s.method.label)
        b.account.text = s.accounts.find { it.id == s.accountId }?.name ?: getString(R.string.none)
        b.accountRow.showIf(s.accounts.isNotEmpty())
        b.accountDivider.showIf(s.accounts.isNotEmpty())
        b.date.text = requireContext().relativeDay(LocalDate.ofEpochDay(s.date))
        val rupees = currency == "INR"
        val link = s.upiLink
        val hasId = s.payee?.let { Upi.isValidId(it.upiId) } == true
        b.upiSection.showIf(rupees)
        b.addUpi.showIf(!hasId)
        b.addUpi.text = getString(if (s.to == s.ledger.me?.id) R.string.add_my_upi else R.string.add_their_upi, s.payee?.name)
        b.qr.showIf(link != null)
        b.qrHint.showIf(link != null)
        b.pay.showIf(link != null && s.from == s.ledger.me?.id)
        if (link != null && link != shownQr) b.qr.setImageBitmap(qr(link))
        b.qr.contentDescription = getString(R.string.qr_description, name(s, s.to))
        b.qrHint.text = s.payee?.upiId
        shownQr = link
    }

    /** Always black on white with its quiet zone, whatever the theme, or scanners may miss it. */
    private fun qr(text: String): Bitmap {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0)
        val scale = 12
        val size = matrix.width * scale
        val pixels = IntArray(size * size) { i -> if (matrix[i % size / scale, i / size / scale]) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.RGB_565)
    }

    private fun pay() {
        val link = state?.upiLink ?: return
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, link.toUri()), getString(R.string.pay_with)))
            // What the UPI app reports back is not reliable, so recording it stays the user's call.
            model.method.value = PaymentMethod.UPI
        } catch (e: ActivityNotFoundException) {
            requireContext().toast(R.string.no_upi_app)
        }
    }

    override fun save() {
        val s = state ?: return
        if (s.amount <= 0) return requireContext().toast(R.string.enter_amount)
        val activity = main
        activity.lifecycleScope.launch { if (model.save(s.group.currency) && isAdded) activity.back() }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
    }

    companion object {
        fun of(group: Long, from: Long, to: Long, amount: Long) = SettleFragment().apply {
            arguments = bundleOf("group" to group, "from" to from, "to" to to, "amount" to amount)
        }
    }
}
