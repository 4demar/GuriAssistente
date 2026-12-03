package br.com.ademar.guri.domain.repository

import br.com.ademar.guri.domain.model.SettingsSnapshot
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val settings: Flow<SettingsSnapshot>
    suspend fun setForcedOffline(enabled: Boolean)
    suspend fun setWakeWordEnabled(enabled: Boolean)
    suspend fun setBackgroundListeningEnabled(enabled: Boolean)
    suspend fun setPrivacyConsent(accepted: Boolean)
    suspend fun setActiveModelId(id: String?)
}
