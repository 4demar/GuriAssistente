package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.logic.ApiKeyMasker
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.AssistantReply
import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.model.ImportPrecheck
import br.com.ademar.kasko.domain.model.LocalModelInfo
import br.com.ademar.kasko.domain.model.Role
import br.com.ademar.kasko.domain.repository.ApiKeySaveResult
import br.com.ademar.kasko.domain.repository.ConnectionTestResult
import br.com.ademar.kasko.domain.repository.ImportFailureReason
import br.com.ademar.kasko.domain.repository.ImportProgress
import br.com.ademar.kasko.domain.repository.LocalError
import br.com.ademar.kasko.domain.repository.LocalResult
import br.com.ademar.kasko.domain.repository.SelectedFile
import br.com.ademar.kasko.domain.testing.FakeApiKeyStore
import br.com.ademar.kasko.domain.testing.FakeCloudLlmDataSource
import br.com.ademar.kasko.domain.testing.FakeLocalLlmDataSource
import br.com.ademar.kasko.domain.testing.FakeSettingsRepository
import br.com.ademar.kasko.domain.testing.InMemoryConversationMemory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** Um teste unitário (ao menos) por caso de uso (Requisito 17.6). */
class UseCasesTest {

    private fun message(text: String, role: Role = Role.USER) =
        ChatMessage(role = role, text = text, timestampMillis = 1_000L, mode = AssistantMode.ONLINE_CLOUD)

    @Nested
    inner class SendMessage {
        @Test
        fun `apara o texto e chama send exatamente uma vez`() {
            runTest {
                val repo = RecordingHybridAssistantRepository()
                val reply = SendMessageUseCase(repo)("  que horas são?  \n")

                assertEquals(listOf("que horas são?"), repo.sent)
                assertEquals(AssistantReply.Text("eco: que horas são?", AssistantMode.ONLINE_CLOUD), reply)
            }
        }

        @Test
        fun `texto em branco retorna null sem chamar send`() {
            runTest {
                val repo = RecordingHybridAssistantRepository()
                val useCase = SendMessageUseCase(repo)

                assertNull(useCase(""))
                assertNull(useCase("   \t\n "))
                assertTrue(repo.sent.isEmpty())
            }
        }
    }

    @Nested
    inner class ClearConversation {
        @Test
        fun `apaga todas as mensagens da memoria`() {
            runTest {
                val memory = InMemoryConversationMemory(listOf(message("oi"), message("bah", Role.ASSISTANT)))

                ClearConversationUseCase(memory)()

                assertEquals(1, memory.clearCallCount)
                assertTrue(memory.current.isEmpty())
            }
        }
    }

    @Nested
    inner class ObserveConversation {
        @Test
        fun `emite o historico da memoria e suas atualizacoes`() {
            runTest {
                val memory = InMemoryConversationMemory(listOf(message("oi")))
                val useCase = ObserveConversationUseCase(memory)

                assertEquals(listOf("oi"), useCase().first().map { it.text })

                memory.append(message("tudo bem?"))
                assertEquals(listOf("oi", "tudo bem?"), useCase().first().map { it.text })
            }
        }
    }

    @Nested
    inner class ObserveAssistantMode {
        @OptIn(ExperimentalCoroutinesApi::class)
        @Test
        fun `repassa as mudancas de modo do repositorio`() {
            runTest {
                val repo = RecordingHybridAssistantRepository(AssistantMode.ONLINE_CLOUD)
                val emitted = mutableListOf<AssistantMode>()
                val job = launch { ObserveAssistantModeUseCase(repo)().take(2).toList(emitted) }
                runCurrent()

                repo.mode.value = AssistantMode.OFFLINE_EDGE
                job.join()

                assertEquals(listOf(AssistantMode.ONLINE_CLOUD, AssistantMode.OFFLINE_EDGE), emitted)
            }
        }
    }

    @Nested
    inner class SaveApiKey {
        @Test
        fun `salva a chave aparada e devolve o resultado do store`() {
            runTest {
                val store = FakeApiKeyStore()

                val result = SaveApiKeyUseCase(store)("  AIzaChaveDeTeste123  ")

                assertEquals(ApiKeySaveResult.Saved(ApiKeyMasker.mask("AIzaChaveDeTeste123")), result)
                assertEquals("AIzaChaveDeTeste123", store.storedKey)
            }
        }

        @Test
        fun `valor vazio nao altera a chave anterior`() {
            runTest {
                val store = FakeApiKeyStore(initialKey = "chave-antiga")

                val result = SaveApiKeyUseCase(store)("   ")

                assertEquals(ApiKeySaveResult.Empty, result)
                assertEquals("chave-antiga", store.storedKey)
            }
        }
    }

    @Nested
    inner class TestApiKey {
        @Test
        fun `usa a chave digitada aparada sem ler nem gravar o store`() {
            runTest {
                val store = FakeApiKeyStore(initialKey = "chave-salva")
                val cloud = FakeCloudLlmDataSource(connectionTestResult = ConnectionTestResult.INVALID_KEY)

                val result = TestApiKeyUseCase(store, cloud)("  chave-digitada ")

                assertEquals(TestApiKeyResult.Tested(ConnectionTestResult.INVALID_KEY), result)
                assertEquals(listOf("chave-digitada"), cloud.testedKeys)
                assertEquals(0, store.readCallCount)
                assertEquals(0, store.saveCallCount)
                assertEquals(0, store.removeCallCount)
                assertEquals("chave-salva", store.storedKey)
            }
        }

        @Test
        fun `campo vazio usa a chave salva sem grava-la`() {
            runTest {
                val store = FakeApiKeyStore(initialKey = "chave-salva")
                val cloud = FakeCloudLlmDataSource(connectionTestResult = ConnectionTestResult.SUCCESS)

                val result = TestApiKeyUseCase(store, cloud)("   ")

                assertEquals(TestApiKeyResult.Tested(ConnectionTestResult.SUCCESS), result)
                assertEquals(listOf("chave-salva"), cloud.testedKeys)
                assertEquals(0, store.saveCallCount)
                assertEquals(0, store.removeCallCount)
                assertEquals("chave-salva", store.storedKey)
            }
        }

        @Test
        fun `campo vazio sem chave salva devolve NoKey sem pedido`() {
            runTest {
                val store = FakeApiKeyStore()
                val cloud = FakeCloudLlmDataSource()

                assertEquals(TestApiKeyResult.NoKey, TestApiKeyUseCase(store, cloud)(""))
                assertTrue(cloud.testedKeys.isEmpty())
                assertEquals(0, store.saveCallCount)
            }
        }

        @Test
        fun `campo vazio com chave corrompida devolve KeyCorrupted sem pedido`() {
            runTest {
                val store = FakeApiKeyStore(initialKey = "chave-salva").apply { corrupt() }
                val cloud = FakeCloudLlmDataSource()

                assertEquals(TestApiKeyResult.KeyCorrupted, TestApiKeyUseCase(store, cloud)(" "))
                assertTrue(cloud.testedKeys.isEmpty())
                assertEquals(0, store.saveCallCount)
            }
        }
    }

    @Nested
    inner class RemoveApiKey {
        @Test
        fun `remove a chave salva`() {
            runTest {
                val store = FakeApiKeyStore(initialKey = "chave-salva")

                RemoveApiKeyUseCase(store)()

                assertEquals(1, store.removeCallCount)
                assertNull(store.storedKey)
            }
        }
    }

    @Nested
    inner class ImportModel {
        private val file = SelectedFile("content://docs/gemma.task", "gemma.task", 1_500_000_000L)

        @Test
        fun `precheck delega ao ModelManager com o espaco livre`() {
            runTest {
                val manager = RecordingModelManager(precheckResult = ImportPrecheck.InsufficientSpace(2_000L))

                val result = ImportModelUseCase(manager).precheck(file, 1_000L)

                assertEquals(ImportPrecheck.InsufficientSpace(2_000L), result)
                assertEquals(listOf(file to 1_000L), manager.prechecks)
                assertTrue(manager.imports.isEmpty())
            }
        }

        @Test
        fun `invoke repassa o progresso da importacao`() {
            runTest {
                val model = LocalModelInfo("id-1", "gemma.task", file.sizeBytes, 0L, "/models/id-1", isActive = false)
                val progress = listOf(ImportProgress.Copying(50), ImportProgress.Validating, ImportProgress.Done(model))
                val manager = RecordingModelManager(importProgress = progress)

                assertEquals(progress, ImportModelUseCase(manager)(file).toList())
                assertEquals(listOf(file), manager.imports)
                assertTrue(manager.prechecks.isEmpty())
            }
        }

        @Test
        fun `invoke repassa falha da importacao`() {
            runTest {
                val failed = listOf(ImportProgress.Copying(10), ImportProgress.Failed(ImportFailureReason.COPY_FAILED))
                val manager = RecordingModelManager(importProgress = failed)

                assertEquals(failed, ImportModelUseCase(manager)(file).toList())
            }
        }
    }

    @Nested
    inner class SetActiveModel {
        @Test
        fun `marca o modelo informado como ativo`() {
            runTest {
                val manager = RecordingModelManager()

                SetActiveModelUseCase(manager)("id-2")

                assertEquals(listOf("id-2"), manager.activated)
                assertTrue(manager.deleted.isEmpty())
            }
        }
    }

    @Nested
    inner class DeleteModel {
        @Test
        fun `exclui o modelo informado`() {
            runTest {
                val manager = RecordingModelManager()

                DeleteModelUseCase(manager)("id-3")

                assertEquals(listOf("id-3"), manager.deleted)
                assertTrue(manager.activated.isEmpty())
            }
        }
    }

    @Nested
    inner class SetForcedOffline {
        @Test
        fun `ligar persiste, avisa o repositorio e carrega o modelo uma vez`() {
            runTest {
                val settings = FakeSettingsRepository()
                val repo = RecordingHybridAssistantRepository()
                val local = FakeLocalLlmDataSource()

                val result = SetForcedOfflineUseCase(settings, repo, local)(true)

                assertEquals(LocalResult.Ok(Unit), result)
                assertEquals(listOf(FakeSettingsRepository.Write("forcedOffline", true)), settings.writes)
                assertTrue(settings.current.forcedOffline)
                assertEquals(listOf(true), repo.forcedOfflineChanges)
                assertEquals(1, local.ensureLoadedCallCount)
            }
        }

        @Test
        fun `ligar sem modelo ativo devolve NoActiveModel mas mantem a preferencia`() {
            runTest {
                val settings = FakeSettingsRepository()
                val repo = RecordingHybridAssistantRepository()
                val local = FakeLocalLlmDataSource(available = false)

                val result = SetForcedOfflineUseCase(settings, repo, local)(true)

                assertEquals(LocalResult.Err(LocalError.NoActiveModel), result)
                assertTrue(settings.current.forcedOffline)
                assertEquals(listOf(true), repo.forcedOfflineChanges)
            }
        }

        @Test
        fun `desligar persiste, avisa o repositorio e nao carrega o modelo`() {
            runTest {
                val settings = FakeSettingsRepository()
                val repo = RecordingHybridAssistantRepository()
                val local = FakeLocalLlmDataSource()

                val result = SetForcedOfflineUseCase(settings, repo, local)(false)

                assertNull(result)
                assertEquals(listOf(FakeSettingsRepository.Write("forcedOffline", false)), settings.writes)
                assertEquals(listOf(false), repo.forcedOfflineChanges)
                assertEquals(0, local.ensureLoadedCallCount)
            }
        }
    }

    @Nested
    inner class AcceptPrivacyNotice {
        @Test
        fun `registra o aceite do aviso de privacidade`() {
            runTest {
                val settings = FakeSettingsRepository()

                AcceptPrivacyNoticeUseCase(settings)()

                assertEquals(listOf(FakeSettingsRepository.Write("privacyConsentAccepted", true)), settings.writes)
                assertTrue(settings.current.privacyConsentAccepted)
            }
        }
    }
}
