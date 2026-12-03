package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.logic.ModelImportValidator.FREE_SPACE_MARGIN
import br.com.ademar.kasko.domain.logic.ModelImportValidator.MAX_BYTES
import br.com.ademar.kasko.domain.logic.ModelImportValidator.WARN_BYTES
import br.com.ademar.kasko.domain.model.ImportPrecheck
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ModelImportValidatorTest {

    private val plenty = 10L * 1024 * 1024 * 1024
    private val small = 500L * 1024 * 1024

    @Test
    fun `aceita extensoes task e bin sem diferenciar maiusculas`() {
        listOf("gemma.task", "gemma.bin", "GEMMA.TASK", "Gemma.Bin").forEach {
            assertEquals(ImportPrecheck.Accept, ModelImportValidator.precheck(it, small, plenty), it)
        }
    }

    @Test
    fun `rejeita extensao invalida antes das demais verificacoes`() {
        listOf("gemma.gguf", "gemma", "gemma.task.txt", "task", "gemmabin").forEach {
            assertEquals(ImportPrecheck.InvalidExtension, ModelImportValidator.precheck(it, MAX_BYTES + 1, 0), it)
        }
    }

    @Test
    fun `limite maximo e inclusivo`() {
        assertEquals(ImportPrecheck.RequiresSizeConfirmation, ModelImportValidator.precheck("m.task", MAX_BYTES, plenty))
        assertEquals(ImportPrecheck.TooLarge, ModelImportValidator.precheck("m.task", MAX_BYTES + 1, plenty))
    }

    @Test
    fun `tamanho excessivo tem prioridade sobre espaco insuficiente`() {
        assertEquals(ImportPrecheck.TooLarge, ModelImportValidator.precheck("m.bin", MAX_BYTES + 1, 0))
    }

    @Test
    fun `espaco livre exige tamanho mais margem de 200 MiB`() {
        val required = small + FREE_SPACE_MARGIN
        assertEquals(ImportPrecheck.InsufficientSpace(required), ModelImportValidator.precheck("m.task", small, required - 1))
        assertEquals(ImportPrecheck.Accept, ModelImportValidator.precheck("m.task", small, required))
    }

    @Test
    fun `espaco insuficiente tem prioridade sobre alerta de tamanho`() {
        val size = WARN_BYTES + 1
        assertEquals(ImportPrecheck.InsufficientSpace(size + FREE_SPACE_MARGIN), ModelImportValidator.precheck("m.task", size, size))
    }

    @Test
    fun `alerta somente acima de 1,2 GiB`() {
        assertEquals(ImportPrecheck.Accept, ModelImportValidator.precheck("m.task", WARN_BYTES, plenty))
        assertEquals(ImportPrecheck.RequiresSizeConfirmation, ModelImportValidator.precheck("m.task", WARN_BYTES + 1, plenty))
    }
}
