package br.com.ademar.kasko.data.device.contacts

import br.com.ademar.kasko.core.text.TextNormalizer
import br.com.ademar.kasko.domain.model.CallTarget
import br.com.ademar.kasko.domain.model.Candidate

/** Resultado da busca de um nome nos contatos (8.10, 8.19). */
sealed interface ContactMatch {
    /** Exatamente um contato com um único número. */
    data class Single(val target: CallTarget) : ContactMatch

    /** Mais de um contato ou número: até [ContactMatcher.MAX_CANDIDATES], em ordem alfabética. */
    data class Ambiguous(val candidates: List<Candidate>) : ContactMatch

    /** Nenhum contato corresponde; [query] é o nome procurado, aparado. */
    data class NotFound(val query: String) : ContactMatch
}

/**
 * Casa o nome falado com os números da agenda, em Kotlin puro.
 *
 * Mesma regra do `AppNameMatcher`: nomes normalizados com [TextNormalizer] (minúsculas, sem
 * acentos, espaços colapsados); igualdade primeiro e, só se nenhuma igualdade existir, "contém".
 * Entradas repetidas (mesmo nome normalizado e mesmos dígitos, comum quando a agenda junta
 * contas diferentes) contam uma vez.
 */
object ContactMatcher {

    const val MAX_CANDIDATES = 5

    /** Nome normalizado, depois nome original, depois número: ordem total e determinística. */
    private val ALPHABETICAL: Comparator<ContactPhone> =
        compareBy<ContactPhone> { TextNormalizer.normalize(it.displayName) }
            .thenBy { it.displayName }
            .thenBy { it.number }

    fun match(spokenName: String, phones: List<ContactPhone>): ContactMatch {
        val query = TextNormalizer.normalize(spokenName)
        if (query.isEmpty()) return ContactMatch.NotFound(spokenName.trim())

        val entries = phones
            .map { ContactPhone(it.displayName.trim(), it.number.trim()) }
            .filter { it.displayName.isNotEmpty() && it.number.any(Char::isDigit) }
            .map { it to TextNormalizer.normalize(it.displayName) }

        val equal = entries.filter { it.second == query }
        val matches = equal.ifEmpty { entries.filter { it.second.contains(query) } }
            .distinctBy { (phone, normalizedName) -> normalizedName to phone.number.filter(Char::isDigit) }
            .map { it.first }

        return when (matches.size) {
            0 -> ContactMatch.NotFound(spokenName.trim())
            1 -> matches.single().let { ContactMatch.Single(CallTarget(it.displayName, it.number)) }
            else -> ContactMatch.Ambiguous(
                matches.sortedWith(ALPHABETICAL)
                    .take(MAX_CANDIDATES)
                    .map { Candidate(label = it.displayName, phoneNumber = it.number) },
            )
        }
    }
}
