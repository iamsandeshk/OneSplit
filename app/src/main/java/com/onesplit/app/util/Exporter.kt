package com.onesplit.app.util

import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.onesplit.app.R
import com.onesplit.app.app
import com.onesplit.app.data.Ledger
import com.onesplit.app.domain.Csv
import com.onesplit.app.domain.Money
import com.onesplit.app.ui.MainActivity
import com.onesplit.app.ui.label
import com.onesplit.app.ui.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDate

/** Writes a report and hands it to the share sheet, where it can also be saved to a file. */
object Exporter {
    fun sharePdf(activity: MainActivity, groupId: Long?) = share(activity, groupId, "pdf", "application/pdf") { ledger, out ->
        PdfReport(activity, ledger, groupId).write(out)
    }

    fun shareCsv(activity: MainActivity, groupId: Long?) = share(activity, groupId, "csv", "text/csv") { ledger, out ->
        out.write(csv(activity, ledger, groupId).toByteArray())
    }

    private fun share(activity: MainActivity, groupId: Long?, extension: String, type: String, write: (Ledger, OutputStream) -> Unit) {
        activity.lifecycleScope.launch {
            val ledger = activity.app.repository.snapshot()
            val name = (groupId?.let { ledger.group[it]?.name } ?: "OneSplit").replace(Regex("""[^\p{L}\p{N} _-]"""), "").trim().ifEmpty { "OneSplit" }
            val file = File(activity.cacheDir, "exports/$name ${LocalDate.now()}.$extension")
            try {
                withContext(Dispatchers.IO) {
                    // Only the latest export is kept; the app it was shared with has its own copy by now.
                    file.parentFile!!.deleteRecursively()
                    file.parentFile!!.mkdirs()
                    file.outputStream().use { write(ledger, it) }
                }
            } catch (e: IOException) {
                Log.w("Exporter", "export failed", e)
                return@launch activity.toast(R.string.export_failed)
            }
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
            val intent = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.clipData = android.content.ClipData.newRawUri(null, uri)
            activity.startActivity(Intent.createChooser(intent, null))
        }
    }

    /** One line per person per expense, so a pivot table can total it any way round. */
    fun csv(context: android.content.Context, ledger: Ledger, groupId: Long?): String = buildString {
        append('\uFEFF') // So that Excel reads names in any script correctly.
        append(Csv.row("Date", "Type", "Group", "Title", "Category", "Currency", "Total", "Person", "Paid", "Share", "Notes"))
        val expenses = if (groupId == null) ledger.expenses else ledger.expenses(groupId)
        for (e in expenses.sortedBy { it.date }) for (share in ledger.sharesOf[e.id].orEmpty()) {
            append(Csv.row(
                LocalDate.ofEpochDay(e.date), "Expense", e.groupId?.let { ledger.group[it]?.name } ?: "Personal", e.title,
                context.getString(e.category.label), e.currency, Money.plain(e.total, e.currency), ledger.name(share.personId),
                Money.plain(share.paid, e.currency), Money.plain(share.owed, e.currency), e.notes,
            ))
        }
        val settlements = if (groupId == null) ledger.settlements else ledger.settlements(groupId)
        for (s in settlements.sortedBy { it.date }) {
            append(Csv.row(
                LocalDate.ofEpochDay(s.date), "Payment", ledger.group[s.groupId]?.name, "${ledger.name(s.fromId)} to ${ledger.name(s.toId)}",
                "", s.currency, Money.plain(s.amount, s.currency), ledger.name(s.fromId), Money.plain(s.amount, s.currency), "", "",
            ))
        }
    }
}
