package br.com.ademar.kasko.data.model.manager

import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import br.com.ademar.kasko.data.local.mediapipe.LlmEngine
import br.com.ademar.kasko.data.local.mediapipe.LlmEngineFactory
import br.com.ademar.kasko.domain.logic.ModelImportValidator
import br.com.ademar.kasko.domain.model.ImportPrecheck
import br.com.ademar.kasko.domain.model.SettingsSnapshot
import br.com.ademar.kasko.domain.repository.ImportFailureReason
import br.com.ademar.kasko.domain.repository.ImportProgress
import br.com.ademar.kasko.domain.repository.SelectedFile
import br.com.ademar.kasko.domain.testing.FakeClock
import br.com.ademar.kasko.domain.testing.FakeLocalLlmDataSource
import br.com.ademar.kasko.domain.testing.FakeSettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ModelManagerImplTest {

    @TempDir
    lateinit var tempDir: File

    private class FakeDao : LocalModelDao {
        val rows = MutableStateFlow<List<LocalModelEntity>>(emptyList())
        override fun observeAll(): Flow<List<LocalModelEntity>> = rows.map { sorted(it) }
        override suspend fun getAll(): List<LocalModelEntity> = sorted(rows.value)
        override suspend fun getById(id: String): LocalModelEntity? = rows.value.firstOrNull { it.id == id }
        override suspend fun upsert(entity: LocalModelEntity) = rows.update { list -> list.filterNot { it.id == entity.id } + entity }
        override suspend fun deleteById(id: String): Int {
            val before = rows.value.size
            rows.update { list -> list.filterNot { it.id == id } }
            return before - rows.value.size
        }
        private fun sorted(list: List<LocalModelEntity>) = list.sortedWith(compareBy({ it.importedAtMillis }, { it.id }))
    }

    private class FakeFileSource : ModelFileSource {
        val contents = mutableMapOf<String, ByteArray>()
        val sizes = mutableMapOf<String, Long?>()
        var failOnRead: Int? = null
        var onRead: (Int) -> Unit = {}

        override fun openInputStream(uri: String): InputStream {
            val delegate = ByteArrayInputStream(contents[uri] ?: throw IOException("missing $uri"))
            return object : InputStream() {
                var reads = 0
                override fun read(): Int = delegate.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    reads++
                    onRead(reads)
                    if (failOnRead == reads) throw IOException("read failed")
                    return delegate.read(b, off, len)
                }
            }
        }

        override fun querySize(uri: String): Long? = sizes[uri]
    }

    private inner class FakeStorage : StorageInfo {
        override val modelsDir: File get() = File(tempDir, "models")
        override fun freeBytes(): Long = Long.MAX_VALUE
    }

    private class FakeEngine : LlmEngine {
        val closed = CountDownLatch(1)
        override fun sizeInTokens(text: String) = text.length
        override suspend fun generate(prompt: String) = "ok"
        override fun close() = closed.countDown()
    }

    private class FakeFactory : LlmEngineFactory {
        val created = mutableListOf<FakeEngine>()
        val paths = mutableListOf<String>()
        var failure: Throwable? = null
        var gate: CountDownLatch? = null
        override fun create(modelPath: String, maxTokens: Int): LlmEngine {
            paths += modelPath
            gate?.await(10, TimeUnit.SECONDS)
            failure?.let { throw it }
            return FakeEngine().also { synchronized(created) { created += it } }
        }
    }

    private class TestDispatchers(main: CoroutineDispatcher, engine: CoroutineDispatcher = main) : DispatcherProvider {
        override val io = main
        override val default = main
        override val main = main
        override val localInference = engine
    }

    private val dao = FakeDao()
    private val settings = FakeSettingsRepository()
    private val fileSource = FakeFileSource()
    private val factory = FakeFactory()
    private val localLlm = FakeLocalLlmDataSource()
    private val clock = FakeClock()

    private fun TestScope.manager(engine: CoroutineDispatcher? = null): ModelManagerImpl {
        val main = StandardTestDispatcher(testScheduler)
        return ModelManagerImpl(
            dao = dao,
            settingsRepository = settings,
            fileSource = fileSource,
            storage = FakeStorage(),
            engineFactory = factory,
            localLlm = { localLlm },
            clock = clock,
            dispatchers = TestDispatchers(main, engine ?: main),
        )
    }

    private fun file(name: String = "gemma.task", bytes: Int = 3 * MIB, declaredSize: Long = bytes.toLong()): SelectedFile {
        val uri = "content://picker/$name"
        fileSource.contents[uri] = ByteArray(bytes) { (it % 251).toByte() }
        return SelectedFile(uri, name, declaredSize)
    }

    private fun modelFiles(): List<String> = File(tempDir, "models").list()?.sorted().orEmpty()

    private fun entity(id: String, importedAt: Long = 1L): LocalModelEntity {
        val path = File(tempDir, "models/$id.task").apply { parentFile.mkdirs(); writeText("model") }.path
        return LocalModelEntity(id, "$id.task", 5, importedAt, path)
    }

    @Test
    fun `successful import copies, validates, closes the engine and adds the model`() = runTest {
        val manager = manager()
        val source = file()

        val events = manager.import(source).toList()

        assertEquals(
            listOf(0, 33, 66, 100).map { ImportProgress.Copying(it) } + ImportProgress.Validating,
            events.dropLast(1),
        )
        val done = events.last() as ImportProgress.Done
        val stored = dao.rows.value.single()
        assertEquals(stored.id, done.model.id)
        assertEquals("gemma.task", stored.fileName)
        assertEquals(3L * MIB, stored.sizeBytes)
        assertEquals(clock.nowMillis(), stored.importedAtMillis)
        assertEquals(listOf("${stored.id}.task"), modelFiles())
        assertTrue(File(stored.path).readBytes().contentEquals(fileSource.contents.getValue(source.uri)))
        assertEquals(listOf(stored.path), factory.paths)
        assertEquals(0L, factory.created.single().closed.count)
        assertFalse(done.model.isActive)
        assertNull(settings.current.activeModelId)
        assertEquals(listOf(stored.id), manager.models.first().map { it.id })
    }

    @Test
    fun `progress is emitted every second even without a new percentage point`() = runTest {
        val manager = manager()
        val source = file(bytes = 3 * MIB, declaredSize = -1) // tamanho desconhecido: fica em 0%
        fileSource.onRead = { clock.advanceBy(1_000) }

        val copying = manager.import(source).toList().filterIsInstance<ImportProgress.Copying>()

        assertEquals(listOf(0, 0, 0, 0, 100), copying.map { it.percent })
    }

    @Test
    fun `cancelling the collector during the copy deletes the partial file`() = runTest {
        val manager = manager()
        val source = file()
        val events = mutableListOf<ImportProgress>()
        lateinit var job: Job
        fileSource.onRead = { reads -> if (reads == 2) job.cancel() }

        job = launch { manager.import(source).toList(events) }
        advanceUntilIdle()

        assertTrue(job.isCancelled)
        assertTrue(events.none { it is ImportProgress.Done || it is ImportProgress.Validating })
        assertEquals(emptyList<String>(), modelFiles())
        assertTrue(factory.paths.isEmpty())
        assertTrue(dao.rows.value.isEmpty())
    }

    @Test
    fun `copy failure reports COPY_FAILED and leaves no file`() = runTest {
        settings.set(SettingsSnapshot(activeModelId = "old"))
        val manager = manager()
        fileSource.failOnRead = 2

        val events = manager.import(file()).toList()

        assertEquals(ImportProgress.Failed(ImportFailureReason.COPY_FAILED), events.last())
        assertEquals(emptyList<String>(), modelFiles())
        assertTrue(dao.rows.value.isEmpty())
        assertEquals("old", settings.current.activeModelId)
    }

    @Test
    fun `failed validation deletes the file and classifies the reason`() = runTest {
        val manager = manager()

        factory.failure = IllegalArgumentException("unsupported model architecture")
        assertEquals(ImportProgress.Failed(ImportFailureReason.INCOMPATIBLE), manager.import(file("a.bin")).toList().last())

        factory.failure = IOException("truncated")
        assertEquals(ImportProgress.Failed(ImportFailureReason.CORRUPTED), manager.import(file("b.task")).toList().last())

        assertEquals(emptyList<String>(), modelFiles())
        assertTrue(dao.rows.value.isEmpty())
        assertTrue(localLlm.unloadCallCount == 0)
    }

    @Test
    fun `validation times out after 120 s and a late engine is closed`() = runTest {
        val engineThread = Executors.newSingleThreadExecutor()
        try {
            val manager = manager(engine = engineThread.asCoroutineDispatcher())
            val gate = CountDownLatch(1)
            factory.gate = gate
            val events = mutableListOf<ImportProgress>()

            val job = launch { manager.import(file()).toList(events) }
            advanceTimeBy(119_999)
            runCurrent()
            assertEquals(ImportProgress.Validating, events.last())

            advanceUntilIdle()
            job.join()
            assertEquals(120_000L, currentTime)
            assertEquals(ImportProgress.Failed(ImportFailureReason.VALIDATION_TIMEOUT), events.last())
            assertEquals(emptyList<String>(), modelFiles())
            assertTrue(dao.rows.value.isEmpty())

            gate.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            var lateEngine: FakeEngine? = null
            while (lateEngine == null && System.nanoTime() < deadline) {
                lateEngine = synchronized(factory.created) { factory.created.firstOrNull() }
                if (lateEngine == null) Thread.sleep(10)
            }
            assertTrue(lateEngine!!.closed.await(5, TimeUnit.SECONDS))
        } finally {
            engineThread.shutdownNow()
        }
    }

    @Test
    fun `setActive persists the id, updates the path and unloads the previous model`() = runTest {
        val a = entity("a", importedAt = 1)
        val b = entity("b", importedAt = 2)
        dao.rows.value = listOf(a, b)
        settings.set(SettingsSnapshot(activeModelId = "a"))
        val manager = manager()
        advanceUntilIdle()
        assertEquals(a.path, manager.activeModelPath())

        manager.setActive("b")

        assertEquals("b", settings.current.activeModelId)
        assertEquals(b.path, manager.activeModelPath())
        assertEquals(1, localLlm.unloadCallCount)
        assertEquals(listOf(false, true), manager.models.first().map { it.isActive })
        assertEquals("b", manager.activeModel.first()?.id)

        manager.setActive("b")
        manager.setActive("missing")
        assertEquals(1, localLlm.unloadCallCount)
        assertEquals("b", settings.current.activeModelId)
    }

    @Test
    fun `deleting the active model unloads it and leaves no active model`() = runTest {
        val a = entity("a", importedAt = 1)
        val b = entity("b", importedAt = 2)
        dao.rows.value = listOf(a, b)
        settings.set(SettingsSnapshot(activeModelId = "a"))
        val manager = manager()

        manager.delete("a")

        assertEquals(1, localLlm.unloadCallCount)
        assertNull(settings.current.activeModelId)
        assertNull(manager.activeModelPath())
        assertFalse(File(a.path).exists())
        assertEquals(listOf("b"), dao.rows.value.map { it.id })
        assertNull(manager.activeModel.first())

        manager.delete("b")
        assertEquals(1, localLlm.unloadCallCount)
        assertFalse(File(b.path).exists())
        assertTrue(dao.rows.value.isEmpty())
    }

    @Test
    fun `deleting a non-active model keeps the active one and does not unload`() = runTest {
        val a = entity("a", importedAt = 1)
        val b = entity("b", importedAt = 2)
        dao.rows.value = listOf(a, b)
        settings.set(SettingsSnapshot(activeModelId = "a"))
        val manager = manager()

        manager.delete("b")

        assertEquals(0, localLlm.unloadCallCount)
        assertEquals("a", settings.current.activeModelId)
        assertEquals(a.path, manager.activeModelPath())
        assertFalse(File(b.path).exists())
        assertTrue(File(a.path).exists())
        assertEquals(listOf("a"), manager.models.first().map { it.id })
        assertEquals("a", manager.activeModel.first()?.id)
    }

    @Test
    fun `failed imports leave the model list and the active model unchanged`() = runTest {
        val a = entity("a", importedAt = 1)
        dao.rows.value = listOf(a)
        settings.set(SettingsSnapshot(activeModelId = "a"))
        val manager = manager()
        advanceUntilIdle()
        val before = manager.models.first()

        factory.failure = IllegalArgumentException("unsupported model architecture")
        assertEquals(ImportProgress.Failed(ImportFailureReason.INCOMPATIBLE), manager.import(file("x.task")).toList().last())
        factory.failure = null
        fileSource.failOnRead = 1
        assertEquals(ImportProgress.Failed(ImportFailureReason.COPY_FAILED), manager.import(file("y.bin")).toList().last())

        assertEquals(before, manager.models.first())
        assertEquals("a", settings.current.activeModelId)
        assertEquals(a.path, manager.activeModelPath())
        assertEquals(listOf("a.task"), modelFiles())
        assertEquals(0, localLlm.unloadCallCount)
    }

    @Test
    fun `cancelling during validation deletes the final file and closes the late engine`() = runTest {
        val engineThread = Executors.newSingleThreadExecutor()
        try {
            val manager = manager(engine = engineThread.asCoroutineDispatcher())
            val gate = CountDownLatch(1)
            factory.gate = gate
            val events = mutableListOf<ImportProgress>()

            val job = launch { manager.import(file()).toList(events) }
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(ImportProgress.Validating, events.last())
            assertEquals(1, modelFiles().size)

            job.cancel()
            job.join()
            advanceUntilIdle()

            assertTrue(job.isCancelled)
            assertTrue(events.none { it is ImportProgress.Done || it is ImportProgress.Failed })
            assertEquals(emptyList<String>(), modelFiles())
            assertTrue(dao.rows.value.isEmpty())

            gate.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            var lateEngine: FakeEngine? = null
            while (lateEngine == null && System.nanoTime() < deadline) {
                lateEngine = synchronized(factory.created) { factory.created.firstOrNull() }
                if (lateEngine == null) Thread.sleep(10)
            }
            assertTrue(lateEngine!!.closed.await(5, TimeUnit.SECONDS))
        } finally {
            engineThread.shutdownNow()
        }
    }

    @Test
    fun `precheck resolves unknown sizes and assumes the worst case when still unknown`() = runTest {
        val manager = manager()
        val plenty = Long.MAX_VALUE

        assertEquals(ImportPrecheck.Accept, manager.precheck(SelectedFile("u1", "m.task", 10), plenty))
        assertEquals(ImportPrecheck.InvalidExtension, manager.precheck(SelectedFile("u1", "m.gguf", 10), plenty))

        fileSource.sizes["u2"] = ModelImportValidator.MAX_BYTES + 1
        assertEquals(ImportPrecheck.TooLarge, manager.precheck(SelectedFile("u2", "m.bin", -1), plenty))

        assertEquals(ImportPrecheck.RequiresSizeConfirmation, manager.precheck(SelectedFile("u3", "m.bin", -1), plenty))
        assertEquals(
            ImportPrecheck.InsufficientSpace(ModelImportValidator.MAX_BYTES + ModelImportValidator.FREE_SPACE_MARGIN),
            manager.precheck(SelectedFile("u3", "m.bin", -1), freeBytes = 1_000),
        )
        assertEquals(emptyList<String>(), modelFiles())
    }

    private companion object {
        const val MIB = 1024 * 1024
    }
}
