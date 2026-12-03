package br.com.ademar.kasko.data.model.manager

import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import br.com.ademar.kasko.data.local.mediapipe.LlmEngine
import br.com.ademar.kasko.data.local.mediapipe.LlmEngineFactory
import br.com.ademar.kasko.data.local.mediapipe.LocalModelConfig
import br.com.ademar.kasko.data.local.mediapipe.MediaPipeLocalLlmDataSource
import br.com.ademar.kasko.domain.logic.ModelImportValidator
import br.com.ademar.kasko.domain.model.ImportPrecheck
import br.com.ademar.kasko.domain.model.LocalModelInfo
import br.com.ademar.kasko.domain.repository.Clock
import br.com.ademar.kasko.domain.repository.ImportFailureReason
import br.com.ademar.kasko.domain.repository.ImportProgress
import br.com.ademar.kasko.domain.repository.LoadFailureCause
import br.com.ademar.kasko.domain.repository.LocalLlmDataSource
import br.com.ademar.kasko.domain.repository.ModelManager
import br.com.ademar.kasko.domain.repository.SelectedFile
import br.com.ademar.kasko.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [ModelManager] sobre Room ([LocalModelDao]), DataStore (`active_model_id` em [SettingsRepository])
 * e o armazenamento interno ([StorageInfo.modelsDir]).
 *
 * **Verificações prévias (12.3–12.5, 15.2–15.4):** [precheck] delega a [ModelImportValidator] sem
 * criar arquivos. Se o seletor não informar o tamanho (`sizeBytes < 0`), consulta
 * [ModelFileSource.querySize]; se ainda for desconhecido, assume o pior caso
 * ([ModelImportValidator.MAX_BYTES]): exige espaço para 1,5 GB + 200 MB e pede a confirmação de
 * tamanho. A cópia impõe o mesmo limite e falha com [ImportFailureReason.COPY_FAILED] se o
 * conteúdo passar de 1,5 GB.
 *
 * **Importação (12.2, 12.6–12.8, 12.14):** cópia para `models/<uuid>.part` com buffer de 1 MiB,
 * `ensureActive()` por bloco e progresso a cada 1 ponto percentual ou 1 s; renomeia para
 * `<uuid>.<ext>` e faz a carga de teste com [LlmEngineFactory] em até 120 s, fechando a instância
 * em seguida. Só depois da validação o modelo entra no banco. Falha ou cancelamento (cancelar o
 * coletor) apagam os arquivos criados; lista e modelo ativo não mudam. O fluxo não emite
 * [ImportProgress.Cancelled] quando o coletor é cancelado, pois não há mais quem receba: quem
 * cancela (o ViewModel) exibe "importação cancelada".
 *
 * **Modelo ativo (12.10, 12.11):** [setActive] e [delete] são serializados por um [Mutex];
 * ambos gravam `active_model_id` antes de chamar [LocalLlmDataSource.unload], de modo que uma
 * carga posterior já use o novo caminho (ou nenhum).
 *
 * **[activeModelPath]:** não suspende, pois é chamado dentro de um bloco `synchronized` em
 * [MediaPipeLocalLlmDataSource]. Devolve um cache em memória, preenchido a partir do DataStore e
 * do banco logo após a criação e atualizado por [setActive] e [delete] (este gerenciador é o único
 * escritor de `active_model_id`). Até o preenchimento inicial, devolve `null`.
 *
 * **Ciclo de DI:** [MediaPipeLocalLlmDataSource] depende de [ModelManager], e este depende de
 * [LocalLlmDataSource]; o ciclo é quebrado com `dagger.Lazy`, resolvido só em [setActive]/[delete].
 */
@Singleton
class ModelManagerImpl @Inject constructor(
    private val dao: LocalModelDao,
    private val settingsRepository: SettingsRepository,
    private val fileSource: ModelFileSource,
    private val storage: StorageInfo,
    private val engineFactory: LlmEngineFactory,
    private val localLlm: dagger.Lazy<LocalLlmDataSource>,
    private val clock: Clock,
    private val dispatchers: DispatcherProvider,
) : ModelManager {

    private val scope = CoroutineScope(SupervisorJob() + dispatchers.default)
    private val mutationMutex = Mutex()

    private val activeModelId: Flow<String?> =
        settingsRepository.settings.map { it.activeModelId }.distinctUntilChanged()

    /** Caminho do modelo ativo. Escrito só sob [mutationMutex]. */
    private val cachedActivePath = MutableStateFlow<String?>(null)
    private var activeCacheReady = false

    override val models: Flow<List<LocalModelInfo>> =
        combine(dao.observeAll(), activeModelId) { entities, activeId ->
            entities.map { it.toInfo(isActive = it.id == activeId) }
        }

    override val activeModel: Flow<LocalModelInfo?> =
        models.map { list -> list.firstOrNull { it.isActive } }.distinctUntilChanged()

    init {
        scope.launch(dispatchers.io) {
            try {
                mutationMutex.withLock { ensureActiveCacheLocked() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Banco ou DataStore indisponível: sem modelo ativo até a próxima escrita.
            }
        }
    }

    override fun activeModelPath(): String? = cachedActivePath.value

    override suspend fun precheck(file: SelectedFile, freeBytes: Long): ImportPrecheck {
        val size = resolveSize(file) ?: ModelImportValidator.MAX_BYTES
        return ModelImportValidator.precheck(file.fileName, size, freeBytes)
    }

    override fun import(source: SelectedFile): Flow<ImportProgress> = channelFlow {
        withContext(dispatchers.io) { runImport(source) { send(it) } }
    }

    override suspend fun setActive(id: String) {
        mutationMutex.withLock {
            withContext(NonCancellable) {
                ensureActiveCacheLocked()
                val entity = dao.getById(id) ?: return@withContext
                if (currentActiveId() == id) return@withContext
                settingsRepository.setActiveModelId(id)
                cachedActivePath.value = entity.path
                localLlm.get().unload()
            }
        }
    }

    override suspend fun delete(id: String) {
        mutationMutex.withLock {
            withContext(NonCancellable) {
                ensureActiveCacheLocked()
                val entity = dao.getById(id) ?: return@withContext
                if (currentActiveId() == id) {
                    settingsRepository.setActiveModelId(null)
                    cachedActivePath.value = null
                    localLlm.get().unload()
                }
                // Arquivo antes da linha: se o processo morrer no meio, o item continua na lista e
                // pode ser excluído de novo, em vez de deixar um arquivo órfão invisível.
                withContext(dispatchers.io) { File(entity.path).delete() }
                dao.deleteById(id)
            }
        }
    }

    private suspend fun runImport(source: SelectedFile, emit: suspend (ImportProgress) -> Unit) {
        val extension = source.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (extension !in ACCEPTED_EXTENSIONS) {
            emit(ImportProgress.Failed(ImportFailureReason.INCOMPATIBLE))
            return
        }
        val id = UUID.randomUUID().toString()
        val partial = File(storage.modelsDir, "$id$PARTIAL_SUFFIX")
        val target = File(storage.modelsDir, "$id.$extension")
        var committed = false
        try {
            val copiedBytes = try {
                copy(source, partial, emit)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // IOException, SecurityException (permissão do URI revogada) etc.
                emit(ImportProgress.Failed(ImportFailureReason.COPY_FAILED))
                return
            }
            if (!partial.renameTo(target)) {
                emit(ImportProgress.Failed(ImportFailureReason.COPY_FAILED))
                return
            }
            emit(ImportProgress.Validating)
            validate(target.path)?.let { reason ->
                emit(ImportProgress.Failed(reason))
                return
            }
            val entity = LocalModelEntity(
                id = id,
                fileName = source.fileName,
                sizeBytes = copiedBytes,
                importedAtMillis = clock.nowMillis(),
                path = target.path,
            )
            val stored = withContext(NonCancellable) { runCatching { dao.upsert(entity) }.isSuccess }
            if (!stored) {
                emit(ImportProgress.Failed(ImportFailureReason.COPY_FAILED))
                return
            }
            committed = true
            emit(ImportProgress.Done(entity.toInfo(isActive = false)))
        } finally {
            if (!committed) {
                withContext(NonCancellable) {
                    partial.delete()
                    target.delete()
                }
            }
        }
    }

    /** Copia [source] para [partial] e devolve o número de bytes copiados. */
    private suspend fun copy(source: SelectedFile, partial: File, emit: suspend (ImportProgress) -> Unit): Long {
        val total = resolveSize(source)
        val context = currentCoroutineContext()
        storage.modelsDir.mkdirs()
        emit(ImportProgress.Copying(0))
        var copied = 0L
        var lastPercent = 0
        var lastEmitAt = clock.monotonicMillis()
        fileSource.openInputStream(source.uri).use { input ->
            FileOutputStream(partial).use { output ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    context.ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    copied += read
                    if (copied > ModelImportValidator.MAX_BYTES) throw IOException("model exceeds size limit")
                    val percent = percentOf(copied, total)
                    val now = clock.monotonicMillis()
                    if (percent >= lastPercent + 1 || now - lastEmitAt >= PROGRESS_INTERVAL_MILLIS) {
                        emit(ImportProgress.Copying(percent))
                        lastPercent = percent
                        lastEmitAt = now
                    }
                }
                output.fd.sync()
            }
        }
        if (lastPercent < 100) emit(ImportProgress.Copying(100))
        return copied
    }

    /**
     * Carga de teste (12.6, 12.7). [LlmEngineFactory.create] é bloqueante: roda em `async` no
     * dispatcher do motor e a espera, com tempo limite, roda no dispatcher do chamador. Uma carga
     * abandonada (tempo esgotado ou cancelamento) tem a instância fechada se terminar depois.
     * Devolve `null` em caso de sucesso.
     */
    private suspend fun validate(path: String): ImportFailureReason? {
        val attempt = scope.async(dispatchers.localInference) {
            engineFactory.create(path, LocalModelConfig.DEFAULT_MAX_TOKENS)
        }
        var engine: LlmEngine? = null
        return try {
            engine = withTimeout(VALIDATION_TIMEOUT_MILLIS) { attempt.await() }
            null
        } catch (e: TimeoutCancellationException) {
            closeWhenDone(attempt)
            ImportFailureReason.VALIDATION_TIMEOUT
        } catch (e: CancellationException) {
            closeWhenDone(attempt)
            throw e
        } catch (t: Throwable) {
            // Inclui OutOfMemoryError: o modelo não cabe neste aparelho e é tratado como incompatível.
            when (MediaPipeLocalLlmDataSource.classifyLoadFailure(t)) {
                LoadFailureCause.CORRUPTED -> ImportFailureReason.CORRUPTED
                else -> ImportFailureReason.INCOMPATIBLE
            }
        } finally {
            engine?.let { loaded ->
                withContext(NonCancellable + dispatchers.localInference) { runCatching { loaded.close() } }
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun closeWhenDone(attempt: Deferred<LlmEngine>) {
        attempt.invokeOnCompletion { cause ->
            if (cause == null) runCatching { attempt.getCompleted().close() }
        }
    }

    private suspend fun resolveSize(file: SelectedFile): Long? =
        file.sizeBytes.takeIf { it >= 0 }
            ?: withContext(dispatchers.io) { fileSource.querySize(file.uri) }?.takeIf { it >= 0 }

    private suspend fun currentActiveId(): String? = settingsRepository.settings.first().activeModelId

    private suspend fun ensureActiveCacheLocked() {
        if (activeCacheReady) return
        val activeId = currentActiveId()
        cachedActivePath.value = activeId?.let { dao.getById(it)?.path }
        activeCacheReady = true
    }

    internal companion object {
        const val BUFFER_SIZE = 1024 * 1024
        const val PROGRESS_INTERVAL_MILLIS = 1_000L
        const val VALIDATION_TIMEOUT_MILLIS = 120_000L
        const val PARTIAL_SUFFIX = ".part"
        private val ACCEPTED_EXTENSIONS = setOf("task", "bin")

        /** Percentual inteiro em 0..100; tamanho desconhecido fica em 0 até o fim da cópia. */
        fun percentOf(copied: Long, total: Long?): Int {
            if (total == null || total <= 0) return 0
            return (copied * 100 / total).coerceIn(0, 100).toInt()
        }

        private fun LocalModelEntity.toInfo(isActive: Boolean) = LocalModelInfo(
            id = id,
            fileName = fileName,
            sizeBytes = sizeBytes,
            importedAtMillis = importedAtMillis,
            path = path,
            isActive = isActive,
        )
    }
}
