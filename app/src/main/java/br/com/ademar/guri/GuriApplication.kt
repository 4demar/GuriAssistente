package br.com.ademar.guri

import android.app.Application
import android.content.ComponentCallbacks2
import br.com.ademar.guri.domain.repository.LocalLlmDataSource
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * Ponto de entrada do grafo Hilt (Requisito 17.3).
 *
 * Implementa [ComponentCallbacks2] e encaminha [onTrimMemory] ao [LocalLlmDataSource], que
 * aplica a política de descarregamento do modelo local (Requisito 7.4).
 *
 * A fonte local é injetada como `dagger.Lazy` para não criar o grafo do modelo local
 * (fonte, gerenciador de modelos, DAO) na inicialização do app. Se o aviso de memória chegar
 * antes de qualquer uso, `get()` cria a fonte, o que é barato: o construtor não carrega modelo,
 * e `onTrimMemory` sem motor carregado não faz nada.
 */
@HiltAndroidApp
class GuriApplication : Application(), ComponentCallbacks2 {

    @Inject
    lateinit var localLlm: dagger.Lazy<LocalLlmDataSource>

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        localLlm.get().onTrimMemory(level)
    }
}
