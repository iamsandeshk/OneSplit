package com.onesplit.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {
    @Query("SELECT * FROM people ORDER BY isMe DESC, name COLLATE NOCASE") fun people(): Flow<List<Person>>
    @Query("SELECT * FROM `groups` ORDER BY createdAt DESC") fun groups(): Flow<List<Group>>
    @Query("SELECT * FROM group_members") fun members(): Flow<List<GroupMember>>
    @Query("SELECT * FROM expenses ORDER BY date DESC, id DESC") fun expenses(): Flow<List<Expense>>
    @Query("SELECT * FROM expense_shares") fun shares(): Flow<List<ExpenseShare>>
    @Query("SELECT * FROM settlements ORDER BY date DESC, id DESC") fun settlements(): Flow<List<Settlement>>
    @Query("SELECT * FROM accounts ORDER BY kind, name COLLATE NOCASE") fun accounts(): Flow<List<Account>>
    @Query("SELECT * FROM recurring ORDER BY id") fun recurring(): Flow<List<Recurring>>
    @Query("SELECT * FROM reminders ORDER BY dueAt") fun reminders(): Flow<List<Reminder>>
    @Query("SELECT * FROM activity ORDER BY at DESC, id DESC") fun activity(): Flow<List<ActivityEvent>>

    @Query("SELECT * FROM expense_items WHERE expenseId = :expenseId ORDER BY id") suspend fun items(expenseId: Long): List<ExpenseItem>
    @Query("SELECT * FROM expense_shares WHERE expenseId = :expenseId") suspend fun shares(expenseId: Long): List<ExpenseShare>
    @Query("SELECT * FROM expenses WHERE id = :id") suspend fun expense(id: Long): Expense?
    @Query("SELECT * FROM `groups` WHERE id = :id") suspend fun group(id: Long): Group?
    @Query("SELECT * FROM people WHERE id = :id") suspend fun person(id: Long): Person?
    @Query("SELECT * FROM people WHERE isMe LIMIT 1") suspend fun me(): Person?
    @Query("SELECT * FROM accounts WHERE id = :id") suspend fun account(id: Long): Account?
    @Query("SELECT * FROM settlements WHERE id = :id") suspend fun settlement(id: Long): Settlement?
    @Query("SELECT * FROM recurring WHERE active") suspend fun activeRecurring(): List<Recurring>
    @Query("SELECT * FROM recurring WHERE id = :id") suspend fun recurring(id: Long): Recurring?
    @Query("SELECT * FROM reminders WHERE id = :id") suspend fun reminder(id: Long): Reminder?
    @Query("SELECT COUNT(*) FROM people") suspend fun peopleCount(): Int

    @Query(
        "SELECT EXISTS(SELECT 1 FROM expense_shares WHERE personId = :id) OR " +
            "EXISTS(SELECT 1 FROM settlements WHERE fromId = :id OR toId = :id) OR " +
            "EXISTS(SELECT 1 FROM group_members WHERE personId = :id)"
    )
    suspend fun isPersonUsed(id: Long): Boolean

    @Insert suspend fun insert(person: Person): Long
    @Update suspend fun update(person: Person)
    @Delete suspend fun delete(person: Person)
    @Insert suspend fun insert(account: Account): Long
    @Update suspend fun update(account: Account)
    @Query("DELETE FROM accounts WHERE id = :id") suspend fun deleteAccount(id: Long)
    @Insert suspend fun insert(group: Group): Long
    @Update suspend fun update(group: Group)
    @Query("DELETE FROM `groups` WHERE id = :id") suspend fun deleteGroup(id: Long)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertMembers(members: List<GroupMember>)
    @Query("DELETE FROM group_members WHERE groupId = :groupId AND personId NOT IN (:keep)")
    suspend fun removeOtherMembers(groupId: Long, keep: List<Long>)

    @Insert suspend fun insert(expense: Expense): Long
    @Update suspend fun update(expense: Expense)
    @Query("DELETE FROM expenses WHERE id = :id") suspend fun deleteExpense(id: Long)
    @Insert suspend fun insertShares(shares: List<ExpenseShare>)
    @Query("DELETE FROM expense_shares WHERE expenseId = :expenseId") suspend fun deleteShares(expenseId: Long)
    @Insert suspend fun insertItems(items: List<ExpenseItem>)
    @Query("DELETE FROM expense_items WHERE expenseId = :expenseId") suspend fun deleteItems(expenseId: Long)
    @Insert suspend fun insert(settlement: Settlement): Long
    @Query("DELETE FROM settlements WHERE id = :id") suspend fun deleteSettlement(id: Long)
    @Insert suspend fun insert(recurring: Recurring): Long
    @Update suspend fun update(recurring: Recurring)
    @Query("DELETE FROM recurring WHERE id = :id") suspend fun deleteRecurring(id: Long)
    @Insert suspend fun insert(reminder: Reminder): Long
    @Update suspend fun update(reminder: Reminder)
    @Query("DELETE FROM reminders WHERE id = :id") suspend fun deleteReminder(id: Long)
    @Insert suspend fun insert(event: ActivityEvent)
    @Query("DELETE FROM activity") suspend fun clearActivity()

    // Backup and restore.
    @Query("SELECT * FROM people") suspend fun allPeople(): List<Person>
    @Query("SELECT * FROM accounts ORDER BY kind, name COLLATE NOCASE") suspend fun allAccounts(): List<Account>
    @Query("SELECT * FROM `groups`") suspend fun allGroups(): List<Group>
    @Query("SELECT * FROM group_members") suspend fun allMembers(): List<GroupMember>
    @Query("SELECT * FROM expenses") suspend fun allExpenses(): List<Expense>
    @Query("SELECT * FROM expense_shares") suspend fun allShares(): List<ExpenseShare>
    @Query("SELECT * FROM expense_items") suspend fun allItems(): List<ExpenseItem>
    @Query("SELECT * FROM settlements") suspend fun allSettlements(): List<Settlement>
    @Query("SELECT * FROM recurring") suspend fun allRecurring(): List<Recurring>
    @Query("SELECT * FROM reminders") suspend fun allReminders(): List<Reminder>
    @Query("SELECT * FROM activity") suspend fun allActivity(): List<ActivityEvent>
    @Insert suspend fun insertPeople(rows: List<Person>)
    @Insert suspend fun insertAccounts(rows: List<Account>)
    @Insert suspend fun insertGroups(rows: List<Group>)
    @Insert suspend fun insertExpenses(rows: List<Expense>)
    @Insert suspend fun insertSettlements(rows: List<Settlement>)
    @Insert suspend fun insertRecurring(rows: List<Recurring>)
    @Insert suspend fun insertReminders(rows: List<Reminder>)
    @Insert suspend fun insertActivity(rows: List<ActivityEvent>)
    @Query("DELETE FROM expense_items") suspend fun clearItems()
    @Query("DELETE FROM expense_shares") suspend fun clearShares()
    @Query("DELETE FROM expenses") suspend fun clearExpenses()
    @Query("DELETE FROM settlements") suspend fun clearSettlements()
    @Query("DELETE FROM accounts") suspend fun clearAccounts()
    @Query("DELETE FROM recurring") suspend fun clearRecurring()
    @Query("DELETE FROM reminders") suspend fun clearReminders()
    @Query("DELETE FROM group_members") suspend fun clearMembers()
    @Query("DELETE FROM `groups`") suspend fun clearGroups()
    @Query("DELETE FROM people") suspend fun clearPeople()
}

@Database(
    entities = [
        Person::class, Group::class, GroupMember::class, Expense::class, ExpenseShare::class, ExpenseItem::class,
        Settlement::class, Recurring::class, Reminder::class, ActivityEvent::class,
        Account::class,
    ],
    version = 3,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        fun open(context: Context, name: String = "onesplit.db"): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, name).addMigrations(ADD_ACCOUNTS, ADD_GIVEN_SHARES).build()

        private val ADD_ACCOUNTS = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `accounts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`kind` TEXT NOT NULL, `currency` TEXT NOT NULL, `opening` INTEGER NOT NULL)"
                )
                for (table in listOf("expenses", "settlements")) {
                    db.execSQL("ALTER TABLE $table ADD COLUMN accountId INTEGER DEFAULT NULL REFERENCES accounts(id) ON DELETE SET NULL")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_${table}_accountId` ON `$table` (`accountId`)")
                }
            }
        }

        private val ADD_GIVEN_SHARES = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) =
                db.execSQL("ALTER TABLE expense_shares ADD COLUMN givenTo INTEGER DEFAULT NULL")
        }

        fun inMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    }
}
