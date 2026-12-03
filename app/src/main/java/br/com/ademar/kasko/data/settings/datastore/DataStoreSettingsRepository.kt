package br.com.ademar.kasko.data.settings.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import br.com.ademar.kasko.di.SettingsDataStore
import br.com.ademar.kasko.domain.model.SettingsSnapshot
import br.com.ademar.kasko.domain.model.ThemePreference
import br.com.ademar.kasko.domain.repository.SettingsRepository
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Preferências do usuário em DataStore `settings.preferences_pb`.
 * Ausência de chave → padrão desligado (3.5, 12.10, 12.13), sem consentimento (16.7) e tema escuro (13.1).
 */
class DataStoreSettingsRepository @Inject constructor(
    @param:SettingsDataStore private val dataStore: DataStore<Preferences>,
) : SettingsRepository {

    override val settings: Flow<SettingsSnapshot> = dataStore.data
        .catch { error ->
            // Falha de leitura de disco: usa padrões em vez de derrubar o app.
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { it.toSnapshot() }
        .distinctUntilChanged()

    override suspend fun setForcedOffline(enabled: Boolean) = put(Keys.FORCED_OFFLINE, enabled)

    override suspend fun setWakeWordEnabled(enabled: Boolean) = put(Keys.WAKE_WORD_ENABLED, enabled)

    override suspend fun setBackgroundListeningEnabled(enabled: Boolean) =
        put(Keys.BACKGROUND_LISTENING_ENABLED, enabled)

    override suspend fun setPrivacyConsent(accepted: Boolean) = put(Keys.PRIVACY_CONSENT_ACCEPTED, accepted)

    override suspend fun setActiveModelId(id: String?) {
        dataStore.edit { prefs ->
            if (id == null) prefs.remove(Keys.ACTIVE_MODEL_ID) else prefs[Keys.ACTIVE_MODEL_ID] = id
        }
    }

    /** Grava o tema escolhido; null remove a chave e volta ao escuro (13.1). */
    suspend fun setThemePreference(theme: ThemePreference?) {
        dataStore.edit { prefs ->
            if (theme == null) prefs.remove(Keys.THEME) else prefs[Keys.THEME] = theme.name
        }
    }

    private suspend fun put(key: Preferences.Key<Boolean>, value: Boolean) {
        dataStore.edit { it[key] = value }
    }

    private fun Preferences.toSnapshot(): SettingsSnapshot = SettingsSnapshot(
        forcedOffline = this[Keys.FORCED_OFFLINE] ?: false,
        wakeWordEnabled = this[Keys.WAKE_WORD_ENABLED] ?: false,
        backgroundListeningEnabled = this[Keys.BACKGROUND_LISTENING_ENABLED] ?: false,
        privacyConsentAccepted = this[Keys.PRIVACY_CONSENT_ACCEPTED] ?: false,
        activeModelId = this[Keys.ACTIVE_MODEL_ID],
        // Valor desconhecido é tratado como ausente (escuro).
        themePreference = this[Keys.THEME]?.let { name -> ThemePreference.entries.firstOrNull { it.name == name } },
    )

    internal object Keys {
        val FORCED_OFFLINE = booleanPreferencesKey("forced_offline")
        val WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
        val BACKGROUND_LISTENING_ENABLED = booleanPreferencesKey("background_listening_enabled")
        val PRIVACY_CONSENT_ACCEPTED = booleanPreferencesKey("privacy_consent_accepted")
        val ACTIVE_MODEL_ID = stringPreferencesKey("active_model_id")
        val THEME = stringPreferencesKey("theme")
    }

    companion object {
        const val FILE_NAME = "settings"
    }
}

/** Cria o DataStore de configurações em `files/datastore/settings.preferences_pb`. Arquivo corrompido → vazio. */
fun createSettingsDataStore(context: Context): DataStore<Preferences> =
    PreferenceDataStoreFactory.create(
        corruptionHandler = settingsCorruptionHandler(),
        produceFile = { context.applicationContext.preferencesDataStoreFile(DataStoreSettingsRepository.FILE_NAME) },
    )

internal fun settingsCorruptionHandler(): ReplaceFileCorruptionHandler<Preferences> =
    ReplaceFileCorruptionHandler { emptyPreferences() }
