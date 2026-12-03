package br.com.ademar.kasko.data.device.actions.handlers

import android.Manifest
import br.com.ademar.kasko.data.device.PermissionChecker
import br.com.ademar.kasko.data.device.contacts.ContactResolution
import br.com.ademar.kasko.data.device.contacts.ContactResolver
import br.com.ademar.kasko.data.device.phone.PhoneIntents
import br.com.ademar.kasko.domain.logic.CloudDeadline
import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.model.CallTarget
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.FailureReason
import br.com.ademar.kasko.domain.repository.ConfirmationGateway
import br.com.ademar.kasko.domain.repository.ConfirmationOutcome
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Ligação (8.8, 8.9, 8.10, 8.19, 14.7, 16.11, 16.12):
 * 1. resolve o destino ([ContactResolver]); falha ou candidatos encerram sem ligar;
 * 2. número não discável → INVALID_NUMBER, sem pedir confirmação;
 * 3. pede confirmação ao [ConfirmationGateway] (10 s); recusa ou timeout → CALL_CANCELLED;
 * 4. confirmado: com `CALL_PHONE` → `ACTION_CALL`; sem ela → `ACTION_DIAL` e aviso.
 *
 * A permissão é lida depois da confirmação, pois pode mudar enquanto o usuário responde.
 * Se `ACTION_CALL` não iniciar (permissão revogada no meio), abre o discador como em 8.9.
 */
class CallHandler @Inject constructor(
    private val resolver: ContactResolver,
    private val confirmation: ConfirmationGateway,
    private val permissions: PermissionChecker,
    private val phone: PhoneIntents,
) : DeviceActionHandler<DeviceAction.MakeCall> {

    override suspend fun handle(action: DeviceAction.MakeCall): DeviceActionResult {
        val resolved = when (val resolution = resolver.resolve(action.contactName, action.phoneNumber)) {
            is ContactResolution.Unresolved -> return resolution.result
            is ContactResolution.Resolved -> resolution.target
        }
        val number = CallPlan.dialableNumber(resolved.number)
            ?: return ResultDescriptions.failureResult(FailureReason.INVALID_NUMBER, resolved.number)
        val target = CallTarget(resolved.displayName, number)

        val outcome = try {
            // 6.3/16.12: a espera pelo usuário não consome o Cloud_Timeout.
            CloudDeadline.pausedIfActive {
                confirmation.requestCallConfirmation(target, CONFIRMATION_TIMEOUT_MILLIS)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: RuntimeException) {
            // Sem um "sim" explícito não se liga.
            ConfirmationOutcome.DECLINED
        }

        return when (CallPlan.decide(outcome, permissions.isGranted(Manifest.permission.CALL_PHONE))) {
            CallDecision.CANCEL -> ResultDescriptions.failureResult(FailureReason.CALL_CANCELLED)
            CallDecision.PLACE_CALL ->
                if (phone.startCall(number)) {
                    ResultDescriptions.successResult(ResultDescriptions.callStarted(target))
                } else {
                    openDialer(target, missingPermission = false)
                }
            CallDecision.OPEN_DIALER -> openDialer(target, missingPermission = true)
        }
    }

    private fun openDialer(target: CallTarget, missingPermission: Boolean): DeviceActionResult {
        if (!phone.openDialer(target.number)) {
            return ResultDescriptions.failureResult(FailureReason.UNKNOWN, "não encontrei um aplicativo de telefone.")
        }
        val text = ResultDescriptions.dialerOpened(target)
        return ResultDescriptions.successResult(if (missingPermission) "$text $MISSING_CALL_PERMISSION" else text)
    }

    companion object {
        const val CONFIRMATION_TIMEOUT_MILLIS = 10_000L

        /** 14.7: informa que a ligação direta está desabilitada por falta de permissão. */
        const val MISSING_CALL_PERMISSION = "A ligação direta está desabilitada por falta de permissão."
    }
}
