package br.com.ademar.kasko.core.text

import java.text.Normalizer
import java.util.Locale

/**
 * Normalização de texto em Kotlin puro, usada pelo parser offline, pelo casamento de
 * nomes de apps e pela detecção da palavra de ativação.
 *
 * Regras: minúsculas, sem acentos (marcas diacríticas removidas após NFD),
 * qualquer sequência de espaços em branco colapsada em um único espaço, e trim.
 */
object TextNormalizer {

    private val COMBINING_MARKS = Regex("\\p{M}+")
    private val WHITESPACE = Regex("\\s+")

    fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        return decomposed
            .replace(COMBINING_MARKS, "")
            .lowercase(Locale.ROOT)
            .replace(WHITESPACE, " ")
            .trim()
    }
}
