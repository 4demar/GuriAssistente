package br.com.ademar.kasko.data.memory.room

import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import br.com.ademar.kasko.core.log.SafeLogger
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.model.Role
import br.com.ademar.kasko.domain.repository.ConversationMemory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * [ConversationMemory] persistida no Room (Requisito 10).
 *
 * O espelho em memória ([mirror]) é a fonte do contexto da sessão: é carregado do banco em
 * [restore] (10.6) e atualizado a cada [append]/[clear]. Se a gravação falhar, a mensagem
 * continua no espelho durante a sessão (10.8). Leitura ilegível resulta em memória vazia
 * (10.7). Linhas com `role`/`mode` desconhecidos são descartadas.
 *
 * Os logs registram apenas o evento, nunca o texto das mensagens (16.2).
 */
class RoomConversationMemory(
    private val dao: MessageDao,
    private val dispatchers: DispatcherProvider,
    private val logger: SafeLogger,
) : ConversationMemory {

    private val mirror = MutableStateFlow<List<ChatMessage>>(emptyList())
    private val mutex = Mutex()
    private var restored = false

    override val messages: Flow<List<ChatMessage>> = mirror.asStateFlow()

    override suspend fun restore(): List<ChatMessage> = mutex.withLock { restoreLocked() }

    override suspend fun append(message: ChatMessage) {
        mutex.withLock {
            ensureRestoredLocked()
            val stored = try {
                val id = withContext(dispatchers.io) {
                    dao.insertAndTrim(message.toEntity(), ConversationMemory.CAPACITY)
                }
                message.copy(id = id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.w(TAG, "Falha ao gravar mensagem; mantida apenas em memória", e)
                message
            }
            mirror.value = (mirror.value + stored)
                .sortedBy { it.timestampMillis } // ordenação estável: empate mantém a ordem de inserção
                .takeLast(ConversationMemory.CAPACITY)
        }
    }

    override suspend fun snapshot(): List<ChatMessage> = mutex.withLock {
        ensureRestoredLocked()
        mirror.value
    }

    override suspend fun clear() {
        mutex.withLock {
            restored = true
            mirror.value = emptyList()
            try {
                withContext(dispatchers.io) { dao.clear() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.w(TAG, "Falha ao apagar mensagens gravadas", e)
            }
        }
    }

    private suspend fun ensureRestoredLocked() {
        if (!restored) restoreLocked()
    }

    private suspend fun restoreLocked(): List<ChatMessage> {
        val loaded = try {
            val rows = withContext(dispatchers.io) { dao.observeAll().first() }
            val mapped = rows.mapNotNull { it.toDomainOrNull() }
            val dropped = rows.size - mapped.size
            if (dropped > 0) logger.w(TAG, "Descartadas $dropped mensagens com papel ou modo desconhecido")
            mapped.takeLast(ConversationMemory.CAPACITY)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(TAG, "Falha ao ler mensagens gravadas; memória iniciada vazia", e)
            emptyList()
        }
        restored = true
        mirror.value = loaded
        return loaded
    }

    private companion object {
        const val TAG = "ConversationMemory"
    }
}

internal fun ChatMessage.toEntity(): MessageEntity = MessageEntity(
    role = role.name,
    text = text,
    timestampMillis = timestampMillis,
    mode = mode.name,
)

/** `null` quando `role` ou `mode` não correspondem às enums do domínio. */
internal fun MessageEntity.toDomainOrNull(): ChatMessage? {
    val role = Role.entries.firstOrNull { it.name == role } ?: return null
    val mode = AssistantMode.entries.firstOrNull { it.name == mode } ?: return null
    return ChatMessage(id = id, role = role, text = text, timestampMillis = timestampMillis, mode = mode)
}
