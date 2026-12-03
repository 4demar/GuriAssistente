package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.repository.SettingsRepository

/** Persiste a escolha da palavra de ativação (3.5). A checagem de `RECORD_AUDIO` fica com quem chama (3.7). */
class SetWakeWordEnabledUseCase(private val settings: SettingsRepository) {
    suspend operator fun invoke(enabled: Boolean) = settings.setWakeWordEnabled(enabled)
}
