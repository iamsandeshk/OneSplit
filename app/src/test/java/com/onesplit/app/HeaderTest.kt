package com.onesplit.app

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.oneui.floatingactioncontainer.FloatingToolbarLayout
import com.onesplit.app.ui.expense.ExpenseEditFragment
import com.onesplit.app.ui.settings.SettingsFragment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Swipes pages with real touches, frame by frame. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class HeaderTest : ScreenTest() {
    @Before fun setUp() = seed()

    private fun <T> page(tag: String, id: Int): T = with(scenario) {
        var view: T? = null
        onActivity { a ->
            val fragment = a.supportFragmentManager.findFragmentById(R.id.detail_host) ?: a.supportFragmentManager.findFragmentByTag(tag)!!
            @Suppress("UNCHECKED_CAST") run { view = fragment.requireView().findViewById<View>(id) as T }
        }
        view!!
    }

    private fun swipe(dy: Int, ms: Int) = scenario.onActivity { it.swipe(if (dy < 0) 600 else 400, dy, ms) }

    @Test fun anySwipeDownAtTheTopOpensTheHeader() {
        launch()
        for ((tag, tab) in listOf("home" to R.id.tab_home, "groups" to R.id.tab_groups, "activity" to R.id.tab_activity, "more" to R.id.tab_more)) {
            tab(tab)
            val bar = page<AppBarLayout>(tag, R.id.appbar)
            val list = page<RecyclerView>(tag, R.id.list)
            for ((dy, ms) in listOf(300 to 120, 120 to 100, 120 to 500, 60 to 80, 60 to 300)) {
                scenario.onActivity { bar.setExpanded(true, false); pass(100) }
                swipe(-400, 150)
                val shut = bar.seslGetCollapsedHeight().toInt() - bar.height
                assertTrue("$tag shuts", bar.top <= shut)
                var swipes = 0
                do {
                    val reachable = !list.canScrollVertically(-1)
                    swipe(dy, ms)
                    assertTrue("$tag $dy/$ms rests at ${bar.top}", bar.top == 0 || bar.top == shut || bar.top == -bar.height)
                    // From out of sight, a short pull may only bring the small bar back first.
                    if (reachable && bar.top != 0 && list.canScrollVertically(-1).not()) swipe(dy, ms)
                    if (reachable) assertEquals("$tag $dy/$ms", 0, bar.top)
                } while (bar.top != 0 && ++swipes < 20)
                assertEquals("$tag $dy/$ms", 0, bar.top)
            }
        }
    }

    @Test fun oneFlingOpensTheHeaderFromFurtherDown() {
        launch()
        swipe(-400, 150)
        val bar = page<AppBarLayout>("home", R.id.appbar)
        assertEquals("out of sight", -bar.height, bar.top)
        swipe(300, 120)
        assertEquals(0, bar.top)
    }

    @Test fun buttonsGetPillsOnlyWhileThePageIsScrolled() {
        launch()
        fun check(tag: String) {
            val floating = page<FloatingToolbarLayout>(tag, R.id.floating)
            assertFalse(tag, floating.isShowingFloatingItemBackground())
            swipe(-300, 400)
            assertTrue(tag, floating.isShowingFloatingItemBackground())
            // The buttons stay on the screen, and still work.
            assertEquals(tag, 0, floating.top)
            assertTrue(tag, page<View>(tag, R.id.toolbar).isShown)
            repeat(6) { swipe(300, 120) }
            assertFalse(tag, floating.isShowingFloatingItemBackground())
        }
        check("home")
        tab(R.id.tab_activity)
        check("activity")
        for (page in listOf(SettingsFragment(), ExpenseEditFragment.new(goa))) {
            open(page)
            check(page.javaClass.simpleName)
            on { it.back() }
        }
        open(SettingsFragment())
        swipe(-300, 400)
        // A tap on the floating back button, where it is drawn.
        scenario.onActivity { it.swipe(28, 0, 40, x = 32) }
        settle()
        assertNull(detail())
    }
}
