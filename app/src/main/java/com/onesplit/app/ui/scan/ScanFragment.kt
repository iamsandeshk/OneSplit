package com.onesplit.app.ui.scan

import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.core.content.FileProvider
import androidx.core.os.bundleOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onesplit.app.App
import com.onesplit.app.R
import com.onesplit.app.data.Category
import com.onesplit.app.data.DraftItem
import com.onesplit.app.data.ExpenseDraft
import com.onesplit.app.databinding.ContentScanBinding
import com.onesplit.app.databinding.RowLineBinding
import com.onesplit.app.domain.Adjustment
import com.onesplit.app.domain.Charges
import com.onesplit.app.domain.Money
import com.onesplit.app.domain.ParsedReceipt
import com.onesplit.app.domain.ReceiptParser
import com.onesplit.app.domain.SplitCalculator
import com.onesplit.app.domain.SplitMode
import com.onesplit.app.ui.FormScreen
import com.onesplit.app.ui.expense.ExpenseEditFragment
import com.onesplit.app.ui.medium
import com.onesplit.app.ui.model
import com.onesplit.app.ui.observe
import com.onesplit.app.ui.onText
import com.onesplit.app.ui.setTextIfChanged
import com.onesplit.app.ui.showIf
import com.onesplit.app.ui.toast
import com.onesplit.app.util.ReceiptReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

class ScanModel(private val app: App, saved: SavedStateHandle, groupId: Long?) : ViewModel() {
    enum class Status { READY, READING, FAILED, NOTHING_FOUND }
    data class State(val text: String, val receipt: ParsedReceipt, val status: Status)

    val currency = groupId?.let { app.repository.ledger.value?.group?.get(it)?.currency } ?: app.prefs.currency
    /** What was read, for the user to correct. Everything else on the screen follows from it. */
    val text = saved.getMutableStateFlow("text", "")
    private val status = MutableStateFlow(Status.READY)
    val state = combine(text, status) { text, status ->
        State(text, ReceiptParser.parse(text.lines(), Money.digits(currency)), status)
    }

    fun read(uri: Uri) {
        status.value = Status.READING
        viewModelScope.launch {
            status.value = try {
                val lines = ReceiptReader.read(app, uri)
                if (lines.isEmpty()) Status.NOTHING_FOUND else {
                    text.value = lines.joinToString("\n")
                    Status.READY
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Scan", "could not read receipt", e)
                Status.FAILED
            } finally {
                // A photo taken for this is of no more use, and may show card details.
                if (uri.scheme == "file") uri.path?.let(::File)?.delete()
            }
        }
    }

    companion object {
        /** An itemised draft, or a plain one for the printed total if no items could be made out. */
        fun draft(receipt: ParsedReceipt, currency: String, today: LocalDate): ExpenseDraft {
            val base = ExpenseDraft(
                title = receipt.merchant, category = Category.FOOD, currency = currency,
                date = (receipt.date?.takeIf { it <= today } ?: today).toEpochDay(),
            )
            if (receipt.items.isEmpty()) return base.copy(subtotal = receipt.total ?: 0)
            return base.copy(
                splitMode = SplitMode.ITEMS,
                items = receipt.items.map { DraftItem(it.name, it.quantity, it.unitPrice, emptySet()) },
                subtotal = receipt.items.sumOf { it.unitPrice * it.quantity },
                charges = charges(receipt),
            )
        }

        private fun charges(receipt: ParsedReceipt) = Charges(
            discount = Adjustment(false, receipt.discount), service = Adjustment(false, receipt.service),
            tax = Adjustment(false, receipt.tax), tip = Adjustment(false, receipt.tip),
        )

        fun computedTotal(receipt: ParsedReceipt) =
            SplitCalculator.totals(receipt.items.sumOf { it.unitPrice * it.quantity }, charges(receipt)).total
    }
}

class ScanFragment : FormScreen() {
    private val groupId get() = requireArguments().getLong("group").takeIf { it != 0L }
    private val model by model { app, handle -> ScanModel(app, handle, groupId) }
    private var binding: ContentScanBinding? = null

    private val photo get() = File(requireContext().cacheDir, "receipts/photo.jpg")
    private val pick = registerForActivityResult(PickVisualMedia()) { uri -> if (uri != null) model.read(uri) }
    private val take = registerForActivityResult(TakePicture()) { taken -> if (taken) model.read(Uri.fromFile(photo)) }

    override fun createContent(inflater: LayoutInflater, parent: FrameLayout): View =
        ContentScanBinding.inflate(inflater, parent, false).also { binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(R.string.scan_receipt))
        screen.save.setText(R.string.next)
        val b = binding!!
        b.camera.setOnClickListener {
            photo.parentFile!!.mkdirs()
            val context = requireContext()
            try {
                take.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", photo))
            } catch (e: ActivityNotFoundException) {
                context.toast(R.string.no_camera)
            }
        }
        b.gallery.setOnClickListener { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
        b.text.onText { model.text.value = it }
        observe(model.state, ::show)
    }

    private fun show(s: ScanModel.State) {
        val b = binding!!
        fun money(value: Long) = Money.format(value, model.currency)
        b.progress.showIf(s.status == ScanModel.Status.READING)
        b.status.setText(
            when (s.status) {
                ScanModel.Status.READING -> R.string.reading
                ScanModel.Status.FAILED -> R.string.scan_failed
                ScanModel.Status.NOTHING_FOUND -> R.string.nothing_found
                ScanModel.Status.READY -> if (s.text.isEmpty()) R.string.scan_hint else R.string.check_text
            }
        )
        b.text.setTextIfChanged(s.text)
        val any = s.text.isNotBlank()
        screen.save.isEnabled = any
        b.textCard.showIf(any)
        b.resultHeader.showIf(any)
        b.result.showIf(any)
        b.result.removeAllViews()
        if (!any) return
        val r = s.receipt
        fun line(title: String, end: String, sub: String? = null) = RowLineBinding.inflate(layoutInflater, b.result, true).run {
            this.title.text = title
            this.end.text = end
            subtitle.text = sub
            subtitle.showIf(sub != null)
            root.isClickable = false
        }
        line(r.merchant.ifEmpty { getString(R.string.unknown_shop) }, r.date?.medium().orEmpty())
        for (item in r.items) {
            line(item.name, money(item.unitPrice * item.quantity), if (item.quantity > 1) "${item.quantity} × ${money(item.unitPrice)}" else null)
        }
        for ((label, value) in listOf(R.string.discount to -r.discount, R.string.service_charge to r.service, R.string.tax to r.tax, R.string.tip to r.tip)) {
            if (value != 0L) line(getString(label), money(value))
        }
        val printed = r.total
        val sum = ScanModel.computedTotal(r)
        if (r.items.isNotEmpty()) line(getString(R.string.total), money(sum)) else if (printed != null) line(getString(R.string.total), money(printed))
        // Within one unit is the bill's own rounding.
        val off = r.items.isNotEmpty() && printed != null && kotlin.math.abs(printed - sum) > (Money.parse("1", model.currency) ?: 0)
        b.mismatch.showIf(off)
        if (off) b.mismatch.text = getString(R.string.total_mismatch, money(printed))
    }

    override fun save() {
        val receipt = ReceiptParser.parse(model.text.value.lines(), Money.digits(model.currency))
        if (receipt.items.isEmpty() && receipt.total == null) return requireContext().toast(R.string.nothing_to_use)
        main.openInstead(ExpenseEditFragment.from(ScanModel.draft(receipt, model.currency, LocalDate.now()), groupId))
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
    }

    companion object {
        fun new(groupId: Long?) = ScanFragment().apply { arguments = bundleOf("group" to (groupId ?: 0L)) }
    }
}
