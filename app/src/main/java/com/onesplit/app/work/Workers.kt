package com.onesplit.app.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.onesplit.app.App
import com.onesplit.app.R
import com.onesplit.app.app
import com.onesplit.app.data.Reminder
import com.onesplit.app.domain.Money
import com.onesplit.app.util.PaymentMessage
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Adds recurring expenses that have come due. Also run at each start, so none are ever missing. */
class RecurringWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        for (expense in app.repository.addDueRecurring(LocalDate.now())) {
            Notifications.show(
                app, Notifications.RECURRING, expense.id.toInt(), app.getString(R.string.recurring_added),
                "${expense.title} · ${Money.format(expense.total, expense.currency)}", expense.groupId,
            )
        }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val work = WorkManager.getInstance(context)
            work.enqueueUniquePeriodicWork(
                "recurring", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<RecurringWorker>(6, TimeUnit.HOURS).build(),
            )
            runNow(context)
        }

        fun runNow(context: Context) {
            WorkManager.getInstance(context)
                .enqueueUniqueWork("recurring-now", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<RecurringWorker>().build())
        }
    }
}

/** Reminds the user about a debt, and keeps doing so if asked to, until it is settled. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        val repository = app.repository
        val reminder = repository.reminder(inputData.getLong(ID, 0)) ?: return Result.success()
        val person = repository.person(reminder.personId)
        val owed = repository.owedForReminder(reminder)
        if (person == null || owed == null || owed.first == 0L) {
            repository.deleteReminder(reminder.id)
            return Result.success()
        }
        val (amount, currency) = owed
        val money = Money.format(abs(amount), currency)
        val group = repository.group(reminder.groupId)?.name.orEmpty()
        val theyOwe = amount > 0
        val me = repository.snapshot().me
        Notifications.show(
            app, Notifications.REMINDERS, reminder.id.toInt(),
            app.getString(if (theyOwe) R.string.person_owes_you else R.string.you_owe_person, person.name, money), group, reminder.groupId,
            if (theyOwe) PaymentMessage.intent(app, person.name, me, amount, currency, group) else null,
        )
        if (reminder.repeatDays == 0) repository.deleteReminder(reminder.id) else {
            val next = nextDue(reminder, System.currentTimeMillis())
            repository.updateReminder(next)
            // This work is still running under the unique name, so the next one has to queue behind it.
            schedule(app, next, ExistingWorkPolicy.APPEND_OR_REPLACE)
        }
        return Result.success()
    }

    companion object {
        private const val ID = "id"
        private fun name(id: Long) = "reminder-$id"

        /** The next time after [now], at the same time of day even across a clock change. */
        fun nextDue(reminder: Reminder, now: Long, zone: ZoneId = ZoneId.systemDefault()): Reminder {
            var due = Instant.ofEpochMilli(reminder.dueAt).atZone(zone)
            do due = due.plusDays(reminder.repeatDays.toLong()) while (due.toInstant().toEpochMilli() <= now)
            return reminder.copy(dueAt = due.toInstant().toEpochMilli())
        }

        fun schedule(context: Context, reminder: Reminder, policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) {
            val delay = (reminder.dueAt - System.currentTimeMillis()).coerceAtLeast(0)
            WorkManager.getInstance(context).enqueueUniqueWork(
                name(reminder.id), policy,
                OneTimeWorkRequestBuilder<ReminderWorker>()
                    .setInitialDelay(Duration.ofMillis(delay)).setInputData(workDataOf(ID to reminder.id)).addTag(TAG).build(),
            )
        }

        fun cancel(context: Context, id: Long) {
            WorkManager.getInstance(context).cancelUniqueWork(name(id))
        }

        /** After a restore, ids mean different reminders. */
        suspend fun rescheduleAll(app: App) {
            WorkManager.getInstance(app).cancelAllWorkByTag(TAG).result.get()
            for (reminder in app.repository.reminders.first()) schedule(app, reminder)
        }

        private const val TAG = "reminder"
    }
}
