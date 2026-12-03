package br.com.ademar.kasko.data.cloud.gemini

import kotlinx.serialization.json.Json

/**
 * Constantes do cliente REST do Gemini (Requisitos 5.1, 5.2).
 *
 * O id do modelo fica numa constante única para facilitar a troca quando o Google
 * passar a rotear pedidos do 2.5 Flash para modelos mais novos.
 */
object GeminiConfig {
    const val MODEL_ID = "gemini-2.5-flash"
    const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
    const val CLOUD_TIMEOUT_MS = 5_000L
    const val THINKING_BUDGET = 0
    const val MAX_TOOL_CALLS = 5

    /** URL completa do endpoint `generateContent` do modelo configurado. */
    const val GENERATE_CONTENT_URL = "$BASE_URL/models/$MODEL_ID:generateContent"
}

/**
 * Configuração de [Json] usada para a API Gemini.
 *
 * - `ignoreUnknownKeys`: campos novos da API não quebram o parse.
 * - `explicitNulls = false`: campos nulos não são enviados.
 * - `encodeDefaults = true`: `toolConfig` e `generationConfig` têm valor padrão e
 *   precisam ir no corpo do pedido.
 */
val GeminiJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}
