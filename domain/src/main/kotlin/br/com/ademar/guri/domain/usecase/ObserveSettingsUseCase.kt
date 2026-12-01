package br.com.ademar.guri.domain.usecase

import br.com.ademar.guri.domain.model.SettingsSnapshot
import br.com.ademar.guri.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow

/** Preferências salvas (ex.: Forced_Offline_Mode na tela de modelos, 12.13). */
class ObserveSettingsUseCase(private val settings: SettingsRepository) {
    operator fun invoke(): Flow<SettingsSnapshot> = settings.settings
}
