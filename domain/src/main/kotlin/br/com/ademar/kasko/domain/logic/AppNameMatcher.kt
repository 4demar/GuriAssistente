package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.core.text.TextNormalizer
import br.com.ademar.kasko.domain.model.InstalledApp

/** Resultado da correspondência entre o nome falado e os apps instalados (8.2–8.4). */
sealed interface AppMatch {
    data class Single(val app: InstalledApp) : AppMatch

    /** Rótulos candidatos: no máximo [AppNameMatcher.MAX_CANDIDATES], em ordem alfabética. */
    data class Ambiguous(val candidates: List<String>) : AppMatch

    /** Nenhum app corresponde; [query] é o nome procurado (sem espaços nas extremidades). */
    data class NotFound(val query: String) : AppMatch
}

object AppNameMatcher {

    const val MAX_CANDIDATES = 5

    /**
     * Ordem alfabética: pelo rótulo normalizado (sem acentos/maiúsculas) e, em empate,
     * pelo rótulo original, para que a ordem seja total e determinística.
     */
    val ALPHABETICAL: Comparator<String> =
        compareBy<String> { TextNormalizer.normalize(it) }.thenBy { it }

    /**
     * 8.2–8.4: normaliza (trim, minúsculas, sem acentos); igualdade primeiro, depois "contém".
     * Exatamente um correspondente → [AppMatch.Single]; mais de um → [AppMatch.Ambiguous];
     * nenhum (ou nome vazio) → [AppMatch.NotFound].
     */
    fun match(spoken: String, apps: List<InstalledApp>): AppMatch {
        val query = TextNormalizer.normalize(spoken)
        if (query.isEmpty()) return AppMatch.NotFound(spoken.trim())

        val normalized = apps.map { it to TextNormalizer.normalize(it.label) }
        val equal = normalized.filter { it.second == query }.map { it.first }
        val matches = equal.ifEmpty {
            normalized.filter { it.second.contains(query) }.map { it.first }
        }

        return when (matches.size) {
            0 -> AppMatch.NotFound(spoken.trim())
            1 -> AppMatch.Single(matches.single())
            else -> AppMatch.Ambiguous(
                matches.map { it.label }.sortedWith(ALPHABETICAL).take(MAX_CANDIDATES),
            )
        }
    }
}
