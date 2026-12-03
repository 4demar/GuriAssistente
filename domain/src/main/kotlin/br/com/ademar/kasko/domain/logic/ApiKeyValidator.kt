package br.com.ademar.kasko.domain.logic

/** Resultado da validação de uma API Key digitada (11.6). */
sealed interface ApiKeyValidation {
    /** Chave aparada e aceita. */
    data class Valid(val key: String) : ApiKeyValidation {
        /** Evita expor a chave em logs (16.2). */
        override fun toString(): String = "Valid(key=***)"
    }

    /** Vazia após aparar as extremidades. */
    data object Empty : ApiKeyValidation

    /** Mais de [ApiKeyValidator.MAX_LENGTH] caracteres após aparar. */
    data object TooLong : ApiKeyValidation
}

/** Valida a API Key antes de cifrar e salvar (11.2, 11.5, 11.6). */
object ApiKeyValidator {
    const val MAX_LENGTH = 256

    fun validate(input: String): ApiKeyValidation {
        val trimmed = input.trim()
        return when {
            trimmed.isEmpty() -> ApiKeyValidation.Empty
            trimmed.length > MAX_LENGTH -> ApiKeyValidation.TooLong
            else -> ApiKeyValidation.Valid(trimmed)
        }
    }
}
