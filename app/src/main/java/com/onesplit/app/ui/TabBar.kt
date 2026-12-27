package com.onesplit.app.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.PathInterpolator
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.onesplit.app.R

/**
 * SESL9's floating bottom navigation, with One UI's pill behind the selected tab. The library
 * styles the capsule but only highlights a tab while it is pressed, so the pill is drawn here,
 * under the icons. It slides from tab to tab.
 */
class TabBar(context: Context, attrs: AttributeSet?) : BottomNavigationView(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.tab_pill) }
    private val inset = context.dp(4).toFloat()
    /** Where the pill is drawn, in this view's coordinates. */
    val pill = RectF()
    private val from = RectF()
    private val to = RectF()
    private var target = 0
    private var animator: ValueAnimator? = null

    init {
        setWillNotDraw(false)
    }

    /** Where the pill belongs for the selected tab, or false before the first layout. */
    private fun measure(tab: View, into: RectF): Boolean {
        if (tab.width == 0) return false
        var x = 0f
        var y = 0f
        var view = tab
        while (view !== this) {
            x += view.left
            y += view.top
            view = view.parent as? View ?: return false
        }
        into.set(x, y + inset, x + tab.width, y + tab.height - inset)
        return true
    }

    override fun dispatchDraw(canvas: Canvas) {
        val tab = findViewById<View>(selectedItemId)
        if (tab != null && measure(tab, to)) {
            if (target != selectedItemId) {
                val first = target == 0
                target = selectedItemId
                if (first) pill.set(to) else slide()
            } else if (animator?.isRunning != true) {
                // Follows a rotation or a change of text size.
                pill.set(to)
            }
            canvas.drawRoundRect(pill, pill.height() / 2, pill.height() / 2, paint)
        }
        super.dispatchDraw(canvas)
    }

    private fun slide() {
        animator?.cancel()
        from.set(pill)
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 350
            interpolator = PathInterpolator(0.22f, 0.25f, 0f, 1f)
            addUpdateListener {
                val at = it.animatedValue as Float
                pill.set(mix(from.left, to.left, at), mix(from.top, to.top, at), mix(from.right, to.right, at), mix(from.bottom, to.bottom, at))
                invalidate()
            }
            start()
        }
    }

    private fun mix(a: Float, b: Float, at: Float) = a + (b - a) * at

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
