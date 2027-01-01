package com.onesplit.app

import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.core.view.children
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.onesplit.app.data.Prefs
import com.onesplit.app.domain.SplitMode
import com.onesplit.app.ui.expense.*
import com.onesplit.app.ui.groups.*
import com.onesplit.app.ui.more.*
import com.onesplit.app.ui.settings.SettingsFragment
import com.onesplit.app.ui.settle.SettleFragment
import com.onesplit.app.ui.stats.StatsFragment
import com.onesplit.app.ui.themeColor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Drives the real activity through what a user does most, including rotation and theme changes. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class FlowTest : ScreenTest() {
    @Before fun setUp() = seed()

    private fun field(id: Int) = detail()!!.requireView().findViewById<EditText>(id)
    private fun press(id: Int) = on { detailNow(it).requireView().findViewById<View>(id).performClick() }
    private fun detailNow(activity: com.onesplit.app.ui.MainActivity) = activity.supportFragmentManager.findFragmentById(R.id.detail_host)!!
    private fun saveForm() = on {
        detailNow(it).requireView().findViewById<View>(R.id.save).performClick()
    }
    private fun people() = detail()!!.requireView().findViewById<android.view.ViewGroup>(R.id.people).children.toList()

    @Test fun addingAnExpenseChangesTheBalance() {
        launch()
        val before = runBlocking { app.repository.snapshot() }.myNet(goa)
        open(ExpenseEditFragment.new(goa))
        on { field2(it, R.id.amount).setText("1000"); field2(it, R.id.name).setText("Taxi") }
        assertTrue(detailTexts().toString(), "₹250" in detailTexts())
        on { it.recreate() }
        assertEquals("Taxi", field(R.id.name).text.toString())
        assertEquals("1000", field(R.id.amount).text.toString())
        saveForm()
        assertNull(detail())
        assertEquals(before + 75000, runBlocking { app.repository.snapshot() }.myNet(goa))
    }

    private fun field2(activity: com.onesplit.app.ui.MainActivity, id: Int) = detailNow(activity).requireView().findViewById<EditText>(id)

    private fun pick(row: String) {
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        on { dialog.listView.run { performItemClick(null, (0 until adapter.count).first { adapter.getItem(it) == row }, 0) } }
    }

    @Test fun givingAllOfItToOnePerson() {
        launch()
        val before = runBlocking { app.repository.snapshot() }.net(goa)
        open(ExpenseEditFragment.new(goa))
        on { field2(it, R.id.amount).setText("1000"); field2(it, R.id.name).setText("Lent for shopping") }
        press(R.id.mode_row); pick("Given to one person")
        // Everyone but the one who paid, and nobody chosen until someone is.
        fun names() = people().map { it.findViewById<TextView>(R.id.title).text.toString() }
        fun chosen() = people().filter { it.findViewById<android.widget.RadioButton>(R.id.radio).isChecked }.map { it.findViewById<TextView>(R.id.title).text.toString() }
        assertEquals(listOf("Asha", "Meera", "Ravi"), names())
        assertEquals(emptyList<String>(), chosen())
        assertTrue(detailTexts().toString(), "Choose who you gave it to" in detailTexts())
        saveForm()
        assertNotNull(detail())
        on { people2(it)[0].performClick() }
        on { people2(it)[2].performClick() }
        assertEquals(listOf("Ravi"), chosen())
        assertTrue("₹1,000" in detailTexts())
        on { it.recreate() }
        assertEquals(listOf("Ravi"), chosen())
        scenario.onActivity { it.swipe(600, -400, 400) }
        shoot("given-edit")
        // If Ravi turns out to have paid, it cannot have been given to Ravi.
        press(R.id.payer_row); pick("Ravi")
        assertEquals(emptyList<String>(), chosen())
        press(R.id.payer_row); pick("You")
        // A split is between everyone again.
        press(R.id.mode_row); pick("Equally")
        assertEquals(4, detailTexts().count { it == "₹250" })
        press(R.id.mode_row); pick("Given to one person")
        on { people2(it)[2].performClick() }
        saveForm()
        assertNull(detail())
        val ledger = runBlocking { app.repository.snapshot() }
        val ravi = ledger.people.first { it.name == "Ravi" }.id
        val me = ledger.me!!.id
        assertEquals(before + mapOf(me to before.getValue(me) + 100000, ravi to before.getValue(ravi) - 100000), ledger.net(goa))
        val saved = ledger.expenses.maxBy { it.id }
        open(ExpenseDetailFragment.of(saved.id))
        assertTrue(detailTexts().toString(), "Given to one person" in detailTexts())
        shoot("given-detail")
        on { it.back() }
        open(ExpenseEditFragment.edit(saved.id))
        assertEquals(listOf("Ravi"), chosen())
    }

    @Test fun homeAddsToThePinnedGroupUntilItIsUnpinned() {
        launch()
        fun groups() = on { it.supportFragmentManager.findFragmentByTag("groups")!! }
        fun row(title: String) = list(groups()).children.first { title in texts(it) }
        /** The group a new expense started from Home is for. */
        fun groupFromHome(): String {
            tab(R.id.tab_home)
            on { it.supportFragmentManager.findFragmentByTag("home")!!.requireView().findViewById<View>(R.id.fab).performClick() }
            return on { a -> detailNow(a)!!.requireView().findViewById<TextView>(R.id.group).text.toString() }.also { on { it.back() } }
        }
        val unpinned = groupFromHome()
        assertNotEquals("Goa trip", unpinned)
        tab(R.id.tab_groups)
        on { row("Pinned group").performClick() }
        pick("Goa trip")
        assertTrue("Goa trip" in texts(row("Pinned group")))
        shoot("pinned")
        repeat(2) { assertEquals("Goa trip", groupFromHome()) }
        on { it.recreate() }
        assertEquals("Goa trip", groupFromHome())
        tab(R.id.tab_groups)
        on { list(groups()).children.last { "Goa trip" in texts(it) && "Pinned group" !in texts(it) }.performLongClick() }
        assertTrue("None" in texts(row("Pinned group")))
        assertEquals(unpinned, groupFromHome())
        // Archived since it was pinned.
        on { app.prefs.pinnedGroup = goa }
        runBlocking { app.repository.run { saveGroup(snapshot().group.getValue(goa).copy(archived = true), snapshot().members(goa).map { it.id }) } }
        settle()
        assertEquals(unpinned, groupFromHome())
    }

    @Test fun groupHistoryHasACardPerExpense() {
        launch()
        open(GroupDetailFragment.of(goa))
        val texts = detailTexts()
        assertTrue(texts.toString(), texts.containsAll(listOf("Villa", "₹24,000", "Scooter hire", "₹1,800")))
        assertTrue(texts.toString(), texts.any { it.startsWith("Asha · ") } && texts.any { it.startsWith("You · ") })
        on { a ->
            val list = list(detailNow(a), R.id.expenses)
            // Months are rows too; every expense stands apart from the next.
            val cards = list.children.filter { it.findViewById<View>(R.id.avatar) != null }.toList()
            assertTrue(cards.size >= 3)
            cards.zipWithNext { above, below -> assertTrue(below.top > above.bottom) }
        }
    }

    @Test fun unequalSplitIsCheckedBeforeSaving() {
        launch()
        open(ExpenseEditFragment.new(goa))
        val count = runBlocking { app.repository.snapshot() }.expenses.size
        on { field2(it, R.id.amount).setText("1000") }
        on { (detailNow(it) as ExpenseEditFragment).model.setMode(SplitMode.PERCENT) }
        assertEquals("25", people()[0].findViewById<EditText>(R.id.input).text.toString())
        on { people2(it)[0].findViewById<EditText>(R.id.input).setText("40") }
        assertTrue(detailTexts().any { it == "15% too much assigned" })
        saveForm()
        assertNotNull(detail())
        assertEquals(count, runBlocking { app.repository.snapshot() }.expenses.size)
        on { people2(it)[1].findViewById<EditText>(R.id.input).setText("10") }
        assertTrue("₹400" in detailTexts())
        // Leaving someone out takes them off the bill.
        on { people2(it)[1].performClick() }
        assertTrue(detailTexts().any { it == "10% left to assign" })
        on { people2(it)[0].findViewById<EditText>(R.id.input).setText("50") }
        saveForm()
        assertNull(detail())
        val ledger = runBlocking { app.repository.snapshot() }
        assertEquals(count + 1, ledger.expenses.size)
        val saved = ledger.expenses.maxBy { it.id }
        assertEquals(setOf(50000L, 25000L), ledger.sharesOf[saved.id]!!.filter { it.included }.map { it.owed }.toSet())
        assertEquals("Other", saved.title)
    }

    private fun people2(activity: com.onesplit.app.ui.MainActivity) =
        detailNow(activity).requireView().findViewById<android.view.ViewGroup>(R.id.people).children.toList()

    @Test fun leavingATypedExpenseAsksFirst() {
        launch()
        val back = { on { it.onBackPressedDispatcher.onBackPressed() } }
        open(ExpenseEditFragment.new(goa))
        back()
        assertNull(detail())
        open(ExpenseEditFragment.edit(dinner))
        back()
        assertNull(detail())
        open(GroupEditFragment.of(goa))
        back()
        assertNull(detail())
        open(ExpenseEditFragment.new(goa))
        on { field2(it, R.id.amount).setText("12") }
        back()
        assertTrue(detail() is ExpenseEditFragment)
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        on { dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick() }
        assertNull(detail())
    }

    @Test fun itemSheetAddsALine() {
        launch()
        open(ExpenseEditFragment.edit(dinner))
        press(R.id.add_item)
        on {
            val sheet = detailNow(it).childFragmentManager.fragments.filterIsInstance<ItemSheet>().single().requireView()
            sheet.findViewById<EditText>(R.id.name).setText("Lassi")
            sheet.findViewById<EditText>(R.id.quantity).setText("4")
            sheet.findViewById<EditText>(R.id.price).setText("50")
            sheet.findViewById<View>(R.id.done).performClick()
        }
        assertTrue("4 × Lassi" in detailTexts())
        assertEquals("2160", field(R.id.amount).text.toString())
        saveForm()
        assertEquals(4, runBlocking { app.repository.items(dinner) }.size)
    }

    @Test fun settlingClearsTheDebt() {
        launch()
        val ledger = runBlocking { app.repository.snapshot() }
        val mine = ledger.transfers(ledger.group[goa]!!).first { it.from == ledger.me!!.id }
        open(SettleFragment.of(goa, mine.from, mine.to, mine.amount))
        assertEquals(View.VISIBLE, on { detailNow(it).requireView().findViewById<View>(R.id.qr).visibility })
        saveForm()
        assertNull(detail())
        assertEquals(0L, runBlocking { app.repository.snapshot() }.myNet(goa))
    }

    @Test fun creatingAGroup() {
        launch()
        open(GroupEditFragment.of(0))
        saveForm()
        assertTrue(detail() is GroupEditFragment)
        on { field2(it, R.id.name).setText("Book club") }
        on { people2(it)[1].performClick() }
        saveForm()
        assertTrue(detail() is GroupDetailFragment)
        val ledger = runBlocking { app.repository.snapshot() }
        assertEquals(2, ledger.members(ledger.groups.single { it.name == "Book club" }.id).size)
    }

    @Test fun moreLeadsEverywhereAndSettingsOpensFromTheTop() {
        launch()
        fun more(row: Int) = on { a ->
            list(a.supportFragmentManager.findFragmentByTag("more")).findViewHolderForAdapterPosition(row)!!.itemView.performClick()
        }
        tab(R.id.tab_more)
        for ((row, screen) in listOf(0 to PeopleFragment::class, 2 to AccountsFragment::class, 3 to StatsFragment::class, 4 to RecurringFragment::class)) {
            more(row)
            assertEquals(screen, detail()!!::class)
            on { it.onBackPressedDispatcher.onBackPressed() }
        }
        more(1)
        assertEquals(R.id.tab_groups, on { it.findViewById<BottomNavigationView>(R.id.navigation).selectedItemId })
        for ((id, key) in listOf(R.id.tab_home to "home", R.id.tab_groups to "groups", R.id.tab_activity to "activity", R.id.tab_more to "more")) {
            tab(id)
            on { it.supportFragmentManager.findFragmentByTag(key)!!.requireView().findViewById<View>(R.id.open_settings).performClick() }
            assertTrue(key, detail() is SettingsFragment)
            on { it.recreate() }
            assertTrue(key, detail() is SettingsFragment)
            on { it.onBackPressedDispatcher.onBackPressed() }
            assertNull(detail())
        }
    }

    @Test fun homeFollowsTheBudgetWhileSettingsIsOpen() {
        launch()
        open(SettingsFragment())
        on { app.prefs.monthlyBudget = 7777700 }
        on { it.back() }
        assertTrue(texts(on { it.supportFragmentManager.findFragmentByTag("home")!!.requireView() }).any { "77,777" in it })
    }

    @Test fun accountIsAddedAndPaidFrom() {
        launch()
        open(AccountEditFragment.of(0))
        on { field2(it, R.id.name).setText("Savings"); field2(it, R.id.opening).setText("5000") }
        on { it.recreate() }
        saveForm()
        assertNull(detail())
        val account = runBlocking { app.repository.snapshot() }.accounts.single { it.name == "Savings" }
        assertEquals(500000L, account.opening)
        open(ExpenseEditFragment.new(goa))
        on { field2(it, R.id.amount).setText("1000") }
        press(R.id.account_row)
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        val row = (0 until dialog.listView.count).first { dialog.listView.adapter.getItem(it) == "Savings" }
        on { dialog.listView.performItemClick(null, row, row.toLong()) }
        assertTrue("Savings" in detailTexts())
        // Someone else paying takes nothing out of it.
        val other = runBlocking { app.repository.snapshot() }.members(goa).first { !it.isMe }.id
        val me = runBlocking { app.repository.snapshot() }.me!!.id
        on { (detailNow(it) as ExpenseEditFragment).model.edit { copy(payers = mapOf(other to 0L)) } }
        assertEquals(View.GONE, on { detailNow(it).requireView().findViewById<View>(R.id.account_row).visibility })
        on { (detailNow(it) as ExpenseEditFragment).model.edit { copy(payers = mapOf(me to 0L)) } }
        saveForm()
        assertEquals(400000L, runBlocking { app.repository.snapshot() }.balance(account.id))
        open(AccountFragment.of(account.id))
        assertTrue(detailTexts().toString(), "₹4,000" in detailTexts())
        runBlocking { app.repository.deleteAccount(account.id) }
        settle()
        assertNull(detail())
    }

    @Test fun pillFollowsTheSelectedTab() {
        launch()
        on { redraw(it) }
        for (id in listOf(R.id.tab_activity, R.id.tab_home, R.id.tab_more)) {
            tab(id)
            on { redraw(it) }
            on {
                val bar = it.findViewById<com.onesplit.app.ui.TabBar>(R.id.navigation)
                val tab = bar.findViewById<View>(id)
                val center = tab.left + (tab.parent as View).left + tab.width / 2f
                assertEquals(center, bar.pill.centerX(), 1f)
            }
        }
    }

    @Test fun tabsSlideAwayUnderThePageThatCoversThem() {
        launch()
        fun pane() = on { it.findViewById<View>(R.id.tab_pane) }
        /** Stops part of the way through the page transition, with everything where a frame would show it. */
        fun midway(action: (com.onesplit.app.ui.MainActivity) -> Unit): Triple<Float, Float, Float> {
            var at = Triple(0f, 0f, 0f)
            org.robolectric.shadows.ShadowChoreographer.setPaused(true)
            org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
            scenario.onActivity {
                // A page that is closing is not a child any more, so it has to be found beforehand.
                val leaving = it.findViewById<android.view.ViewGroup>(R.id.detail_host).getChildAt(0)
                action(it)
                val host = it.findViewById<android.view.ViewGroup>(R.id.detail_host)
                repeat(4) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16)) }
                host.viewTreeObserver.dispatchOnPreDraw()
                val pane = it.findViewById<View>(R.id.tab_pane)
                org.robolectric.shadows.ShadowChoreographer.setPaused(false)
                org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(1))
                at = Triple((leaving ?: host.getChildAt(0)).x / host.width, pane.translationX / host.width, pane.alpha)
            }
            settle()
            on { it.findViewById<View>(R.id.detail_host).viewTreeObserver.dispatchOnPreDraw() }
            return at
        }
        for (action in listOf<(com.onesplit.app.ui.MainActivity) -> Unit>({ it.open(GroupDetailFragment.of(goa)) }, { it.back() })) {
            val (page, tabs, alpha) = midway(action)
            assertTrue("$page", page > 0f && page < 1f)
            assertEquals(-(1 - page) / 3, tabs, 0.01f)
            assertEquals(page, alpha, 0.01f)
            assertEquals(if (detail() == null) 1f else 0f, pane().alpha, 0f)
        }
        assertEquals(0f, pane().translationX, 0f)
        // Between two pages the tabs would only be in the way.
        open(GroupDetailFragment.of(goa))
        assertEquals(0f, midway { it.open(ExpenseDetailFragment.of(dinner)) }.third, 0f)
        assertEquals(0f, midway { it.back() }.third, 0f)
    }

    @Test fun tappingTheCurrentTabGoesToTheTop() {
        launch()
        fun home(a: com.onesplit.app.ui.MainActivity) = a.supportFragmentManager.findFragmentByTag("home")!!
        on { home(it).requireView().findViewById<AppBarLayout>(R.id.appbar).setExpanded(false, false); list(home(it)).scrollBy(0, 500) }
        assertTrue(on { list(home(it)).computeVerticalScrollOffset() } > 0)
        tab(R.id.tab_home)
        settle()
        assertEquals(0, on { list(home(it)).computeVerticalScrollOffset() })
        assertEquals(0, on { home(it).requireView().findViewById<View>(R.id.appbar).top })
    }

    @Test fun balancesCanBeSettledRemindedAndMessagedDirectly() {
        launch()
        open(GroupDetailFragment.of(goa, balances = true))
        assertTrue(detailTexts().toString(), "Settle up" in detailTexts() && "Remind me" in detailTexts())
        // Nobody asks for money they owe themselves.
        assertTrue("Message" !in detailTexts())
        on { list(detailNow(it), R.id.balances).findViewById<View>(R.id.settle).performClick() }
        assertTrue(detail() is SettleFragment)
        saveForm()
        assertTrue(detail() is GroupDetailFragment)
        assertTrue("Settle up" !in detailTexts())
    }

    // From Android 13 SESL draws this with a shader, which needs a GPU.
    @Config(sdk = [32])
    @Test fun listsMeltIntoThePageWhenScrolled() {
        launch()
        for (key in listOf("home" to R.id.tab_home, "activity" to R.id.tab_activity)) {
            tab(key.second)
            val (still, scrolled) = on { a ->
                val list = list(a.supportFragmentManager.findFragmentByTag(key.first))
                val page = a.themeColor(R.attr.pageColor)
                fun edge(): Boolean {
                    val bitmap = android.graphics.Bitmap.createBitmap(list.width, list.height, android.graphics.Bitmap.Config.ARGB_8888)
                    list.draw(android.graphics.Canvas(bitmap))
                    // Inside a container, so anything but the page would show if it were cut off.
                    fun away(y: Int) = (0..2).maxOf { shift -> kotlin.math.abs((bitmap.getPixel(list.width / 2, y) shr (8 * shift) and 0xFF) - (page shr (8 * shift) and 0xFF)) }
                    return away(1) <= 4
                }
                assertTrue(key.first, list.seslIsFadingEdgeEnabled())
                val before = edge()
                list.scrollBy(0, a.resources.displayMetrics.density.toInt() * 100)
                before to edge()
            }
            assertTrue("${key.first} $still", scrolled)
        }
    }

    @Test fun tabsKeepTheirScrollPositionAcrossSwitchesAndRotation() {
        launch()
        fun home() = on { it.supportFragmentManager.findFragmentByTag("home") }
        on { list(it.supportFragmentManager.findFragmentByTag("home")).scrollBy(0, 500) }
        fun offset() = on { a -> list(a.supportFragmentManager.findFragmentByTag("home")).computeVerticalScrollOffset() }
        val before = offset()
        assertTrue(before > 0)
        tab(R.id.tab_groups)
        assertTrue("hidden", home()!!.isHidden)
        tab(R.id.tab_home)
        assertEquals(before, offset())
        tab(R.id.tab_activity)
        on { it.recreate() }
        assertEquals(R.id.tab_activity, on { it.findViewById<BottomNavigationView>(R.id.navigation).selectedItemId })
        assertTrue(home()!!.isHidden)
        tab(R.id.tab_home)
        assertEquals(before, offset())
    }

    @Test fun backReturnsThroughTheStack() {
        launch()
        tab(R.id.tab_groups)
        open(GroupDetailFragment.of(goa))
        open(ExpenseDetailFragment.of(dinner))
        on { it.onBackPressedDispatcher.onBackPressed() }
        assertTrue(detail() is GroupDetailFragment)
        on { it.onBackPressedDispatcher.onBackPressed() }
        assertNull(detail())
        assertEquals(R.id.tab_groups, on { it.findViewById<BottomNavigationView>(R.id.navigation).selectedItemId })
    }

    @Test fun deletingWhatIsOpenClosesIt() {
        launch()
        open(GroupDetailFragment.of(goa))
        open(ExpenseDetailFragment.of(dinner))
        runBlocking { app.repository.deleteExpense(dinner) }
        settle()
        assertTrue(detail() is GroupDetailFragment)
        runBlocking { app.repository.deleteGroup(goa) }
        settle()
        assertNull(detail())
    }

    @Test fun rotatingToLandscapeKeepsTheScreen() {
        launch()
        open(GroupDetailFragment.of(goa, balances = true))
        RuntimeEnvironment.setQualifiers("+land")
        on { it.recreate() }
        assertTrue(detail() is GroupDetailFragment)
        assertEquals(View.VISIBLE, on { detailNow(it).requireView().findViewById<View>(R.id.balances).visibility })
    }

    @Test fun pureBlackAndAccentApplyFromTheStart() {
        app.prefs.theme = Prefs.THEME_BLACK
        app.prefs.accent = "pink"
        com.onesplit.app.ui.Appearance.applyNightMode(app.prefs)
        launch()
        assertEquals(0xFF000000.toInt(), on { it.themeColor(R.attr.pageColor) })
        assertEquals(on { it.getColor(R.color.accent_pink) }, on { it.themeColor(androidx.appcompat.R.attr.colorPrimary) })
    }

    @Test fun changingThemeWhileRunningKeepsTheScreen() {
        launch()
        open(GroupDetailFragment.of(goa))
        fun color(attr: Int) = on { it.themeColor(attr) }
        val light = color(R.attr.cardColor)
        on { app.prefs.theme = Prefs.THEME_BLACK; com.onesplit.app.ui.Appearance.applyNightMode(app.prefs); it.restyleIfNeeded() }
        assertEquals(0xFF000000.toInt(), color(R.attr.pageColor))
        assertTrue(light != color(R.attr.cardColor))
        val before = color(androidx.appcompat.R.attr.colorPrimary)
        on { app.prefs.accent = "pink"; it.restyleIfNeeded() }
        assertTrue(before != color(androidx.appcompat.R.attr.colorPrimary))
        assertTrue(detail() is GroupDetailFragment)
    }

    @Test fun appLockHidesEverything() {
        app.prefs.store.edit().putBoolean(Prefs.LOCK, true).commit()
        val manager = org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowBiometricManager>(
            app.getSystemService(android.hardware.biometrics.BiometricManager::class.java)
        )
        manager.setCanAuthenticate(true)
        launch()
        assertEquals(View.VISIBLE, on { it.findViewById<View>(R.id.lock).visibility })
        assertEquals(View.INVISIBLE, on { it.findViewById<View>(R.id.panes).visibility })
    }

    @Config(qualifiers = "w900dp-h700dp-land-hdpi")
    @Test fun tabletShowsBothPanes() {
        launch()
        assertEquals(View.VISIBLE, on { it.findViewById<View>(R.id.detail_empty).visibility })
        open(GroupDetailFragment.of(goa))
        assertEquals(View.GONE, on { it.findViewById<View>(R.id.detail_empty).visibility })
        val (tabs, detail) = on { it.findViewById<View>(R.id.tab_pane).width to it.findViewById<View>(R.id.detail_host).width }
        assertTrue("$tabs $detail", tabs in 1 until detail)
    }
}

@RunWith(AndroidJUnit4::class)
class AppearanceTest {
    /** The run-time replacement has no qualifiers, so a night variant would hide it in dark themes. */
    @Test fun customAccentHasNoNightVariant() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val colors = listOf("notnight", "night").map {
            org.robolectric.RuntimeEnvironment.setQualifiers("+$it")
            app.getColor(R.color.accent_custom)
        }
        assertEquals(colors[0], colors[1])
    }

    @Test fun anyAccentStaysReadable() {
        for (dark in listOf(false, true)) for (color in listOf(-1, 0, 0xFFE600, 0x00FF00, 0x0000FF, 0x777777)) {
            val card = (if (dark) 0xFF17171A else 0xFFFCFCFF).toInt()
            val contrast = androidx.core.graphics.ColorUtils.calculateContrast(com.onesplit.app.ui.Appearance.readable(color, dark), card)
            assertTrue("$color $dark $contrast", contrast >= 4.5)
        }
    }
}

/** What someone sees before they have added anything. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w384dp-h1100dp-xhdpi")
class FirstRunTest : ScreenTest() {
    @Test fun emptyPagesSayWhatToDoAndOfferIt() {
        launch()
        fun tabView(a: com.onesplit.app.ui.MainActivity, key: String) = a.supportFragmentManager.findFragmentByTag(key)!!.requireView()
        shoot("first-1home")
        on { tabView(it, "home").offer().performClick() }
        assertTrue(detail() is ExpenseEditFragment)
        on { it.back() }
        tab(R.id.tab_groups)
        shoot("first-2groups")
        on { tabView(it, "groups").offer().performClick() }
        assertTrue(detail() is GroupEditFragment)
        on { it.back() }
        open(AccountsFragment())
        shoot("first-3accounts")
        on { detail2(it).requireView().offer().performClick() }
        assertTrue(detail() is AccountEditFragment)
        on { it.back() }
        open(RecurringFragment())
        shoot("first-4recurring")
        on { detail2(it).requireView().offer().performClick() }
        assertTrue(detail() is ExpenseEditFragment)
    }

    /** The button of the empty state, not the one that headers have. */
    private fun View.offer() = findViewById<View>(R.id.icon).let { (it.parent as View).findViewById<View>(R.id.action) }

    private fun detail2(a: com.onesplit.app.ui.MainActivity) = a.supportFragmentManager.findFragmentById(R.id.detail_host)!!
}
