package br.com.ademar.kasko.presentation.settings.model

import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import br.com.ademar.kasko.data.model.manager.StorageInfo
import br.com.ademar.kasko.domain.logic.ModelImportValidator
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.AssistantReply
import br.com.ademar.kasko.domain.model.ImportPrecheck
import br.com.ademar.kasko.domain.model.LocalModelInfo
import br.com.ademar.kasko.domain.repository.HybridAssistantRepository
import br.com.ademar.kasko.domain.repository.ImportProgress
import br.com.ademar.kasko.domain.repository.ModelManager
import br.com.ademar.kasko.domain.repository.SelectedFile
import br.com.ademar.kasko.domain.testing.FakeClock
import br.com.ademar.kasko.domain.testing.FakeLocalLlmDataSource
import br.com.ademar.kasko.domain.testing.FakeSettingsRepository
import br.com.ademar.kasko.domain.usecase.DeleteModelUseCase
import br.com.ademar.kasko.domain.usecase.ImportModelUseCase
import br.com.ademar.kasko.domain.usecase.ObserveModelsUseCase
import br.com.ademar.kasko.domain.usecase.ObserveSettingsUseCase
import br.com.ademar.kasko.domain.usecase.SetActiveModelUseCase
import br.com.ademar.kasko.domain.usecase.SetForcedOfflineUseCase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class ModelManagementViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val manager = FakeModelManager()
    private val settings = FakeSettingsRepository()
    private val local = FakeLocalLlmDataSource()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = ModelManagementViewModel(
        ObserveModelsUseCase(manager),
        ObserveSettingsUseCase(settings),
        ImportModelUseCase(manager),
        SetActiveModelUseCase(manager),
        DeleteModelUseCase(manager),
        SetForcedOfflineUseCase(settings, NoOpHybridRepository(), local),
        FixedStorage(freeBytes = 10L shl 30),
        FakeClock(),
        TestDispatchers(dispatcher),
    )

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) { block() }

    @Test
    fun `lista vazia mostra 0 MB e lista com modelos formata tamanho, data e total`() = test {
        val vm = viewModel()
        advanceUntilIdle()
        assertTrue(vm.state.value.isEmpty)
        assertEquals("0 MB", vm.state.value.totalSizeLabel)
        assertTrue(vm.state.value.importEnabled)

        manager.models.value = listOf(
            model("a", sizeBytes = 500L shl 20, active = true),
            model("b", sizeBytes = 1L shl 30),
        )
        advanceUntilIdle()
        val s = vm.state.value
        assertEquals(listOf("500 MB", "1,00 GB"), s.models.map { it.sizeLabel })
        assertEquals("15/01/2025", s.models[0].importedAtLabel)
        assertEquals(listOf(true, false), s.models.map { it.isActive })
        assertEquals("1,49 GB", s.totalSizeLabel)
    }

    @Test
    fun `arquivo acima de 1,2 GB so importa depois de confirmar o alerta`() = test {
        val vm = viewModel()
        manager.precheckResult = ImportPrecheck.RequiresSizeConfirmation
        val file = SelectedFile("content://x", "grande.task", ModelImportValidator.WARN_BYTES + 1)

        vm.onFileSelected(file)
        advanceUntilIdle()
        assertTrue(vm.state.value.import is ImportState.AwaitingSizeConfirmation)
        assertFalse(vm.state.value.importEnabled)
        vm.onSizeWarningDismissed()
        assertEquals(ImportState.Idle, vm.state.value.import)
        assertEquals(0, manager.importCalls)

        vm.onFileSelected(file)
        advanceUntilIdle()
        vm.onSizeWarningConfirmed()
        advanceUntilIdle()
        assertEquals(1, manager.importCalls)
    }

    @Test
    fun `importacao em andamento bloqueia outra e cancelar interrompe a copia`() = test {
        val vm = viewModel()
        val file = SelectedFile("content://x", "modelo.bin", 100L shl 20)

        vm.onFileSelected(file)
        advanceUntilIdle()
        manager.progress.send(ImportProgress.Copying(42))
        advanceUntilIdle()
        assertEquals(ImportState.Copying(42), vm.state.value.import)
        assertFalse(vm.state.value.importEnabled)

        vm.onFileSelected(file)
        advanceUntilIdle()
        assertEquals(1, manager.importCalls)

        vm.onCancelImportClicked()
        advanceUntilIdle()
        assertEquals(ImportState.Idle, vm.state.value.import)
        assertEquals(ModelMessage.IMPORT_CANCELLED, vm.state.value.message?.type)
        assertTrue(manager.importCollectionCancelled)
    }

    @Test
    fun `importacao concluida volta a habilitar e avisa`() = test {
        val vm = viewModel()
        vm.onFileSelected(SelectedFile("content://x", "modelo.task", 100L shl 20))
        advanceUntilIdle()
        manager.progress.send(ImportProgress.Validating)
        advanceUntilIdle()
        assertEquals(ImportState.Validating, vm.state.value.import)
        manager.progress.send(ImportProgress.Done(model("novo", 100L shl 20)))
        advanceUntilIdle()
        assertTrue(vm.state.value.importEnabled)
        assertEquals(ModelMessage.IMPORT_DONE, vm.state.value.message?.type)
        vm.onMessageShown()
        assertNull(vm.state.value.message)
    }

    @Test
    fun `espaco insuficiente informa o espaco necessario sem importar`() = test {
        val vm = viewModel()
        manager.precheckResult = ImportPrecheck.InsufficientSpace(requiredBytes = 700L shl 20)
        vm.onFileSelected(SelectedFile("content://x", "modelo.task", 500L shl 20))
        advanceUntilIdle()
        assertEquals(ModelManagementMessage(ModelMessage.INSUFFICIENT_SPACE, "700 MB"), vm.state.value.message)
        assertEquals(ImportState.Idle, vm.state.value.import)
        assertEquals(0, manager.importCalls)
    }

    @Test
    fun `excluir so apaga depois de confirmar e ativar delega ao gerenciador`() = test {
        manager.models.value = listOf(model("a", 1L shl 20, active = true), model("b", 1L shl 20))
        val vm = viewModel()
        advanceUntilIdle()

        vm.onDeleteClicked("a")
        assertEquals("a", vm.state.value.pendingDelete)
        vm.onDeleteCancelled()
        advanceUntilIdle()
        assertEquals(emptyList<String>(), manager.deleted)

        vm.onDeleteClicked("a")
        vm.onDeleteConfirmed()
        advanceUntilIdle()
        assertEquals(listOf("a"), manager.deleted)
        assertEquals(ModelMessage.DELETED, vm.state.value.message?.type)

        vm.onActivateClicked("b")
        advanceUntilIdle()
        assertEquals(listOf("b"), manager.activated)
    }

    @Test
    fun `forced offline reflete a preferencia e avisa quando nao ha modelo ativo`() = test {
        local.available = false
        val vm = viewModel()
        advanceUntilIdle()
        assertFalse(vm.state.value.forcedOffline)

        vm.onForcedOfflineToggled(true)
        assertTrue(vm.state.value.forcedOffline)
        advanceUntilIdle()
        assertTrue(settings.current.forcedOffline)
        assertEquals(ModelMessage.FORCED_OFFLINE_NO_MODEL, vm.state.value.message?.type)
    }

    private fun model(id: String, sizeBytes: Long, active: Boolean = false) = LocalModelInfo(
        id = id,
        fileName = "$id.task",
        sizeBytes = sizeBytes,
        importedAtMillis = FakeClock.DEFAULT_EPOCH_MILLIS,
        path = "/models/$id.task",
        isActive = active,
    )

    /** Gerenciador em memória; o progresso da importação é enviado pelo teste via [progress]. */
    private class FakeModelManager : ModelManager {
        override val models = MutableStateFlow<List<LocalModelInfo>>(emptyList())
        override val activeModel: Flow<LocalModelInfo?> = emptyFlow()
        var precheckResult: ImportPrecheck = ImportPrecheck.Accept
        val progress = Channel<ImportProgress>(Channel.UNLIMITED)
        var importCalls = 0
        var importCollectionCancelled = false
        val activated = mutableListOf<String>()
        val deleted = mutableListOf<String>()

        override suspend fun precheck(file: SelectedFile, freeBytes: Long) = precheckResult

        override fun import(source: SelectedFile): Flow<ImportProgress> = flow {
            importCalls++
            try {
                for (p in progress) {
                    emit(p)
                    if (p is ImportProgress.Done || p is ImportProgress.Failed) return@flow
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                importCollectionCancelled = true
                throw e
            }
        }

        override suspend fun setActive(id: String) {
            activated += id
        }

        override suspend fun delete(id: String) {
            deleted += id
            models.value = models.value.filterNot { it.id == id }
        }

        override fun activeModelPath(): String? = null
    }

    private class FixedStorage(private val freeBytes: Long) : StorageInfo {
        override val modelsDir: File = File("models")
        override fun freeBytes(): Long = freeBytes
    }

    private class TestDispatchers(d: CoroutineDispatcher) : DispatcherProvider {
        override val io = d
        override val default = d
        override val main = d
        override val localInference = d
    }

    private class NoOpHybridRepository : HybridAssistantRepository {
        override val assistantMode: Flow<AssistantMode> = emptyFlow()
        override val localModelLoading: Flow<Boolean> = emptyFlow()
        override suspend fun send(userText: String): AssistantReply = error("não usado")
        override suspend fun onForcedOfflineChanged(enabled: Boolean) = Unit
    }
}
