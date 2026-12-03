package br.com.ademar.kasko.core.log

import android.util.Log

/** Nível de log independente de `android.util.Log`, para testes na JVM. */
enum class LogLevel { DEBUG, INFO, WARN, ERROR }

/** Destino final das linhas de log. */
fun interface LogSink {
    fun write(level: LogLevel, tag: String, message: String, throwable: Throwable?)
}

/** Encaminha para o Logcat. */
object AndroidLogSink : LogSink {
    override fun write(level: LogLevel, tag: String, message: String, throwable: Throwable?) {
        when (level) {
            LogLevel.DEBUG -> Log.d(tag, message, throwable)
            LogLevel.INFO -> Log.i(tag, message, throwable)
            LogLevel.WARN -> Log.w(tag, message, throwable)
            LogLevel.ERROR -> Log.e(tag, message, throwable)
        }
    }
}

/**
 * Único ponto de log do app (Requisito 16.2).
 *
 * Contrato de uso: `message` descreve o evento; dados da conversa (texto do usuário ou do
 * modelo) e outros valores sensíveis vão em `sensitive`. Em release:
 * - `sensitive` é descartado e o nível DEBUG é suprimido;
 * - API Keys e números de telefone que vazarem em `message` são mascarados;
 * - o [Throwable] não é repassado (mensagem e stack trace podem conter dados); registra-se
 *   apenas o nome da classe da exceção.
 * Em debug tudo é registrado sem alteração.
 */
class SafeLogger(
    private val isDebugBuild: Boolean,
    private val sink: LogSink,
) {

    fun d(tag: String, message: String, sensitive: String? = null) =
        log(LogLevel.DEBUG, tag, message, null, sensitive)

    fun i(tag: String, message: String, sensitive: String? = null) =
        log(LogLevel.INFO, tag, message, null, sensitive)

    fun w(tag: String, message: String, throwable: Throwable? = null, sensitive: String? = null) =
        log(LogLevel.WARN, tag, message, throwable, sensitive)

    fun e(tag: String, message: String, throwable: Throwable? = null, sensitive: String? = null) =
        log(LogLevel.ERROR, tag, message, throwable, sensitive)

    private fun log(
        level: LogLevel,
        tag: String,
        message: String,
        throwable: Throwable?,
        sensitive: String?,
    ) {
        if (isDebugBuild) {
            val full = if (sensitive == null) message else "$message | $sensitive"
            sink.write(level, tag, full, throwable)
            return
        }
        if (level == LogLevel.DEBUG) return
        val safe = buildString {
            append(redact(message))
            if (throwable != null) append(" [").append(throwable.javaClass.simpleName).append(']')
        }
        sink.write(level, tag, safe, null)
    }

    companion object {
        const val REDACTED = "<redacted>"

        // Chaves do Google AI Studio têm o prefixo "AIza".
        private val GOOGLE_API_KEY = Regex("""AIza[0-9A-Za-z_\-]{20,}""")

        // Chave passada como parâmetro ou cabeçalho.
        private val KEY_PARAM = Regex("""(?i)(key=|x-goog-api-key\s*[:=]\s*)[^&\s"']+""")

        // Sequência com 8 ou mais dígitos, admitindo +, espaços, parênteses, pontos e hífens.
        private val PHONE_CANDIDATE = Regex("""\+?\d[\d\s().\-]{6,}\d""")
        private const val MIN_PHONE_DIGITS = 8

        /** Mascara API Keys e números de telefone em [text]. */
        fun redact(text: String): String {
            var result = GOOGLE_API_KEY.replace(text, REDACTED)
            result = KEY_PARAM.replace(result) { it.groupValues[1] + REDACTED }
            result = PHONE_CANDIDATE.replace(result) { match ->
                if (match.value.count(Char::isDigit) >= MIN_PHONE_DIGITS) REDACTED else match.value
            }
            return result
        }
    }
}
