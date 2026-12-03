package br.com.ademar.kasko.data.security.keystore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import br.com.ademar.kasko.domain.logic.ApiKeyMasker
import br.com.ademar.kasko.domain.logic.ApiKeyValidation
import br.com.ademar.kasko.domain.logic.ApiKeyValidator
import br.com.ademar.kasko.domain.repository.ApiKeyReadResult
import br.com.ademar.kasko.domain.repository.ApiKeySaveResult
import br.com.ademar.kasko.domain.repository.ApiKeyState
import br.com.ademar.kasko.domain.repository.ApiKeyStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Base64
import kotlin.coroutines.cancellation.CancellationException

/**
 * Guarda a API Key cifrada com AES-256-GCM (chave no Android Keystore) no DataStore
 * `secure.preferences_pb` (11.3, 16.1). A chave em texto puro nunca é gravada nem registrada em log.
 *
 * - Salvar: apara e valida, cifra e só então grava IV + ciphertext juntos num único `edit {}`;
 *   qualquer falha mantém a chave anterior (11.9).
 * - Ler: falha de decifragem apaga os valores e retorna [ApiKeyReadResult.Corrupted] (16.10).
 *   O estado continua [ApiKeyState.Corrupted] até salvar uma nova chave ou remover.
 */
class KeystoreApiKeyStore(
    private val dataStore: DataStore<Preferences>,
    private val cipher: SymmetricCipher,
    private val cryptoDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ApiKeyStore {

    /** Marca que a última leitura encontrou dados indecifráveis e os apagou. */
    private val corruptionDetected = MutableStateFlow(false)

    override val state: Flow<ApiKeyState> =
        combine(safeData(), corruptionDetected) { prefs, corrupted ->
            when (val decoded = decode(prefs)) {
                is Decoded.Key -> ApiKeyState.Present(ApiKeyMasker.mask(decoded.key))
                Decoded.Corrupted -> ApiKeyState.Corrupted
                Decoded.Absent -> if (corrupted) ApiKeyState.Corrupted else ApiKeyState.None
            }
        }
            .flowOn(cryptoDispatcher)
            .distinctUntilChanged()

    override suspend fun save(rawKey: String): ApiKeySaveResult {
        val key = when (val validation = ApiKeyValidator.validate(rawKey)) {
            ApiKeyValidation.Empty -> return ApiKeySaveResult.Empty
            ApiKeyValidation.TooLong -> return ApiKeySaveResult.TooLong
            is ApiKeyValidation.Valid -> validation.key
        }
        val payload = try {
            withContext(cryptoDispatcher) { cipher.encrypt(key.toByteArray(Charsets.UTF_8)) }
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            return ApiKeySaveResult.StorageFailed
        }
        val ivText = BASE64_ENCODER.encodeToString(payload.iv)
        val ctText = BASE64_ENCODER.encodeToString(payload.ciphertext)
        return try {
            dataStore.edit { prefs ->
                prefs[KEY_IV] = ivText
                prefs[KEY_CT] = ctText
            }
            corruptionDetected.value = false
            ApiKeySaveResult.Saved(ApiKeyMasker.mask(key))
        } catch (e: IOException) {
            ApiKeySaveResult.StorageFailed
        }
    }

    override suspend fun read(): ApiKeyReadResult {
        val prefs = safeData().first()
        return when (val decoded = withContext(cryptoDispatcher) { decode(prefs) }) {
            is Decoded.Key -> ApiKeyReadResult.Present(decoded.key)
            Decoded.Absent -> if (corruptionDetected.value) ApiKeyReadResult.Corrupted else ApiKeyReadResult.None
            Decoded.Corrupted -> {
                corruptionDetected.value = true
                clearStoredValues()
                ApiKeyReadResult.Corrupted
            }
        }
    }

    override suspend fun remove() {
        clearStoredValues()
        corruptionDetected.value = false
    }

    private suspend fun clearStoredValues() {
        try {
            dataStore.edit { prefs ->
                prefs.remove(KEY_IV)
                prefs.remove(KEY_CT)
            }
        } catch (_: IOException) {
            // Sem como apagar agora; a próxima leitura tenta de novo.
        }
    }

    private fun safeData(): Flow<Preferences> =
        dataStore.data.catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }

    private fun decode(prefs: Preferences): Decoded {
        val ivText = prefs[KEY_IV]
        val ctText = prefs[KEY_CT]
        if (ivText == null && ctText == null) return Decoded.Absent
        if (ivText == null || ctText == null) return Decoded.Corrupted
        return try {
            val payload = EncryptedPayload(
                iv = BASE64_DECODER.decode(ivText),
                ciphertext = BASE64_DECODER.decode(ctText),
            )
            val key = cipher.decrypt(payload).toString(Charsets.UTF_8)
            if (ApiKeyValidator.validate(key) is ApiKeyValidation.Valid) Decoded.Key(key) else Decoded.Corrupted
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            // AEADBadTagException, KeyPermanentlyInvalidatedException, chave ausente, Base64 inválido.
            Decoded.Corrupted
        }
    }

    private sealed interface Decoded {
        class Key(val key: String) : Decoded {
            override fun toString(): String = "Key(***)"
        }

        data object Absent : Decoded
        data object Corrupted : Decoded
    }

    companion object {
        /** Nome do DataStore; o arquivo resultante é `secure.preferences_pb`. */
        const val DATASTORE_NAME = "secure"

        val KEY_IV = stringPreferencesKey("api_key_iv")
        val KEY_CT = stringPreferencesKey("api_key_ct")

        private val BASE64_ENCODER: Base64.Encoder = Base64.getEncoder()
        private val BASE64_DECODER: Base64.Decoder = Base64.getDecoder()
    }
}

/**
 * Cria o DataStore `secure.preferences_pb`. Deve existir uma única instância por processo
 * (o módulo Hilt fornece como singleton). Arquivo corrompido vira preferências vazias.
 */
fun createSecurePreferencesDataStore(
    context: Context,
    scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
): DataStore<Preferences> =
    PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        scope = scope,
        produceFile = { context.applicationContext.preferencesDataStoreFile(KeystoreApiKeyStore.DATASTORE_NAME) },
    )
