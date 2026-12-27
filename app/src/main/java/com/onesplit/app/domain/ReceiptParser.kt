package com.onesplit.app.domain

import java.time.LocalDate
import kotlin.math.abs

data class OcrWord(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)

data class ReceiptItem(val name: String, val quantity: Int, val unitPrice: Long)

/** Amounts are in minor units. Everything here is a guess for the user to correct. */
data class ParsedReceipt(
    val merchant: String = "",
    val date: LocalDate? = null,
    val items: List<ReceiptItem> = emptyList(),
    val discount: Long = 0,
    val service: Long = 0,
    val tax: Long = 0,
    val tip: Long = 0,
    /** The total printed on the bill, if one was found. */
    val total: Long? = null,
)

object ReceiptParser {

    /**
     * OCR returns the name column and the price column as separate blocks. This puts pieces that
     * sit on the same printed line back together, left to right.
     */
    fun rows(words: List<OcrWord>): List<String> {
        val rows = mutableListOf<MutableList<OcrWord>>()
        for (word in words.sortedBy { (it.top + it.bottom) / 2 }) {
            val middle = (word.top + word.bottom) / 2
            val row = rows.lastOrNull()?.takeIf { last ->
                val centre = last.map { (it.top + it.bottom) / 2 }.average()
                val height = last.map { it.bottom - it.top }.average()
                abs(centre - middle) < height * 0.6
            }
            if (row != null) row += word else rows += mutableListOf(word)
        }
        return rows.map { row -> row.sortedBy { it.left }.joinToString(" ") { it.text.trim() } }
    }

    private val AMOUNT = Regex("""-?(?:₹|rs\.?|inr|[$€£])?-?\d[\d,]*(?:\.\d{1,2})?(?:/-)?""", RegexOption.IGNORE_CASE)
    private val HAS_DECIMALS = Regex("""\d\.\d{2}\b""")
    private val DATE_DMY = Regex("""\b(\d{1,2})[-/.](\d{1,2})[-/.](\d{4}|\d{2})\b""")
    private val DATE_YMD = Regex("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b""")
    private val LEADING_QTY = Regex("""^(\d{1,2})\s*[xX×]\s*(.+)$|^(\d{1,2})\s+(\D.+)$""")
    private val TRAILING_QTY = Regex("""^(.+?)\s*[xX×]\s*(\d{1,2})$""")

    private fun words(vararg w: String) = Regex("""\b(?:${w.joinToString("|")})\b""", RegexOption.IGNORE_CASE)

    private val SUBTOTAL = words("sub ?-?total", "net amount", "taxable(?: value| amount)?", "item total", "food total")
    private val DISCOUNT = words("discount", "disc", "off", "coupon", "promo", "savings?")
    private val SERVICE = words("service ch(?:ar)?ge?s?", "service", "s\\.? ?charge", "packing(?: charges?)?", "delivery(?: fee| charges?)?")
    private val TAX = words("[csiu]?gst", "tax(?:es)?", "vat", "cess")
    private val TIP = words("tip", "gratuity")
    private val TOTAL = words("grand total", "total(?: amount)?", "amount (?:due|payable)", "net payable", "bill amount", "to pay", "balance due")
    private val ROUNDING = words("round(?:ing)?(?: ?-?off)?", "r/off")
    private val NOISE = words(
        "invoice", "bill no", "gstin", "gst(?:in)? ?no", "fssai", "phone", "tel", "mob(?:ile)?", "ph", "table", "date", "time",
        "cashier", "covers?", "pax", "order", "token", "qty", "kot", "cash", "change", "card", "upi", "visa", "mastercard",
        "tendered", "paid", "thank", "hsn", "cin", "pan", "steward", "waiter", "server", "guests?", "total qty", "total items?"
    )

    fun parse(lines: List<String>, minorDigits: Int = 2): ParsedReceipt {
        val decimalsUsed = lines.count { HAS_DECIMALS.containsMatchIn(it) } >= 2
        val scale = generateSequence(1L) { it * 10 }.elementAt(minorDigits)

        fun amount(token: String): Long? {
            val number = token.filter { it.isDigit() || it == '.' }.trimEnd('.')
            if (number.isEmpty() || number.count { it == '.' } > 1) return null
            val parts = number.split('.')
            if (parts[0].length > 9) return null
            val fraction = parts.getOrElse(1) { "" }.padEnd(minorDigits, '0').take(minorDigits)
            return (parts[0].ifEmpty { "0" }).toLong() * scale + (fraction.ifEmpty { "0" }).toLong()
        }

        val items = mutableListOf<ReceiptItem>()
        var discount = 0L
        var service = 0L
        var tax = 0L
        var tip = 0L
        var total: Long? = null
        var date: LocalDate? = null
        var pastItems = false

        for (raw in lines) {
            val line = raw.trim().replace(Regex("""([₹$€£])\s+"""), "$1")
            if (date == null) date = findDate(line)
            val tokens = line.split(Regex("""\s+""")).toMutableList()
            val numbers = ArrayDeque<String>()
            while (tokens.isNotEmpty() && AMOUNT.matches(tokens.last())) numbers.addFirst(tokens.removeAt(tokens.lastIndex))
            if (numbers.isEmpty()) continue
            val last = numbers.last()
            val value = amount(last) ?: continue
            val label = tokens.joinToString(" ").trim(' ', ':', '-', '.', '@', '=')

            when {
                ROUNDING.containsMatchIn(label) -> pastItems = true
                TOTAL.containsMatchIn(label) && !SUBTOTAL.containsMatchIn(label) && !words("qty", "items?").containsMatchIn(label) -> {
                    pastItems = true
                    // "Total" can appear before and after tax; the largest is what was paid.
                    total = maxOf(total ?: 0, value)
                }
                SUBTOTAL.containsMatchIn(label) -> pastItems = true
                DISCOUNT.containsMatchIn(label) -> discount += value
                TIP.containsMatchIn(label) -> tip += value
                NOISE.containsMatchIn(label) -> Unit
                SERVICE.containsMatchIn(label) -> { service += value; pastItems = true }
                TAX.containsMatchIn(label) -> { tax += value; pastItems = true }
                pastItems || value == 0L || label.count(Char::isLetter) < 2 -> Unit
                // On a bill printed with decimals, "Road 12" is an address and not a ₹12 dish.
                decimalsUsed && !HAS_DECIMALS.containsMatchIn(last) -> Unit
                findDate(line) != null -> Unit
                else -> items += item(label, numbers.dropLast(1).mapNotNull(::amount), value, scale)
            }
        }
        val merchant = lines.map(String::trim).firstOrNull { line ->
            line.count(Char::isLetter) >= 3 && !NOISE.containsMatchIn(line) && !TAX.containsMatchIn(line)
        }.orEmpty()
        return ParsedReceipt(merchant.take(60), date, items, discount, service, tax, tip, total)
    }

    /** Works out the quantity from "2 x Dosa 160.00" or from "Dosa 2 80.00 160.00" columns. */
    private fun item(label: String, columns: List<Long>, value: Long, scale: Long): ReceiptItem {
        var name = label
        var quantity = 1
        for (column in columns) {
            val count = column / scale
            if (column % scale == 0L && count in 2..99 && value % count == 0L &&
                (columns.size == 1 || columns.any { it == value / count })
            ) {
                quantity = count.toInt()
                break
            }
        }
        LEADING_QTY.matchEntire(name)?.let { match ->
            val count = (match.groupValues[1] + match.groupValues[3]).toInt()
            name = match.groupValues[2] + match.groupValues[4]
            if (quantity == 1 && count > 1 && value % count == 0L && columns.isEmpty()) quantity = count
        }
        TRAILING_QTY.matchEntire(name)?.let { match ->
            val count = match.groupValues[2].toInt()
            name = match.groupValues[1]
            if (quantity == 1 && count > 1 && value % count == 0L) quantity = count
        }
        return ReceiptItem(name.trim().take(80), quantity, value / quantity)
    }

    private fun findDate(line: String): LocalDate? {
        DATE_YMD.find(line)?.destructured?.let { (y, m, d) ->
            return runCatching { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }.getOrNull()
        }
        DATE_DMY.find(line)?.destructured?.let { (d, m, y) ->
            val year = if (y.length == 2) 2000 + y.toInt() else y.toInt()
            return runCatching { LocalDate.of(year, m.toInt(), d.toInt()) }.getOrNull()
        }
        return null
    }
}
