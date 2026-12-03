package br.com.ademar.kasko.core.coroutines

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors

/**
 * Dispatchers injetáveis para manter rede, banco, arquivos e inferência fora da thread
 * principal (Requisito 15.9) e permitir substituição por dispatchers de teste.
 */
interface DispatcherProvider {
    val io: CoroutineDispatcher
    val default: CoroutineDispatcher
    val main: CoroutineDispatcher

    /**
     * Dispatcher de uma única thread dedicada ao motor local: a sessão de inferência não é
     * thread-safe, então carga, geração e liberação do modelo rodam sempre em série.
     */
    val localInference: CoroutineDispatcher
}

/** Implementação de produção baseada em [Dispatchers]. */
class DefaultDispatcherProvider : DispatcherProvider {
    override val io: CoroutineDispatcher = Dispatchers.IO
    override val default: CoroutineDispatcher = Dispatchers.Default
    override val main: CoroutineDispatcher = Dispatchers.Main
    override val localInference: CoroutineDispatcher =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, LOCAL_INFERENCE_THREAD_NAME).apply { isDaemon = true }
        }.asCoroutineDispatcher()

    private companion object {
        const val LOCAL_INFERENCE_THREAD_NAME = "kasko-local-inference"
    }
}
