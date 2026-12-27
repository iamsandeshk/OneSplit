package com.onesplit.app.domain

import java.net.URLEncoder

object Upi {
    private val VPA = Regex("""[A-Za-z0-9._-]{2,256}@[A-Za-z][A-Za-z0-9]{1,63}""")

    fun isValidId(id: String): Boolean = VPA.matches(id.trim())

    /**
     * Payment link in the format NPCI defines for UPI apps and QR codes. UPI settles in rupees
     * only, so there is deliberately no currency parameter.
     */
    fun link(payeeId: String, payeeName: String, amountPaise: Long, note: String): String {
        require(isValidId(payeeId)) { "not a UPI ID" }
        require(amountPaise > 0) { "amount must be positive" }
        val amount = "%d.%02d".format(java.util.Locale.ROOT, amountPaise / 100, amountPaise % 100)
        return "upi://pay?pa=${payeeId.trim()}&pn=${encode(payeeName)}&am=$amount&cu=INR" +
            if (note.isBlank()) "" else "&tn=${encode(note.take(80))}"
    }

    // UPI apps show a literal "+" for form-encoded spaces.
    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
}
