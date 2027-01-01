package com.onesplit.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.onesplit.app.data.*
import com.onesplit.app.domain.*
import com.onesplit.app.ui.scan.ScanModel
import com.onesplit.app.util.Exporter
import com.onesplit.app.util.PaymentMessage
import com.onesplit.app.work.ReminderWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
class RepositoryTest {
    private val app get() = ApplicationProvider.getApplicationContext<App>()
    private val job = Job()
    private lateinit var db: AppDatabase
    private lateinit var repository: Repository
    private var me = 0L
    private var asha = 0L
    private var ravi = 0L
    private var group = 0L
    private val today = LocalDate.of(2026, 5, 20)

    @Before fun setUp() = runBlocking {
        db = AppDatabase.inMemory(app)
        repository = Repository(db, CoroutineScope(Dispatchers.Default + job))
        repository.ensureMe("Me")
        repository.ensureMe("Again")
        me = repository.snapshot().me!!.id
        asha = repository.savePerson(Person(name = "Asha"))
        ravi = repository.savePerson(Person(name = "Ravi"))
        group = repository.saveGroup(Group(name = "Goa", currency = "INR", createdAt = 0), listOf(me, asha, ravi))
    }

    @After fun tearDown() {
        job.cancel()
        db.close()
    }

    private fun draft(amount: Long = 90000) = ExpenseDraft(
        groupId = group, title = "Dinner", currency = "INR", subtotal = amount, people = listOf(me, asha, ravi), payers = mapOf(me to 0L), date = today.toEpochDay(),
    )

    @Test fun expensesPaymentsAndBalances() = runBlocking {
        assertEquals(1, repository.snapshot().people.count { it.isMe })
        val id = repository.saveExpense(draft())
        var ledger = repository.snapshot()
        assertEquals(mapOf(me to 60000L, asha to -30000L, ravi to -30000L), ledger.net(group))
        assertEquals(mapOf("INR" to Ledger.Totals(owed = 60000)), ledger.myTotals())

        repository.settle(Settlement(0, group, asha, me, 30000, "INR", PaymentMethod.UPI, today.toEpochDay(), 0))
        assertEquals(30000L, repository.snapshot().myNet(group))

        // Editing replaces the shares instead of adding to them.
        repository.saveExpense(repository.draftOf(id)!!.copy(subtotal = 60000, payers = mapOf(me to 20000L, ravi to 40000L)))
        ledger = repository.snapshot()
        assertEquals(1, ledger.expenses.size)
        assertEquals(mapOf(me to -30000L, asha to 10000L, ravi to 20000L), ledger.net(group))

        repository.deleteSettlement(ledger.settlements.single().id)
        repository.deleteExpense(id)
        assertTrue(repository.snapshot().net(group).values.all { it == 0L })
        assertEquals(
            listOf(EventType.EXPENSE_DELETED, EventType.SETTLEMENT_DELETED, EventType.EXPENSE_EDITED, EventType.SETTLED, EventType.EXPENSE_ADDED, EventType.GROUP_CREATED),
            repository.activity.first().map { it.type },
        )
    }

    @Test fun draftSurvivesSavingForEveryMode() = runBlocking {
        val modes = listOf(
            draft().copy(splitMode = SplitMode.EXACT, inputs = mapOf(me to 10000, asha to 30000, ravi to 50000)),
            draft().copy(splitMode = SplitMode.PERCENT, inputs = mapOf(me to 2500, asha to 2500, ravi to 5000)),
            draft().copy(splitMode = SplitMode.SHARES, inputs = mapOf(me to 100, asha to 150, ravi to 300)),
            draft().copy(splitMode = SplitMode.ITEMS, inputs = mapOf(me to 0, asha to 0, ravi to 0),
                items = listOf(DraftItem("Rice", 2, 30000, setOf(me, asha)), DraftItem("Tea", 1, 30000, setOf(ravi)))),
            draft().copy(splitMode = SplitMode.GIVEN, people = listOf(asha), inputs = mapOf(me to 0, asha to 0)),
            draft().copy(people = listOf(me, asha), inputs = mapOf(me to 0, asha to 0, ravi to 0), gives = mapOf(asha to ravi)),
            draft().copy(inputs = mapOf(me to 0, asha to 0, ravi to 0), gives = mapOf(asha to ravi, me to ravi)),
        ).map { it.copy(charges = Charges(discount = Adjustment(false, 5000), tax = Adjustment(true, 500)), notes = "n") }
        for (draft in modes) {
            val id = repository.saveExpense(draft)
            assertEquals(draft.copy(id = id), repository.draftOf(id))
            val shares = repository.snapshot().sharesOf.getValue(id)
            assertEquals(89250L, shares.sumOf { it.owed })
            assertEquals(89250L, shares.sumOf { it.paid })
        }
    }

    @Test fun whoeverTakesAShareOwesIt() = runBlocking {
        repository.saveExpense(draft().copy(gives = mapOf(ravi to asha)))
        assertEquals(mapOf(me to 60000L, asha to -60000L), repository.snapshot().net(group).filterValues { it != 0L })
        // It survives a backup.
        repository.import(Backup.decode(repository.export().encode()))
        assertEquals(asha, repository.snapshot().sharesOf.values.single().single { it.personId == ravi }.givenTo)
    }

    @Test fun incompleteExpensesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repository.saveExpense(draft(0)) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repository.saveExpense(draft().copy(payers = mapOf(me to 1L, asha to 2L))) } }
        assertTrue(runBlocking { repository.snapshot() }.expenses.isEmpty())
    }

    @Test fun peopleInUseCannotBeDeleted() = runBlocking {
        val people = repository.snapshot().person
        assertFalse(repository.deletePerson(people.getValue(asha)))
        assertFalse(repository.deletePerson(people.getValue(me)))
        val spare = repository.savePerson(Person(name = "Spare"))
        assertTrue(repository.deletePerson(repository.person(spare)!!))
    }

    @Test fun recurringCatchesUpOnceAndPauses() = runBlocking {
        val id = repository.saveExpense(draft().copy(date = LocalDate.of(2026, 1, 31).toEpochDay()))
        repository.startRecurring(id, Frequency.MONTHLY, 1)
        val added = repository.addDueRecurring(today)
        assertEquals(listOf("2026-02-28", "2026-03-31", "2026-04-30"), added.map { LocalDate.ofEpochDay(it.date).toString() })
        assertTrue(repository.addDueRecurring(today).isEmpty())
        val rule = repository.recurring.first().single()
        repository.setRecurringActive(rule, false, today)
        assertTrue(repository.addDueRecurring(today.plusYears(1)).isEmpty())
        // Resuming a year on carries on from then instead of adding the year that was skipped.
        repository.setRecurringActive(repository.recurring.first().single(), true, today.plusYears(1))
        assertEquals("2027-05-31", repository.nextDate(repository.recurring.first().single()).toString())
        repository.deleteRecurring(rule.id)
        assertEquals(4, repository.snapshot().expenses.size)
    }

    @Test fun backupRoundTripAndRejection() = runBlocking {
        repository.startRecurring(repository.saveExpense(draft()), Frequency.WEEKLY, 1)
        repository.settle(Settlement(0, group, asha, me, 100, "INR", PaymentMethod.CASH, 1, 0))
        repository.addReminder(Reminder(groupId = group, personId = asha, dueAt = 5))
        val account = repository.saveAccount(Account(name = "Cash", kind = AccountKind.CASH, currency = "INR"))
        repository.saveExpense(draft().copy(accountId = account))
        val before = repository.export()
        val text = before.encode()
        repository.deleteGroup(group)
        assertTrue(repository.export().reminders.isEmpty())
        repository.import(Backup.decode(text))
        assertEquals(before.copy(createdAt = 0), repository.export().copy(createdAt = 0))

        for (bad in listOf("", "{}", "[1]", text.dropLast(20), text.replace("onesplit-backup", "other"), text.replace("\"version\":${Backup.VERSION}", "\"version\":99"))) {
            assertThrows(InvalidBackupException::class.java) { Backup.decode(bad) }
        }
        // A share that points at nobody: refused as a whole, with the existing data left alone.
        val broken = before.copy(shares = before.shares + before.shares.first().copy(personId = 999))
        assertThrows(android.database.SQLException::class.java) { runBlocking { repository.import(broken) } }
        assertEquals(before.copy(createdAt = 0), repository.export().copy(createdAt = 0))
    }

    @Test fun accountsFollowWhatThePersonPaid() = runBlocking {
        val bank = repository.saveAccount(Account(name = "Bank", kind = AccountKind.BANK, currency = "INR", opening = 100000))
        val dollars = repository.saveAccount(Account(name = "Dollars", kind = AccountKind.CASH, currency = "USD"))
        suspend fun balance() = repository.snapshot().balance(bank)
        val id = repository.saveExpense(draft().copy(accountId = bank))
        assertEquals(10000L, balance())
        // Of a bill two people paid, only the user's part left the account.
        repository.saveExpense(repository.draftOf(id)!!.copy(payers = mapOf(me to 40000L, asha to 50000L)))
        assertEquals(60000L, balance())
        val payment = Settlement(0, group, ravi, me, 5000, "INR", PaymentMethod.CASH, 1, 0, bank)
        repository.settle(payment)
        repository.settle(payment.copy(fromId = me, toId = asha, amount = 2000))
        assertEquals(63000L, balance())
        // Payments between others, other currencies and other payers never touch it.
        repository.settle(payment.copy(toId = asha))
        repository.settle(payment.copy(accountId = dollars))
        repository.saveExpense(draft().copy(accountId = bank, payers = mapOf(asha to 0L)))
        assertEquals(63000L, balance())
        assertEquals(0L, repository.snapshot().balance(dollars))
        // A repeating expense outlives its account.
        repository.startRecurring(id, Frequency.MONTHLY, 1)
        repository.deleteAccount(bank)
        assertNull(repository.draftOf(id)!!.accountId)
        assertEquals(1, repository.addDueRecurring(today.plusMonths(1)).size)
        assertEquals(4, repository.snapshot().settlements.size)
    }

    /** Someone updating the app must find everything they had. */
    @Test fun firstVersionDatabaseAndBackupStillOpen() = runBlocking {
        val schema = org.json.JSONObject(java.io.File("schemas/com.onesplit.app.data.AppDatabase/1.json").readText()).getJSONObject("database")
        app.openOrCreateDatabase("old.db", 0, null).use { old ->
            val tables = schema.getJSONArray("entities")
            for (i in 0 until tables.length()) tables.getJSONObject(i).run {
                val name = getString("tableName")
                old.execSQL(getString("createSql").replace("\${TABLE_NAME}", name))
                val indices = optJSONArray("indices")
                for (j in 0 until (indices?.length() ?: 0)) old.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", name))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
            old.execSQL("INSERT INTO people VALUES (1, 'Sam', '', 0, 1), (2, 'Asha', '', 1, 0)")
            old.execSQL("INSERT INTO `groups` VALUES (1, 'Goa', 'TRIP', 'INR', 1, 0, 0)")
            old.execSQL("INSERT INTO group_members VALUES (1, 1), (1, 2)")
            old.execSQL("INSERT INTO settlements VALUES (1, 1, 2, 1, 700, 'INR', 'CASH', 5, 5)")
            val row = android.content.ContentValues()
            old.rawQuery("PRAGMA table_info(expenses)", null).use { c ->
                while (c.moveToNext()) if (c.getInt(3) == 1) row.put(c.getString(1), if (c.getString(2) == "TEXT") "OTHER" else "0")
            }
            row.put("id", 1); row.put("groupId", 1); row.put("title", "Villa"); row.put("splitMode", "EQUAL"); row.put("total", 1000)
            old.insertOrThrow("expenses", null, row)
            old.execSQL("INSERT INTO expense_shares VALUES (1, 1, 1000, 500, 1, 0), (1, 2, 0, 500, 1, 0)")
            old.version = 1
        }
        val upgraded = AppDatabase.open(app, "old.db")
        val opened = Repository(upgraded, CoroutineScope(Dispatchers.Default + job))
        val ledger = opened.snapshot()
        assertEquals("Villa", ledger.expenses.single().title)
        assertEquals(mapOf(1L to -200L, 2L to 200L), ledger.net(1))
        val account = opened.saveAccount(Account(name = "Cash", kind = AccountKind.CASH, currency = "INR"))
        opened.settle(Settlement(0, 1, 2, 1, 300, "INR", PaymentMethod.CASH, 6, 0, account))
        assertEquals(300L, opened.snapshot().balance(account))
        opened.deleteAccount(account)
        assertTrue(opened.snapshot().settlements.all { it.accountId == null })
        upgraded.close()

        val json = org.json.JSONObject(repository.export().encode()).put("version", 1).apply { remove("accounts") }
        assertTrue(Backup.decode(json.toString()).accounts.isEmpty())
    }

    @Test fun reminders() = runBlocking {
        repository.saveExpense(draft())
        val reminder = Reminder(groupId = group, personId = asha, dueAt = 0, repeatDays = 3)
        assertEquals(30000L to "INR", repository.owedForReminder(reminder))
        // Same wall-clock time over a daylight saving change, and in the future however late it ran.
        val zone = ZoneId.of("Europe/London")
        val due = ZonedDateTime.of(2026, 3, 27, 9, 0, 0, 0, zone)
        val next = ReminderWorker.nextDue(reminder.copy(dueAt = due.toInstant().toEpochMilli()), due.plusDays(4).toInstant().toEpochMilli(), zone)
        assertEquals(due.plusDays(6), java.time.Instant.ofEpochMilli(next.dueAt).atZone(zone))
        val person = Person(name = "Me", upiId = "me@upi")
        assertTrue(PaymentMessage.text(app, "Asha", person, 30000, "INR", "Goa").endsWith("upi://pay?pa=me@upi&pn=Me&am=300.00&cu=INR&tn=Goa"))
        assertFalse(PaymentMessage.text(app, "Asha", person, 30000, "USD", "Goa").contains("upi"))
    }

    @Test fun csvExport() = runBlocking {
        repository.saveExpense(draft())
        repository.settle(Settlement(0, group, asha, me, 100, "INR", PaymentMethod.CASH, today.toEpochDay(), 0))
        val lines = Exporter.csv(app, repository.snapshot(), group).trim().lines()
        assertEquals(5, lines.size)
        assertTrue(lines.any { it.trim() == "2026-05-20,Expense,Goa,Dinner,Other,INR,900,Asha,0,300," })
        assertEquals("2026-05-20,Payment,Goa,Asha to Me,,INR,1,Asha,1,,", lines.last().trim())
    }

    @Test fun scannedReceiptBecomesADraft() {
        val receipt = ReceiptParser.parse(listOf("Cafe Uno", "Tea 2 20.00 40.00", "Cake 60.00", "GST 5.00", "Total 105.00"))
        val draft = ScanModel.draft(receipt, "INR", today)
        assertEquals(listOf("Tea", "Cake"), draft.items.map { it.name })
        assertEquals(10500L, ScanModel.computedTotal(receipt))
        assertEquals(today.toEpochDay(), draft.date)
        assertNull(receipt.date)
        assertEquals(SplitMode.EQUAL, ScanModel.draft(ReceiptParser.parse(listOf("Shop", "Total 99.00")), "INR", today).splitMode)
    }
}
