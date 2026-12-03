package br.com.ademar.kasko.domain.testing

import br.com.ademar.kasko.domain.logic.ApiKeyMasker
import br.com.ademar.kasko.domain.logic.ApiKeyValidation
import br.com.ademar.kasko.domain.logic.ApiKeyValidator
import br.com.ademar.kasko.domain.repository.ApiKeyReadResult
import br.com.ademar.kasko.domain.repository.ApiKeySaveResult
import br.com.ademar.kasko.domain.repository.ApiKeyState
import br.com.ademar.kasko.domain.repository.ApiKeyStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Armazenamento de API Key em memória com as regras do real: apara e valida com
 * [ApiKeyValidator], mascara com [ApiKeyMasker], mantém a chave anterior em falhas (11.9)
 * e, se corrompido, `read()` apaga o valor e devolve `Corrupted` (16.10).
 */
class FakeApiKeyStore(initialKey: String? = null) : ApiKeyStore {

    private val lock = Any()
    private var key: String? = initialKey
    private var corrupted = false
    private var _readCalls = 0
    private var _saveCalls = 0
    private var _removeCalls = 0

    /** Quando true, `save` devolve [ApiKeySaveResult.StorageFailed] sem alterar a chave. */
    @Volatile
    var failSaves: Boolean = false

    private val _state = MutableStateFlow(stateOf(initialKey))
    override val state: StateFlow<ApiKeyState> = _state.asStateFlow()

    /** Chave em texto puro guardada agora (null se ausente ou corrompida). */
    val storedKey: String? get() = synchronized(lock) { if (corrupted) null else key }
    val readCallCount: Int get() = synchronized(lock) { _readCalls }
    val saveCallCount: Int get() = synchronized(lock) { _saveCalls }
    val removeCallCount: Int get() = synchronized(lock) { _removeCalls }

    /** Simula valor armazenado não decifrável (ex.: chave do Keystore invalidada). */
    fun corrupt() = synchronized(lock) {
        corrupted = true
        _state.value = ApiKeyState.Corrupted
    }

    /** Define a chave diretamente, sem validação nem contagem (preparação de teste). */
    fun setKey(value: String?) = synchronized(lock) {
        key = value
        corrupted = false
        _state.value = stateOf(value)
    }

    override suspend fun save(rawKey: String): ApiKeySaveResult = synchronized(lock) {
        _saveCalls++
        when (val v = ApiKeyValidator.validate(rawKey)) {
            ApiKeyValidation.Empty -> ApiKeySaveResult.Empty
            ApiKeyValidation.TooLong -> ApiKeySaveResult.TooLong
            is ApiKeyValidation.Valid ->
                if (failSaves) {
                    ApiKeySaveResult.StorageFailed
                } else {
                    key = v.key
                    corrupted = false
                    _state.value = stateOf(v.key)
                    ApiKeySaveResult.Saved(ApiKeyMasker.mask(v.key))
                }
        }
    }

    override suspend fun read(): ApiKeyReadResult = synchronized(lock) {
        _readCalls++
        when {
            corrupted -> {
                key = null
                corrupted = false
                _state.value = ApiKeyState.None
                ApiKeyReadResult.Corrupted
            }
            key == null -> ApiKeyReadResult.None
            else -> ApiKeyReadResult.Present(key!!)
        }
    }

    override suspend fun remove() = synchronized(lock) {
        _removeCalls++
        key = null
        corrupted = false
        _state.value = ApiKeyState.None
    }

    private fun stateOf(value: String?): ApiKeyState =
        if (value == null) ApiKeyState.None else ApiKeyState.Present(ApiKeyMasker.mask(value))
}
