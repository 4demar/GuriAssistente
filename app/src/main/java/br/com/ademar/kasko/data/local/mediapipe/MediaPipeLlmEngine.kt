package br.com.ademar.kasko.data.local.mediapipe

import android.content.Context
import com.google.common.util.concurrent.ListenableFuture
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [LlmEngine] sobre a MediaPipe LLM Inference API (`com.google.mediapipe:tasks-genai` 0.10.29).
 *
 * O construtor carrega o modelo de forma bloqueante via [LlmInference.createFromOptions].
 * Cada [generate] cria uma [LlmInferenceSession] nova e a fecha ao final.
 */
class MediaPipeLlmEngine(
    context: Context,
    modelPath: String,
    maxTokens: Int,
) : LlmEngine {

    private val lock = Any()
    private var inference: LlmInference? = LlmInference.createFromOptions(
        context,
        LlmInference.LlmInferenceOptions.builder()
            .setModelPath(modelPath)
            .setMaxTokens(maxTokens)
            .build(),
    )
    private var activeSession: LlmInferenceSession? = null

    override fun sizeInTokens(text: String): Int = requireInference().sizeInTokens(text)

    override suspend fun generate(prompt: String): String {
        val session = synchronized(lock) {
            val llm = inference ?: throw IllegalStateException("LlmEngine is closed")
            LlmInferenceSession.createFromOptions(
                llm,
                LlmInferenceSession.LlmInferenceSessionOptions.builder().build(),
            ).also { activeSession = it }
        }
        try {
            session.addQueryChunk(prompt)
            return session.generateResponseAsync().await { session.cancelGenerateResponseAsync() }
        } finally {
            synchronized(lock) {
                if (activeSession === session) activeSession = null
            }
            runCatching { session.close() }
        }
    }

    override fun close() {
        val (session, llm) = synchronized(lock) {
            (activeSession to inference).also {
                activeSession = null
                inference = null
            }
        }
        session?.let { s ->
            runCatching { s.cancelGenerateResponseAsync() }
            runCatching { s.close() }
        }
        llm?.close()
    }

    private fun requireInference(): LlmInference =
        synchronized(lock) { inference } ?: throw IllegalStateException("LlmEngine is closed")
}

/** Fábrica padrão que cria [MediaPipeLlmEngine] com o contexto da aplicação. */
class MediaPipeLlmEngineFactory @Inject constructor(
    @ApplicationContext private val context: Context,
) : LlmEngineFactory {
    override fun create(modelPath: String, maxTokens: Int): LlmEngine =
        MediaPipeLlmEngine(context, modelPath, maxTokens)
}

/**
 * Aguarda o [ListenableFuture] sem bloquear a thread. Cancelar a corrotina chama [onCancel]
 * (cancelamento nativo da geração) e cancela o future.
 */
private suspend fun <T> ListenableFuture<T>.await(onCancel: () -> Unit): T =
    suspendCancellableCoroutine { cont ->
        addListener({
            try {
                @Suppress("BlockingMethodInNonBlockingContext")
                cont.resume(get())
            } catch (e: ExecutionException) {
                cont.resumeWithException(e.cause ?: e)
            } catch (e: CancellationException) {
                cont.cancel(e)
            } catch (e: Throwable) {
                cont.resumeWithException(e)
            }
        }, Runnable::run)
        cont.invokeOnCancellation {
            runCatching(onCancel)
            cancel(false)
        }
    }
