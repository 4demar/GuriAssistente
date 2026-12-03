package br.com.ademar.kasko.domain.repository

import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.AssistantReply
import kotlinx.coroutines.flow.Flow

interface HybridAssistantRepository {
    /** Fluxo do modo ativo; emite somente em mudança (distinctUntilChanged). */
    val assistantMode: Flow<AssistantMode>

    /** Estado de carga do modelo local, usado pelo State_Indicator (7.3). */
    val localModelLoading: Flow<Boolean>

    /** Processa um pedido e retorna exatamente uma resposta (6.15). */
    suspend fun send(userText: String): AssistantReply

    suspend fun onForcedOfflineChanged(enabled: Boolean)
}
