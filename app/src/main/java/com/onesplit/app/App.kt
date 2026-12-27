package com.onesplit.app

import android.app.Application
import android.content.Context
import com.onesplit.app.data.AppDatabase
import com.onesplit.app.data.Prefs
import com.onesplit.app.data.Repository
import com.onesplit.app.ui.Appearance
import com.onesplit.app.work.Notifications
import com.onesplit.app.work.RecurringWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Holds the few long-lived objects. Small enough an app not to need a DI framework. */
open class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val prefs by lazy { Prefs(this) }
    val repository by lazy { Repository(openDatabase(), scope) }

    protected open fun openDatabase(): AppDatabase = AppDatabase.open(this)

    override fun onCreate() {
        super.onCreate()
        Appearance.applyNightMode(prefs)
        Notifications.createChannels(this)
        scope.launch { repository.ensureMe(getString(R.string.me_default_name)) }
        RecurringWorker.schedule(this)
    }
}

val Context.app: App get() = applicationContext as App
