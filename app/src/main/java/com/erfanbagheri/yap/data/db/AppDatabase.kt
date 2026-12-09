package com.erfanbagheri.yap.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

object MsgStatus {
    const val SENT = 0
    const val PENDING = 1
    const val FAILED = 2
}

@Entity(tableName = "chats")
data class ChatEntity(
    @PrimaryKey val id: String,
    val type: String,
    val title: String?,
    val peerId: String?,
    val peerName: String?,
    val peerUsername: String?,
    val lastText: String?,
    val lastFromId: String?,
    val lastTs: Long,
    val updatedAt: Long,
    val unread: Int,
    val lastSeq: Long,
)

@Entity(tableName = "messages", indices = [Index("chatId", "seq")])
data class MessageEntity(
    @PrimaryKey val id: String,
    val chatId: String,
    val seq: Long,
    val senderId: String,
    val text: String,
    val ts: Long,
    val status: Int = MsgStatus.SENT,
)

@Dao
interface ChatDao {
    @Query("SELECT * FROM chats ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats WHERE id = :id")
    fun observe(id: String): Flow<ChatEntity?>

    @Query("SELECT * FROM chats WHERE id = :id")
    suspend fun get(id: String): ChatEntity?

    @Query("SELECT * FROM chats")
    suspend fun all(): List<ChatEntity>

    @Upsert
    suspend fun upsert(chat: ChatEntity)

    @Upsert
    suspend fun upsertAll(chats: List<ChatEntity>)

    @Query("UPDATE chats SET unread = 0 WHERE id = :id")
    suspend fun clearUnread(id: String)

    @Query("DELETE FROM chats")
    suspend fun clear()
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY seq ASC, ts ASC")
    fun observe(chatId: String): Flow<List<MessageEntity>>

    @Query("SELECT MAX(seq) FROM messages WHERE chatId = :chatId")
    suspend fun maxSeq(chatId: String): Long?

    @Upsert
    suspend fun upsert(message: MessageEntity)

    @Upsert
    suspend fun upsertAll(messages: List<MessageEntity>)

    @Query("SELECT * FROM messages WHERE status = 1 ORDER BY ts ASC")
    suspend fun pending(): List<MessageEntity>

    @Query("UPDATE messages SET seq = :seq, ts = :ts, status = 0 WHERE id = :id")
    suspend fun ack(id: String, seq: Long, ts: Long)

    @Query("UPDATE messages SET status = :status WHERE id = :id")
    suspend fun setStatus(id: String, status: Int)

    @Query("DELETE FROM messages")
    suspend fun clear()
}

@Database(entities = [ChatEntity::class, MessageEntity::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun messageDao(): MessageDao
}
