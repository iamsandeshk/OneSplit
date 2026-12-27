package com.onesplit.app

import androidx.work.testing.WorkManagerTestInitHelper
import com.onesplit.app.data.AppDatabase

class TestApp : App() {
    override fun openDatabase() = AppDatabase.inMemory(this)

    override fun onCreate() {
        WorkManagerTestInitHelper.initializeTestWorkManager(this)
        super.onCreate()
    }
}
