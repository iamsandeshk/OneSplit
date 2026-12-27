package com.onesplit.app.ui.settings

import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.biometric.BiometricManager
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commit
import androidx.lifecycle.lifecycleScope
import androidx.picker3.app.SeslColorPickerDialog
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import com.onesplit.app.BuildConfig
import com.onesplit.app.R
import com.onesplit.app.app
import com.onesplit.app.data.Backup
import com.onesplit.app.data.InvalidBackupException
import com.onesplit.app.data.Prefs
import com.onesplit.app.domain.Money
import com.onesplit.app.ui.Appearance
import com.onesplit.app.ui.MainActivity
import com.onesplit.app.ui.ScreenFragment
import com.onesplit.app.ui.askText
import com.onesplit.app.ui.confirm
import com.onesplit.app.ui.expense.RecurringFragment
import com.onesplit.app.ui.expense.RemindersFragment
import com.onesplit.app.ui.groups.GroupEditFragment
import com.onesplit.app.ui.groups.PeopleFragment
import com.onesplit.app.ui.padForBottomInsets
import com.onesplit.app.ui.themeColor
import com.onesplit.app.ui.toast
import com.onesplit.app.util.Exporter
import com.onesplit.app.work.RecurringWorker
import com.onesplit.app.work.ReminderWorker
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsFragment : ScreenFragment() {
    override val isTab = true

    override fun createContent(inflater: LayoutInflater, parent: FrameLayout): View =
        FragmentContainerView(inflater.context).apply { id = R.id.settings }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(R.string.settings))
        if (childFragmentManager.findFragmentById(R.id.settings) == null) {
            childFragmentManager.commit { replace(R.id.settings, SettingsList()) }
        }
    }
}

class SettingsList : PreferenceFragmentCompat() {
    private val prefs get() = requireContext().app.prefs
    private val main get() = requireActivity() as MainActivity

    private val create = registerForActivityResult(CreateDocument("application/json")) { if (it != null) backUp(it) }
    private val open = registerForActivityResult(OpenDocument()) { if (it != null) readBackup(it) }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences, rootKey)

        // Written now rather than after this returns, since recreating reads them straight back.
        find<ListPreference>(Prefs.THEME).setOnPreferenceChangeListener { _, value ->
            prefs.theme = value as String
            Appearance.applyNightMode(prefs)
            restyle()
            true
        }
        find<SwitchPreferenceCompat>(Prefs.PURE_BLACK).setOnPreferenceChangeListener { _, _ -> restyle(); true }
        find<ListPreference>(Prefs.ACCENT).run {
            val names = resources.getStringArray(R.array.accent_names)
            val available = Appearance.ACCENTS.keys.withIndex().filter { (_, key) ->
                (key != "system" || Appearance.systemAccentAvailable) && (key != "custom" || Appearance.customAccentAvailable)
            }
            entries = available.map { names[it.index] }.toTypedArray()
            entryValues = available.map { it.value }.toTypedArray()
            value = prefs.accent
            setOnPreferenceChangeListener { _, value ->
                if (value == "custom") pickAccent() else {
                    prefs.accent = value as String
                    restyle()
                }
                value != "custom"
            }
        }
        find<ListPreference>(Prefs.CURRENCY).run {
            entryValues = Prefs.CURRENCIES.toTypedArray()
            entries = Prefs.CURRENCIES.map(GroupEditFragment::currencyName).toTypedArray()
            value = prefs.currency
            setOnPreferenceChangeListener { _, value ->
                // A budget of 20000 rupees means nothing in dollars.
                if (value != prefs.currency) prefs.monthlyBudget = 0
                view?.post(::refresh)
                true
            }
        }
        find<SwitchPreferenceCompat>(Prefs.LOCK).setOnPreferenceChangeListener { _, on ->
            val ready = BiometricManager.from(requireContext()).canAuthenticate(MainActivity.LOCK_WITH) == BiometricManager.BIOMETRIC_SUCCESS
            if (on == true && !ready) requireContext().toast(R.string.set_screen_lock)
            on == false || ready
        }
        onClick("budget_row") { editBudget() }
        onClick("people") { main.open(PeopleFragment()) }
        onClick("recurring") { main.open(RecurringFragment()) }
        onClick("reminders") { main.open(RemindersFragment()) }
        onClick("backup") { create.launch("OneSplit ${LocalDate.now()}.json") }
        onClick("restore") { open.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
        onClick("export_pdf") { Exporter.sharePdf(main, null) }
        onClick("export_csv") { Exporter.shareCsv(main, null) }
        onClick("licences") { main.open(LicencesFragment()) }
        find<Preference>("version").summary = BuildConfig.VERSION_NAME
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // The rows are see-through, and what is behind them follows the page in pure black.
        listView.clipToPadding = false
        listView.padForBottomInsets(isTab = true)
        listView.setBackgroundColor(requireContext().themeColor(R.attr.cardColor))
        listView.seslSetFillBottomColor(requireContext().themeColor(R.attr.pageColor))
    }

    override fun onStart() {
        super.onStart()
        refresh()
    }

    private fun <T : Preference> find(key: String): T = findPreference(key)!!
    private fun onClick(key: String, action: () -> Unit) = find<Preference>(key).setOnPreferenceClickListener { action(); true }

    private fun refresh() {
        find<Preference>(Prefs.PURE_BLACK).isVisible = prefs.theme == Prefs.THEME_SYSTEM
        find<Preference>("budget_row").summary =
            if (prefs.monthlyBudget == 0L) getString(R.string.no_budget) else Money.format(prefs.monthlyBudget, prefs.currency)
    }

    /** Waits for the change to be stored and the dialog to close. Night mode changes recreate by themselves. */
    private fun restyle() {
        view?.post {
            refresh()
            main.restyleIfNeeded()
        }
    }

    private fun pickAccent() {
        SeslColorPickerDialog(requireContext(), { color ->
            prefs.customAccent = color
            prefs.accent = "custom"
            find<ListPreference>(Prefs.ACCENT).value = "custom"
            restyle()
        }, prefs.customAccent).show()
    }

    private fun editBudget() {
        val current = prefs.monthlyBudget
        askText(R.string.monthly_budget, R.string.no_budget, if (current == 0L) "" else Money.plain(current, prefs.currency), number = true) { text ->
            val value = if (text.isEmpty()) 0 else Money.parse(text, prefs.currency)
            if (value == null) R.string.enter_amount else {
                prefs.monthlyBudget = value
                refresh()
                null
            }
        }
    }

    private fun backUp(uri: Uri) {
        val app = requireContext().app
        main.lifecycleScope.launch {
            val done = try {
                val text = app.repository.export().encode()
                withContext(Dispatchers.IO) {
                    // "wt": replacing a longer file must not leave its end behind.
                    (app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("no stream")).use { it.write(text.toByteArray()) }
                }
                true
            } catch (e: IOException) {
                Log.w("Settings", "backup failed", e)
                false
            }
            app.toast(if (done) R.string.backup_saved else R.string.backup_failed)
        }
    }

    private fun readBackup(uri: Uri) {
        val app = requireContext().app
        main.lifecycleScope.launch {
            val backup = try {
                withContext(Dispatchers.IO) {
                    val text = (app.contentResolver.openInputStream(uri) ?: throw IOException("no stream")).use { it.readBytes().decodeToString() }
                    Backup.decode(text)
                }
            } catch (e: IOException) {
                Log.w("Settings", "cannot read backup", e)
                return@launch app.toast(R.string.restore_failed)
            } catch (e: InvalidBackupException) {
                return@launch app.toast(R.string.not_a_backup)
            }
            confirm(R.string.restore, R.string.restore_message, R.string.restore) {
                main.lifecycleScope.launch {
                    val done = try {
                        app.repository.import(backup)
                        true
                    } catch (e: android.database.SQLException) {
                        Log.w("Settings", "restore rejected", e)
                        false
                    }
                    if (done) {
                        withContext(Dispatchers.IO) { ReminderWorker.rescheduleAll(app) }
                        RecurringWorker.runNow(app)
                    }
                    app.toast(if (done) R.string.restored else R.string.not_a_backup)
                }
            }
        }
    }
}
