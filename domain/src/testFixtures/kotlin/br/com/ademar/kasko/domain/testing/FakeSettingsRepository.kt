package br.com.ademar.kasko.domain.testing

import br.com.ademar.kasko.domain.model.SettingsSnapshot
import br.com.ademar.kasko.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Configurações em memória; cada escrita fica registrada em [writes]. */
class FakeSettingsRepository(initial: SettingsSnapshot = SettingsSnapshot()) : SettingsRepository {

    /** Uma escrita recebida, com o nome do campo e o valor. */
    data class Write(val field: String, val value: Any?)

    private val lock = Any()
    private val _writes = mutableListOf<Write>()
    private val state = MutableStateFlow(initial)

    override val settings: StateFlow<SettingsSnapshot> = state.asStateFlow()

    val current: SettingsSnapshot get() = state.value
    val writes: List<Write> get() = synchronized(lock) { _writes.toList() }

    /** Altera o estado sem registrar escrita (preparação de teste). */
    fun set(snapshot: SettingsSnapshot) {
        state.value = snapshot
    }

    override suspend fun setForcedOffline(enabled: Boolean) = write("forcedOffline", enabled) { copy(forcedOffline = enabled) }

    override suspend fun setWakeWordEnabled(enabled: Boolean) = write("wakeWordEnabled", enabled) { copy(wakeWordEnabled = enabled) }

    override suspend fun setBackgroundListeningEnabled(enabled: Boolean) =
        write("backgroundListeningEnabled", enabled) { copy(backgroundListeningEnabled = enabled) }

    override suspend fun setPrivacyConsent(accepted: Boolean) =
        write("privacyConsentAccepted", accepted) { copy(privacyConsentAccepted = accepted) }

    override suspend fun setActiveModelId(id: String?) = write("activeModelId", id) { copy(activeModelId = id) }

    private fun write(field: String, value: Any?, change: SettingsSnapshot.() -> SettingsSnapshot) {
        synchronized(lock) { _writes += Write(field, value) }
        state.update(change)
    }
}
