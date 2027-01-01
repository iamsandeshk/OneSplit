package com.onesplit.app.ui

import android.content.Context
import android.text.InputType
import android.text.format.DateFormat
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.AttrRes
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.picker.app.SeslDatePickerDialog
import com.onesplit.app.App
import com.onesplit.app.R
import com.onesplit.app.app
import com.onesplit.app.data.AccountKind
import com.onesplit.app.data.Category
import com.onesplit.app.data.GroupKind
import com.onesplit.app.data.PaymentMethod
import com.onesplit.app.domain.Frequency
import com.onesplit.app.domain.SplitMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

inline fun <reified VM : ViewModel> Fragment.model(crossinline create: (App, SavedStateHandle) -> VM): Lazy<VM> = lazy {
    val app = requireContext().app
    ViewModelProvider(this, viewModelFactory { initializer { create(app, createSavedStateHandle()) } })[VM::class.java]
}

/** Collects while the view is on screen. Call from onViewCreated. */
fun <T> Fragment.observe(flow: Flow<T>, onEach: suspend (T) -> Unit) {
    val owner = viewLifecycleOwner
    owner.lifecycleScope.launch {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) { flow.collect { onEach(it) } }
    }
}

fun Context.themeColor(@AttrRes attr: Int): Int {
    val array = obtainStyledAttributes(intArrayOf(attr))
    return try { array.getColor(0, 0) } finally { array.recycle() }
}

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

fun Context.toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
fun Context.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

/**
 * Keeps a view's content clear of the navigation bar and the keyboard, on top of its own padding.
 * Tabs also keep clear of the floating bar, which the page scrolls behind.
 */
fun View.padForBottomInsets(isTab: Boolean = false) {
    val original = paddingBottom + if (isTab) resources.getDimensionPixelSize(R.dimen.tab_bar_space) else 0
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()).bottom
        view.updatePadding(bottom = original + bottom)
        insets
    }
}

/** Sets text without moving the cursor or re-triggering listeners when it is already showing. */
fun EditText.setTextIfChanged(value: String) {
    if (text.toString() != value) setText(value)
}

fun EditText.onText(action: (String) -> Unit) {
    doAfterTextChanged { action(it.toString()) }
}

fun View.showIf(visible: Boolean) {
    visibility = if (visible) View.VISIBLE else View.GONE
}

fun LocalDate.medium(): String = format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

fun Context.relativeDay(date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
    today -> getString(R.string.today)
    today.minusDays(1) -> getString(R.string.yesterday)
    today.plusDays(1) -> getString(R.string.tomorrow)
    else -> if (date.year != today.year) date.medium() else
        date.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), "dMMM")))
}

fun Fragment.pickDate(date: LocalDate, onPicked: (LocalDate) -> Unit) {
    SeslDatePickerDialog(requireContext(), { _, year, month, day ->
        onPicked(LocalDate.of(year, month + 1, day))
    }, date.year, date.monthValue - 1, date.dayOfMonth).show()
}

fun <T> Fragment.choose(title: Int, options: List<T>, selected: T?, label: (T) -> String, onChosen: (T) -> Unit) {
    AlertDialog.Builder(requireContext())
        .setTitle(title)
        .setSingleChoiceItems(options.map(label).toTypedArray(), options.indexOf(selected)) { dialog, which ->
            dialog.dismiss()
            onChosen(options[which])
        }
        .setNegativeButton(R.string.cancel, null)
        .show()
}

fun Fragment.confirm(title: Int, message: Int, action: Int, onConfirmed: () -> Unit) {
    val dialog = AlertDialog.Builder(requireContext())
        .setTitle(title)
        .setMessage(message)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(action) { _, _ -> onConfirmed() }
        .show()
    dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        .setTextColor(requireContext().themeColor(R.attr.negativeColor))
}

/** What a row stands for, and what can be done with it. [action] is the harmless one, if any. */
fun Fragment.details(title: String, text: String, action: Pair<Int, () -> Unit>? = null, onDelete: () -> Unit) {
    val builder = AlertDialog.Builder(requireContext()).setTitle(title).setMessage(text)
        .setNegativeButton(R.string.close, null)
        .setNeutralButton(R.string.delete) { _, _ -> onDelete() }
    if (action != null) builder.setPositiveButton(action.first) { _, _ -> action.second() }
    builder.show().getButton(AlertDialog.BUTTON_NEUTRAL).setTextColor(requireContext().themeColor(R.attr.negativeColor))
}

/** How One UI brings in what replaces something in the same place. */
fun View.fadeIn(fromX: Float = 0f) {
    animate().cancel()
    alpha = 0f
    translationX = fromX
    animate().alpha(1f).translationX(0f).setDuration(250).setInterpolator(PathInterpolator(0.22f, 0.25f, 0f, 1f)).start()
}

/** A One UI text dialog. [accept] returns null to accept the text, or an error to show. */
fun Fragment.askText(title: Int, hint: Int, value: String, number: Boolean = false, accept: (String) -> Int?) {
    val view = layoutInflater.inflate(R.layout.dialog_text, null)
    val field = view.findViewById<EditText>(R.id.field)
    val error = view.findViewById<TextView>(R.id.error)
    field.setHint(hint)
    if (number) field.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
    field.setText(value)
    field.setSelection(field.text.length)
    val dialog = AlertDialog.Builder(requireContext()).setTitle(title).setView(view)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.save, null)
        .show()
    field.requestFocus()
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val problem = accept(field.text.toString().trim())
        if (problem == null) dialog.dismiss() else {
            error.setText(problem)
            error.showIf(true)
        }
    }
}

/** A rounded container that keeps the touch feedback of its rows inside its corners. */
class CardLayout(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    init {
        clipToOutline = true
    }
}

fun ViewGroup.children(): List<View> = (0 until childCount).map(::getChildAt)

// How stored values are named and drawn.

val Category.icon get() = when (this) {
    Category.FOOD -> R.drawable.ic_food
    Category.GROCERIES -> R.drawable.ic_groceries
    Category.TRAVEL -> R.drawable.ic_travel
    Category.STAY -> R.drawable.ic_stay
    Category.HOME -> R.drawable.ic_home
    Category.BILLS -> R.drawable.ic_bills
    Category.SHOPPING -> R.drawable.ic_shopping
    Category.FUN -> R.drawable.ic_fun
    Category.HEALTH -> R.drawable.ic_health
    Category.EDUCATION -> R.drawable.ic_education
    Category.GIFTS -> R.drawable.ic_gifts
    Category.OTHER -> R.drawable.ic_other
}
val Category.label get() = when (this) {
    Category.FOOD -> R.string.category_food
    Category.GROCERIES -> R.string.category_groceries
    Category.TRAVEL -> R.string.category_travel
    Category.STAY -> R.string.category_stay
    Category.HOME -> R.string.category_home
    Category.BILLS -> R.string.category_bills
    Category.SHOPPING -> R.string.category_shopping
    Category.FUN -> R.string.category_fun
    Category.HEALTH -> R.string.category_health
    Category.EDUCATION -> R.string.category_education
    Category.GIFTS -> R.string.category_gifts
    Category.OTHER -> R.string.category_other
}
val GroupKind.icon get() = when (this) {
    GroupKind.HOME -> R.drawable.ic_home
    GroupKind.TRIP -> R.drawable.ic_trip
    GroupKind.COUPLE -> R.drawable.ic_health
    GroupKind.FRIENDS -> R.drawable.ic_groups
    GroupKind.WORK -> R.drawable.ic_work
    GroupKind.EVENT -> R.drawable.ic_event
    GroupKind.OTHER -> R.drawable.ic_wallet
}
val GroupKind.label get() = when (this) {
    GroupKind.HOME -> R.string.kind_home
    GroupKind.TRIP -> R.string.kind_trip
    GroupKind.COUPLE -> R.string.kind_couple
    GroupKind.FRIENDS -> R.string.kind_friends
    GroupKind.WORK -> R.string.kind_work
    GroupKind.EVENT -> R.string.kind_event
    GroupKind.OTHER -> R.string.kind_other
}
val AccountKind.icon get() = when (this) {
    AccountKind.CASH -> R.drawable.ic_cash
    AccountKind.BANK -> R.drawable.ic_bank
    AccountKind.CARD -> R.drawable.ic_card
    AccountKind.WALLET -> R.drawable.ic_wallet
}
val AccountKind.label get() = when (this) {
    AccountKind.CASH -> R.string.account_cash
    AccountKind.BANK -> R.string.account_bank
    AccountKind.CARD -> R.string.account_card
    AccountKind.WALLET -> R.string.account_wallet
}
val PaymentMethod.label get() = when (this) {
    PaymentMethod.CASH -> R.string.method_cash
    PaymentMethod.UPI -> R.string.method_upi
    PaymentMethod.BANK -> R.string.method_bank
    PaymentMethod.OTHER -> R.string.method_other
}
val SplitMode.label get() = when (this) {
    SplitMode.EQUAL -> R.string.split_equal
    SplitMode.EXACT -> R.string.split_exact
    SplitMode.PERCENT -> R.string.split_percent
    SplitMode.SHARES -> R.string.split_shares
    SplitMode.ITEMS -> R.string.split_items
    SplitMode.GIVEN -> R.string.split_given
}
val Frequency.label get() = when (this) {
    Frequency.DAILY -> R.string.every_day
    Frequency.WEEKLY -> R.string.every_week
    Frequency.MONTHLY -> R.string.every_month
    Frequency.YEARLY -> R.string.every_year
}
