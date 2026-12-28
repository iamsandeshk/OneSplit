package com.onesplit.app.ui

import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.addCallback
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.onesplit.app.R
import com.onesplit.app.databinding.ScreenBinding
import com.onesplit.app.ui.settings.SettingsFragment
import kotlinx.coroutines.flow.Flow

/**
 * A page with a One UI expandable header over scrolling content. Tabs open with the header
 * expanded, so the first row is within reach of a thumb; pages opened from them start collapsed.
 */
abstract class ScreenFragment : Fragment() {
    private var bindingOrNull: ScreenBinding? = null
    protected val screen get() = bindingOrNull!!

    protected open val isTab = false
    protected open val menu = 0

    protected abstract fun createContent(inflater: LayoutInflater, parent: FrameLayout): View

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        val binding = ScreenBinding.inflate(inflater, container, false)
        bindingOrNull = binding
        val content = createContent(inflater, binding.content)
        if (content.parent == null) binding.content.addView(content)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        ViewCompat.setOnApplyWindowInsetsListener(screen.root) { root, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            root.updatePadding(left = bars.left, top = bars.top, right = bars.right)
            screen.fab.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = bars.bottom + if (isTab) resources.getDimensionPixelSize(R.dimen.tab_bar_space) else requireContext().dp(20)
            }
            insets
        }
        if (!isTab) {
            screen.toolbar.setNavigationIcon(androidx.appcompat.R.drawable.sesl_ic_ab_back_light)
            screen.toolbar.navigationIcon?.setTint(requireContext().themeColor(android.R.attr.textColorPrimary))
            screen.toolbar.setNavigationContentDescription(androidx.appcompat.R.string.abc_action_bar_up_description)
            screen.toolbar.setNavigationOnClickListener { main.onBackPressedDispatcher.onBackPressed() }
            // The page below must not react to touches that fall through gaps in this one.
            screen.root.isClickable = true
            // The page keeps its own background; SESL would paint it the colour of the containers.
            seslSetPredictiveBackEnabled(true, true)
        }
        if (menu != 0) {
            screen.toolbar.inflateMenu(menu)
            onMenuCreated(screen.toolbar.menu)
        }
        if (isTab) screen.toolbar.inflateMenu(R.menu.settings)
        screen.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.open_settings) true.also { main.open(SettingsFragment()) } else onMenuItem(item)
        }
        screen.content.children().forEach {
            if (it is NestedScrollView) it.fadeEdges()
            if (it is NestedScrollView || it is RecyclerView) floatOver(it)
        }
        // Until something can scroll under them, the buttons keep their bar.
        if (!floats) screen.appbar.seslSetAllowStateToHide(false)
        // SESL's own fade is not drawn on every phone, and the buttons need calm behind them on all.
        val page = requireContext().themeColor(R.attr.pageColor)
        screen.fade.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(page, ColorUtils.setAlphaComponent(page, 200), ColorUtils.setAlphaComponent(page, 0)))
        screen.appbar.addOnOffsetChangedListener { bar, _ ->
            val collapsed = bar.seslGetCollapsedHeight()
            screen.fade.alpha = ((collapsed - bar.bottom) / collapsed).coerceIn(0f, 1f)
        }
        if (savedInstanceState == null) screen.appbar.setExpanded(isTab && hasRoomForHeader(), false)
    }

    /**
     * One UI 9's header: [scrolling] moves up the whole page as it scrolls, under the back button and
     * the actions, which stay where they are on pills of their own.
     */
    fun floatOver(scrolling: View) {
        floats = true
        if (scrolling is RecyclerView) screen.floating.setRecyclerView(scrolling)
        if (scrolling is NestedScrollView) screen.floating.setNestedScrollView(scrolling)
        screen.appbar.seslSetAllowStateToHide(true)
    }

    /** For pages with something pinned above their [lists]: the bar stays, and only the pills come and go. */
    protected fun pinAbove(vararg lists: RecyclerView) {
        for (list in lists) list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) = showPillsOver(view)
        })
    }

    protected fun showPillsOver(list: RecyclerView) {
        val scrolled = list.canScrollVertically(-1)
        if (list.visibility != View.VISIBLE || scrolled == pills) return
        pills = scrolled
        screen.floating.showFloatingItemBackground(scrolled)
    }

    private var floats = false
    private var pills = false

    /** Back to how the page looked when it was opened, header included. */
    fun scrollToTop() {
        screen.appbar.setExpanded(hasRoomForHeader(), true)
        val list = screen.root.findViewById<RecyclerView>(R.id.list) ?: return
        // A long way back is mostly skipped, so that it never takes long.
        val manager = list.layoutManager as LinearLayoutManager
        if (manager.findFirstVisibleItemPosition() > 12) list.scrollToPosition(12)
        list.smoothScrollToPosition(0)
    }

    private fun hasRoomForHeader() =
        resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    protected open fun onMenuCreated(menu: Menu) = Unit
    protected open fun onMenuItem(item: MenuItem) = false

    protected fun setTitle(title: CharSequence, subtitle: CharSequence? = null) {
        screen.toolbar.title = title
        screen.collapsing.title = title
        screen.collapsing.seslSetSubtitle(subtitle)
    }

    protected fun showFab(description: Int, onClick: () -> Unit) {
        screen.fab.showIf(true)
        screen.fab.contentDescription = getString(description)
        screen.fab.setOnClickListener { onClick() }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        bindingOrNull = null
        floats = false
        pills = false
    }

    protected val main get() = requireActivity() as MainActivity
}

/** A [ScreenFragment] whose content is one list of rows. */
abstract class ListScreen : ScreenFragment() {
    protected open val hasFab = false

    protected val adapter = RowAdapter().apply {
        // Rows arrive after the view is restored; wait for them before restoring the scroll position.
        stateRestorationPolicy = RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    override fun createContent(inflater: LayoutInflater, parent: FrameLayout): View {
        val list = inflater.inflate(R.layout.content_list, parent, false) as RecyclerView
        list.setUpRows(adapter)
        // The floating bar has a fade of its own.
        if (isTab) list.seslHideBottomFadingEdge(true)
        // Room to scroll the last row out from under the button.
        if (hasFab) list.updatePadding(bottom = requireContext().dp(84))
        list.padForBottomInsets(isTab)
        return list
    }

    override fun onDestroyView() {
        view?.findViewById<RecyclerView>(R.id.list)?.adapter = null
        super.onDestroyView()
    }
}

/** A page of fields with Cancel and Save within reach of a thumb at the bottom. */
abstract class FormScreen : ScreenFragment() {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        screen.actions.showIf(true)
        screen.save.setOnClickListener { save() }
        screen.cancel.setOnClickListener { main.onBackPressedDispatcher.onBackPressed() }
        // Only takes over while there is something to lose, so that predictive back works otherwise.
        val ask = main.onBackPressedDispatcher.addCallback(viewLifecycleOwner, enabled = false) {
            confirm(R.string.discard_title, R.string.discard_message, R.string.discard) { main.back() }
        }
        changed?.let { observe(it) { changed -> ask.isEnabled = changed } }
        ViewCompat.setOnApplyWindowInsetsListener(screen.actions) { bar, insets ->
            val type = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            bar.updatePadding(bottom = insets.getInsets(type).bottom + requireContext().dp(12))
            insets
        }
    }

    /** Whether leaving would lose something typed here. */
    protected open val changed: Flow<Boolean>? = null

    protected abstract fun save()
}
