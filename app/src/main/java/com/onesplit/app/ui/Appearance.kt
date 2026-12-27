package com.onesplit.app.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.ColorLoader
import com.onesplit.app.R
import com.onesplit.app.data.Prefs

/**
 * Themes are the SESL light and dark themes plus overlays that change colours only. Accents,
 * including the one taken from the system palette, never bring in a Material 3 theme.
 */
object Appearance {
    val ACCENTS = linkedMapOf(
        "system" to R.style.Accent_System,
        "blue" to R.style.Accent_Blue,
        "teal" to R.style.Accent_Teal,
        "green" to R.style.Accent_Green,
        "olive" to R.style.Accent_Olive,
        "orange" to R.style.Accent_Orange,
        "red" to R.style.Accent_Red,
        "pink" to R.style.Accent_Pink,
        "purple" to R.style.Accent_Purple,
        "graphite" to R.style.Accent_Graphite,
        "custom" to R.style.Accent_Custom,
    )

    /** Wallpaper colours arrived in Android 12, replacing resource values at run time in 11. */
    val systemAccentAvailable get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val customAccentAvailable get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun applyNightMode(prefs: Prefs) {
        AppCompatDelegate.setDefaultNightMode(
            when (prefs.theme) {
                Prefs.THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                Prefs.THEME_DARK, Prefs.THEME_BLACK -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }

    /** Call before super.onCreate(), so that the first inflated view already has the right colours. */
    fun applyTo(activity: Activity, prefs: Prefs) {
        // The activity's own configuration may not have the chosen night mode in it this early.
        val dark = when (prefs.theme) {
            Prefs.THEME_LIGHT -> false
            Prefs.THEME_DARK, Prefs.THEME_BLACK -> true
            else -> isDark(activity.applicationContext.resources.configuration)
        }
        if (dark && isPureBlack(prefs)) activity.theme.applyStyle(R.style.Overlay_PureBlack, true)
        var accent = prefs.accent
        if (accent == "system" && !systemAccentAvailable) accent = "blue"
        if (accent == "custom" && !applyCustom(activity, readable(prefs.customAccent, dark))) accent = "blue"
        activity.theme.applyStyle(ACCENTS[accent] ?: R.style.Accent_Blue, true)
    }

    /** Changes whenever the activity has to be recreated to show the current settings. */
    fun signature(prefs: Prefs) = "${isPureBlack(prefs)}/${prefs.accent}/${prefs.customAccent}"

    fun isDark(configuration: Configuration) =
        configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private fun isPureBlack(prefs: Prefs) =
        prefs.theme == Prefs.THEME_BLACK || prefs.theme == Prefs.THEME_SYSTEM && prefs.pureBlackInSystemDark

    @SuppressLint("NewApi")
    private fun applyCustom(activity: Activity, color: Int): Boolean {
        if (!customAccentAvailable) return false
        return ColorLoader.replace(activity, mapOf(R.color.accent_custom to color))
    }

    /**
     * Any colour can be picked, including white on a white card. This keeps the hue and moves the
     * lightness until text in it has at least 4.5:1 contrast against the cards.
     */
    fun readable(color: Int, dark: Boolean): Int {
        val background = if (dark) 0xFF17171A.toInt() else 0xFFFCFCFF.toInt()
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color or Color.BLACK, hsl)
        var result = color or Color.BLACK
        while (ColorUtils.calculateContrast(result, background) < 4.5) {
            hsl[2] = (hsl[2] + if (dark) 0.02f else -0.02f).coerceIn(0f, 1f)
            result = ColorUtils.HSLToColor(hsl)
        }
        return result
    }
}
