package br.com.ademar.kasko.data.device.contacts

import android.Manifest
import br.com.ademar.kasko.core.log.SafeLogger
import br.com.ademar.kasko.data.device.PermissionChecker
import br.com.ademar.kasko.domain.logic.DeviceActionValidator
import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.model.CallTarget
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.FailureReason
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/** Destino resolvido ou o resultado que encerra a ação sem executá-la. */
sealed interface ContactResolution {
    data class Resolved(val target: CallTarget) : ContactResolution

    /** Falha (permissão, contato ausente) ou lista de candidatos; a ação não é executada. */
    data class Unresolved(val result: DeviceActionResult) : ContactResolution
}

/**
 * Resolve o destino de uma ligação ou conversa de WhatsApp (8.10, 8.19, 14.8).
 *
 * - Número informado tem prioridade e não exige `READ_CONTACTS` (14.8: continua aceitando
 *   comandos com o número). O nome, se houver, só serve para exibição.
 * - Só com nome: sem `READ_CONTACTS` → `CONTACTS_PERMISSION_DENIED` com o nome; nenhum
 *   contato → `CONTACT_NOT_FOUND` com o nome; mais de um contato/número → candidatos (até 5).
 */
class ContactResolver @Inject constructor(
    private val permissions: PermissionChecker,
    private val source: ContactSource,
    private val logger: SafeLogger,
) {

    suspend fun resolve(contactName: String?, phoneNumber: String?): ContactResolution {
        val name = contactName?.trim()?.takeIf { it.isNotEmpty() }
        val number = phoneNumber?.trim()?.takeIf { it.isNotEmpty() }
        if (number != null) return ContactResolution.Resolved(CallTarget(name, number))
        if (name == null) {
            return unresolved(
                ResultDescriptions.failureResult(FailureReason.MISSING_PARAMETER, DeviceActionValidator.PARAM_CONTACT),
            )
        }
        if (!permissions.isGranted(Manifest.permission.READ_CONTACTS)) return permissionDenied(name)

        val phones = try {
            source.phones()
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            // Permissão revogada entre a verificação e a consulta.
            return permissionDenied(name)
        } catch (e: RuntimeException) {
            logger.w(TAG, "Falha ao consultar os contatos", e)
            return unresolved(ResultDescriptions.failureResult(FailureReason.UNKNOWN, "não consegui ler os contatos."))
        }

        return when (val match = ContactMatcher.match(name, phones)) {
            is ContactMatch.Single -> ContactResolution.Resolved(match.target)
            is ContactMatch.Ambiguous -> unresolved(ResultDescriptions.candidatesResult(name, match.candidates))
            is ContactMatch.NotFound ->
                unresolved(ResultDescriptions.failureResult(FailureReason.CONTACT_NOT_FOUND, match.query))
        }
    }

    /** 14.8: além do motivo e do nome, lembra que dá para informar o número direto. */
    private fun permissionDenied(name: String): ContactResolution.Unresolved {
        val base = ResultDescriptions.failure(FailureReason.CONTACTS_PERMISSION_DENIED, name)
        return unresolved(
            DeviceActionResult.Failure(
                ResultDescriptions.sanitize("$base $NUMBER_HINT"),
                FailureReason.CONTACTS_PERMISSION_DENIED,
            ),
        )
    }

    private fun unresolved(result: DeviceActionResult) = ContactResolution.Unresolved(result)

    companion object {
        private const val TAG = "ContactResolver"
        const val NUMBER_HINT = "Se quiser, diga o número de telefone."
    }
}
