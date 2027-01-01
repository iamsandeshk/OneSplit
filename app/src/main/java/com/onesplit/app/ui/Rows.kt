package com.onesplit.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.LayoutRes
import androidx.core.view.ViewCompat
import androidx.core.view.updateLayoutParams
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.onesplit.app.R
import com.onesplit.app.databinding.RowEmptyBinding
import com.onesplit.app.databinding.RowHeaderBinding
import com.onesplit.app.databinding.RowItemBinding

/** A callback that never makes two rows differ, so redrawing a list does not rebind all of it. */
class Click<T>(val run: (T) -> Unit) {
    override fun equals(other: Any?) = other is Click<*>
    override fun hashCode() = 0
}

fun click(action: () -> Unit) = Click<View> { action() }

enum class Tone { NORMAL, POSITIVE, NEGATIVE, MUTED, ACCENT }

sealed interface Row {
    /** Identifies the row between updates. Unique within a list. */
    val key: Any

    data class Header(val text: String, val action: String? = null, val onAction: Click<View>? = null) : Row {
        override val key get() = "header:$text"
    }

    data class Item(
        override val key: Any,
        val title: String,
        val subtitle: String? = null,
        val avatar: Avatar? = null,
        val end: String? = null,
        val endSub: String? = null,
        val tone: Tone = Tone.NORMAL,
        val onClick: Click<View>? = null,
        val onLongClick: Click<View>? = null,
        /** In a container of its own instead of sharing one with its neighbours. */
        val alone: Boolean = false,
    ) : Row

    data class Empty(
        val icon: Int, val title: String, val text: String, val action: String? = null, val onAction: Click<View>? = null,
    ) : Row {
        override val key get() = "empty"
    }

    /** Anything else. [state] is what [bind] reads, and is what decides whether to redraw. */
    data class Custom(
        override val key: Any,
        @param:LayoutRes val layout: Int,
        val state: Any?,
        val inCard: Boolean = true,
        /** Shares a container with its neighbours, as items do, rather than being one of its own. */
        val joins: Boolean = false,
        val bind: Click<View>,
    ) : Row
}

/**
 * One UI lists: runs of neighbouring rows share a rounded container with thin dividers between
 * them, and headers sit on the page between the containers.
 */
class RowAdapter : RecyclerView.Adapter<RowAdapter.Holder>() {
    private var rows: List<Row> = emptyList()

    class Holder(view: View) : RecyclerView.ViewHolder(view)

    fun submit(new: List<Row>) {
        val old = rows
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = new.size
            override fun areItemsTheSame(o: Int, n: Int) = type(old[o]) == type(new[n]) && old[o].key == new[n].key
            override fun areContentsTheSame(o: Int, n: Int) =
                old[o] == new[n] && (o == 0) == (n == 0) && isFirst(old, o) == isFirst(new, n) && isLast(old, o) == isLast(new, n)
        })
        rows = new
        diff.dispatchUpdatesTo(this)
    }

    override fun getItemCount() = rows.size
    override fun getItemViewType(position: Int) = type(rows[position])

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(viewType, parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val view = holder.itemView
        val row = rows[position]
        if (inCard(row)) {
            view.background = cardBackground(view.context, isFirst(rows, position), isLast(rows, position))
            view.clipToOutline = isFirst(rows, position) && isLast(rows, position)
            // Containers that touch without a header between them would look like one broken one.
            view.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                val previous = rows.getOrNull(position - 1)
                topMargin = if (previous != null && inCard(previous) && isFirst(rows, position)) view.context.dp(12) else 0
            }
        }
        when (row) {
            is Row.Header -> RowHeaderBinding.bind(view).run {
                text.text = row.text
                action.text = row.action
                action.showIf(row.action != null)
                action.setOnClickListener { row.onAction?.run?.invoke(it) }
            }
            is Row.Item -> bindItem(RowItemBinding.bind(view), row, isLast(rows, position))
            is Row.Empty -> RowEmptyBinding.bind(view).run {
                icon.setImageResource(row.icon)
                title.text = row.title
                text.text = row.text
                action.text = row.action
                action.showIf(row.action != null)
                action.setOnClickListener { row.onAction?.run?.invoke(it) }
            }
            is Row.Custom -> row.bind.run(view)
        }
    }

    private fun bindItem(binding: RowItemBinding, row: Row.Item, last: Boolean) = binding.run {
        avatar.avatar = row.avatar
        avatar.showIf(row.avatar != null)
        title.text = row.title
        subtitle.setOrHide(row.subtitle)
        end.setOrHide(row.end)
        endSub.setOrHide(row.endSub)
        end.setTextColor(root.context.toneColor(row.tone))
        divider.showIf(!last)
        divider.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            marginStart = root.context.dp(if (row.avatar != null) 72 else 20)
        }
        root.setOnClickListener(row.onClick?.let { click -> View.OnClickListener { click.run(it) } })
        root.isClickable = row.onClick != null
        root.setOnLongClickListener(row.onLongClick?.let { click -> View.OnLongClickListener { click.run(it); true } })
        root.isLongClickable = row.onLongClick != null
    }

    companion object {
        private fun type(row: Row): Int = when (row) {
            is Row.Header -> R.layout.row_header
            is Row.Item -> R.layout.row_item
            is Row.Empty -> R.layout.row_empty
            is Row.Custom -> row.layout
        }

        private fun inCard(row: Row) = row is Row.Item || row is Row.Custom && row.inCard

        private fun joins(row: Row?) = row is Row.Item && !row.alone || row is Row.Custom && row.joins
        private fun isFirst(rows: List<Row>, i: Int) = !joins(rows[i]) || !joins(rows.getOrNull(i - 1))
        private fun isLast(rows: List<Row>, i: Int) = !joins(rows[i]) || !joins(rows.getOrNull(i + 1))
    }
}

fun TextView.setOrHide(value: String?) {
    text = value
    showIf(!value.isNullOrEmpty())
}

fun Context.toneColor(tone: Tone): Int = themeColor(
    when (tone) {
        Tone.NORMAL -> android.R.attr.textColorPrimary
        Tone.POSITIVE -> R.attr.positiveColor
        Tone.NEGATIVE -> R.attr.negativeColor
        Tone.MUTED -> android.R.attr.textColorSecondary
        Tone.ACCENT -> androidx.appcompat.R.attr.colorPrimaryDark
    }
)

fun cardBackground(context: Context, first: Boolean, last: Boolean): Drawable {
    val radius = context.resources.getDimension(androidx.appcompat.R.dimen.sesl_rounded_corner_radius)
    val top = if (first) radius else 0f
    val bottom = if (last) radius else 0f
    fun shape(color: Int) = GradientDrawable().apply {
        // A view can only be clipped to its background when all the corners are given as one.
        if (first && last) cornerRadius = radius
        else cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
        setColor(color)
    }
    return RippleDrawable(
        ColorStateList.valueOf(context.themeColor(androidx.appcompat.R.attr.colorControlHighlight)),
        shape(context.themeColor(R.attr.cardColor)), shape(-1),
    )
}

/** The SESL list behaviours every screen uses. */
fun RecyclerView.setUpRows(adapter: RowAdapter) {
    layoutManager = LinearLayoutManager(context)
    this.adapter = adapter
    itemAnimator?.changeDuration = 0
    seslSetGoToTopEnabled(true)
    seslSetSmoothScrollEnabled(true)
    fadeEdges()
}

/**
 * SESL9's fading edges: rows melt into the page as they reach the header, and again at the bottom,
 * in place of being cut off. SESL listens for insets to make room for a status bar over the list;
 * the header is there instead, so that is undone. Call before [padForBottomInsets].
 */
fun RecyclerView.fadeEdges() {
    seslSetFadingEdgeColor(context.themeColor(R.attr.pageColor))
    seslSetFadingEdgeEnabled(true)
    seslSetAllowTopFadingEdgeWithoutEdgeToEdge(true)
    ViewCompat.setOnApplyWindowInsetsListener(this, null)
}

fun NestedScrollView.fadeEdges() {
    seslSetFadingEdgeColor(context.themeColor(R.attr.pageColor))
    seslSetFadingEdgeEnabled(true)
    seslSetAllowTopFadingEdgeWithoutEdgeToEdge(true)
    ViewCompat.setOnApplyWindowInsetsListener(this, null)
}
