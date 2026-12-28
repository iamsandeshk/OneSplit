package com.onesplit.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.ColorUtils
import com.onesplit.app.R
import com.onesplit.app.data.Account
import com.onesplit.app.data.Category
import com.onesplit.app.data.Person

/** What an [AvatarView] shows: a person's initial, or an icon. [hue] picks a palette colour. */
data class Avatar(val initial: String? = null, @param:DrawableRes val icon: Int = 0, val hue: Int = 0) {
    companion object {
        fun of(person: Person?) = Avatar(initial = person?.name?.trim()?.firstOrNull()?.uppercase() ?: "?", hue = person?.color ?: 0)
        fun of(account: Account) = Avatar(icon = account.kind.icon, hue = account.kind.ordinal + 2)
        fun of(category: Category) = Avatar(icon = category.icon, hue = category.ordinal)
    }
}

class AvatarView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val background = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sec", Typeface.BOLD)
    }

    var avatar: Avatar? = null
        set(value) {
            field = value
            invalidate()
        }

    init {
        // The name is always next to it, so there is nothing to add for a screen reader.
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        val avatar = avatar ?: return
        val dark = Appearance.isDark(resources.configuration)
        val color = paletteColor(avatar.hue, dark)
        background.color = ColorUtils.setAlphaComponent(color, if (dark) 0x3D else 0x24)
        val size = minOf(width, height).toFloat()
        canvas.drawCircle(width / 2f, height / 2f, size / 2, background)
        if (avatar.initial != null) {
            text.color = color
            text.textSize = size * 0.42f
            canvas.drawText(avatar.initial, width / 2f, height / 2f - (text.ascent() + text.descent()) / 2, text)
        } else if (avatar.icon != 0) {
            val icon = AppCompatResources.getDrawable(context, avatar.icon)!!.mutate()
            icon.setTint(color)
            val half = (size * 0.28f).toInt()
            icon.setBounds(width / 2 - half, height / 2 - half, width / 2 + half, height / 2 + half)
            icon.draw(canvas)
        }
    }

    companion object {
        // Pairs with at least 4.5:1 against their own tint on the light and dark cards.
        private val LIGHT = intArrayOf(0x2E5FC4, 0x9A4A00, 0x1A7340, 0xA92C68, 0x6A45BD, 0x006C7D, 0xB3342D, 0x5F6500)
        private val DARK = intArrayOf(0x8BB0FF, 0xF6A561, 0x6BCB92, 0xF592BF, 0xBFA5FF, 0x5CC7D8, 0xFF968F, 0xC2CB5C)
        val PALETTE_SIZE = LIGHT.size

        fun paletteColor(index: Int, dark: Boolean): Int =
            (if (dark) DARK else LIGHT)[Math.floorMod(index, LIGHT.size)] or Color.BLACK
    }
}
