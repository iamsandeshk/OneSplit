package com.onesplit.app.domain

object Csv {
    fun row(vararg cells: Any?): String = cells.joinToString(",") { escape(it?.toString().orEmpty()) } + "\r\n"

    /** Quotes when needed, and stops spreadsheets from running text that looks like a formula. */
    private fun escape(cell: String): String {
        val isNumber = cell.matches(Regex("""-?\d+(\.\d+)?"""))
        val safe = if (!isNumber && cell.isNotEmpty() && cell[0] in "=+-@\t\r") "'$cell" else cell
        return if (safe.any { it in ",\"\n\r" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }
}
