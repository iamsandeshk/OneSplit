package com.onesplit.app.util

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import android.text.TextUtils
import com.onesplit.app.R
import com.onesplit.app.data.Ledger
import com.onesplit.app.domain.Money
import com.onesplit.app.domain.Statistics
import com.onesplit.app.ui.label
import com.onesplit.app.ui.medium
import java.io.OutputStream
import java.time.LocalDate

/** An A4 statement for a group, or for everything the user has spent when [groupId] is null. */
class PdfReport(private val context: Context, private val ledger: Ledger, private val groupId: Long?) {
    private val document = PdfDocument()
    private var page: PdfDocument.Page? = null
    private var pages = 0
    private var y = 0f
    private val normal = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = Color.BLACK }
    private val small = TextPaint(normal).apply { textSize = 8.5f; color = 0xFF5F6368.toInt() }
    private val bold = TextPaint(normal).apply { typeface = Typeface.DEFAULT_BOLD }
    private val heading = TextPaint(bold).apply { textSize = 13f }
    private val title = TextPaint(bold).apply { textSize = 22f }
    private val rule = Paint().apply { color = 0xFFDADCE0.toInt(); strokeWidth = 0.5f }

    fun write(out: OutputStream) {
        try {
            val group = groupId?.let { ledger.group[it] }
            newPage()
            line(title, group?.name ?: context.getString(R.string.app_name), height = 28f)
            line(small, context.getString(R.string.report_made, LocalDate.now().medium()), height = 20f)
            val expenses = if (group == null) ledger.expenses else ledger.expenses(group.id)
            for ((currency, list) in expenses.groupBy { it.currency }) {
                fun amount(e: com.onesplit.app.data.Expense) = if (group == null) ledger.mySpend(e) else e.total
                section(context.getString(R.string.by_category) + " ($currency)")
                for ((category, value) in Statistics.ranked(list.map { it.category to amount(it) })) {
                    line(normal, context.getString(category.label), Money.format(value, currency))
                }
                line(bold, context.getString(R.string.total), Money.format(list.sumOf(::amount), currency))
            }
            if (group != null) {
                section(context.getString(R.string.balances))
                val net = ledger.net(group.id)
                for (person in (ledger.members(group.id) + net.filterValues { it != 0L }.keys.mapNotNull { ledger.person[it] }).distinct()) {
                    val amount = net[person.id] ?: 0
                    val state = if (amount > 0) R.string.is_owed else if (amount < 0) R.string.owes else R.string.settled_up
                    line(normal, person.name, context.getString(state) + if (amount == 0L) "" else " " + Money.format(kotlin.math.abs(amount), group.currency))
                }
                val transfers = ledger.transfers(group)
                if (transfers.isNotEmpty()) section(context.getString(R.string.to_settle))
                for (t in transfers) line(
                    normal, context.getString(R.string.person_pays_person, ledger.name(t.from), ledger.name(t.to)), Money.format(t.amount, group.currency),
                )
            }
            section(context.getString(R.string.expenses))
            for (e in expenses.sortedByDescending { it.date }) {
                room(30f)
                line(normal, e.title, Money.format(e.total, e.currency), height = 12f)
                val payers = ledger.sharesOf[e.id].orEmpty().filter { it.paid > 0 }.joinToString { ledger.name(it.personId) }
                val detail = if (e.groupId == null) context.getString(R.string.personal) else context.getString(R.string.paid_by_names, payers)
                line(small, "${LocalDate.ofEpochDay(e.date).medium()} · ${context.getString(e.category.label)} · $detail", height = 14f)
                page!!.canvas.drawLine(MARGIN, y - 9f, WIDTH - MARGIN, y - 9f, rule)
                y += 3f
            }
            val payments = if (group == null) emptyList() else ledger.settlements(group.id)
            if (payments.isNotEmpty()) section(context.getString(R.string.payment_history))
            for (p in payments) line(
                normal, "${LocalDate.ofEpochDay(p.date).medium()} · ${ledger.name(p.fromId)} → ${ledger.name(p.toId)}", Money.format(p.amount, p.currency),
            )
            document.finishPage(page)
            page = null
            document.writeTo(out)
        } finally {
            page?.let(document::finishPage)
            document.close()
        }
    }

    private fun newPage() {
        page?.let(document::finishPage)
        page = document.startPage(PdfDocument.PageInfo.Builder(WIDTH.toInt(), HEIGHT.toInt(), ++pages).create())
        page!!.canvas.drawText(pages.toString(), WIDTH - MARGIN, HEIGHT - 24f, Paint(small).apply { textAlign = Paint.Align.RIGHT })
        y = MARGIN + 16f
    }

    private fun room(height: Float) {
        if (y + height > HEIGHT - MARGIN) newPage()
    }

    private fun section(text: String) {
        room(56f)
        y += 14f
        line(heading, text, height = 18f)
    }

    private fun line(paint: TextPaint, start: String, end: String = "", height: Float = 16f) {
        room(height)
        val canvas = page!!.canvas
        val endWidth = paint.measureText(end)
        val space = WIDTH - 2 * MARGIN - endWidth - if (end.isEmpty()) 0f else 12f
        canvas.drawText(TextUtils.ellipsize(start, paint, space, TextUtils.TruncateAt.END).toString(), MARGIN, y, paint)
        canvas.drawText(end, WIDTH - MARGIN - endWidth, y, paint)
        y += height
    }

    private companion object {
        const val WIDTH = 595f
        const val HEIGHT = 842f
        const val MARGIN = 40f
    }
}
