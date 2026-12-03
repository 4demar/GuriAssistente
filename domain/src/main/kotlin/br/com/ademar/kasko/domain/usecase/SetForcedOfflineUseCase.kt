package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.repository.HybridAssistantRepository
import br.com.ademar.kasko.domain.repository.LocalLlmDataSource
import br.com.ademar.kasko.domain.repository.LocalResult
import br.com.ademar.kasko.domain.repository.SettingsRepository

/**
 * Liga/desliga o Forced_Offline_Mode (6.12).
 *
 * Persiste a preferência, avisa o repositório (que passa a manter `OFFLINE_EDGE`) e, ao ligar,
 * dispara a carga sob demanda do modelo local (7.2). A carga pode levar até 30 s; o chamador
 * deve executar em uma corrotina própria.
 *
 * @return resultado da carga ao ligar (inclui `NoActiveModel`), ou `null` ao desligar.
 */
class SetForcedOfflineUseCase(
    private val settings: SettingsRepository,
    private val repository: HybridAssistantRepository,
    private val local: LocalLlmDataSource,
) {
    suspend operator fun invoke(enabled: Boolean): LocalResult<Unit>? {
        settings.setForcedOffline(enabled)
        repository.onForcedOfflineChanged(enabled)
        return if (enabled) local.ensureLoaded() else null
    }
}