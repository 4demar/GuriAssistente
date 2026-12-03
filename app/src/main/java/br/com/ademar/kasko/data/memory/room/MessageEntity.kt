package br.com.ademar.kasko.data.memory.room

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Mensagem persistida da Conversation_Memory (Requisito 10.1).
 *
 * `role` e `mode` guardam o nome das enums do domínio (`Role`, `AssistantMode`) como texto;
 * valores desconhecidos são descartados na leitura pelo `RoomConversationMemory`.
 */
@Entity(
    tableName = "messages",
    indices = [Index(value = ["timestamp_millis"])],
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String,
    val text: String,
    @ColumnInfo(name = "timestamp_millis") val timestampMillis: Long,
    val mode: String,
)
