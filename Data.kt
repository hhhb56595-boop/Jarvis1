package com.jarvis.assistant

import android.content.Context
import android.content.SharedPreferences
import androidx.room.*
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "memories")
data class Memory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "messages")
data class ChatMessage(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fromUser: Boolean,
    val text: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "reminders")
data class Reminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val triggerAt: Long,
    val done: Boolean = false
)

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memories ORDER BY createdAt DESC") fun all(): Flow<List<Memory>>
    @Query("SELECT * FROM memories ORDER BY createdAt DESC") suspend fun allOnce(): List<Memory>
    @Insert suspend fun insert(m: Memory): Long
    @Update suspend fun update(m: Memory)
    @Query("DELETE FROM memories WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM memories") suspend fun clear()
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages ORDER BY id ASC") fun all(): Flow<List<ChatMessage>>
    @Query("SELECT * FROM messages ORDER BY id DESC LIMIT :n") suspend fun recent(n: Int): List<ChatMessage>
    @Insert suspend fun insert(m: ChatMessage): Long
    @Query("DELETE FROM messages") suspend fun clear()
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders WHERE done = 0 ORDER BY triggerAt ASC") fun pending(): Flow<List<Reminder>>
    @Query("SELECT * FROM reminders WHERE done = 0 ORDER BY triggerAt ASC") suspend fun pendingOnce(): List<Reminder>
    @Insert suspend fun insert(r: Reminder): Long
    @Query("UPDATE reminders SET done = 1 WHERE id = :id") suspend fun markDone(id: Long)
    @Query("DELETE FROM reminders WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM reminders") suspend fun clear()
}

@Database(entities = [Memory::class, ChatMessage::class, Reminder::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun memories(): MemoryDao
    abstract fun messages(): MessageDao
    abstract fun reminders(): ReminderDao

    companion object {
        @Volatile private var inst: AppDatabase? = null
        fun get(c: Context): AppDatabase = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(c.applicationContext, AppDatabase::class.java, "jarvis.db")
                .build().also { inst = it }
        }
    }
}

data class SettingsState(
    val userName: String = "",
    val speak: Boolean = true,
    val useClaude: Boolean = false,
    val apiKey: String = "",
    val model: String = "claude-haiku-5-5",
    val shareMemories: Boolean = false,
    val voiceName: String = ""
)

/** Settings live in encrypted preferences (falls back to private plain prefs if the keystore fails). */
class Prefs(ctx: Context) {
    private val sp: SharedPreferences = try {
        EncryptedSharedPreferences.create(
            "jarvis_secure", MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC), ctx,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        ctx.getSharedPreferences("jarvis_plain", Context.MODE_PRIVATE)
    }

    val voiceName: String get() = sp.getString("voice", "") ?: ""

    fun load() = SettingsState(
        userName = sp.getString("name", "") ?: "",
        speak = sp.getBoolean("speak", true),
        useClaude = sp.getBoolean("useClaude", false),
        apiKey = sp.getString("apiKey", "") ?: "",
        model = sp.getString("model", "claude-haiku-5-5") ?: "claude-haiku-5-5",
        shareMemories = sp.getBoolean("share", false),
        voiceName = voiceName
    )

    fun save(s: SettingsState) {
        sp.edit()
            .putString("name", s.userName).putBoolean("speak", s.speak)
            .putBoolean("useClaude", s.useClaude).putString("apiKey", s.apiKey)
            .putString("model", s.model).putBoolean("share", s.shareMemories)
            .putString("voice", s.voiceName).apply()
    }
}
