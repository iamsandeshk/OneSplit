package com.onesplit.app.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.onesplit.app.domain.Adjustment
import com.onesplit.app.domain.Charges
import com.onesplit.app.domain.Frequency
import com.onesplit.app.domain.SplitMode
import kotlinx.serialization.Serializable

// Dates are epoch days and timestamps epoch milliseconds. Amounts are minor currency units.
// The same classes are what a backup file contains, so a renamed field needs a backup migration.

@Serializable
@Entity(tableName = "people")
data class Person(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val upiId: String = "",
    val color: Int = 0,
    val isMe: Boolean = false,
)

enum class GroupKind { HOME, TRIP, COUPLE, FRIENDS, WORK, EVENT, OTHER }

@Serializable
@Entity(tableName = "groups")
data class Group(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: GroupKind = GroupKind.OTHER,
    val currency: String,
    val simplify: Boolean = true,
    val archived: Boolean = false,
    val createdAt: Long,
)

@Serializable
@Entity(
    tableName = "group_members",
    primaryKeys = ["groupId", "personId"],
    foreignKeys = [
        ForeignKey(Group::class, ["id"], ["groupId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Person::class, ["id"], ["personId"]),
    ],
    indices = [Index("personId")],
)
data class GroupMember(val groupId: Long, val personId: Long)

enum class AccountKind { CASH, BANK, CARD, WALLET }

/** Somewhere the user keeps money. What is in it follows from what was paid from and into it. */
@Serializable
@Entity(tableName = "accounts")
data class Account(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: AccountKind,
    val currency: String,
    /** The balance before anything recorded here. Negative for money owed on a card. */
    val opening: Long = 0,
)

enum class Category { FOOD, GROCERIES, TRAVEL, STAY, HOME, BILLS, SHOPPING, FUN, HEALTH, EDUCATION, GIFTS, OTHER }

@Serializable
@Entity(
    tableName = "expenses",
    foreignKeys = [
        ForeignKey(Group::class, ["id"], ["groupId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Account::class, ["id"], ["accountId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("groupId"), Index("date"), Index("accountId")],
)
data class Expense(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Null for a personal expense, which only the user sees and which nobody owes. */
    val groupId: Long?,
    val title: String,
    val category: Category,
    val currency: String,
    /** The bill before discount and charges. */
    val subtotal: Long,
    /** What was actually paid. Always equals the sum of the shares and of the payments. */
    val total: Long,
    @Embedded val charges: ExpenseCharges = ExpenseCharges(),
    val splitMode: SplitMode,
    val date: Long,
    val notes: String = "",
    @ColumnInfo(defaultValue = "NULL") val recurringId: Long? = null,
    val createdAt: Long,
    /** Which of the user's accounts their part of the payment came from. */
    @ColumnInfo(defaultValue = "NULL") val accountId: Long? = null,
)

@Serializable
data class ExpenseCharges(
    @Embedded(prefix = "discount_") val discount: Adjustment = Adjustment.NONE,
    @Embedded(prefix = "service_") val service: Adjustment = Adjustment.NONE,
    @Embedded(prefix = "tax_") val tax: Adjustment = Adjustment.NONE,
    @Embedded(prefix = "tip_") val tip: Adjustment = Adjustment.NONE,
) {
    fun toDomain() = Charges(discount, service, tax, tip)

    companion object {
        fun of(charges: Charges) = ExpenseCharges(charges.discount, charges.service, charges.tax, charges.tip)
    }
}

/** One person's side of an expense: what they put in and what their part came to. */
@Serializable
@Entity(
    tableName = "expense_shares",
    primaryKeys = ["expenseId", "personId"],
    foreignKeys = [
        ForeignKey(Expense::class, ["id"], ["expenseId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Person::class, ["id"], ["personId"]),
    ],
    indices = [Index("personId")],
)
data class ExpenseShare(
    val expenseId: Long,
    val personId: Long,
    val paid: Long,
    val owed: Long,
    /** Whether they are part of the split. False for someone who only paid. */
    val included: Boolean,
    /** What was typed for them: an amount, or hundredths of a percent or share. */
    val input: Long,
    /** Who took over their part, if they gave it to someone. [owed] is what is left after that. */
    @ColumnInfo(defaultValue = "NULL") val givenTo: Long? = null,
)

@Serializable
@Entity(
    tableName = "expense_items",
    foreignKeys = [ForeignKey(Expense::class, ["id"], ["expenseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("expenseId")],
)
data class ExpenseItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val expenseId: Long,
    val name: String,
    val quantity: Int,
    val unitPrice: Long,
    /** Comma separated person ids. */
    val people: String,
) {
    fun peopleIds(): Set<Long> = people.split(',').mapNotNull { it.toLongOrNull() }.toSet()
}

enum class PaymentMethod { CASH, UPI, BANK, OTHER }

@Serializable
@Entity(
    tableName = "settlements",
    foreignKeys = [
        ForeignKey(Group::class, ["id"], ["groupId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Person::class, ["id"], ["fromId"]),
        ForeignKey(Person::class, ["id"], ["toId"]),
        ForeignKey(Account::class, ["id"], ["accountId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("groupId"), Index("fromId"), Index("toId"), Index("accountId")],
)
data class Settlement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val groupId: Long,
    val fromId: Long,
    val toId: Long,
    val amount: Long,
    val currency: String,
    val method: PaymentMethod,
    val date: Long,
    val createdAt: Long,
    /** Which of the user's accounts it left or arrived in. */
    @ColumnInfo(defaultValue = "NULL") val accountId: Long? = null,
)

@Serializable
@Entity(
    tableName = "recurring",
    foreignKeys = [ForeignKey(Group::class, ["id"], ["groupId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("groupId")],
)
data class Recurring(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val groupId: Long?,
    val title: String,
    val total: Long,
    val currency: String,
    val category: Category,
    val frequency: Frequency,
    val interval: Int = 1,
    val startDate: Long,
    /** How many occurrences have been added, counting the first one. */
    val done: Int,
    val active: Boolean = true,
    /** The [ExpenseDraft] to add each time, as JSON. */
    val template: String,
)

@Serializable
@Entity(
    tableName = "reminders",
    foreignKeys = [
        ForeignKey(Group::class, ["id"], ["groupId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Person::class, ["id"], ["personId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("groupId"), Index("personId")],
)
data class Reminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val groupId: Long,
    /** The other person: whoever owes the user, or whoever the user owes. */
    val personId: Long,
    val dueAt: Long,
    /** 0 for once, otherwise repeat every this many days until the balance is settled. */
    val repeatDays: Int = 0,
)

enum class EventType { EXPENSE_ADDED, EXPENSE_EDITED, EXPENSE_DELETED, EXPENSE_RECURRED, SETTLED, SETTLEMENT_DELETED, GROUP_CREATED }

/** History shown on the Activity tab. Names are copied so that entries outlive what they describe. */
@Serializable
@Entity(tableName = "activity", indices = [Index("at")])
data class ActivityEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: EventType,
    val title: String,
    val groupName: String = "",
    val groupId: Long? = null,
    val expenseId: Long? = null,
    val amount: Long = 0,
    val currency: String = "",
    val at: Long,
)

/** Everything needed to add or change an expense. Also the template of a recurring one. */
@Serializable
data class ExpenseDraft(
    val id: Long = 0,
    val groupId: Long? = null,
    val title: String = "",
    val category: Category = Category.OTHER,
    val currency: String,
    val subtotal: Long = 0,
    val charges: Charges = Charges(),
    val splitMode: SplitMode = SplitMode.EQUAL,
    val people: List<Long> = emptyList(),
    val inputs: Map<Long, Long> = emptyMap(),
    val items: List<DraftItem> = emptyList(),
    /** Who paid what. A single payer may be stored with amount 0, meaning "the whole bill". */
    val payers: Map<Long, Long> = emptyMap(),
    val date: Long,
    val notes: String = "",
    val recurringId: Long? = null,
    val accountId: Long? = null,
    /** Who gives their whole part to whom. */
    val gives: Map<Long, Long> = emptyMap(),
)

@Serializable
data class DraftItem(val name: String, val quantity: Int, val unitPrice: Long, val people: Set<Long>)
