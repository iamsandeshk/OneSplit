package com.onesplit.app.ui.stats

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Bundle
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import com.onesplit.app.R
import com.onesplit.app.ui.themeColor

/** Spending per month. Tapping a month selects it. */
class MonthChart @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    data class Bar(val label: String, val value: Long, val valueText: String, val description: String)

    private val density = resources.displayMetrics.density
    private val accent = context.themeColor(androidx.appcompat.R.attr.colorPrimaryDark)
    private val primary = context.themeColor(android.R.attr.textColorPrimary)
    private val secondary = context.themeColor(android.R.attr.textColorSecondary)
    private val muted = ColorUtils.blendARGB(context.themeColor(R.attr.cardColor), accent, 0.4f)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint().apply { color = context.themeColor(R.attr.dividerColor); strokeWidth = 1f }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 12 * resources.displayMetrics.scaledDensity
    }
    private var bars: List<Bar> = emptyList()
    private var selected = -1
    private var top = 1L
    var onSelect: (Int) -> Unit = {}

    private val helper = object : ExploreByTouchHelper(this) {
        override fun getVirtualViewAt(x: Float, y: Float) = indexAt(x) ?: HOST_ID
        override fun getVisibleVirtualViews(ids: MutableList<Int>) { ids += bars.indices }
        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            node.contentDescription = bars.getOrNull(id)?.description.orEmpty()
            node.isSelected = id == selected
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            val slot = width / bars.size.coerceAtLeast(1)
            @Suppress("DEPRECATION") node.setBoundsInParent(android.graphics.Rect(id * slot, 0, (id + 1) * slot, height))
        }
        override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: Bundle?): Boolean {
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
            onSelect(id)
            return true
        }
    }

    init {
        ViewCompat.setAccessibilityDelegate(this, helper)
    }

    fun show(bars: List<Bar>, selected: Int) {
        this.bars = bars
        this.selected = selected
        top = maxOf(1, bars.maxOfOrNull { it.value } ?: 1)
        helper.invalidateRoot()
        invalidate()
    }

    private fun indexAt(x: Float): Int? = if (bars.isEmpty()) null else (x / width * bars.size).toInt().coerceIn(bars.indices)

    override fun dispatchHoverEvent(event: MotionEvent) = helper.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    @SuppressLint("ClickableViewAccessibility") // Each month is a virtual view with its own click action.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) indexAt(event.x)?.let {
            performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            onSelect(it)
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        if (bars.isEmpty()) return
        val labelHeight = text.textSize * 1.8f
        val base = height - labelHeight
        val plotTop = labelHeight
        canvas.drawLine(0f, base, width.toFloat(), base, line)
        val slot = width / bars.size.toFloat()
        val barWidth = minOf(24 * density, slot * 0.55f)
        bars.forEachIndexed { i, bar ->
            val centre = slot * (i + 0.5f)
            val on = i == selected
            text.typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            text.color = if (on) primary else secondary
            canvas.drawText(bar.label, centre, height - text.descent(), text)
            if (bar.value > 0) {
                val barTop = base - maxOf(2 * density, (base - plotTop) * (bar.value.toDouble() / top).toFloat())
                val r = minOf(4 * density, base - barTop)
                fill.color = if (on) accent else muted
                val path = Path().apply {
                    addRoundRect(centre - barWidth / 2, barTop, centre + barWidth / 2, base, floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f), Path.Direction.CW)
                }
                canvas.drawPath(path, fill)
                if (on) {
                    val half = text.measureText(bar.valueText) / 2
                    canvas.drawText(bar.valueText, centre.coerceIn(half, maxOf(half, width - half)), barTop - 6 * density, text)
                }
            }
        }
    }
}
