package br.com.ademar.kasko.domain.model

/**
 * Definição de ferramenta (Tool_Definition) independente de provedor. A camada de dados
 * converte para `functionDeclarations` do Gemini.
 */
data class ToolDefinition(
    val name: String,
    val description: String,
    val parameters: List<ToolParameter> = emptyList(),
) {
    val requiredParameters: List<String> get() = parameters.filter { it.required }.map { it.name }
}

data class ToolParameter(
    val name: String,
    val type: ToolParameterType,
    val description: String? = null,
    val required: Boolean = false,
    /** Valores permitidos para parâmetros do tipo STRING com enumeração (ex.: `screen`). */
    val enumValues: List<String> = emptyList(),
)

enum class ToolParameterType { STRING, INTEGER, BOOLEAN }
