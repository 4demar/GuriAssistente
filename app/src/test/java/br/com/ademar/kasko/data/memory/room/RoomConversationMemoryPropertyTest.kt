package br.com.ademar.kasko.data.memory.room

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import br.com.ademar.kasko.core.log.LogSink
import br.com.ademar.kasko.core.log.SafeLogger
import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.repository.ConversationMemory
import br.com.ademar.kasko.domain.testing.arb.arbChatHistory
import br.com.ademar.kasko.domain.testing.arb.arbChatMessage
import br.com.ademar.kasko.domain.testing.arb.arbChatText
import br.com.ademar.kasko.domain.testing.arb.arbUnicodeText
import io.kotest.property.Arb
import io.kotest.property.arbitrary.choice
import io.kotest.property.checkAll
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Propriedades da [RoomConversationMemory] sobre um Room em memória. Um único banco é usado
 * por teste e limpo entre iterações, para manter o custo por iteração baixo.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomConversationMemoryPropertyTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db: KaskoDatabase =
        Room.inMemoryDatabaseBuilder(context, KaskoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    private val logger = SafeLogger(isDebugBuild = false, sink = LogSink { _, _, _, _ -> })

    private val dispatchers = object : DispatcherProvider {
        override val io: CoroutineDispatcher = Dispatchers.IO
        override val default: CoroutineDispatcher = Dispatchers.Default
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
        override val localInference: CoroutineDispatcher = Dispatchers.Default
    }

    @After
    fun tearDown() = db.close()

    private fun memory() = RoomConversationMemory(db.messageDao(), dispatchers, logger)

    private fun List<ChatMessage>.withoutIds() = map { it.copy(id = 0) }

    // Feature: kasko-hybrid-assistant, Property 11: Memória mantém as min(N, 10) mais recentes em ordem
    /** **Validates: Requirements 10.3, 10.4** */
    @Test
    fun property11_memoryKeepsMostRecentMinNTenInChronologicalOrder(): Unit = runBlocking<Unit> {
        checkAll(100, arbChatHistory(size = 0..25)) { history ->
            db.messageDao().clear()
            val mem = memory()
            history.forEach { mem.append(it) }

            val expected = history.takeLast(minOf(history.size, ConversationMemory.CAPACITY))
            assertEquals(expected, mem.snapshot().withoutIds())
            assertEquals(expected, mem.messages.first().withoutIds())
            assertEquals(
                expected,
                db.messageDao().observeAll().first().map { requireNotNull(it.toDomainOrNull()).copy(id = 0) },
            )
            assertEquals(expected, memory().restore().withoutIds())
        }
    }

    // Feature: kasko-hybrid-assistant, Property 12: Ida e volta da persistência de mensagens
    /** **Validates: Requirements 10.1, 10.10** */
    @Test
    fun property12_persistedMessagesRoundTripInNewInstance(): Unit = runBlocking<Unit> {
        val message = arbChatMessage(text = Arb.choice(arbUnicodeText(), arbChatText()))
        checkAll(100, arbChatHistory(size = 1..10, message = message)) { history ->
            db.messageDao().clear()
            val writer = memory()
            history.forEach { writer.append(it) }

            // Nova instância (como numa nova sessão) lê do banco.
            val restored = memory().restore()

            assertEquals(history, restored.withoutIds())
        }
    }

    // Feature: kasko-hybrid-assistant, Property 12: Ida e volta da persistência de mensagens
    /** **Validates: Requirements 10.1, 10.10** */
    @Test
    fun property12_singleMessageWithArbitraryTimestampRoundTrips(): Unit = runBlocking<Unit> {
        val message = arbChatMessage(text = Arb.choice(arbUnicodeText(), arbChatText()))
        checkAll(100, message) { msg ->
            db.messageDao().clear()
            memory().append(msg)

            assertEquals(listOf(msg), memory().restore().withoutIds())
        }
    }
}
