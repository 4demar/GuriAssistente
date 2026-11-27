package br.com.ademar.guri

import android.app.Application
import android.content.ComponentCallbacks2
import dagger.hilt.android.HiltAndroidApp

/**
 * Ponto de entrada do grafo Hilt (Requisito 17.3).
 *
 * Implementa [ComponentCallbacks2] para reagir a pressão de memória. O encaminhamento de
 * [onTrimMemory] para o `LocalLlmDataSource` é ligado na tarefa 13.8.
 */
@HiltAndroidApp
class GuriApplication : Application(), ComponentCallbacks2 {

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Tarefa 13.8: localLlm.onTrimMemory(level)
    }
}
