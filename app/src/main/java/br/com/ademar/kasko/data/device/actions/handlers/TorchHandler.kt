package br.com.ademar.kasko.data.device.actions.handlers

import android.content.Context
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.FailureReason
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * 8.13/8.14: liga ou desliga a lanterna via `CameraManager.setTorchMode`.
 * Ler características e chamar `setTorchMode` não exige a permissão `CAMERA` (14.6).
 *
 * Sem câmera com flash → NO_FLASH; câmera ocupada → CAMERA_IN_USE (mapeamento em
 * [TorchPlan.failureFor]). Em falha, `setTorchMode` não foi aplicado, então o estado não muda.
 */
class TorchHandler @Inject constructor(
    @ApplicationContext private val context: Context,
) : DeviceActionHandler<DeviceAction.SetFlashlight> {

    override suspend fun handle(action: DeviceAction.SetFlashlight): DeviceActionResult {
        val manager = context.getSystemService(CameraManager::class.java)
            ?: return ResultDescriptions.failureResult(FailureReason.NO_FLASH)
        return try {
            val cameraId = TorchPlan.selectCameraId(cameras(manager))
                ?: return ResultDescriptions.failureResult(FailureReason.NO_FLASH)
            manager.setTorchMode(cameraId, action.on)
            ResultDescriptions.successResult(ResultDescriptions.flashlight(action.on))
        } catch (e: CameraAccessException) {
            ResultDescriptions.failureResult(TorchPlan.failureFor(e.reason))
        } catch (_: IllegalArgumentException) {
            // Id inexistente ou sem unidade de flash.
            ResultDescriptions.failureResult(FailureReason.NO_FLASH)
        } catch (_: RuntimeException) {
            // SecurityException/IllegalStateException de HALs ou políticas do fabricante:
            // o handler não lança para o executor (DeviceActionHandler).
            ResultDescriptions.failureResult(FailureReason.UNKNOWN)
        }
    }

    private fun cameras(manager: CameraManager): List<TorchCamera> = manager.cameraIdList.map { id ->
        val chars = manager.getCameraCharacteristics(id)
        TorchCamera(
            id = id,
            hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true,
            facing = chars.get(CameraCharacteristics.LENS_FACING),
        )
    }
}
