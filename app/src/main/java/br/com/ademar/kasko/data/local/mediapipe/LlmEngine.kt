package br.com.ademar.kasko.data.local.mediapipe

/**
 * Adaptador sobre o motor de inferência local. Isola a API do MediaPipe do restante do app,
 * permitindo migrar de motor (por exemplo, LiteRT-LM) sem tocar no domínio.
 *
 * Não é seguro para chamadas concorrentes de [generate]; o chamador serializa o acesso.
 */
interface LlmEngine : AutoCloseable {

    /** Número de tokens de [text] segundo o tokenizador do modelo carregado. */
    fun sizeInTokens(text: String): Int

    /**
     * Gera a resposta para [prompt] usando uma sessão nova por pedido.
     * Cancelar a corrotina cancela a geração e fecha a sessão.
     * Exceções do motor são propagadas sem tradução.
     */
    suspend fun generate(prompt: String): String

    /** Fecha a sessão em andamento (se houver) e libera o modelo. Idempotente. */
    override fun close()
}

/** Cria instâncias de [LlmEngine]. */
interface LlmEngineFactory {

    /**
     * Carrega o modelo em [modelPath] com janela de [maxTokens] tokens.
     *
     * Chamada bloqueante (a carga do modelo pode levar dezenas de segundos); execute fora da
     * thread principal. Exceções do motor (arquivo corrompido, incompatível, falta de memória)
     * são propagadas para o chamador classificar.
     */
    fun create(modelPath: String, maxTokens: Int): LlmEngine
}
