package com.onesplit.app.ui

import android.content.Context
import com.onesplit.app.R
import com.onesplit.app.data.Expense
import com.onesplit.app.data.Ledger
import com.onesplit.app.domain.Money
import java.time.LocalDate

/** "Asha paid ₹1,200" with what it means for the user on the right. */
fun expenseRow(
    context: Context, ledger: Ledger, expense: Expense, showDate: Boolean = true, showGroup: Boolean = false,
    onClick: (Expense) -> Unit,
): Row.Item {
    val amount = Money.format(expense.total, expense.currency)
    val date = context.relativeDay(LocalDate.ofEpochDay(expense.date)).takeIf { showDate }
    val key = "expense:${expense.id}"
    if (expense.groupId == null) {
        val where = context.getString(R.string.personal).takeIf { showGroup }
        return Row.Item(
            key, expense.title, listOfNotNull(where ?: context.getString(expense.category.label), date).joinToString(" · "),
            Avatar.of(expense.category), amount, onClick = click { onClick(expense) },
        )
    }
    val shares = ledger.sharesOf[expense.id].orEmpty()
    val payers = shares.filter { it.paid > 0 }
    val payer = when {
        payers.size > 1 -> context.getString(R.string.people_paid, payers.size, amount)
        payers.firstOrNull()?.personId == ledger.me?.id -> context.getString(R.string.you_paid, amount)
        else -> context.getString(R.string.person_paid, payers.firstOrNull()?.let { ledger.name(it.personId) }.orEmpty(), amount)
    }
    val mine = shares.firstOrNull { it.personId == ledger.me?.id }
    val effect = (mine?.paid ?: 0) - (mine?.owed ?: 0)
    val group = ledger.group[expense.groupId]?.name?.takeIf { showGroup }
    return Row.Item(
        key, expense.title, listOfNotNull(payer, group, date).joinToString(" · "), Avatar.of(expense.category),
        end = if (effect == 0L) null else Money.format(kotlin.math.abs(effect), expense.currency),
        endSub = context.getString(
            when {
                effect > 0 -> R.string.you_lent
                effect < 0 -> R.string.you_borrowed
                mine?.included == true -> R.string.even
                else -> R.string.not_involved
            }
        ),
        tone = if (effect > 0) Tone.POSITIVE else Tone.NEGATIVE,
        onClick = click { onClick(expense) },
    )
}

/** An expense in a group's history: a card with what it was for, who paid and the whole amount. */
fun expenseCard(context: Context, ledger: Ledger, expense: Expense, onClick: (Expense) -> Unit): Row.Item {
    val payers = ledger.sharesOf[expense.id].orEmpty().filter { it.paid > 0 }
        .joinToString { if (it.personId == ledger.me?.id) context.getString(R.string.you) else ledger.name(it.personId) }
    val date = context.relativeDay(LocalDate.ofEpochDay(expense.date))
    return Row.Item(
        "expense:${expense.id}", expense.title, "$payers · $date", Avatar.of(expense.category),
        Money.format(expense.total, expense.currency), onClick = click { onClick(expense) }, alone = true,
    )
}

/** "You are owed ₹200", "You owe ₹200" or "Settled up". */
fun balanceText(context: Context, net: Long, currency: String): String = when {
    net > 0 -> context.getString(R.string.you_are_owed_amount, Money.format(net, currency))
    net < 0 -> context.getString(R.string.you_owe_amount, Money.format(-net, currency))
    else -> context.getString(R.string.settled_up)
}

fun tone(net: Long) = if (net > 0) Tone.POSITIVE else if (net < 0) Tone.NEGATIVE else Tone.MUTED
