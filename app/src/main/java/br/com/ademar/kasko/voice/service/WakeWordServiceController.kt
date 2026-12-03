package br.com.ademar.kasko.voice.service

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Inicia e para a escuta em segundo plano (3.4, 3.6). Interface para os ViewModels não dependerem de `Context`. */
interface WakeWordServiceController {
    /** Chamar com `RECORD_AUDIO` concedida (3.7). */
    fun start()

    fun stop()
}

class AndroidWakeWordServiceController @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : WakeWordServiceController {

    override fun start() = WakeWordForegroundService.start(context)

    override fun stop() = WakeWordForegroundService.stop(context)
}
