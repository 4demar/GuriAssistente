package br.com.ademar.kasko.voice.wakeword

import br.com.ademar.kasko.core.text.TextNormalizer
import br.com.ademar.kasko.domain.voice.WakePhrase

/**
 * Detecta frases de ativação (3.1) em transcrições parciais ou finais do reconhecedor.
 *
 * O texto passa por [TextNormalizer] (minúsculas, sem acentos), a pontuação vira espaço e a
 * comparação é feita por palavras inteiras e consecutivas. Assim "Ei, Kasko!" casa, mas
 * "kaskos" ou "fala kaskinho" não.
 *
 * O reconhecedor pt-BR costuma transcrever "Kasko" com a grafia de palavras comuns
 * ("casco", "kasco", "casko"); essas variantes são tratadas como o nome.
 */
object WakePhraseMatcher {

    private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")

    private const val NAME = "kasko"
    private val NAME_VARIANTS = setOf("casco", "kasco", "casko")

    private val phraseTokens: List<Pair<WakePhrase, List<String>>> =
        WakePhrase.entries.map { it to it.normalized.split(' ') }

    /** Quebra [text] em palavras normalizadas, sem pontuação. */
    fun tokenize(text: String): List<String> =
        TextNormalizer.normalize(text)
            .replace(NON_WORD, " ")
            .trim()
            .split(' ')
            .filter { it.isNotEmpty() }

    /** Retorna a frase de ativação que aparece primeiro em [text], ou `null`. */
    fun match(text: String): WakePhrase? {
        val words = tokenize(text).map { if (it in NAME_VARIANTS) NAME else it }
        if (words.isEmpty()) return null
        for (start in words.indices) {
            for ((phrase, tokens) in phraseTokens) {
                if (start + tokens.size <= words.size &&
                    tokens.indices.all { words[start + it] == tokens[it] }
                ) {
                    return phrase
                }
            }
        }
        return null
    }

    /** Verifica todas as hipóteses do reconhecedor e retorna a primeira frase encontrada. */
    fun matchAny(candidates: Iterable<String>): WakePhrase? =
        candidates.firstNotNullOfOrNull { match(it) }
}
