package com.onesplit.app.data

import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Backup(
    val format: String = FORMAT,
    val version: Int = VERSION,
    val createdAt: Long,
    val people: List<Person>,
    val groups: List<Group>,
    val members: List<GroupMember>,
    val expenses: List<Expense>,
    val shares: List<ExpenseShare>,
    val items: List<ExpenseItem>,
    val settlements: List<Settlement>,
    val recurring: List<Recurring>,
    val reminders: List<Reminder>,
    val activity: List<ActivityEvent>,
    /** Since version 2. */
    val accounts: List<Account> = emptyList(),
) {
    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        const val FORMAT = "onesplit-backup"
        const val VERSION = 2
        private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

        /** Throws [InvalidBackupException] for anything that is not a complete OneSplit backup. */
        fun decode(text: String): Backup {
            val backup = try {
                json.decodeFromString(serializer(), text)
            } catch (e: SerializationException) {
                throw InvalidBackupException(e)
            } catch (e: IllegalArgumentException) {
                throw InvalidBackupException(e)
            }
            if (backup.format != FORMAT || backup.version > VERSION || backup.people.count { it.isMe } != 1) {
                throw InvalidBackupException(null)
            }
            return backup
        }
    }
}

class InvalidBackupException(cause: Throwable?) : Exception("Not a OneSplit backup", cause)
