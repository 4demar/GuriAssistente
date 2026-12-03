package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.AssistantReply
import br.com.ademar.kasko.domain.model.ImportPrecheck
import br.com.ademar.kasko.domain.model.LocalModelInfo
import br.com.ademar.kasko.domain.repository.HybridAssistantRepository
import br.com.ademar.kasko.domain.repository.ImportProgress
import br.com.ademar.kasko.domain.repository.ModelManager
import br.com.ademar.kasko.domain.repository.SelectedFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf

/** Repositório simulado que registra as chamadas recebidas pelos casos de uso. */
internal class RecordingHybridAssistantRepository(
    initialMode: AssistantMode = AssistantMode.ONLINE_CLOUD,
    var reply: (String) -> AssistantReply = { AssistantReply.Text("eco: $it", AssistantMode.ONLINE_CLOUD) },
) : HybridAssistantRepository {
    val mode = MutableStateFlow(initialMode)
    val sent = mutableListOf<String>()
    val forcedOfflineChanges = mutableListOf<Boolean>()

    override val assistantMode: Flow<AssistantMode> = mode
    override val localModelLoading: Flow<Boolean> = MutableStateFlow(false)

    override suspend fun send(userText: String): AssistantReply {
        sent += userText
        return reply(userText)
    }

    override suspend fun onForcedOfflineChanged(enabled: Boolean) {
        forcedOfflineChanges += enabled
    }
}

/** Gerenciador de modelos simulado que registra as chamadas e devolve respostas programadas. */
internal class RecordingModelManager(
    var precheckResult: ImportPrecheck = ImportPrecheck.Accept,
    var importProgress: List<ImportProgress> = emptyList(),
) : ModelManager {
    val prechecks = mutableListOf<Pair<SelectedFile, Long>>()
    val imports = mutableListOf<SelectedFile>()
    val activated = mutableListOf<String>()
    val deleted = mutableListOf<String>()

    override val models: Flow<List<LocalModelInfo>> = MutableStateFlow(emptyList())
    override val activeModel: Flow<LocalModelInfo?> = MutableStateFlow(null)

    override suspend fun precheck(file: SelectedFile, freeBytes: Long): ImportPrecheck {
        prechecks += file to freeBytes
        return precheckResult
    }

    override fun import(source: SelectedFile): Flow<ImportProgress> {
        imports += source
        return flowOf(*importProgress.toTypedArray())
    }

    override suspend fun setActive(id: String) {
        activated += id
    }

    override suspend fun delete(id: String) {
        deleted += id
    }

    override fun activeModelPath(): String? = null
}
