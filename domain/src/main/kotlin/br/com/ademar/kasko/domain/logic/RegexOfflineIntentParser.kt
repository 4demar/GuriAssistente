package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.core.text.TextNormalizer
import br.com.ademar.kasko.domain.logic.DeviceActionValidator.PARAM_APP_NAME
import br.com.ademar.kasko.domain.logic.DeviceActionValidator.PARAM_CONTACT
import br.com.ademar.kasko.domain.logic.DeviceActionValidator.PARAM_DURATION
import br.com.ademar.kasko.domain.logic.DeviceActionValidator.PARAM_HOUR
import br.com.ademar.kasko.domain.logic.DeviceActionValidator.PARAM_MINUTE
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.SettingsScreen
import java.time.LocalDateTime

/**
 * Parser offline baseado em regras `Regex` (Requisito 9).
 *
 * O texto é normalizado com [TextNormalizer] (minúsculas, sem acentos, espaços colapsados),
 * a pontuação final de palavras é removida e as regras são aplicadas nesta ordem:
 * alarme, timer, ligação, WhatsApp, lanterna, bateria, rede, data/hora, Wi-Fi, Bluetooth,
 * configurações e abrir app. A primeira regra que reconhece o texto decide o resultado.
 *
 * Para evitar falsos positivos, regras genéricas (abrir app, Wi-Fi, Bluetooth, configurações)
 * exigem um verbo de comando; sem nenhuma regra aplicável o resultado é [ParseResult.NoIntent].
 * Todas as `Regex` são compiladas uma única vez (9.7).
 */
class RegexOfflineIntentParser : OfflineIntentParser {

    override fun parse(text: String, now: LocalDateTime): ParseResult {
        val t = clean(text)
        if (t.isEmpty()) return ParseResult.NoIntent
        return parseAlarm(t, now)
            ?: parseTimer(t)
            ?: parseCall(t)
            ?: parseWhatsApp(t)
            ?: parseFlashlight(t)
            ?: parseBattery(t)
            ?: parseNetwork(t)
            ?: parseDateTime(t)
            ?: parseWifi(t)
            ?: parseBluetooth(t)
            ?: parseSettings(t)
            ?: parseOpenApp(t)
            ?: ParseResult.NoIntent
    }

    private fun parseAlarm(t: String, now: LocalDateTime): ParseResult? {
        if (!ALARM.containsMatchIn(t)) return null
        val name = DeviceAction.SetAlarm(0, 0).toolName

        // "alarme daqui a 2 horas": horário relativo ao momento do pedido.
        if (RELATIVE.containsMatchIn(PtBrTimeParser.prepare(t))) {
            when (val d = PtBrTimeParser.parseDuration(t)) {
                is PtBrTimeParser.Result.Value -> {
                    val at = now.plusSeconds(d.value.toLong())
                    return ParseResult.Action(DeviceAction.SetAlarm(at.hour, at.minute))
                }
                is PtBrTimeParser.Result.Invalid -> return invalid(name, PARAM_HOUR, d.reason)
                PtBrTimeParser.Result.None -> Unit
            }
        }
        return when (val r = PtBrTimeParser.parseTime(t)) {
            is PtBrTimeParser.Result.Value -> ParseResult.Action(DeviceAction.SetAlarm(r.value.hour, r.value.minute))
            is PtBrTimeParser.Result.Invalid -> invalid(name, outOfRangeTimeParam(t), r.reason)
            PtBrTimeParser.Result.None -> invalid(name, PARAM_HOUR, InvalidReason.MISSING)
        }
    }

    private fun parseTimer(t: String): ParseResult? {
        val keyword = TIMER.containsMatchIn(t)
        if (!keyword && !RELATIVE_TIMER.containsMatchIn(t)) return null
        val name = DeviceAction.SetTimer(1).toolName
        return when (val r = PtBrTimeParser.parseDuration(t)) {
            is PtBrTimeParser.Result.Value -> ParseResult.Action(DeviceAction.SetTimer(r.value))
            is PtBrTimeParser.Result.Invalid -> invalid(name, PARAM_DURATION, r.reason)
            // "daqui a pouco" sem timer explícito é conversa livre.
            PtBrTimeParser.Result.None -> if (keyword) invalid(name, PARAM_DURATION, InvalidReason.MISSING) else null
        }
    }

    private fun parseCall(t: String): ParseResult? {
        if (WHATSAPP_MENTION.containsMatchIn(t)) return null
        val name = DeviceAction.MakeCall().toolName
        CALL.find(t)?.let { m ->
            val target = cleanTarget(m.groupValues[1])
            return if (target.isEmpty()) invalid(name, PARAM_CONTACT, InvalidReason.MISSING)
            else ParseResult.Action(toTarget(target) { c, n -> DeviceAction.MakeCall(c, n) })
        }
        return if (CALL_NO_TARGET.matches(t)) invalid(name, PARAM_CONTACT, InvalidReason.MISSING) else null
    }

    private fun parseWhatsApp(t: String): ParseResult? {
        if (!WHATSAPP_MENTION.containsMatchIn(t)) return null
        val rest = collapse(WHATSAPP_MENTION.replace(t, " "))
        val raw = (STRONG_PREP.find(rest) ?: WEAK_PREP.find(rest))?.groupValues?.get(1)
        val target = raw?.let { cleanTarget(MESSAGE_TAIL.replace(it, "")) }.orEmpty()
        if (target.isNotEmpty()) {
            return ParseResult.Action(toTarget(target) { c, n -> DeviceAction.OpenWhatsAppChat(c, n) })
        }
        // "abre o whatsapp" sem contato nem pedido de conversa cai na regra de abrir app.
        return if (MESSAGING.containsMatchIn(rest)) {
            invalid(DeviceAction.OpenWhatsAppChat().toolName, PARAM_CONTACT, InvalidReason.MISSING)
        } else {
            null
        }
    }

    private fun parseFlashlight(t: String): ParseResult? {
        if (!FLASHLIGHT.containsMatchIn(t)) return null
        val on = TURN_ON.find(t)?.range?.first
        val off = TURN_OFF.find(t)?.range?.first
        val state = when {
            on != null && off != null -> on < off
            on != null -> true
            off != null -> false
            else -> return invalid(DeviceAction.SetFlashlight(true).toolName, PARAM_ON, InvalidReason.MISSING)
        }
        return ParseResult.Action(DeviceAction.SetFlashlight(state))
    }

    private fun parseBattery(t: String): ParseResult? =
        if (BATTERY.containsMatchIn(t) && !SETTINGS_WORD.containsMatchIn(t)) {
            ParseResult.Action(DeviceAction.GetBatteryStatus)
        } else {
            null
        }

    private fun parseNetwork(t: String): ParseResult? =
        if (NETWORK.containsMatchIn(t)) ParseResult.Action(DeviceAction.GetNetworkStatus) else null

    private fun parseDateTime(t: String): ParseResult? =
        if (TIME_QUESTION.containsMatchIn(t) || DATE_QUESTION.containsMatchIn(t)) {
            ParseResult.Action(DeviceAction.GetCurrentDateTime)
        } else {
            null
        }

    private fun parseWifi(t: String): ParseResult? =
        if (isPanelCommand(t, WIFI)) ParseResult.Action(DeviceAction.OpenWifiPanel) else null

    private fun parseBluetooth(t: String): ParseResult? =
        if (isPanelCommand(t, BLUETOOTH)) ParseResult.Action(DeviceAction.OpenBluetoothSettings) else null

    private fun parseSettings(t: String): ParseResult? {
        if (!SETTINGS_WORD.containsMatchIn(t)) return null
        if (!OPEN_VERB.containsMatchIn(t) && !SETTINGS_ONLY.containsMatchIn(t)) return null
        val screen = SCREEN_SYNONYMS.firstOrNull { (regex, _) -> regex.containsMatchIn(t) }?.second
            ?: SettingsScreen.GENERAL
        return ParseResult.Action(DeviceAction.OpenSystemSettings(screen))
    }

    private fun parseOpenApp(t: String): ParseResult? {
        val m = OPEN_APP.find(t) ?: return null
        val appName = cleanTarget(m.groupValues[1])
        return if (appName.isEmpty()) {
            invalid(DeviceAction.OpenApp("").toolName, PARAM_APP_NAME, InvalidReason.MISSING)
        } else {
            ParseResult.Action(DeviceAction.OpenApp(appName))
        }
    }

    private fun isPanelCommand(t: String, word: Regex): Boolean =
        word.containsMatchIn(t) && (PANEL_VERB.containsMatchIn(t) || OPEN_VERB.containsMatchIn(t) || word.matches(t.removeArticle()))

    /** Decide se o horário fora do intervalo é da hora ou do minuto ("7:60" → minute). */
    private fun outOfRangeTimeParam(t: String): String {
        val m = HOUR_MINUTE.find(PtBrTimeParser.prepare(t)) ?: return PARAM_HOUR
        val hour = m.groupValues[1].toInt()
        val minute = m.groupValues[2].toInt()
        return if (hour in DeviceActionValidator.HOUR_RANGE && minute !in DeviceActionValidator.MINUTE_RANGE) {
            PARAM_MINUTE
        } else {
            PARAM_HOUR
        }
    }

    private inline fun toTarget(target: String, build: (String?, String?) -> DeviceAction): DeviceAction =
        if (PHONE.matches(target)) {
            val digits = target.filter { it.isDigit() }
            build(null, if (target.startsWith("+")) "+$digits" else digits)
        } else {
            build(target, null)
        }

    private fun invalid(action: String, parameter: String, reason: InvalidReason) =
        ParseResult.InvalidParameter(action, parameter, reason)

    private fun String.removeArticle(): String = LEADING_ARTICLE.replace(this, "")

    companion object {
        /** Nome do parâmetro de estado da lanterna nas Tool_Definitions. */
        const val PARAM_ON = "on"

        private val TRAILING_PUNCTUATION = Regex("[?!.,;]+(?=\\s|$)")
        private val LEADING_PUNCTUATION = Regex("(?<=^|\\s)[¿¡\"']+")
        private val SPACES = Regex("\\s+")

        private val ALARM = Regex(
            "\\b(?:alarmes?|despertador|desperta|desperte|despertar|me acord(?:a|e|ar)|acorda-me)\\b",
        )
        private val RELATIVE = Regex("\\b(?:daqui a|daqui|dentro de|em) (?:\\d|meia hora)")
        private val TIMER = Regex("\\b(?:timer|temporizador|cronometro|contagem regressiva)\\b")
        private val RELATIVE_TIMER = Regex("\\b(?:daqui a|daqui|dentro de)\\b|\\bme (?:avisa|avise|lembra|lembre) em\\b")

        private const val CALL_VERB = "liga|ligue|ligar|ligacao|telefona|telefone|telefonar"
        private val CALL = Regex("\\b(?:$CALL_VERB) (?:pra|para|pro|pros|pras|pa)\\b(?: (?:o|a) )?(.*)$")
        private val CALL_NO_TARGET = Regex("^(?:(?:faz|faca|fazer) (?:uma )?ligacao|liga|ligar|telefonar|telefona)$")

        private val WHATSAPP_MENTION = Regex(
            "\\b(?:(?:no|pelo|pela|o|do|de|via|por|um|uma|meu) )?(?:whatsapp|whats|zapzap|zap|wpp)\\b",
        )
        private val STRONG_PREP = Regex("\\b(?:pra|para|pro|pros|pras|com)\\b(?: (?:o|a))? (.+)$")
        private val WEAK_PREP = Regex("\\b(?:do|da|de)\\b (.+)$")
        private val MESSAGE_TAIL = Regex("\\s*\\b(?:dizendo|falando|perguntando|avisando|que)\\b.*$")
        private val MESSAGING = Regex(
            "\\b(?:conversa|mensagem|mensagens|msg|chat|fala|falar|manda|mandar|envia|enviar|escreve|escrever)\\b",
        )

        private val FLASHLIGHT = Regex("\\b(?:lanterna|flash)\\b")
        private val TURN_ON = Regex("\\b(?:liga|ligue|ligar|acende|acenda|acender|ativa|ative|ativar|aciona|acione|acionar)\\b")
        private val TURN_OFF = Regex(
            "\\b(?:desliga|desligue|desligar|apaga|apague|apagar|desativa|desative|desativar)\\b",
        )

        private val BATTERY = Regex("\\bbateria\\b|\\b(?:nivel|quanto|porcentagem|percentual) de carga\\b")

        private val NETWORK = Regex(
            listOf(
                "\\b(?:tem|tenho|ha|esta com|estou com|to com|ta com|estamos com|sem) (?:a )?(?:internet|conexao|rede|sinal)\\b",
                "\\b(?:status|estado|situacao|tipo) d[ae] (?:rede|conexao|internet)\\b",
                "\\b(?:internet|conexao|rede) (?:esta|ta) (?:funcionando|ok|ativa|conectada|boa|ruim|lenta|caindo)\\b",
                "\\bcomo (?:esta|ta) (?:a )?(?:internet|conexao|rede)\\b",
                "\\b(?:estou|to|esta|ta|estamos|celular esta|celular ta) (?:conectad[oa]|online|offline)\\b",
            ).joinToString("|"),
        )

        private val TIME_QUESTION = Regex(
            listOf(
                "\\bque horas? (?:sao|e|eh|tem)\\b",
                "^(?:(?:(?:kasko|casco|kasco|casko) )?(?:me )?(?:diz|diga|fala|fale) )?que horas$",
                "\\b(?:diz|diga|fala|fale|informa|informe) (?:a|as) horas?\\b",
                "\\bqual (?:e )?a hora\\b",
                "\\b(?:hora|horario) (?:certa|certo|atual)\\b",
            ).joinToString("|"),
        )
        private val DATE_QUESTION = Regex(
            listOf(
                "\\bque dia (?:da semana )?(?:e|eh|cai) hoje\\b",
                "\\bhoje (?:e|eh) que dia\\b",
                "\\bqual (?:e )?(?:a data|o dia) de hoje\\b",
                "\\bqual (?:e )?a data$",
                "\\bque data (?:e|eh) hoje\\b",
                "\\b(?:data|dia) (?:de hoje|atual)\\b",
                "\\b(?:em )?que dia estamos\\b",
            ).joinToString("|"),
        )

        private val WIFI = Regex("\\bwi[- ]?fi\\b")
        private val BLUETOOTH = Regex("\\b(?:bluetooth|blue tooth|blutu\\w*)\\b")
        private val PANEL_VERB = Regex(
            "\\b(?:liga|ligue|ligar|desliga|desligue|desligar|ativa|ative|ativar|desativa|desative|desativar|" +
                "conecta|conecte|conectar|configura|configure|configurar|painel|configurac(?:ao|oes)|ajustes?)\\b",
        )
        private val OPEN_VERB = Regex(
            "\\b(?:abre|abra|abrir|mostra|mostre|mostrar|exibe|exiba|exibir|entra|entre|entrar|" +
                "acessa|acesse|acessar|vai|va|ir|leva|leve|levar)\\b",
        )
        private val LEADING_ARTICLE = Regex("^(?:o|a|os|as) ")

        private val SETTINGS_WORD = Regex("\\b(?:configurac(?:ao|oes)|configs?|ajustes?|definicoes|preferencias)\\b")
        private val SETTINGS_ONLY = Regex("^(?:(?:as|os|a) )?(?:configurac(?:ao|oes)|configs?|ajustes?|definicoes)\\b")
        private val SCREEN_SYNONYMS: List<Pair<Regex, SettingsScreen>> = listOf(
            Regex("\\b(?:tela|display|brilho|visor)\\b") to SettingsScreen.DISPLAY,
            Regex("\\b(?:som|sons|volume|audio|toques?)\\b") to SettingsScreen.SOUND,
            Regex("\\b(?:bateria|energia)\\b") to SettingsScreen.BATTERY,
            Regex("\\b(?:armazenamento|memoria|espaco)\\b") to SettingsScreen.STORAGE,
            Regex("\\b(?:aplicativos?|apps?|aplicacoes)\\b") to SettingsScreen.APPS,
            Regex("\\b(?:localizacao|gps|local)\\b") to SettingsScreen.LOCATION,
        )

        private val OPEN_APP = Regex(
            "^(?:(?:ok|ei|oi|hey) )?(?:(?:kasko|casco|kasco|casko) )?(?:por favor )?" +
                "(?:(?:voce )?(?:pode|poderia|podia|consegue|quero|queria|preciso|gostaria de|vamos|bora) )?(?:me )?" +
                "(?:abre|abra|abrir|inicia|inicie|iniciar|executa|execute|executar|lanca|lance)\\b" +
                "(?: (?:o|a)\\b)?(?: (?:app|aplicativo)\\b(?: (?:do|da|de)\\b)?)?(.*)$",
        )

        private val TARGET_TAIL = Regex("(?:\\s+(?:por favor|pra mim|para mim|agora|ai|rapidinho|ja|no celular|no telefone))+$")
        private val PHONE = Regex("^\\+?\\d[\\d\\s()-]{2,}$")
        private val HOUR_MINUTE = Regex("\\b(\\d{1,3})(?::| ?h ?| e )(\\d{1,3})\\b")

        private fun clean(text: String): String {
            val normalized = TextNormalizer.normalize(text)
            return collapse(LEADING_PUNCTUATION.replace(TRAILING_PUNCTUATION.replace(normalized, " "), ""))
        }

        private fun collapse(s: String): String = SPACES.replace(s, " ").trim()

        private fun cleanTarget(raw: String): String = TARGET_TAIL.replace(collapse(raw), "").trim()
    }
}
