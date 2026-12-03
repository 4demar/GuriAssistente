package br.com.ademar.kasko.voice.tts

import br.com.ademar.kasko.domain.voice.VoiceInfo

/** Resultado da escolha de voz feita pelo [MaleVoiceSelector]. */
sealed interface VoiceSelection {
    /** Voz `pt-BR` identificada como masculina (4.1). */
    data class Male(val voice: VoiceInfo) : VoiceSelection

    /** Nenhuma masculina: voz `pt-BR` padrão do dispositivo (4.2). */
    data class DefaultFallback(val voice: VoiceInfo) : VoiceSelection

    /** Nenhuma voz `pt-BR` instalada (4.3). */
    data object NoPtBrVoice : VoiceSelection
}

/**
 * Escolhe a voz do TTS em Kotlin puro (testável na JVM), sem depender de `android.speech.tts`.
 *
 * Uma voz é masculina se `features` contém [MALE_FEATURES] ou se o nome contém um dos
 * [nameMarkers]. Marcadores só com letras e dígitos (ex.: `"male"`, `"ptd"`) precisam casar
 * com um trecho inteiro do nome separado por caracteres não alfanuméricos, para que `"male"`
 * não case com `"female"`; marcadores com separadores (ex.: `"-m-"`) casam por substring.
 * Entre candidatas, vozes que não exigem rede vêm primeiro; o resto mantém a ordem recebida.
 */
class MaleVoiceSelector(
    nameMarkers: Collection<String> = DEFAULT_NAME_MARKERS,
) {
    private val markers: List<String> = nameMarkers.map { it.lowercase() }.filter { it.isNotBlank() }

    /**
     * @param voices vozes instaladas no dispositivo.
     * @param defaultVoice voz padrão do motor, usada como fallback quando for `pt-BR`.
     */
    fun select(voices: Collection<VoiceInfo>, defaultVoice: VoiceInfo? = null): VoiceSelection {
        // Vozes listadas mas ainda não baixadas falham no setVoice/speak.
        val ptBr = voices.filter { isPtBr(it.locale) && NOT_INSTALLED !in it.features }
        if (ptBr.isEmpty()) {
            return if (defaultVoice != null && isPtBr(defaultVoice.locale)) {
                VoiceSelection.DefaultFallback(defaultVoice)
            } else {
                VoiceSelection.NoPtBrVoice
            }
        }
        ptBr.filter(::isMale).preferOffline().firstOrNull()?.let { return VoiceSelection.Male(it) }

        val fallback = defaultVoice?.takeIf { isPtBr(it.locale) } ?: ptBr.preferOffline().first()
        return VoiceSelection.DefaultFallback(fallback)
    }

    fun isMale(voice: VoiceInfo): Boolean {
        if (voice.features.any { it.trim().lowercase() in MALE_FEATURES }) return true
        val name = voice.name.lowercase()
        val tokens = name.split(NON_ALPHANUMERIC).toSet()
        return markers.any { marker ->
            if (marker.all(Char::isLetterOrDigit)) marker in tokens else name.contains(marker)
        }
    }

    private fun List<VoiceInfo>.preferOffline(): List<VoiceInfo> = sortedBy { it.isNetworkRequired }

    companion object {
        /** Marcadores conhecidos de vozes masculinas `pt-BR` (Google TTS usa `ptd`/`pte`). */
        val DEFAULT_NAME_MARKERS: List<String> = listOf("male", "-m-", "ptd", "pte")

        private val MALE_FEATURES = setOf("gender=male", "male")
        private val NON_ALPHANUMERIC = Regex("[^a-z0-9]+")

        /** Mesmo valor de `TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED`. */
        private const val NOT_INSTALLED = "notInstalled"

        /**
         * Aceita `pt-BR`, `pt_BR`, códigos ISO3 (`por-BRA`, usados por alguns motores) e
         * variações de caixa; ignora extensões (`pt-BR-x-...`).
         */
        fun isPtBr(locale: String): Boolean {
            val parts = locale.trim().lowercase().split('-', '_')
            return parts.size >= 2 && parts[0] in setOf("pt", "por") && parts[1] in setOf("br", "bra")
        }
    }
}
