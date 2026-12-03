package br.com.ademar.kasko.presentation.settings.apikey

import br.com.ademar.kasko.domain.logic.ApiKeyMasker
import br.com.ademar.kasko.domain.repository.CloudLlmDataSource
import br.com.ademar.kasko.domain.repository.CloudRequest
import br.com.ademar.kasko.domain.repository.CloudResult
import br.com.ademar.kasko.domain.repository.ConnectionTestResult
import br.com.ademar.kasko.domain.testing.FakeApiKeyStore
import br.com.ademar.kasko.domain.testing.FakeCloudLlmDataSource
import br.com.ademar.kasko.domain.usecase.ObserveApiKeyStateUseCase
import br.com.ademar.kasko.domain.usecase.RemoveApiKeyUseCase
import br.com.ademar.kasko.domain.usecase.RevealApiKeyUseCase
import br.com.ademar.kasko.domain.usecase.SaveApiKeyUseCase
import br.com.ademar.kasko.domain.usecase.TestApiKeyUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

@OptIn(ExperimentalCoroutinesApi::class)
class ApiKeyViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(store: FakeApiKeyStore, cloud: CloudLlmDataSource = FakeCloudLlmDataSource()) =
        ApiKeyViewModel(
            ObserveApiKeyStateUseCase(store),
            SaveApiKeyUseCase(store),
            TestApiKeyUseCase(store, cloud),
            RemoveApiKeyUseCase(store),
            RevealApiKeyUseCase(store),
        )

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) { block() }

    @Test
    fun `salvar valor valido apara, confirma e mostra a chave mascarada`() = test {
        val store = FakeApiKeyStore()
        val vm = viewModel(store)
        advanceUntilIdle()
        assertNull(vm.state.value.savedMasked)

        vm.onInputChanged("  AIzaSyABCDEFGH1234  ")
        vm.onSaveClicked()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals("AIzaSyABCDEFGH1234", store.storedKey)
        assertEquals(ApiKeyMasker.mask("AIzaSyABCDEFGH1234"), s.savedMasked)
        assertEquals(ApiKeyMessage.SAVED, s.message)
        assertEquals("", s.input)
    }

    @Test
    fun `valor vazio ou falha de armazenamento mantem a chave anterior`() = test {
        val store = FakeApiKeyStore(initialKey = "chave-antiga-1234")
        val vm = viewModel(store)
        advanceUntilIdle()

        vm.onInputChanged("   ")
        vm.onSaveClicked()
        advanceUntilIdle()
        assertEquals(ApiKeyValidationError.EMPTY, vm.state.value.validationError)
        assertEquals("chave-antiga-1234", store.storedKey)

        store.failSaves = true
        vm.onInputChanged("chave-nova-5678")
        vm.onSaveClicked()
        advanceUntilIdle()
        assertEquals(ApiKeyMessage.STORAGE_FAILED, vm.state.value.message)
        assertEquals("chave-antiga-1234", store.storedKey)
        assertEquals(ApiKeyMasker.mask("chave-antiga-1234"), vm.state.value.savedMasked)
    }

    @Test
    fun `campo recusa mais de 256 caracteres`() = test {
        val vm = viewModel(FakeApiKeyStore())
        vm.onInputChanged("a".repeat(256))
        vm.onInputChanged("a".repeat(257))
        assertEquals(256, vm.state.value.input.length)
        assertEquals(ApiKeyValidationError.TOO_LONG, vm.state.value.validationError)
    }

    @Test
    fun `teste de conexao desabilita controles ate o resultado e nao altera a chave`() = test {
        val store = FakeApiKeyStore(initialKey = "chave-salva-1234")
        val cloud = GatedCloud()
        val vm = viewModel(store, cloud)
        advanceUntilIdle()

        vm.onInputChanged("chave-digitada-9999")
        vm.onTestConnectionClicked()
        advanceUntilIdle()
        assertTrue(vm.state.value.testInProgress)
        assertFalse(vm.state.value.controlsEnabled)

        vm.onSaveClicked()
        vm.onRemoveClicked()
        advanceUntilIdle()
        assertEquals(0, store.saveCallCount)
        assertFalse(vm.state.value.showRemoveConfirmation)

        cloud.result.complete(ConnectionTestResult.INVALID_KEY)
        advanceUntilIdle()
        assertFalse(vm.state.value.testInProgress)
        assertEquals(ConnectionTestResult.INVALID_KEY, vm.state.value.testResult)
        assertEquals(listOf("chave-digitada-9999"), cloud.testedKeys)
        assertEquals("chave-salva-1234", store.storedKey)
    }

    @Test
    fun `remover so apaga depois de confirmar`() = test {
        val store = FakeApiKeyStore(initialKey = "chave-salva-1234")
        val vm = viewModel(store)
        advanceUntilIdle()

        vm.onRemoveClicked()
        assertTrue(vm.state.value.showRemoveConfirmation)
        vm.onRemoveCancelled()
        advanceUntilIdle()
        assertEquals("chave-salva-1234", store.storedKey)

        vm.onRemoveClicked()
        vm.onRemoveConfirmed()
        advanceUntilIdle()
        assertNull(store.storedKey)
        assertNull(vm.state.value.savedMasked)
    }

    @Test
    fun `revelar mostra a chave so enquanto pressionado`() = test {
        val vm = viewModel(FakeApiKeyStore(initialKey = "chave-salva-1234"))
        advanceUntilIdle()

        vm.onRevealPressed()
        advanceUntilIdle()
        assertEquals("chave-salva-1234", vm.state.value.displayedKey)

        vm.onRevealReleased()
        assertFalse(vm.state.value.revealing)
        assertEquals(ApiKeyMasker.mask("chave-salva-1234"), vm.state.value.displayedKey)
    }

    @Test
    fun `link do AI Studio pede abertura e mostra erro se nenhum app abrir`() = test {
        val vm = viewModel(FakeApiKeyStore())
        vm.onCreateKeyLinkClicked()
        assertEquals("https://aistudio.google.com/app/apikey", vm.state.value.pendingLinkUrl)
        vm.onLinkOpenFailed()
        assertNull(vm.state.value.pendingLinkUrl)
        assertEquals(ApiKeyMessage.LINK_OPEN_FAILED, vm.state.value.message)
    }

    /** Nuvem cujo teste de conexão só termina quando o teste libera [result]. */
    private class GatedCloud : CloudLlmDataSource {
        val result = CompletableDeferred<ConnectionTestResult>()
        val testedKeys = mutableListOf<String>()
        override suspend fun generate(request: CloudRequest): CloudResult = error("não usado")
        override suspend fun testConnection(apiKey: String): ConnectionTestResult {
            testedKeys += apiKey
            return result.await()
        }
    }
}
