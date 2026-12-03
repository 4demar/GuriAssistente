package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.ImportPrecheck
import io.kotest.common.ExperimentalKotest
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// Feature: kasko-hybrid-assistant, Property 26: Pré-verificação de importação de modelo
/**
 * Para qualquer nome de arquivo, tamanho e espaço livre, `precheck` segue a ordem
 * extensão → tamanho máximo → espaço livre → alerta de tamanho → aceite.
 *
 * **Validates: Requirements 12.3, 12.4, 12.5, 15.2, 15.3, 15.4**
 */
@OptIn(ExperimentalKotest::class)
class ModelImportPrecheckPropertyTest {

    // Valores literais do requisito, independentes das constantes da implementação.
    private val max = 1_610_612_736L      // 1,5 GiB
    private val warn = 1_288_490_189L     // 1,2 GiB
    private val margin = 209_715_200L     // 200 MiB

    private val arbBaseName: Arb<String> = Arb.element("modelo", "gemma3-1b-it-int4", "Meu Modelo", "a.b", "", ".", "x.task.")

    /** Alterna maiúsculas/minúsculas de cada caractere. */
    private fun randomCase(s: String): Arb<String> = arbitrary {
        s.map { if (Arb.boolean().bind()) it.uppercaseChar() else it }.joinToString("")
    }

    private val arbValidName: Arb<String> = arbitrary {
        arbBaseName.bind() + randomCase(Arb.element(".task", ".bin").bind()).bind()
    }

    private val arbInvalidName: Arb<String> = arbitrary {
        arbBaseName.bind() + Arb.element(
            "", ".tsk", ".tasks", ".bins", ".txt", ".gguf", ".task.zip", ".bin.tmp", "task", "bin", ".TASK ", ".bi n",
        ).bind()
    }

    private val arbName: Arb<String> = Arb.choice(arbValidName, arbValidName, arbInvalidName)

    private fun near(center: Long, span: Long = 3): Arb<Long> = Arb.long(center - span..center + span)

    private val arbSize: Arb<Long> = Arb.choice(
        near(max),
        near(warn),
        Arb.long(0L..10L),
        Arb.long(0L..3L * (1L shl 30)),
        Arb.long(warn..max),
    )

    private data class Sample(val name: String, val size: Long, val free: Long)

    private val arbSample: Arb<Sample> = arbitrary {
        val name = arbName.bind()
        val size = arbSize.bind()
        val free = Arb.choice(
            near(size + margin),
            Arb.long(0L..4L * (1L shl 30)),
            Arb.long(size + margin..Long.MAX_VALUE / 2),
        ).bind().coerceAtLeast(0L)
        Sample(name, size, free)
    }

    private fun expected(name: String, size: Long, free: Long): ImportPrecheck {
        val lower = name.lowercase()
        val validExt = lower.endsWith(".task") || lower.endsWith(".bin")
        return when {
            !validExt -> ImportPrecheck.InvalidExtension
            size > max -> ImportPrecheck.TooLarge
            free < size + margin -> ImportPrecheck.InsufficientSpace(size + margin)
            size > warn -> ImportPrecheck.RequiresSizeConfirmation
            else -> ImportPrecheck.Accept
        }
    }

    @Test
    fun `precheck matches the specified decision order`(): Unit = runBlocking {
        checkAll(PropTestConfig(iterations = 1_000), arbSample) { (name, size, free) ->
            assertEquals(expected(name, size, free), ModelImportValidator.precheck(name, size, free)) {
                "name='$name' size=$size free=$free"
            }
        }
    }

    @Test
    fun `constants match the requirement values`() {
        assertEquals(max, ModelImportValidator.MAX_BYTES)
        assertEquals(warn, ModelImportValidator.WARN_BYTES)
        assertEquals(margin, ModelImportValidator.FREE_SPACE_MARGIN)
    }

    @Test
    fun `extension check is case insensitive for every casing`(): Unit = runBlocking {
        checkAll(PropTestConfig(iterations = 200), arbValidName, Arb.int(0..1_000)) { name, size ->
            val result = ModelImportValidator.precheck(name, size.toLong(), Long.MAX_VALUE / 2)
            assertEquals(ImportPrecheck.Accept, result) { "name='$name'" }
        }
    }
}
