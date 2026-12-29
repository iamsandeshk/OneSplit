package com.onesplit.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.core.view.children
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.onesplit.app.data.*
import com.onesplit.app.domain.*
import com.onesplit.app.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.Duration
import java.time.LocalDate

/** Shared by the tests that drive the real activity. */
abstract class ScreenTest {
    protected val app: App get() = ApplicationProvider.getApplicationContext()
    protected lateinit var scenario: ActivityScenario<MainActivity>
    protected var goa = 0L
    protected var flat = 0L
    protected var dinner = 0L

    protected fun seed() = runBlocking {
        val r = app.repository
        r.ensureMe("Me")
        val me = r.snapshot().me!!.also { r.savePerson(it.copy(name = "Sam", upiId = "sam@okbank")) }.id
        val (asha, ravi, meera) = listOf("Asha", "Ravi", "Meera").map { r.savePerson(Person(name = it, upiId = if (it == "Asha") "asha@okbank" else "")) }
        goa = r.saveGroup(Group(name = "Goa trip", kind = GroupKind.TRIP, currency = "INR", createdAt = 0), listOf(me, asha, ravi, meera))
        flat = r.saveGroup(Group(name = "Flat 4B", kind = GroupKind.HOME, currency = "INR", createdAt = 0), listOf(me, ravi))
        val today = LocalDate.now()
        r.saveAccount(Account(name = "Cash", kind = AccountKind.CASH, currency = "INR", opening = 450000))
        val bank = r.saveAccount(Account(name = "HDFC Bank", kind = AccountKind.BANK, currency = "INR", opening = 6250000))
        r.saveAccount(Account(name = "Visa card", kind = AccountKind.CARD, currency = "INR", opening = -824000))
        suspend fun add(group: Long?, title: String, c: Category, amount: Long, days: Long, payer: Long, people: List<Long>) = r.saveExpense(
            ExpenseDraft(groupId = group, title = title, category = c, currency = "INR", subtotal = amount, people = people, payers = mapOf(payer to 0L), date = today.minusDays(days).toEpochDay(), accountId = bank)
        )
        val all = listOf(me, asha, ravi, meera)
        for (m in 1L..5L) add(null, "Groceries", Category.GROCERIES, 200000 + m * 73100, m * 30, me, listOf(me))
        add(goa, "Villa", Category.STAY, 2400000, 3, asha, all)
        add(goa, "Scooter hire", Category.TRAVEL, 180000, 2, me, all)
        add(flat, "Electricity", Category.BILLS, 234000, 2, me, listOf(me, ravi))
        add(null, "Coffee", Category.FOOD, 32000, 0, me, listOf(me))
        dinner = r.saveExpense(ExpenseDraft(
            groupId = goa, title = "Dinner at Fisherman’s Wharf", category = Category.FOOD, currency = "INR", people = all, payers = mapOf(me to 0L),
            splitMode = SplitMode.ITEMS, date = today.toEpochDay(), notes = "Table by the river",
            items = listOf(DraftItem("Prawn curry", 2, 64000, setOf(me, asha)), DraftItem("Dal", 1, 32000, setOf(ravi, meera)), DraftItem("Naan", 6, 6000, all.toSet())),
            charges = Charges(Adjustment(true, 1000), Adjustment(true, 500), Adjustment(true, 500)),
        ))
        r.settle(Settlement(0, goa, ravi, asha, 200000, "INR", PaymentMethod.UPI, today.toEpochDay(), 0))
        r.startRecurring(add(flat, "Rent", Category.HOME, 3200000, 1, ravi, listOf(me, ravi)), Frequency.MONTHLY, 1)
        r.addReminder(Reminder(groupId = flat, personId = ravi, dueAt = System.currentTimeMillis() + 86_400_000L * 2, repeatDays = 7))
        app.prefs.currency = "INR"
        app.prefs.monthlyBudget = 3000000
    }

    protected fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        settle()
    }

    /** Lets the database, the flows and the animations finish. */
    protected fun settle() {
        repeat(12) {
            Thread.sleep(15)
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
        }
    }

    protected fun <T> on(action: (MainActivity) -> T): T {
        var result: T? = null
        scenario.onActivity { result = action(it) }
        settle()
        @Suppress("UNCHECKED_CAST") return result as T
    }

    protected fun tab(id: Int) = on { it.findViewById<BottomNavigationView>(R.id.navigation).selectedItemId = id }
    protected fun open(fragment: Fragment) = on { it.open(fragment) }
    protected fun detail() = on { it.supportFragmentManager.findFragmentById(R.id.detail_host) }

    protected fun texts(view: View): List<String> = when {
        view.visibility != View.VISIBLE -> emptyList()
        view is android.widget.TextView -> listOf(view.text.toString())
        view is android.view.ViewGroup -> view.children.flatMap { texts(it) }.toList()
        else -> emptyList()
    }

    protected fun detailTexts() = texts(detail()!!.requireView())
    protected fun list(fragment: Fragment?, id: Int = R.id.list) = fragment!!.requireView().findViewById<RecyclerView>(id)!!

    /** Nothing draws frames here, and the tab pill sets off when it is drawn on a new tab. */
    protected fun redraw(activity: MainActivity) = activity.window.decorView.run {
        draw(Canvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)))
    }

    protected fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** [dy] in dp over [ms], then time for the page to come to rest. */
    protected fun MainActivity.swipe(fromY: Int, dy: Int, ms: Int, x: Int = 180) {
        val density = resources.displayMetrics.density
        val start = SystemClock.uptimeMillis()
        val steps = (ms / 8).coerceAtLeast(2)
        fun send(action: Int, step: Int) {
            val y = (fromY + dy * step / steps.toFloat()) * density
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x * density, y, 0)
            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            window.decorView.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, 0)
        for (step in 1..steps) { pass(8); send(MotionEvent.ACTION_MOVE, step) }
        send(MotionEvent.ACTION_UP, steps)
        pass(4000)
    }

    protected fun shoot(name: String, view: (MainActivity) -> View = { it.window.decorView }) {
        val dir = System.getProperty("onesplit.screenshots") ?: return
        on { redraw(it) }
        on { activity ->
            val v = view(activity)
            // Animated drawables have no render thread to finish on here.
            v.jumpDrawablesToCurrentState()
            val bitmap = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(bitmap))
            File(dir).mkdirs()
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
