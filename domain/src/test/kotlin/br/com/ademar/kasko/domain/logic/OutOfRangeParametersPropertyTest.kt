package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.FailureReason
import br.com.ademar.kasko.domain.testing.arb.arbValidDeviceAction
import io.kotest.common.ExperimentalKotest
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

// Feature: kasko-hybrid-assistant, Property 17: Parâmetros fora dos limites são rejeitados
/**
 * **Validates: Requirements 8.7, 8.20, 9.8**
 */
@OptIn(ExperimentalKotest::class)
class OutOfRangeParametersPropertyTest {

    private val config = PropTestConfig(iterations = 200)
    private val parser = RegexOfflineIntentParser()
    private val now = LocalDateTime.of(2025, 1, 15, 10, 0)

    private data class Phrase(val text: String, val expected: ParseResult.InvalidParameter)

    private fun alarm(param: String) = ParseResult.InvalidParameter("set_alarm", param, InvalidReason.OUT_OF_RANGE)
    private val timer = ParseResult.InvalidParameter("set_timer", "duration_seconds", InvalidReason.OUT_OF_RANGE)

    private val arbOutOfRangePhrase: Arb<Phrase> = Arb.choice(
        arbitrary {
            val h = Arb.int(25..99).bind()
            val form = Arb.element("alarme às ${h}h", "alarme às $h horas", "cria um alarme para ${h}h").bind()
            Phrase(form, alarm(DeviceActionValidator.PARAM_HOUR))
        },
        arbitrary {
            val h = Arb.int(24..999).bind()
            val m = Arb.int(0..59).bind()
            Phrase("alarme às $h:${m.toString().padStart(2, '0')}", alarm(DeviceActionValidator.PARAM_HOUR))
        },
        arbitrary {
            val h = Arb.int(0..23).bind()
            val m = Arb.int(60..99).bind()
            Phrase("alarme às $h:$m", alarm(DeviceActionValidator.PARAM_MINUTE))
        },
        arbitrary {
            val n = Arb.int(25..999).bind()
            Phrase(Arb.element("timer de $n horas", "temporizador de $n horas").bind(), timer)
        },
        arbitrary {
            val s = Arb.int(86_401..9_999_999).bind()
            Phrase("timer de $s segundos", timer)
        },
        arbitrary {
            Phrase(Arb.element("timer de 0 segundos", "timer de 0 minutos", "timer de 0 horas").bind(), timer)
        },
    )

    private val arbOutOfRangeAction: Arb<Pair<DeviceAction, String>> = Arb.choice(
        arbitrary {
            val h = Arb.choice(Arb.int(-1_000..-1), Arb.int(24..1_000)).bind()
            DeviceAction.SetAlarm(h, Arb.int(0..59).bind()) to DeviceActionValidator.PARAM_HOUR
        },
        arbitrary {
            val m = Arb.choice(Arb.int(-1_000..-1), Arb.int(60..1_000)).bind()
            DeviceAction.SetAlarm(Arb.int(0..23).bind(), m) to DeviceActionValidator.PARAM_MINUTE
        },
        arbitrary {
            val d = Arb.choice(Arb.int(Int.MIN_VALUE..0), Arb.int(86_401..Int.MAX_VALUE)).bind()
            DeviceAction.SetTimer(d) to DeviceActionValidator.PARAM_DURATION
        },
    )

    @Test
    fun `parser rejeita horarios e duracoes fora dos limites com OUT_OF_RANGE`() = runTest {
        checkAll(config, arbOutOfRangePhrase) { p ->
            assertEquals(p.expected, parser.parse(p.text, now), p.text)
        }
    }

    @Test
    fun `validador rejeita parametros fora dos limites indicando o parametro`() = runTest {
        checkAll(config, arbOutOfRangeAction) { (action, param) ->
            assertEquals(
                ValidationResult.Invalid(param, FailureReason.INVALID_PARAMETER),
                DeviceActionValidator.validate(action),
                action.toString(),
            )
        }
    }

    @Test
    fun `validador aceita parametros dentro dos limites e rotulo de ate 100 caracteres`() = runTest {
        checkAll(config, arbValidDeviceAction()) { action ->
            assertEquals(ValidationResult.Valid, DeviceActionValidator.validate(action), action.toString())
        }
        checkAll(config, Arb.int(0..DeviceActionValidator.MAX_LABEL_LENGTH)) { n ->
            val label = "x".repeat(n)
            assertEquals(ValidationResult.Valid, DeviceActionValidator.validate(DeviceAction.SetAlarm(23, 59, label)))
            assertEquals(ValidationResult.Valid, DeviceActionValidator.validate(DeviceAction.SetTimer(86_400, label)))
        }
    }
}
