package br.com.ademar.kasko.domain.repository

import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.model.FallbackCause
import br.com.ademar.kasko.domain.model.ToolDefinition

interface CloudLlmDataSource {
    /**
     * Executa o pedido completo, incluindo o laço de Function Calling (máx. 5 chamadas).
     * Lança CancellationException quando cancelado pelo timeout do repositório.
     */
    suspend fun generate(request: CloudRequest): CloudResult

    /** Pedido mínimo para "testar conexão" (11.4); não altera o ApiKeyStore. */
    suspend fun testConnection(apiKey: String): ConnectionTestResult
}

data class CloudRequest(
    val apiKey: String,
    /** Persona_Prompt. */
    val systemInstruction: String,
    /** Toda a Conversation_Memory, em ordem cronológica (inclui o pedido atual). */
    val history: List<ChatMessage>,
    /** Uma por Device_Action. */
    val tools: List<ToolDefinition>,
) {
    /** Evita expor a chave em logs (16.2). */
    override fun toString(): String =
        "CloudRequest(apiKey=***, history=${history.size} msgs, tools=${tools.size})"
}

sealed interface CloudResult {
    data class Success(val text: String) : CloudResult
    data class Failure(val cause: FallbackCause) : CloudResult
    data object ToolLoopLimitExceeded : CloudResult
}

enum class ConnectionTestResult { SUCCESS, INVALID_KEY, RATE_LIMITED, NO_NETWORK, SERVER_ERROR }
