package br.com.ademar.kasko.voice.stt

import android.speech.SpeechRecognizer
import br.com.ademar.kasko.domain.voice.SttErrorType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Validates: Requirements 2.4, 2.5, 2.6 */
class SttErrorMappingTest {

    @Test
    fun `no match and speech timeout keep their own types`() {
        assertEquals(SttErrorType.NO_MATCH, mapSpeechRecognizerError(SpeechRecognizer.ERROR_NO_MATCH))
        assertEquals(SttErrorType.SPEECH_TIMEOUT, mapSpeechRecognizerError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
    }

    @Test
    fun `missing permission maps to PERMISSION`() {
        assertEquals(
            SttErrorType.PERMISSION,
            mapSpeechRecognizerError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS),
        )
    }

    @Test
    fun `unsupported or unavailable language maps to UNAVAILABLE`() {
        assertEquals(SttErrorType.UNAVAILABLE, mapSpeechRecognizerError(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED))
        assertEquals(SttErrorType.UNAVAILABLE, mapSpeechRecognizerError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE))
    }

    @Test
    fun `network, audio, server, client and busy errors map to SERVICE`() {
        listOf(
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_AUDIO,
            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_CLIENT,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_TOO_MANY_REQUESTS,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
        ).forEach { code -> assertEquals(SttErrorType.SERVICE, mapSpeechRecognizerError(code), "code $code") }
    }

    @Test
    fun `unknown codes map to SERVICE`() {
        assertEquals(SttErrorType.SERVICE, mapSpeechRecognizerError(999))
        assertEquals(SttErrorType.SERVICE, mapSpeechRecognizerError(-1))
    }

    @Test
    fun `locale match ignores case and separator`() {
        assertTrue(containsLocale(listOf("en-US", "pt-BR"), "pt-BR"))
        assertTrue(containsLocale(listOf("pt_br"), "pt-BR"))
        assertFalse(containsLocale(listOf("pt-PT", "en-US"), "pt-BR"))
        assertFalse(containsLocale(emptyList(), "pt-BR"))
    }
}
