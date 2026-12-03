package br.com.ademar.kasko.domain.voice

import kotlinx.coroutines.flow.Flow

/** Detecção da palavra de ativação (Requisito 3). */
interface WakeWordDetector {
    val detections: Flow<WakePhrase>
    fun start()

    /** Libera o microfone em até 1 s. */
    fun stop()
}

/**
 * Controle opcional de pausa do detector enquanto o STT de comando usa o microfone (3.1, 3.8).
 * Implementado por detectores que compartilham o microfone com o STT; o consumidor verifica
 * com `as? WakeWordControl`, sem exigir uma nova ligação no Hilt.
 */
interface WakeWordControl {
    fun pause()
    fun resume()
}

/** Frases de ativação reconhecidas (3.1). */
enum class WakePhrase(val normalized: String) {
    EI_KASKO("ei kasko"),
    E_KASKO("e kasko"),
    HEY_KASKO("hey kasko"),
    FALA_KASKO("fala kasko"),
}
