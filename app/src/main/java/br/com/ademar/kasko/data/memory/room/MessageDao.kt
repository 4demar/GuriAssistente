package br.com.ademar.kasko.data.memory.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {

    /** Todas as mensagens em ordem cronológica (empate pelo `id`). */
    @Query("SELECT * FROM messages ORDER BY timestamp_millis ASC, id ASC")
    fun observeAll(): Flow<List<MessageEntity>>

    @Insert
    suspend fun insert(entity: MessageEntity): Long

    /** Mantém apenas as [keep] mensagens mais recentes (Requisito 10.3). */
    @Query(
        "DELETE FROM messages WHERE id NOT IN " +
            "(SELECT id FROM messages ORDER BY timestamp_millis DESC, id DESC LIMIT :keep)",
    )
    suspend fun trimTo(keep: Int)

    /** Insere e poda na mesma transação: nunca fica mais de [keep] mensagens gravadas. */
    @Transaction
    suspend fun insertAndTrim(entity: MessageEntity, keep: Int): Long {
        val id = insert(entity)
        trimTo(keep)
        return id
    }

    @Query("DELETE FROM messages")
    suspend fun clear()
}
