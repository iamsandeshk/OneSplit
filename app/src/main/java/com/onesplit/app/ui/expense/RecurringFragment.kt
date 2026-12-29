package com.onesplit.app.ui.expense

import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.picker.app.SeslTimePickerDialog
import com.onesplit.app.R
import com.onesplit.app.app
import com.onesplit.app.data.Recurring
import com.onesplit.app.data.Reminder
import com.onesplit.app.domain.Money
import com.onesplit.app.ui.Avatar
import com.onesplit.app.ui.ListScreen
import com.onesplit.app.ui.MainActivity
import com.onesplit.app.ui.Row
import com.onesplit.app.ui.choose
import com.onesplit.app.ui.click
import com.onesplit.app.ui.confirm
import com.onesplit.app.ui.details
import com.onesplit.app.ui.groups.GroupDetailFragment
import com.onesplit.app.ui.label
import com.onesplit.app.ui.medium
import com.onesplit.app.ui.observe
import com.onesplit.app.ui.pickDate
import com.onesplit.app.ui.toast
import com.onesplit.app.work.Notifications
import com.onesplit.app.work.ReminderWorker
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

class RecurringFragment : ListScreen() {
    private val repository get() = requireContext().app.repository

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(R.string.recurring))
        observe(combine(repository.ledger.filterNotNull(), repository.recurring, ::Pair)) { (ledger, rules) ->
            adapter.submit(
                if (rules.isEmpty()) listOf(Row.Empty(R.drawable.ic_repeat, getString(R.string.no_recurring), getString(R.string.no_recurring_hint), getString(R.string.add_expense),
                    click { main.open(ExpenseEditFragment.new(null)) }))
                else rules.map { rule ->
                    val status = if (rule.active) getString(R.string.next_on, repository.nextDate(rule).medium()) else getString(R.string.paused)
                    val where = rule.groupId?.let { ledger.group[it]?.name } ?: getString(R.string.personal)
                    Row.Item(
                        rule.id, rule.title, "$where · $status", Avatar.of(rule.category), Money.format(rule.total, rule.currency),
                        getString(rule.frequency.label), onClick = click { actions(rule, status) },
                    )
                }
            )
        }
    }

    private fun actions(rule: Recurring, status: String) = details(
        rule.title, "${Money.format(rule.total, rule.currency)} · ${getString(rule.frequency.label)}\n$status",
        (if (rule.active) R.string.pause else R.string.resume) to {
            main.lifecycleScope.launch { repository.setRecurringActive(rule, !rule.active, LocalDate.now()) }
        },
    ) {
        confirm(R.string.stop_repeating, R.string.stop_repeating_message, R.string.delete) {
            main.lifecycleScope.launch { repository.deleteRecurring(rule.id) }
        }
    }
}

class RemindersFragment : ListScreen() {
    private val repository get() = requireContext().app.repository

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(R.string.reminders))
        observe(combine(repository.ledger.filterNotNull(), repository.reminders, ::Pair)) { (ledger, reminders) ->
            adapter.submit(
                if (reminders.isEmpty()) listOf(Row.Empty(R.drawable.ic_bell, getString(R.string.no_reminders), getString(R.string.no_reminders_hint)))
                else reminders.map { reminder ->
                    val time = Instant.ofEpochMilli(reminder.dueAt).atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
                    val title = getString(R.string.settle_with, ledger.name(reminder.personId))
                    val text = "${ledger.group[reminder.groupId]?.name} · $time\n${getString(ReminderDialogs.repeatLabel(reminder.repeatDays))}"
                    Row.Item(
                        reminder.id, title, text, Avatar.of(ledger.person[reminder.personId]),
                        onClick = click {
                            details(title, text, R.string.open_group to { main.open(GroupDetailFragment.of(reminder.groupId, true)) }) { confirm(R.string.delete_reminder, R.string.delete_reminder_message, R.string.delete) {
                                val app = requireContext().app
                                main.lifecycleScope.launch {
                                    repository.deleteReminder(reminder.id)
                                    ReminderWorker.cancel(app, reminder.id)
                                }
                            } }
                        },
                    )
                }
            )
        }
    }
}

object ReminderDialogs {
    private val REPEATS = listOf(0, 1, 3, 7)

    fun repeatLabel(days: Int) = when (days) {
        0 -> R.string.once
        1 -> R.string.daily_until_settled
        3 -> R.string.three_days_until_settled
        else -> R.string.weekly_until_settled
    }

    /** Date, then time, then how often. */
    fun add(fragment: Fragment, groupId: Long, personId: Long) {
        val context = fragment.requireContext()
        val start = LocalDateTime.now().plusHours(1)
        fragment.pickDate(start.toLocalDate()) { date ->
            SeslTimePickerDialog(context, { _, hour, minute ->
                val due = date.atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                if (due <= System.currentTimeMillis()) return@SeslTimePickerDialog context.toast(R.string.time_passed)
                fragment.choose(R.string.repeat, REPEATS, 0, { context.getString(repeatLabel(it)) }) { days ->
                    val activity = fragment.requireActivity() as MainActivity
                    Notifications.askPermission(activity)
                    activity.lifecycleScope.launch {
                        val reminder = Reminder(groupId = groupId, personId = personId, dueAt = due, repeatDays = days)
                        ReminderWorker.schedule(context.app, reminder.copy(id = context.app.repository.addReminder(reminder)))
                        activity.toast(R.string.reminder_set)
                    }
                }
            }, start.hour, 0, DateFormat.is24HourFormat(context)).show()
        }
    }
}
