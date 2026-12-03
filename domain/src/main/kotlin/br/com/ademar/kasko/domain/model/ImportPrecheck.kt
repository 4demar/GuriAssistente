package br.com.ademar.kasko.domain.model

/** Resultado das verificações prévias de importação de modelo (12.3–12.5, 15.2–15.4). */
sealed interface ImportPrecheck {
    data object Accept : ImportPrecheck
    data object RequiresSizeConfirmation : ImportPrecheck
    data object InvalidExtension : ImportPrecheck
    data object TooLarge : ImportPrecheck
    data class InsufficientSpace(val requiredBytes: Long) : ImportPrecheck
}
