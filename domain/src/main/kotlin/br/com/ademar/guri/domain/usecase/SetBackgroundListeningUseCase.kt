package br.com.ademar.guri.domain.usecase

import br.com.ademar.guri.domain.repository.SettingsRepository

/** Persiste a escolha da escuta em segundo plano (3.4, 3.5). Iniciar ou parar o serviço fica com quem chama. */
class SetBackgroundListeningUseCase(private val settings: SettingsRepository) {
    suspend operator fun invoke(enabled: Boolean) = settings.setBackgroundListeningEnabled(enabled)
}
