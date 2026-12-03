package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.ActionData
import br.com.ademar.kasko.domain.model.CallTarget
import br.com.ademar.kasko.domain.model.Candidate
import br.com.ademar.kasko.domain.model.ChargingState
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.FailureReason
import br.com.ademar.kasko.domain.model.NetworkType
import br.com.ademar.kasko.domain.model.SettingsScreen
import java.util.Locale

/**
 * Descrições textuais em pt-BR para [DeviceActionResult] (8.17).
 * Toda descrição devolvida é não vazia e tem no máximo [MAX_LENGTH] caracteres,
 * com truncamento que nunca separa um par substituto UTF-16.
 */
object ResultDescriptions {
    const val MAX_LENGTH = 500
    const val DEFAULT_TEXT = "Ação concluída."
    const val DEFAULT_FAILURE_TEXT = "Não foi possível realizar a ação."

    private const val ELLIPSIS = "…"

    private val MONTHS = listOf(
        "janeiro", "fevereiro", "março", "abril", "maio", "junho",
        "julho", "agosto", "setembro", "outubro", "novembro", "dezembro",
    )

    // ---------- Garantias de formato ----------

    /** Apara o texto; se vazio, usa [fallback]; depois limita a [MAX_LENGTH]. */
    fun sanitize(text: String?, fallback: String = DEFAULT_TEXT): String {
        val trimmed = text?.trim().orEmpty()
        val base = trimmed.ifEmpty { fallback.trim().ifEmpty { DEFAULT_TEXT } }
        return truncate(base, MAX_LENGTH)
    }

    /**
     * Limita [text] a [maxLength] unidades UTF-16, terminando com reticências quando corta,
     * sem deixar metade de um par substituto no fim.
     */
    fun truncate(text: String, maxLength: Int = MAX_LENGTH): String {
        require(maxLength >= 1) { "maxLength deve ser >= 1" }
        if (text.length <= maxLength) return text
        var end = maxLength - ELLIPSIS.length
        if (end > 0 && Character.isHighSurrogate(text[end - 1])) end--
        return text.substring(0, end).trimEnd() + ELLIPSIS
    }

    // ---------- Fábricas de resultados ----------

    fun successResult(description: String, data: ActionData? = null): DeviceActionResult.Success =
        DeviceActionResult.Success(sanitize(description), data)

    fun failureResult(reason: FailureReason, detail: String? = null): DeviceActionResult.Failure =
        DeviceActionResult.Failure(failure(reason, detail), reason)

    fun invalidResult(invalid: ValidationResult.Invalid): DeviceActionResult.Failure =
        DeviceActionResult.Failure(invalidParameter(invalid), invalid.reason)

    fun candidatesResult(query: String, options: List<Candidate>): DeviceActionResult.Candidates =
        DeviceActionResult.Candidates(candidates(query, options.map { it.describe() }), options)

    // ---------- Sucesso ----------

    /** Descrição de sucesso a partir da ação executada e dos dados retornados. */
    fun success(action: DeviceAction, data: ActionData? = null): String = sanitize(
        when (action) {
            is DeviceAction.OpenApp -> "Abri o aplicativo ${action.appName.trim()}."
            DeviceAction.GetBatteryStatus -> (data as? ActionData.Battery)?.let(::battery)
            DeviceAction.GetNetworkStatus -> (data as? ActionData.Network)?.let(::network)
            DeviceAction.GetCurrentDateTime -> (data as? ActionData.DateTime)?.let(::dateTime)
            is DeviceAction.SetAlarm -> alarmSet(action.hour, action.minute, action.label)
            is DeviceAction.SetTimer -> timerSet(action.durationSeconds, action.label)
            is DeviceAction.MakeCall -> "Ligando para ${who(action.contactName, action.phoneNumber)}."
            is DeviceAction.OpenWhatsAppChat ->
                "Abri a conversa no WhatsApp com ${who(action.contactName, action.phoneNumber)}."
            is DeviceAction.SetFlashlight -> flashlight(action.on)
            DeviceAction.OpenWifiPanel -> "Abri o painel de Wi-Fi."
            DeviceAction.OpenBluetoothSettings -> "Abri as configurações de Bluetooth."
            is DeviceAction.OpenSystemSettings -> "Abri ${settingsScreen(action.screen)}."
        },
    )

    fun appOpened(label: String): String = sanitize("Abri o aplicativo ${label.trim()}.")

    fun battery(data: ActionData.Battery): String {
        val state = when (data.charging) {
            ChargingState.CHARGING -> "e carregando"
            ChargingState.NOT_CHARGING -> "e não está carregando"
            ChargingState.FULL -> "com carga completa"
        }
        return sanitize("A bateria está em ${data.percent}% $state.")
    }

    fun network(data: ActionData.Network): String = sanitize(
        when (data.type) {
            NetworkType.NONE -> "Sem conexão de rede no momento."
            NetworkType.WIFI, NetworkType.CELLULAR -> {
                val kind = if (data.type == NetworkType.WIFI) "ao Wi-Fi" else "aos dados móveis"
                if (data.validated) {
                    "Conectado $kind, com acesso à internet."
                } else {
                    "Conectado $kind, mas sem acesso à internet validado."
                }
            }
        },
    )

    fun dateTime(data: ActionData.DateTime): String {
        val month = MONTHS.getOrNull(data.month - 1) ?: data.month.toString()
        val weekDay = data.dayOfWeek.trim()
        val datePart = if (weekDay.isEmpty()) "" else "$weekDay, "
        return sanitize("Hoje é $datePart${data.day} de $month de ${data.year}, e são ${hhmm(data.hour, data.minute)}.")
    }

    fun alarmSet(hour: Int, minute: Int, label: String? = null): String =
        sanitize("Alarme criado para as ${hhmm(hour, minute)}${labelSuffix(label)}.")

    fun timerSet(durationSeconds: Int, label: String? = null): String =
        sanitize("Timer de ${duration(durationSeconds)} iniciado${labelSuffix(label)}.")

    fun flashlight(on: Boolean): String = if (on) "Lanterna ligada." else "Lanterna desligada."

    fun callStarted(target: CallTarget): String = sanitize("Ligando para ${target.describe()}.")

    fun dialerOpened(target: CallTarget): String =
        sanitize("Abri o discador com o número de ${target.describe()}, sem iniciar a chamada.")

    fun whatsAppOpened(target: CallTarget): String =
        sanitize("Abri a conversa no WhatsApp com ${target.describe()}.")

    // ---------- Falha e candidatos ----------

    /** Descrição de falha por motivo; [detail] é o nome procurado, parâmetro ou texto adicional. */
    fun failure(reason: FailureReason, detail: String? = null): String {
        val d = detail?.trim()?.takeIf { it.isNotEmpty() }
        val text = when (reason) {
            FailureReason.APP_NOT_FOUND ->
                if (d != null) "Não encontrei nenhum aplicativo chamado \"$d\"." else "Não encontrei o aplicativo pedido."
            FailureReason.INVALID_PARAMETER ->
                if (d != null) "O parâmetro ${parameterName(d)} é inválido." else "Um parâmetro da ação é inválido."
            FailureReason.MISSING_PARAMETER ->
                if (d != null) "Faltou informar ${parameterName(d)}." else "Faltou informar um parâmetro da ação."
            FailureReason.NO_CLOCK_APP -> "Não há aplicativo de relógio instalado para criar alarmes ou timers."
            FailureReason.CONTACTS_PERMISSION_DENIED ->
                if (d != null) {
                    "Não tenho permissão para acessar os contatos, então não consegui procurar \"$d\"."
                } else {
                    "Não tenho permissão para acessar os contatos."
                }
            FailureReason.CONTACT_NOT_FOUND ->
                if (d != null) "Não encontrei nenhum contato chamado \"$d\"." else "Não encontrei o contato pedido."
            FailureReason.WHATSAPP_NOT_INSTALLED -> "O WhatsApp não está instalado neste celular."
            FailureReason.NO_FLASH -> "Este celular não tem flash para usar como lanterna."
            FailureReason.CAMERA_IN_USE -> "A câmera está em uso por outro aplicativo, então não consegui mexer na lanterna."
            FailureReason.CALL_CANCELLED -> "A ligação foi cancelada."
            FailureReason.UNSUPPORTED_FUNCTION ->
                if (d != null) "A função \"$d\" não é suportada." else "Função não suportada."
            FailureReason.INVALID_NUMBER ->
                if (d != null) "O número \"$d\" não é válido." else "O número informado não é válido."
            FailureReason.UNKNOWN -> if (d != null) "Não foi possível realizar a ação: $d" else DEFAULT_FAILURE_TEXT
        }
        return sanitize(text, DEFAULT_FAILURE_TEXT)
    }

    fun invalidParameter(invalid: ValidationResult.Invalid): String = failure(invalid.reason, invalid.parameter)

    /** Lista de candidatos para o usuário escolher (8.4, 8.10). */
    fun candidates(query: String, labels: List<String>): String {
        val q = query.trim()
        val head = if (q.isEmpty()) "Encontrei mais de uma opção" else "Encontrei mais de uma opção para \"$q\""
        val list = labels.map { it.trim() }.filter { it.isNotEmpty() }
        val text = if (list.isEmpty()) "$head. Qual você quer?" else "$head: ${list.joinToString("; ")}. Qual você quer?"
        return sanitize(text, "Encontrei mais de uma opção. Qual você quer?")
    }

    // ---------- Auxiliares ----------

    private fun hhmm(hour: Int, minute: Int): String = String.format(Locale.ROOT, "%02d:%02d", hour, minute)

    private fun who(contactName: String?, phoneNumber: String?): String =
        contactName?.trim()?.takeIf { it.isNotEmpty() }
            ?: phoneNumber?.trim()?.takeIf { it.isNotEmpty() }
            ?: "o contato informado"

    private fun labelSuffix(label: String?): String =
        label?.trim()?.takeIf { it.isNotEmpty() }?.let { " com o rótulo \"$it\"" }.orEmpty()

    /** Duração em pt-BR, ex.: "1 hora, 15 minutos e 30 segundos". */
    fun duration(totalSeconds: Int): String {
        val s = totalSeconds.coerceAtLeast(0)
        val parts = buildList {
            val h = s / 3600
            val m = (s % 3600) / 60
            val sec = s % 60
            if (h > 0) add(plural(h, "hora", "horas"))
            if (m > 0) add(plural(m, "minuto", "minutos"))
            if (sec > 0 || isEmpty()) add(plural(sec, "segundo", "segundos"))
        }
        return if (parts.size == 1) parts[0] else parts.dropLast(1).joinToString(", ") + " e " + parts.last()
    }

    private fun plural(n: Int, singular: String, pluralForm: String) = "$n ${if (n == 1) singular else pluralForm}"

    private fun settingsScreen(screen: SettingsScreen): String = when (screen) {
        SettingsScreen.GENERAL -> "as configurações"
        SettingsScreen.DISPLAY -> "as configurações de tela"
        SettingsScreen.SOUND -> "as configurações de som"
        SettingsScreen.BATTERY -> "as configurações de bateria"
        SettingsScreen.STORAGE -> "as configurações de armazenamento"
        SettingsScreen.APPS -> "as configurações de aplicativos"
        SettingsScreen.LOCATION -> "as configurações de localização"
    }

    private fun parameterName(parameter: String): String = when (parameter) {
        DeviceActionValidator.PARAM_HOUR -> "hora (de 0 a 23)"
        DeviceActionValidator.PARAM_MINUTE -> "minuto (de 0 a 59)"
        DeviceActionValidator.PARAM_DURATION -> "duração (de 1 segundo a 24 horas)"
        DeviceActionValidator.PARAM_LABEL -> "rótulo (até 100 caracteres)"
        DeviceActionValidator.PARAM_APP_NAME -> "o nome do aplicativo"
        DeviceActionValidator.PARAM_CONTACT, "phone_number" -> "o contato ou o número"
        else -> parameter
    }

    private fun CallTarget.describe(): String =
        displayName?.trim()?.takeIf { it.isNotEmpty() }?.let { "$it ($number)" } ?: number

    private fun Candidate.describe(): String =
        phoneNumber?.trim()?.takeIf { it.isNotEmpty() }?.let { "$label ($it)" } ?: label
}
