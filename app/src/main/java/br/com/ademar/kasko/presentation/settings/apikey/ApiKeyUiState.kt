package br.com.ademar.kasko.presentation.settings.apikey

import androidx.annotation.StringRes
import br.com.ademar.kasko.R
import br.com.ademar.kasko.domain.repository.ConnectionTestResult

/** Motivo da rejeição do salvamento (11.6). */
enum class ApiKeyValidationError(@param:StringRes val messageRes: Int) {
    EMPTY(R.string.api_key_error_empty),
    TOO_LONG(R.string.api_key_error_too_long),
}

/** Mensagens únicas da tela; a UI exibe e chama [ApiKeyViewModel.onMessageShown]. */
enum class ApiKeyMessage(@param:StringRes val textRes: Int) {
    SAVED(R.string.api_key_saved),
    REMOVED(R.string.api_key_removed),
    STORAGE_FAILED(R.string.api_key_storage_failed),
    LINK_OPEN_FAILED(R.string.api_key_link_open_failed),
    NO_KEY_TO_TEST(R.string.api_key_no_key_to_test),
    KEY_CORRUPTED(R.string.api_key_corrupted),
}

/** Texto do resultado de "testar conexão" (11.4). */
@StringRes
fun ConnectionTestResult.messageRes(): Int = when (this) {
    ConnectionTestResult.SUCCESS -> R.string.api_key_test_success
    ConnectionTestResult.INVALID_KEY -> R.string.api_key_test_invalid_key
    ConnectionTestResult.RATE_LIMITED -> R.string.api_key_test_rate_limited
    ConnectionTestResult.NO_NETWORK -> R.string.api_key_test_no_network
    ConnectionTestResult.SERVER_ERROR -> R.string.api_key_test_server_error
}

/**
 * Estado da tela de API Key (design, "ViewModels e estados de UI").
 *
 * - [savedMasked] `null` = "nenhuma chave cadastrada" ([R.string.api_key_none]).
 * - [revealedKey] só é preenchida enquanto o controle "revelar" está pressionado (11.2).
 * - [pendingLinkUrl] pede à UI que abra o link do AI Studio; a UI responde com
 *   [ApiKeyViewModel.onLinkOpened] ou [ApiKeyViewModel.onLinkOpenFailed] (11.8).
 */
data class ApiKeyUiState(
    val input: String = "",
    val savedMasked: String? = null,
    val revealing: Boolean = false,
    val revealedKey: String? = null,
    val validationError: ApiKeyValidationError? = null,
    val testInProgress: Boolean = false,
    val testResult: ConnectionTestResult? = null,
    val message: ApiKeyMessage? = null,
    val showRemoveConfirmation: Boolean = false,
    val pendingLinkUrl: String? = null,
) {
    /** "salvar", "testar conexão" e "remover" ficam desabilitados durante o teste (11.10). */
    val controlsEnabled: Boolean get() = !testInProgress

    /** O que a tela mostra para a chave salva: completa só enquanto revela (11.2). */
    val displayedKey: String? get() = revealedKey ?: savedMasked

    /** Nunca expõe a chave digitada nem a revelada em logs (16.2). */
    override fun toString(): String =
        "ApiKeyUiState(inputLength=${input.length}, savedMasked=$savedMasked, revealing=$revealing, " +
            "validationError=$validationError, testInProgress=$testInProgress, testResult=$testResult, " +
            "message=$message, showRemoveConfirmation=$showRemoveConfirmation, pendingLinkUrl=$pendingLinkUrl)"
}
