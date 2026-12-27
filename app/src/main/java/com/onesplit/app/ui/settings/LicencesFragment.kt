package com.onesplit.app.ui.settings

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AlertDialog
import com.onesplit.app.R
import com.onesplit.app.ui.ListScreen
import com.onesplit.app.ui.Row
import com.onesplit.app.ui.click

class LicencesFragment : ListScreen() {
    private class Library(val name: String, val owner: String, val apache: Boolean = true)

    private val libraries = listOf(
        Library("SESL AndroidX (One UI 9)", "The Android Open Source Project, Samsung Electronics, tribalfs"),
        Library("SESL Material Components (One UI 9)", "The Android Open Source Project, Samsung Electronics, tribalfs"),
        Library("AndroidX: Activity, Biometric, ExifInterface, Lifecycle, Room, WorkManager", "The Android Open Source Project"),
        Library("Kotlin, kotlinx.coroutines, kotlinx.serialization", "JetBrains s.r.o. and contributors"),
        Library("ZXing", "ZXing authors"),
        Library("ML Kit text recognition", "Google LLC. ML Kit Terms of Service: developers.google.com/ml-kit/terms", apache = false),
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(getString(R.string.licences))
        adapter.submit(libraries.map { library ->
            Row.Item(
                library.name, library.name, if (library.apache) "${library.owner}\n${getString(R.string.apache)}" else library.owner,
                onClick = if (library.apache) click { showLicence(library.name) } else null,
            )
        })
    }

    private fun showLicence(name: String) {
        val text = resources.openRawResource(R.raw.apache_2_0).bufferedReader().use { it.readText() }
        AlertDialog.Builder(requireContext()).setTitle(name).setMessage(text).setPositiveButton(R.string.close, null).show()
    }
}
