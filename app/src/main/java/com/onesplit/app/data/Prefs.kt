package com.onesplit.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import java.util.Currency
import java.util.Locale

/** The group with this id, unless it is gone or archived. */
fun Ledger.pinned(id: Long): Group? = groups.find { it.id == id && !it.archived }

/** Settings. Keys are shared with res/xml/preferences.xml. */
class Prefs(context: Context) {
    val store = PreferenceManager.getDefaultSharedPreferences(context)

    var theme: String
        get() = store.getString(THEME, THEME_SYSTEM)!!
        set(value) = store.edit { putString(THEME, value) }

    /** For "follow system": use pure black rather than One UI's dark grey when the system is dark. */
    val pureBlackInSystemDark get() = store.getBoolean(PURE_BLACK, false)

    var accent: String
        get() = store.getString(ACCENT, "blue")!!
        set(value) = store.edit { putString(ACCENT, value) }

    var customAccent: Int
        get() = store.getInt(CUSTOM_ACCENT, 0xFF387AFF.toInt())
        set(value) = store.edit { putInt(CUSTOM_ACCENT, value) }

    var currency: String
        get() = store.getString(CURRENCY, null) ?: defaultCurrency()
        set(value) = store.edit { putString(CURRENCY, value) }

    val lock get() = store.getBoolean(LOCK, false)

    /** In minor units of [currency]. 0 means no budget. */
    var monthlyBudget: Long
        get() = store.getLong(BUDGET, 0)
        set(value) = store.edit { putLong(BUDGET, value) }

    /** The group that expenses added from Home go to. 0 means none. May have been deleted since: see [pinned]. */
    var pinnedGroup: Long
        get() = store.getLong(PINNED_GROUP, 0)
        set(value) = store.edit { putLong(PINNED_GROUP, value) }

    /** The value now, and again whenever a setting changes it. */
    fun <T> watch(read: Prefs.() -> T): Flow<T> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(read()) }
        store.registerOnSharedPreferenceChangeListener(listener)
        trySend(read())
        awaitClose { store.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate().distinctUntilChanged()

    private fun defaultCurrency(): String =
        runCatching { Currency.getInstance(Locale.getDefault()).currencyCode }.getOrNull()
            ?.takeIf { it in CURRENCIES } ?: "INR"

    companion object {
        const val THEME = "theme"
        const val THEME_SYSTEM = "system"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"
        const val THEME_BLACK = "black"
        const val PURE_BLACK = "pure_black"
        const val ACCENT = "accent"
        const val CUSTOM_ACCENT = "custom_accent"
        const val CURRENCY = "currency"
        const val LOCK = "lock"
        const val BUDGET = "budget"
        const val PINNED_GROUP = "pinned_group"
        val CURRENCIES = listOf(
            "INR", "USD", "EUR", "GBP", "AED", "AUD", "BDT", "BRL", "CAD", "CHF", "CNY", "HKD", "IDR", "JPY", "KRW",
            "KWD", "LKR", "MXN", "MYR", "NPR", "NZD", "PHP", "PKR", "SAR", "SEK", "SGD", "THB", "TRY", "VND", "ZAR",
        )
    }
}
