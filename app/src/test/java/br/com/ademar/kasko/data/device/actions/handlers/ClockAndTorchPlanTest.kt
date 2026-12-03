package br.com.ademar.kasko.data.device.actions.handlers

import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.FailureReason
import io.kotest.property.Arb
import io.kotest.property.arbitrary.bind
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.orNull
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ClockIntentPlanTest {

    @Test
    fun `alarme com hora, minuto e rotulo aparado`() {
        val spec = ClockIntentPlan.alarm(DeviceAction.SetAlarm(7, 30, "  Academia "))
        assertEquals("android.intent.action.SET_ALARM", spec.action)
        assertEquals(
            mapOf<String, Any>(
                "android.intent.extra.alarm.HOUR" to 7,
                "android.intent.extra.alarm.MINUTES" to 30,
                "android.intent.extra.alarm.MESSAGE" to "Academia",
            ),
            spec.extras,
        )
    }

    @Test
    fun `alarme sem rotulo ou com rotulo em branco nao envia MESSAGE`() {
        listOf(null, "", "   ").forEach { label ->
            val extras = ClockIntentPlan.alarm(DeviceAction.SetAlarm(0, 0, label)).extras
            assertFalse(extras.containsKey("android.intent.extra.alarm.MESSAGE"), "label=$label")
        }
    }

    @Test
    fun `timer com duracao, rotulo e sem abrir a tela`() {
        val spec = ClockIntentPlan.timer(DeviceAction.SetTimer(300, "Ovo"))
        assertEquals("android.intent.action.SET_TIMER", spec.action)
        assertEquals(
            mapOf<String, Any>(
                "android.intent.extra.alarm.LENGTH" to 300,
                "android.intent.extra.alarm.MESSAGE" to "Ovo",
                "android.intent.extra.alarm.SKIP_UI" to true,
            ),
            spec.extras,
        )
    }
}

class TorchPlanTest {

    private val back = 1 // CameraMetadata.LENS_FACING_BACK
    private val front = 0 // CameraMetadata.LENS_FACING_FRONT

    @Test
    fun `prefere a traseira com flash`() {
        val cameras = listOf(
            TorchCamera("0", hasFlash = true, facing = front),
            TorchCamera("1", hasFlash = false, facing = back),
            TorchCamera("2", hasFlash = true, facing = back),
        )
        assertEquals("2", TorchPlan.selectCameraId(cameras))
    }

    @Test
    fun `sem traseira com flash usa a primeira com flash`() {
        val cameras = listOf(TorchCamera("0", false, back), TorchCamera("5", true, null), TorchCamera("6", true, front))
        assertEquals("5", TorchPlan.selectCameraId(cameras))
    }

    @Test
    fun `nenhuma com flash ou lista vazia devolve null`() {
        assertNull(TorchPlan.selectCameraId(emptyList()))
        assertNull(TorchPlan.selectCameraId(listOf(TorchCamera("0", false, back))))
    }

    @Test
    fun `mapeia motivos da CameraAccessException`() {
        // CAMERA_DISABLED=1, CAMERA_DISCONNECTED=2, CAMERA_ERROR=3, CAMERA_IN_USE=4, MAX_CAMERAS_IN_USE=5
        assertEquals(FailureReason.CAMERA_IN_USE, TorchPlan.failureFor(4))
        assertEquals(FailureReason.CAMERA_IN_USE, TorchPlan.failureFor(5))
        assertEquals(FailureReason.CAMERA_IN_USE, TorchPlan.failureFor(1))
        assertEquals(FailureReason.UNKNOWN, TorchPlan.failureFor(2))
        assertEquals(FailureReason.UNKNOWN, TorchPlan.failureFor(3))
    }

    @Test
    fun `escolha sempre e uma camera com flash, e existe se alguma tiver flash`() = runTest {
        val camera = Arb.bind(Arb.int(0..20), Arb.boolean(), Arb.int(0..2).orNull()) { id, flash, facing ->
            TorchCamera(id.toString(), flash, facing)
        }
        checkAll(Arb.list(camera, 0..6)) { cameras ->
            val id = TorchPlan.selectCameraId(cameras)
            if (cameras.none { it.hasFlash }) {
                assertNull(id)
            } else {
                assertTrue(cameras.any { it.id == id && it.hasFlash }, "$cameras -> $id")
                if (cameras.any { it.hasFlash && it.facing == back }) {
                    assertTrue(cameras.any { it.id == id && it.hasFlash && it.facing == back }, "$cameras -> $id")
                }
            }
        }
    }
}
