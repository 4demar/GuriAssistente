package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.model.SettingsSnapshot
import br.com.ademar.kasko.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow

/** Preferências salvas (ex.: Forced_Offline_Mode na tela de modelos, 12.13). */
class ObserveSettingsUseCase(private val settings: SettingsRepository) {
    operator fun invoke(): Flow<SettingsSnapshot> = settings.settings
}
