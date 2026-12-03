package br.com.ademar.kasko.data.device.actions.handlers

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Inicia Activities a partir do `ApplicationContext`, sempre com `FLAG_ACTIVITY_NEW_TASK`.
 *
 * Em vez de `resolveActivity` (sujeito à visibilidade de pacotes do Android 11+), tenta
 * iniciar e trata `ActivityNotFoundException`/`SecurityException` como "não disponível".
 */
@Singleton
class ActivityLauncher @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    /** true se a Activity foi iniciada. */
    fun start(intent: Intent): Boolean = try {
        context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /** Tenta os intents em ordem; devolve o índice do primeiro iniciado ou null se nenhum abriu. */
    fun startFirst(intents: List<Intent>): Int? = IntentFallback.firstSuccessfulIndex(intents, ::start)
}

/** Lógica pura da cadeia de fallback, separada para teste na JVM. */
object IntentFallback {
    fun <T> firstSuccessfulIndex(candidates: List<T>, attempt: (T) -> Boolean): Int? {
        for ((index, candidate) in candidates.withIndex()) {
            if (attempt(candidate)) return index
        }
        return null
    }
}
