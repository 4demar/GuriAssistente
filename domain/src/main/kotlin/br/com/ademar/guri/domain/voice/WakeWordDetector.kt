package br.com.ademar.guri.domain.voice

import kotlinx.coroutines.flow.Flow

/** Detecção da palavra de ativação (Requisito 3). */
interface WakeWordDetector {
    val detections: Flow<WakePhrase>
    fun start()

    /** Libera o microfone em até 1 s. */
    fun stop()
}

/** Frases de ativação reconhecidas (3.1). */
enum class WakePhrase(val normalized: String) {
    EI_GURI("ei guri"),
    E_GURI("e guri"),
    HEY_GURI("hey guri"),
    FALA_GURI("fala guri"),
}
