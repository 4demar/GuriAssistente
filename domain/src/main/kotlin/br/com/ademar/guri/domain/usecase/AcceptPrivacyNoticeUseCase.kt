package br.com.ademar.guri.domain.usecase

import br.com.ademar.guri.domain.repository.SettingsRepository

/** Registra o aceite do aviso de privacidade da primeira abertura (16.7). */
class AcceptPrivacyNoticeUseCase(private val settings: SettingsRepository) {
    suspend operator fun invoke() = settings.setPrivacyConsent(true)
}