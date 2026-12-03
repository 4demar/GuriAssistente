package br.com.ademar.kasko.data.cloud.gemini

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.URLProtocol
import io.ktor.serialization.kotlinx.json.json
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/** Lançada antes do envio quando um pedido não usa HTTPS (Requisito 16.4). */
class CleartextRequestRejectedException(host: String) :
    SSLException("Pedido sem HTTPS rejeitado para o host $host")

/**
 * Plugin que aborta, antes de chegar ao engine, qualquer pedido cujo protocolo não seja HTTPS.
 * A exceção é uma [SSLException], logo é mapeada para `FallbackCause.SSL`.
 */
val HttpsOnly = createClientPlugin("HttpsOnly") {
    onRequest { request, _ ->
        if (request.url.protocol != URLProtocol.HTTPS) {
            throw CleartextRequestRejectedException(request.url.host)
        }
    }
}

/** Timeouts do OkHttp. Folgados: o prazo de 5 s é aplicado pelo repositório e o teste de conexão usa 15 s. */
object GeminiHttpTimeouts {
    const val CONNECT_MS = 15_000L
    const val READ_MS = 15_000L
    const val WRITE_MS = 15_000L
    const val CALL_MS = 20_000L
}

/** Engine OkHttp padrão do cliente Gemini. O tráfego em texto puro também é bloqueado pelo `network_security_config`. */
fun createGeminiOkHttpEngine(): HttpClientEngine = OkHttp.create {
    config {
        connectTimeout(GeminiHttpTimeouts.CONNECT_MS, TimeUnit.MILLISECONDS)
        readTimeout(GeminiHttpTimeouts.READ_MS, TimeUnit.MILLISECONDS)
        writeTimeout(GeminiHttpTimeouts.WRITE_MS, TimeUnit.MILLISECONDS)
        callTimeout(GeminiHttpTimeouts.CALL_MS, TimeUnit.MILLISECONDS)
        retryOnConnectionFailure(false)
        followRedirects(false)
        followSslRedirects(false)
    }
}

/**
 * Cria o [HttpClient] da API Gemini.
 *
 * - `expectSuccess = false`: o status é tratado por [GeminiErrorMapper].
 * - Protocolo padrão HTTPS e plugin [HttpsOnly] que rejeita `http://` antes do envio.
 * - Sem plugin `Logging`: cabeçalhos (com a API Key) e corpos nunca são registrados.
 *
 * @param engine permite injetar o `MockEngine` nos testes.
 */
fun createGeminiHttpClient(engine: HttpClientEngine = createGeminiOkHttpEngine()): HttpClient =
    HttpClient(engine) {
        expectSuccess = false
        followRedirects = false
        defaultRequest { url.protocol = URLProtocol.HTTPS }
        install(HttpsOnly)
        install(ContentNegotiation) { json(GeminiJson) }
    }
