package br.com.ademar.kasko.domain.model

/** Preferência de tema salva pelo usuário; ausência (null) significa tema escuro (13.1). */
enum class ThemePreference { DARK, LIGHT }

data class SettingsSnapshot(
    val forcedOffline: Boolean = false,
    /** Padrão desligado (3.5). */
    val wakeWordEnabled: Boolean = false,
    val backgroundListeningEnabled: Boolean = false,
    /** Aviso de privacidade na primeira abertura (16.7). */
    val privacyConsentAccepted: Boolean = false,
    val activeModelId: String? = null,
    /** null → escuro (13.1). */
    val themePreference: ThemePreference? = null,
)

data class LocalModelInfo(
    val id: String,
    val fileName: String,
    val sizeBytes: Long,
    val importedAtMillis: Long,
    val path: String,
    val isActive: Boolean,
)
