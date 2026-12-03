package br.com.ademar.kasko.data.memory.room

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Validates: Requirements 10.1, 10.3, 10.7 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KaskoDatabaseTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val opened = mutableListOf<KaskoDatabase>()

    @After
    fun tearDown() {
        opened.forEach { it.close() }
        context.deleteDatabase(TEST_DB)
    }

    private fun inMemory(): KaskoDatabase =
        Room.inMemoryDatabaseBuilder(context, KaskoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
            .also(opened::add)

    private fun msg(ts: Long, text: String = "m$ts") =
        MessageEntity(role = "USER", text = text, timestampMillis = ts, mode = "ONLINE_CLOUD")

    @Test
    fun insertAndTrim_keepsOnlyMostRecentInChronologicalOrder() = runBlocking {
        val dao = inMemory().messageDao()
        // Timestamps fora de ordem e com empate: a poda usa timestamp e depois id.
        listOf(5L, 1L, 3L, 3L, 7L, 2L).forEach { dao.insertAndTrim(msg(it), keep = 4) }

        val stored = dao.observeAll().first()
        assertEquals(listOf(3L, 3L, 5L, 7L), stored.map { it.timestampMillis })
        assertTrue(stored.zipWithNext().all { (a, b) -> a.timestampMillis < b.timestampMillis || a.id < b.id })
    }

    @Test
    fun clear_removesAllMessages() = runBlocking {
        val dao = inMemory().messageDao()
        dao.insert(msg(1))
        dao.insert(msg(2))
        dao.clear()
        assertTrue(dao.observeAll().first().isEmpty())
    }

    @Test
    fun open_withIncompatibleSchema_recreatesEmptyDatabase() = runBlocking {
        // Arquivo com versão 1 mas esquema diferente: Room lança IllegalStateException.
        val path = context.getDatabasePath(TEST_DB).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL("CREATE TABLE messages (foo TEXT)")
            db.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
            db.execSQL("INSERT INTO room_master_table VALUES (42, 'hash-invalido')")
            db.version = KaskoDatabase.VERSION
        }

        var cause: Throwable? = null
        val db = KaskoDatabase.open(context, TEST_DB) { cause = it }.also(opened::add)

        assertNotNull(cause)
        val dao = db.messageDao()
        assertTrue(dao.observeAll().first().isEmpty())
        dao.insertAndTrim(msg(1), keep = 20)
        assertEquals(1, dao.observeAll().first().size)
    }

    private companion object {
        const val TEST_DB = "kasko-test.db"
    }
}
