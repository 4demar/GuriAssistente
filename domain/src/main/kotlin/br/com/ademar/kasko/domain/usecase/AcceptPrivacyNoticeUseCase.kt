package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.repository.SettingsRepository

/** Registra o aceite do aviso de privacidade da primeira abertura (16.7). */
class AcceptPrivacyNoticeUseCase(private val settings: SettingsRepository) {
    suspend operator fun invoke() = settings.setPrivacyConsent(true)
}