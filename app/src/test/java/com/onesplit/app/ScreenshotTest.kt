package com.onesplit.app

import android.view.View
import androidx.fragment.app.Fragment
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.onesplit.app.data.AccountKind
import com.onesplit.app.data.Prefs
import com.onesplit.app.ui.MainActivity
import com.onesplit.app.ui.expense.*
import com.onesplit.app.ui.groups.*
import com.onesplit.app.ui.scan.ScanFragment
import com.onesplit.app.ui.more.*
import com.onesplit.app.ui.settings.LicencesFragment
import com.onesplit.app.ui.settings.SettingsFragment
import com.onesplit.app.ui.settle.SettleFragment
import com.onesplit.app.ui.stats.StatsFragment
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Opens every screen on several devices and themes. A crash fails it; the pictures are for people. */
abstract class ScreenshotTest(private val name: String, private val qualifiers: String, private val theme: String, private val accent: String) : ScreenTest() {
    @Test fun everyScreen() {
        RuntimeEnvironment.setQualifiers(qualifiers)
        seed()
        app.prefs.theme = theme
        app.prefs.accent = accent
        com.onesplit.app.ui.Appearance.applyNightMode(app.prefs)
        launch()
        shoot("$name-1home")
        scenario.onActivity { it.swipe(600, -300, 400) }
        shoot("$name-1home-scrolled")
        scenario.onActivity { it.swipe(300, 400, 150) }
        for ((tab, title) in listOf(R.id.tab_groups to "2groups", R.id.tab_activity to "3activity", R.id.tab_more to "4more")) {
            tab(tab)
            shoot("$name-$title")
        }
        tab(R.id.tab_groups)
        val ledger = runBlocking { app.repository.snapshot() }
        val mine = ledger.transfers(ledger.group[goa]!!).first { it.from == ledger.me!!.id }
        val screens: List<Pair<String, Fragment>> = listOf(
            "5group" to GroupDetailFragment.of(goa), "6balances" to GroupDetailFragment.of(goa, true), "7expense" to ExpenseDetailFragment.of(dinner),
            "8edit" to ExpenseEditFragment.edit(dinner), "9new" to ExpenseEditFragment.new(goa), "a-settle" to SettleFragment.of(goa, mine.from, mine.to, mine.amount),
            "b-stats" to StatsFragment.of(null), "c-groupstats" to StatsFragment.of(goa), "d-personal" to PersonalFragment(), "e-scan" to ScanFragment.new(null),
            "f-groupedit" to GroupEditFragment.of(goa), "g-people" to PeopleFragment(), "h-recurring" to RecurringFragment(), "i-reminders" to RemindersFragment(),
            "j-licences" to LicencesFragment(), "k-settings" to SettingsFragment(), "l-accounts" to AccountsFragment(),
            "m-account" to AccountFragment.of(ledger.accounts.first { it.kind == AccountKind.BANK }.id), "n-accountedit" to AccountEditFragment.of(0),
        )
        for ((title, fragment) in screens) {
            open(fragment)
            shoot("$name-$title")
            if (title == "5group" || title == "9new" || title == "k-settings") {
                scenario.onActivity { it.swipe(600, -200, 400) }
                shoot("$name-$title-scrolled")
            }
            on { it.back() }
        }
    }
}

private fun device(vararg values: String) = arrayOf(*values)

// Two classes, so that they can run at the same time.

@RunWith(ParameterizedRobolectricTestRunner::class)
class GalaxyScreenshotTest(name: String, qualifiers: String, theme: String, accent: String) : ScreenshotTest(name, qualifiers, theme, accent) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun devices() = listOf(
            device("galaxy-light", "w384dp-h832dp-port-notnight-xhdpi", Prefs.THEME_LIGHT, "blue"),
            device("galaxy-dark", "w384dp-h832dp-port-notnight-xhdpi", Prefs.THEME_DARK, "green"),
        )
    }
}

@RunWith(ParameterizedRobolectricTestRunner::class)
class OtherScreenshotTest(name: String, qualifiers: String, theme: String, accent: String) : ScreenshotTest(name, qualifiers, theme, accent) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun devices() = listOf(
            device("pixel-black", "w412dp-h915dp-port-notnight-xhdpi", Prefs.THEME_BLACK, "system"),
            device("small-light", "w320dp-h600dp-port-notnight-hdpi", Prefs.THEME_LIGHT, "orange"),
            device("tablet-light", "w1280dp-h800dp-land-notnight-mdpi", Prefs.THEME_SYSTEM, "purple"),
        )
    }
}
