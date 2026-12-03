package br.com.ademar.kasko.domain.logic

/**
 * Exibe a API Key mascarada (11.5): mesmo comprimento, com '•' em todas as posições
 * exceto os últimos `min(4, len / 2)` caracteres, para que chaves curtas nunca fiquem
 * totalmente visíveis.
 */
object ApiKeyMasker {
    const val MASK_CHAR = '•'
    const val MAX_VISIBLE = 4

    fun mask(key: String): String {
        val visible = minOf(MAX_VISIBLE, key.length / 2)
        val hidden = key.length - visible
        return MASK_CHAR.toString().repeat(hidden) + key.substring(hidden)
    }
}
