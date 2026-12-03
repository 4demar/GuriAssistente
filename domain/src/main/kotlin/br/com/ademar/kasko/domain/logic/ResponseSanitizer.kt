package br.com.ademar.kasko.domain.logic

/**
 * Remove marcação Markdown do texto antes de exibir e falar a resposta (1.6, 1.7).
 * Implementações devem ser idempotentes e manter intacto texto sem Markdown.
 */
interface ResponseSanitizer {
    fun sanitize(text: String): String
}
