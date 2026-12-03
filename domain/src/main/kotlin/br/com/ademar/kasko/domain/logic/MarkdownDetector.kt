package br.com.ademar.kasko.domain.logic

/**
 * Regras de remoção de Markdown compartilhadas entre [MarkdownDetector] e
 * [MarkdownResponseSanitizer]. Cada regra atua sobre uma única linha e, quando casa,
 * sempre remove ao menos um caractere de marcação (o texto encolhe ou perde um `|`).
 * Isso garante que a aplicação repetida termina.
 */
internal object MarkdownRules {

    private data class Rule(val regex: Regex, val replacement: String)

    private val rules: List<Rule> = listOf(
        // 1. Cercas de bloco de código: a linha da cerca some, o conteúdo fica.
        Rule(Regex("""^\s*(`{3,}|~{3,})[\w+#.-]*\s*$"""), ""),
        // 2. Código inline: mantém o conteúdo; sobras de ``` são removidas.
        Rule(Regex("""(`+)(.+?)\1"""), "$2"),
        Rule(Regex("""`{3,}"""), ""),
        // 3. Links [texto](endereço) → texto.
        Rule(Regex("""\[([^\[\]]*)]\(([^()\s]*)\)"""), "$1"),
        // 4. Cabeçalhos.
        Rule(Regex("""^\s*#{1,6}(\s+|$)"""), ""),
        // 5. Marcadores de lista.
        Rule(Regex("""^\s*([-*+•]|\d+[.)])\s+"""), ""),
        // 6. Linhas separadoras de tabela (e réguas horizontais "---").
        Rule(Regex("""^\s*\|?\s*:?-{3,}:?\s*(\|\s*:?-{3,}:?\s*)*\|?\s*$"""), ""),
        // 7. Delimitadores de coluna de tabela viram espaço.
        Rule(Regex("""\|"""), " "),
        // 8. Ênfase pareada, com delimitadores encostados no conteúdo.
        Rule(Regex("""\*\*(?=\S)(.+?)(?<=\S)\*\*"""), "$1"),
        Rule(Regex("""(?<![\p{L}\p{N}_])__(?=\S)(.+?)(?<=\S)__(?![\p{L}\p{N}_])"""), "$1"),
        Rule(Regex("""\*(?=\S)(.+?)(?<=\S)\*"""), "$1"),
        Rule(Regex("""(?<![\p{L}\p{N}_])_(?=\S)(.+?)(?<=\S)_(?![\p{L}\p{N}_])"""), "$1"),
        // 9. Sobras isoladas de negrito ("**").
        Rule(Regex("""\*{2,}"""), ""),
    )

    private val whitespaceRun = Regex("""[ \t]+""")

    /** Aplica todas as regras uma vez, na ordem do design. */
    fun stripOnce(line: String): String =
        rules.fold(line) { acc, rule -> rule.regex.replace(acc, rule.replacement) }

    /** Colapsa espaços e tabulações e apara as bordas. */
    fun normalizeSpaces(line: String): String = whitespaceRun.replace(line, " ").trim()
}

/** Predicado que define "texto com Markdown" usando as mesmas expressões do sanitizador. */
object MarkdownDetector {
    fun containsMarkdown(text: String): Boolean =
        text.split('\n').any { MarkdownRules.stripOnce(it) != it }
}
