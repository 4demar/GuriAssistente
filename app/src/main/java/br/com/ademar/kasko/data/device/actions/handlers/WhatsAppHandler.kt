package br.com.ademar.kasko.data.device.actions.handlers

import br.com.ademar.kasko.data.device.contacts.ContactResolution
import br.com.ademar.kasko.data.device.contacts.ContactResolver
import br.com.ademar.kasko.data.device.phone.PhoneIntents
import br.com.ademar.kasko.data.device.phone.RegionCallingCodeProvider
import br.com.ademar.kasko.data.device.phone.WhatsAppLink
import br.com.ademar.kasko.domain.logic.PhoneNumberNormalizer
import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.FailureReason
import javax.inject.Inject

/**
 * Conversa no WhatsApp (8.10, 8.11, 8.12, 8.19):
 * 1. WhatsApp (ou Business) não instalado → WHATSAPP_NOT_INSTALLED, antes de ler contatos;
 * 2. resolve o destino ([ContactResolver]); falha ou candidatos encerram;
 * 3. [PhoneNumberNormalizer] com o código da região do dispositivo; inválido → INVALID_NUMBER;
 * 4. abre `https://wa.me/<dígitos>` com `setPackage`, então nunca abre o navegador.
 * Não preenche texto de mensagem.
 */
class WhatsAppHandler @Inject constructor(
    private val resolver: ContactResolver,
    private val phone: PhoneIntents,
    private val region: RegionCallingCodeProvider,
) : DeviceActionHandler<DeviceAction.OpenWhatsAppChat> {

    override suspend fun handle(action: DeviceAction.OpenWhatsAppChat): DeviceActionResult {
        val packageName = phone.installedWhatsAppPackage()
            ?: return ResultDescriptions.failureResult(FailureReason.WHATSAPP_NOT_INSTALLED)
        val target = when (val resolution = resolver.resolve(action.contactName, action.phoneNumber)) {
            is ContactResolution.Unresolved -> return resolution.result
            is ContactResolution.Resolved -> resolution.target
        }
        val digits = PhoneNumberNormalizer.toWhatsAppNumber(target.number, region.countryCallingCode())
            ?: return ResultDescriptions.failureResult(FailureReason.INVALID_NUMBER, target.number)

        return if (phone.openWhatsApp(packageName, WhatsAppLink.url(digits))) {
            ResultDescriptions.successResult(ResultDescriptions.whatsAppOpened(target))
        } else {
            ResultDescriptions.failureResult(FailureReason.UNKNOWN, "não consegui abrir o WhatsApp.")
        }
    }
}
