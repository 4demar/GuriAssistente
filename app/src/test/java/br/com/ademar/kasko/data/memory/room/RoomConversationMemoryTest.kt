package br.com.ademar.kasko.data.memory.room

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import br.com.ademar.kasko.core.log.LogSink
import br.com.ademar.kasko.core.log.SafeLogger
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.model.Role
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Validates: Requirements 10.1, 10.3, 10.4, 10.6, 10.7, 10.8, 10.9 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomConversationMemoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db: KaskoDatabase =
        Room.inMemoryDatabaseBuilder(context, KaskoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    private val logLines = mutableListOf<String>()
    private val logger = SafeLogger(isDebugBuild = false, sink = LogSink { _, _, m, _ -> logLines += m })

    private val dispatchers = object : DispatcherProvider {
        override val io: CoroutineDispatcher = Dispatchers.IO
        override val default: CoroutineDispatcher = Dispatchers.Default
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
        override val localInference: CoroutineDispatcher = Dispatchers.Default
    }

    @After
    fun tearDown() = db.close()

    private fun memory(dao: MessageDao = db.messageDao()) = RoomConversationMemory(dao, dispatchers, logger)

    private fun msg(i: Int) = ChatMessage(
        role = if (i % 2 == 0) Role.USER else Role.ASSISTANT,
        text = "texto secreto $i",
        timestampMillis = 1_000L + i,
        mode = if (i % 3 == 0) AssistantMode.OFFLINE_EDGE else AssistantMode.ONLINE_CLOUD,
    )

    private fun List<ChatMessage>.withoutIds() = map { it.copy(id = 0) }

    @Test
    fun append_moreThanCapacity_keepsLastTenInOrder_andRestoresThemInNewInstance() = runBlocking {
        val mem = memory()
        val all = (1..13).map(::msg)
        all.forEach { mem.append(it) }

        val expected = all.takeLast(10)
        assertEquals(expected, mem.snapshot().withoutIds())
        assertEquals(expected, mem.messages.first().withoutIds())
        assertEquals(10, db.messageDao().observeAll().first().size)

        // Nova sessão: restaura o que foi gravado (10.6), com ida e volta dos campos.
        assertEquals(expected, memory().restore().withoutIds())
    }

    @Test
    fun restore_dropsRowsWithUnknownRoleOrMode() = runBlocking {
        val dao = db.messageDao()
        dao.insert(MessageEntity(role = "USER", text = "ok", timestampMillis = 1, mode = "ONLINE_CLOUD"))
        dao.insert(MessageEntity(role = "SYSTEM", text = "x", timestampMillis = 2, mode = "ONLINE_CLOUD"))
        dao.insert(MessageEntity(role = "ASSISTANT", text = "y", timestampMillis = 3, mode = "HYBRID"))
        dao.insert(MessageEntity(role = "ASSISTANT", text = "ok2", timestampMillis = 4, mode = "OFFLINE_EDGE"))

        val restored = memory().restore()

        assertEquals(listOf("ok", "ok2"), restored.map { it.text })
        assertEquals(listOf(Role.USER, Role.ASSISTANT), restored.map { it.role })
    }

    @Test
    fun clear_removesFromMemoryAndDatabase() = runBlocking {
        val mem = memory()
        (1..3).forEach { mem.append(msg(it)) }

        mem.clear()

        assertTrue(mem.snapshot().isEmpty())
        assertTrue(mem.messages.first().isEmpty())
        assertTrue(memory().restore().isEmpty())
    }

    @Test
    fun append_whenWriteFails_keepsMessageInMirrorAndLogsWithoutText() = runBlocking {
        val mem = memory(FailingDao())
        val all = (1..12).map(::msg)
        all.forEach { mem.append(it) }

        assertEquals(all.takeLast(10), mem.snapshot())
        assertTrue(logLines.isNotEmpty())
        assertFalse(logLines.any { it.contains("secreto") })
    }

    @Test
    fun restore_whenReadFails_startsEmpty() = runBlocking {
        val mem = memory(FailingDao())
        assertTrue(mem.restore().isEmpty())
        mem.append(msg(1))
        assertEquals(listOf(msg(1)), mem.snapshot())
    }

    /** DAO cuja leitura e gravação sempre falham, como um banco inacessível. */
    private class FailingDao : MessageDao {
        override fun observeAll(): Flow<List<MessageEntity>> = flow { throw IllegalStateException("leitura falhou") }
        override suspend fun insert(entity: MessageEntity): Long = throw IllegalStateException("disk full")
        override suspend fun trimTo(keep: Int) = throw IllegalStateException("disk full")
        override suspend fun insertAndTrim(entity: MessageEntity, keep: Int): Long =
            throw IllegalStateException("disk full")
        override suspend fun clear() = throw IllegalStateException("disk full")
    }
}
