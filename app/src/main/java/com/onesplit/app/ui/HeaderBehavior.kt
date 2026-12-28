package com.onesplit.app.ui

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.ViewCompat
import com.google.android.material.appbar.AppBarLayout

/**
 * SESL's expandable header, except that it never rests half open and that a short or slow pull is
 * enough to open it. SESL springs back shut unless half of the header was pulled out, and leaves it
 * wherever a fling happens to run out.
 */
class HeaderBehavior(context: Context, attrs: AttributeSet) : AppBarLayout.Behavior(context, attrs) {
    private var from = 0
    private var flinging = false

    override fun onStartNestedScroll(parent: CoordinatorLayout, child: AppBarLayout, direct: View, target: View, axes: Int, type: Int): Boolean {
        if (type == ViewCompat.TYPE_TOUCH) from = child.top else flinging = true
        return super.onStartNestedScroll(parent, child, direct, target, axes, type)
    }

    override fun onStopNestedScroll(parent: CoordinatorLayout, child: AppBarLayout, target: View, type: Int) {
        super.onStopNestedScroll(parent, child, target, type)
        if (type != ViewCompat.TYPE_TOUCH) flinging = false
        // A fling starts before the touch that threw it stops.
        if (!flinging) rest(child)
    }

    override fun onTouchEvent(parent: CoordinatorLayout, child: AppBarLayout, event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) from = child.top
        val handled = super.onTouchEvent(parent, child, event)
        if (event.actionMasked == MotionEvent.ACTION_UP) rest(child)
        return handled
    }

    private fun rest(bar: AppBarLayout) {
        val collapsed = bar.seslGetCollapsedHeight().toInt() - bar.height
        val pulled = bar.top - from
        val slack = bar.context.dp(12)
        when {
            bar.top in collapsed + 1..-1 ->
                bar.setExpanded(if (pulled > 0) bar.top - maxOf(from, collapsed) > slack else pulled > -slack, true)
            // Between out of sight and the small bar.
            bar.top < collapsed && bar.bottom > 0 -> if (pulled > 0) bar.setExpanded(false, true) else bar.seslSetHide(true)
        }
    }
}
