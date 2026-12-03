package br.com.ademar.kasko.data.device.actions.handlers

import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraMetadata
import br.com.ademar.kasko.domain.model.FailureReason

/** Resumo de uma câmera para a escolha da lanterna; [facing] é `LENS_FACING_*` ou null. */
data class TorchCamera(val id: String, val hasFlash: Boolean, val facing: Int?)

/** Lógica pura da lanterna (8.13, 8.14), separada para teste na JVM. */
object TorchPlan {

    /**
     * Primeira câmera com flash, preferindo a traseira (`LENS_FACING_BACK`);
     * null se nenhuma tiver flash (→ NO_FLASH).
     */
    fun selectCameraId(cameras: List<TorchCamera>): String? {
        val withFlash = cameras.filter { it.hasFlash }
        return (withFlash.firstOrNull { it.facing == CameraMetadata.LENS_FACING_BACK } ?: withFlash.firstOrNull())?.id
    }

    /**
     * Motivo de falha para `CameraAccessException.reason`:
     * - `CAMERA_IN_USE`, `MAX_CAMERAS_IN_USE` e `CAMERA_DISABLED` → CAMERA_IN_USE: a lanterna está
     *   bloqueada por outro uso ou política da câmera; é o motivo que o usuário entende (8.14).
     * - `CAMERA_DISCONNECTED`, `CAMERA_ERROR` e outros → UNKNOWN: falha de hardware, não de uso.
     */
    fun failureFor(cameraAccessReason: Int): FailureReason = when (cameraAccessReason) {
        CameraAccessException.CAMERA_IN_USE,
        CameraAccessException.MAX_CAMERAS_IN_USE,
        CameraAccessException.CAMERA_DISABLED,
        -> FailureReason.CAMERA_IN_USE
        else -> FailureReason.UNKNOWN
    }
}
