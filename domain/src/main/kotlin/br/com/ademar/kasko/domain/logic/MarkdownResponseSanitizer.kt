package br.com.ademar.kasko.domain.logic

/**
 * Remove Markdown linha a linha (Requisitos 1.6 e 1.7).
 *
 * - Linhas sem marcação ficam intactas, sem nenhuma normalização de espaços. Por isso o
 *   resultado é idêntico à entrada quando [MarkdownDetector.containsMarkdown] é falso.
 * - Linhas com marcação passam pelas regras até não haver mais o que remover, com espaços
 *   normalizados a cada rodada. A saída não casa nenhuma regra, o que torna a função idempotente.
 * - Linhas que ficam vazias depois da remoção (cercas de código, separadores de tabela) são
 *   descartadas.
 */
class MarkdownResponseSanitizer : ResponseSanitizer {

    override fun sanitize(text: String): String =
        text.split('\n')
            .mapNotNull(::sanitizeLine)
            .joinToString("\n")

    /** Retorna a linha sanitizada, ou `null` quando a linha só continha marcação. */
    private fun sanitizeLine(line: String): String? {
        var current = line
        var touched = false
        while (true) {
            val next = MarkdownRules.stripOnce(current)
            if (next == current) break
            touched = true
            current = MarkdownRules.normalizeSpaces(next)
        }
        return if (touched && current.isEmpty()) null else current
    }
}
