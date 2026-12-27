package com.onesplit.app.util

import android.content.Context
import android.content.Intent
import com.onesplit.app.R
import com.onesplit.app.data.Person
import com.onesplit.app.domain.Money
import com.onesplit.app.domain.Upi

/** The text a user sends to someone who owes them, with a UPI link when there is one to give. */
object PaymentMessage {
    fun text(context: Context, name: String, me: Person?, amount: Long, currency: String, group: String): String {
        val message = context.getString(R.string.reminder_message, name, Money.format(amount, currency), group)
        if (me == null || currency != "INR" || !Upi.isValidId(me.upiId)) return message
        return message + "\n" + context.getString(R.string.reminder_upi, me.upiId) + "\n" + Upi.link(me.upiId, me.name, amount, group)
    }

    fun intent(context: Context, name: String, me: Person?, amount: Long, currency: String, group: String): Intent =
        Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, text(context, name, me, amount, currency, group))
}
