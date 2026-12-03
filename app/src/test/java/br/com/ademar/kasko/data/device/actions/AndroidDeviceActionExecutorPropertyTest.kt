package br.com.ademar.kasko.data.device.actions

import br.com.ademar.kasko.data.device.actions.handlers.DeviceActionHandler
import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.model.Candidate
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.FailureReason
import br.com.ademar.kasko.domain.repository.ActionOrigin
import br.com.ademar.kasko.domain.testing.arb.arbDeviceAction
import br.com.ademar.kasko.domain.testing.arb.arbUnicodeText
import io.kotest.property.Arb
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.enum
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.arbitrary.string
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Teste de propriedade do [AndroidDeviceActionExecutor] com handlers simulados.
 *
 * **Validates: Requirements 8.17, 8.18**
 */
class AndroidDeviceActionExecutorPropertyTest {

    private val iterations = 300

    /** Estado simulado do dispositivo: o que todo handler devolve (ou lança) nesta iteração. */
    private sealed interface HandlerOutcome {
        data class Returns(val result: DeviceActionResult) : HandlerOutcome
        data class Throws(val message: String) : HandlerOutcome
    }

    /** Descrições arbitrárias: vazias, só espaços, Unicode, ASCII e longas (acima de 500). */
    private val arbDescription: Arb<String> = Arb.choice(
        Arb.element("", " ", "\n\t ", "ok"),
        arbUnicodeText(1..200),
        Arb.string(0..800),
        Arb.int(400..900).map { n -> "😀".repeat(n / 2) + "a".repeat(n % 2) },
    )

    private val arbCandidates: Arb<List<Candidate>> = Arb.list(
        arbitrary { Candidate(Arb.string(1..20).bind(), Arb.element(null, "5551999990000").bind()) },
        0..5,
    )

    private val arbOutcome: Arb<HandlerOutcome> = Arb.choice(
        arbDescription.map { HandlerOutcome.Returns(DeviceActionResult.Success(it)) },
        arbitrary {
            HandlerOutcome.Returns(DeviceActionResult.Failure(arbDescription.bind(), Arb.enum<FailureReason>().bind()))
        },
        arbitrary { HandlerOutcome.Returns(DeviceActionResult.Candidates(arbDescription.bind(), arbCandidates.bind())) },
        Arb.string(0..50).map { HandlerOutcome.Throws(it) },
    )

    private fun <A : DeviceAction> handler(outcome: HandlerOutcome) = DeviceActionHandler<A> {
        when (outcome) {
            is HandlerOutcome.Returns -> outcome.result
            is HandlerOutcome.Throws -> throw IllegalStateException(outcome.message)
        }
    }

    private fun executor(outcome: HandlerOutcome) = AndroidDeviceActionExecutor(
        DeviceActionHandlers(
            openApp = handler(outcome),
            battery = handler(outcome),
            network = handler(outcome),
            dateTime = handler(outcome),
            alarm = handler(outcome),
            timer = handler(outcome),
            call = handler(outcome),
            whatsApp = handler(outcome),
            torch = handler(outcome),
            settings = handler(outcome),
        ),
    )

    // Feature: kasko-hybrid-assistant, Property 21: Para qualquer DeviceAction e estado simulado do dispositivo, execute(action, CLOUD) e execute(action, OFFLINE_PARSER) produzem resultados iguais, e a descrição é não vazia e tem no máximo 500 caracteres
    @Test
    fun `resultado e igual para CLOUD e OFFLINE_PARSER e a descricao e valida`(): Unit = runTest {
        checkAll(iterations, arbDeviceAction(), arbOutcome) { action, outcome ->
            val executor = executor(outcome)
            val msg = "action=$action outcome=$outcome"

            val cloud = executor.execute(action, ActionOrigin.CLOUD)
            val offline = executor.execute(action, ActionOrigin.OFFLINE_PARSER)

            assertEquals(cloud, offline, msg)
            val description = cloud.description
            assertTrue(description.isNotBlank(), "descrição vazia: $msg")
            assertTrue(description.length <= ResultDescriptions.MAX_LENGTH, "descrição com ${description.length} caracteres: $msg")
            assertFalse(Character.isHighSurrogate(description.last()), "par substituto cortado: $msg")
        }
    }
}
