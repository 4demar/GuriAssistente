package br.com.ademar.kasko.domain.logic

/**
 * Mapeia níveis de `ComponentCallbacks2.onTrimMemory` para a decisão de descarregar o modelo local (7.4).
 *
 * Descarrega em `TRIM_MEMORY_RUNNING_LOW` (10), `TRIM_MEMORY_RUNNING_CRITICAL` (15) e em qualquer nível
 * maior ou igual a `TRIM_MEMORY_UI_HIDDEN` (20). Níveis abaixo de 10 (ex.: `RUNNING_MODERATE` = 5) e
 * os valores entre 11..14 e 16..19 não descarregam.
 */
object TrimMemoryPolicy {
    fun shouldUnload(level: Int): Boolean = level == 10 || level == 15 || level >= 20
}
