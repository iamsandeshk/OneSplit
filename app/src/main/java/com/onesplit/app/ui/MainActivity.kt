package com.onesplit.app.ui

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.MarginLayoutParams
import android.view.WindowManager
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.SeslFragmentTransactionAnimationSet
import androidx.fragment.app.commit
import androidx.fragment.app.commitNow
import androidx.lifecycle.Lifecycle
import com.onesplit.app.R
import com.onesplit.app.app
import com.onesplit.app.databinding.ActivityMainBinding
import com.onesplit.app.ui.activity.ActivityFragment
import com.onesplit.app.ui.groups.GroupDetailFragment
import com.onesplit.app.ui.groups.GroupsFragment
import com.onesplit.app.ui.home.HomeFragment
import com.onesplit.app.ui.more.MoreFragment
import kotlin.math.abs

/**
 * The only activity. The four tabs stay alive side by side in [R.id.tab_host], which is what keeps
 * their scroll positions. Everything opened from them goes on the back stack in [R.id.detail_host]:
 * over the tabs on a phone, next to them on a tablet or an unfolded foldable.
 */
class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var appearance: String

    override fun onCreate(savedInstanceState: Bundle?) {
        val prefs = app.prefs
        appearance = Appearance.signature(prefs)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        super.onCreate(savedInstanceState)
        Appearance.applyTo(this, prefs)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.navigation.setOnItemSelectedListener { item ->
            showTab(item.itemId)
            binding.navigation.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            true
        }
        binding.navigation.setOnItemReselectedListener {
            // As in Samsung's own apps: tapping the current tab goes back to the top of it.
            if (supportFragmentManager.backStackEntryCount > 0) closeDetails()
            else (currentTab() as? ScreenFragment)?.scrollToTop()
        }
        val page = themeColor(R.attr.pageColor)
        binding.tabFade.background = GradientDrawable(
            GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(page, ColorUtils.setAlphaComponent(page, 0xE6), ColorUtils.setAlphaComponent(page, 0)),
        )
        ViewCompat.setOnApplyWindowInsetsListener(binding.tabPane) { _, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            binding.navigation.updateLayoutParams<MarginLayoutParams> { bottomMargin = bottom + resources.getDimensionPixelSize(R.dimen.tab_bar_margin) }
            binding.tabFade.updateLayoutParams { height = bottom + resources.getDimensionPixelSize(R.dimen.tab_bar_space) }
            // Side by side, each pane only has to avoid what is on its own side of the screen.
            if (binding.detailEmpty == null) insets else insets.inset(0, 0, sides(insets).right, 0)
        }
        if (binding.detailEmpty != null) ViewCompat.setOnApplyWindowInsetsListener(binding.detailHost) { _, insets ->
            insets.inset(sides(insets).left, 0, 0, 0)
        }
        else {
            binding.detailHost.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
                override fun onChildViewAdded(parent: View, child: View) { pages += child }
                override fun onChildViewRemoved(parent: View, child: View) = Unit
            })
            binding.detailHost.viewTreeObserver.addOnPreDrawListener { followPage(); true }
        }
        if (supportFragmentManager.findFragmentById(R.id.tab_host) == null) showTab(R.id.tab_home)
        supportFragmentManager.addOnBackStackChangedListener(::updatePanes)
        updatePanes()
        if (savedInstanceState == null) handle(intent)
        lock(savedInstanceState)
    }

    private fun sides(insets: WindowInsetsCompat) =
        insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        val groupId = intent.getLongExtra(EXTRA_GROUP, 0)
        if (groupId != 0L) open(GroupDetailFragment.of(groupId, intent.getBooleanExtra(EXTRA_BALANCES, false)))
    }

    fun selectTab(id: Int) {
        binding.navigation.selectedItemId = id
    }

    private fun showTab(id: Int) {
        val manager = supportFragmentManager
        if (manager.isStateSaved) return
        val before = currentTab()
        manager.commitNow {
            setReorderingAllowed(true)
            for (tab in TABS) {
                val fragment = manager.findFragmentByTag(tab.key) ?: if (tab.value.first != id) continue else {
                    tab.value.second().also { add(R.id.tab_host, it, tab.key) }
                }
                if (tab.value.first == id) {
                    show(fragment)
                    setMaxLifecycle(fragment, Lifecycle.State.RESUMED)
                } else {
                    hide(fragment)
                    setMaxLifecycle(fragment, Lifecycle.State.STARTED)
                }
            }
        }
        if (before != null && before != currentTab()) currentTab()?.view?.fadeIn()
    }

    private fun currentTab() = supportFragmentManager.fragments.find { it.id == R.id.tab_host && !it.isHidden }

    /** Pages on screen. One that is closing is no longer a child of its host, only drawn and attached. */
    private val pages = mutableListOf<View>()

    /**
     * On a phone the tabs are what the first page slides over, but they are not in its transaction.
     * They follow wherever that page is, so they keep step with it opening, closing, and being
     * dragged by the back gesture. Between two pages, and under a page at rest, they stay out of sight.
     */
    private fun followPage() {
        val host = binding.detailHost
        pages.removeAll { !it.isAttachedToWindow }
        val covered = when {
            pages.isEmpty() || host.width == 0 -> 0f
            pages.size > 1 -> 1f
            // Pages above this one are gone, but it is still the one beneath them that is arriving.
            pages[0].x * (if (host.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1) < 0 -> 1f
            else -> 1 - (abs(pages[0].x) / host.width).coerceAtMost(1f)
        }
        val away = if (host.layoutDirection == View.LAYOUT_DIRECTION_RTL) 1 else -1
        binding.tabPane.translationX = away * covered * host.width / 3
        binding.tabPane.alpha = 1 - covered
    }

    fun open(fragment: Fragment) {
        if (supportFragmentManager.isStateSaved) return
        supportFragmentManager.commit {
            setReorderingAllowed(true)
            // One UI's own page transition. These are also the ones SESL can drag with the back gesture.
            val rtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val slide = if (rtl) SeslFragmentTransactionAnimationSet.HorizontalForRTL else SeslFragmentTransactionAnimationSet.Horizontal
            setCustomAnimations(slide.enter, slide.exit, slide.popEnter, slide.popExit)
            replace(R.id.detail_host, fragment)
            addToBackStack(null)
        }
    }

    /** Closes the page in front, then opens [fragment] in its place. */
    fun openInstead(fragment: Fragment) {
        back()
        open(fragment)
    }

    fun back() {
        if (!supportFragmentManager.isStateSaved) supportFragmentManager.popBackStack()
    }

    private fun closeDetails() =
        supportFragmentManager.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)

    private fun updatePanes() {
        val open = supportFragmentManager.backStackEntryCount > 0
        val sideBySide = binding.detailEmpty != null
        binding.detailEmpty?.showIf(!open)
        // Under a full-screen page the tabs are still there, for the back gesture to reveal, but they
        // must not be reachable by TalkBack or a keyboard.
        val hidden = open && !sideBySide
        binding.tabPane.importantForAccessibility = if (hidden) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        binding.tabPane.descendantFocusability = if (hidden) ViewGroup.FOCUS_BLOCK_DESCENDANTS
        else ViewGroup.FOCUS_BEFORE_DESCENDANTS
    }

    override fun onStart() {
        super.onStart()
        restyleIfNeeded()
    }

    fun restyleIfNeeded() {
        if (appearance != Appearance.signature(app.prefs)) recreate()
    }

    // App lock

    private var unlocked = false

    private fun lock(state: Bundle?) {
        unlocked = state?.getBoolean(STATE_UNLOCKED) ?: false
        if (app.prefs.lock) {
            // Keeps balances out of the recent-apps preview and screenshots while the lock is on.
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        binding.lock.unlock.setOnClickListener { authenticate() }
    }

    override fun onResume() {
        super.onResume()
        val locked = app.prefs.lock && !unlocked
        showLock(locked)
        if (locked) authenticate()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) unlocked = false
        if (app.prefs.lock && !isChangingConfigurations) showLock(true)
    }

    private fun showLock(locked: Boolean) {
        binding.lock.root.showIf(locked)
        binding.panes.visibility = if (locked) View.INVISIBLE else View.VISIBLE
    }

    private fun authenticate() {
        if (BiometricManager.from(this).canAuthenticate(LOCK_WITH) != BiometricManager.BIOMETRIC_SUCCESS) {
            // The screen lock was removed from the phone since this was turned on. There is nothing
            // left to check against, and locking someone out of their own data helps nobody.
            unlocked = true
            showLock(false)
            return
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                unlocked = true
                showLock(false)
            }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.unlock_title))
                .setAllowedAuthenticators(LOCK_WITH)
                .build()
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Survives rotation. After process death the user has been away, so ask again.
        if (isChangingConfigurations) outState.putBoolean(STATE_UNLOCKED, unlocked)
    }

    companion object {
        const val EXTRA_GROUP = "group"
        const val EXTRA_BALANCES = "balances"
        private const val STATE_UNLOCKED = "unlocked"
        const val LOCK_WITH = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

        private val TABS = linkedMapOf<String, Pair<Int, () -> Fragment>>(
            "home" to (R.id.tab_home to ::HomeFragment),
            "groups" to (R.id.tab_groups to ::GroupsFragment),
            "activity" to (R.id.tab_activity to ::ActivityFragment),
            "more" to (R.id.tab_more to ::MoreFragment),
        )
    }
}
