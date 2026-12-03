package br.com.ademar.kasko.voice.stt

import android.speech.SpeechRecognizer
import br.com.ademar.kasko.domain.voice.SttErrorType

/**
 * Converte os códigos de erro de [SpeechRecognizer] em [SttErrorType] (Requisito 2.4, 2.5).
 *
 * Função pura: as constantes de [SpeechRecognizer] são inteiros em tempo de compilação, então a
 * função roda na JVM sem Android.
 */
internal fun mapSpeechRecognizerError(code: Int): SttErrorType = when (code) {
    SpeechRecognizer.ERROR_NO_MATCH -> SttErrorType.NO_MATCH
    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SttErrorType.SPEECH_TIMEOUT
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SttErrorType.PERMISSION
    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
    -> SttErrorType.UNAVAILABLE
    // Rede, áudio, servidor, cliente, ocupado, excesso de requisições, desconexão etc.
    else -> SttErrorType.SERVICE
}

/**
 * Indica se [locale] (ex.: `"pt-BR"`) está entre as tags BCP-47 em [languageTags].
 * Compara sem diferenciar maiúsculas e aceita `_` ou `-` como separador.
 */
internal fun containsLocale(languageTags: Collection<String>, locale: String): Boolean {
    val wanted = normalizeTag(locale)
    return languageTags.any { normalizeTag(it) == wanted }
}

private fun normalizeTag(tag: String): String = tag.trim().replace('_', '-').lowercase()
