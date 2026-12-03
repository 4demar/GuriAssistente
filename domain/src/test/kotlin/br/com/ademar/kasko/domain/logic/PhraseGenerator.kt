package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.core.text.TextNormalizer
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.SettingsScreen
import io.kotest.property.Arb
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.choice
import java.text.Normalizer
import kotlin.random.Random

/**
 * Frase de comando gerada e a [DeviceAction] que o parser deve extrair dela.
 *
 * [expected] já traz os parâmetros normalizados como o parser os devolve: nomes de contato e de
 * app em minúsculas e sem acentos, telefone só com dígitos (mantendo o `+` inicial) e sem rótulo.
 */
data class PhraseSample(val expected: DeviceAction, val text: String)

/**
 * Gerador de frases-modelo por [DeviceAction] (Requisito 9.6), usado na Property 16.
 *
 * Cada Device_Action tem modelos de frase em pt-BR; horários (00:00–23:59) e durações
 * (1–86.400 s) são escritos em vários formatos (dígitos, "18h30", "7 e meia", por extenso,
 * "da noite", "meia hora", abreviações). Depois a frase recebe prefixo de ativação opcional,
 * pontuação final opcional e variação aleatória de maiúsculas e de acentos.
 */
object PhraseGenerator {

    fun arbSample(): Arb<PhraseSample> {
        val base = Arb.choice(
            alarm(), timer(), call(), whatsApp(), flashlight(), battery(), network(), dateTime(),
            wifi(), bluetooth(), settings(), openApp(),
        )
        return arbitrary { rs ->
            val sample = base.bind()
            sample.copy(text = decorate(sample.text, rs.random))
        }
    }

    // -----------------------------------------------------------------------------------------
    // Device_Actions
    // -----------------------------------------------------------------------------------------

    private fun alarm(): Arb<PhraseSample> = arbitrary { rs ->
        val r = rs.random
        val hour = r.nextInt(24)
        val minute = r.nextInt(60)
        val template = ALARM_TEMPLATES.pick(r)
        PhraseSample(DeviceAction.SetAlarm(hour, minute), template.format(clock(hour, minute, r)))
    }

    private fun timer(): Arb<PhraseSample> = arbitrary { rs ->
        val r = rs.random
        val seconds = when (r.nextInt(5)) {
            0 -> r.nextInt(1, MAX_SECONDS + 1)
            1 -> r.nextInt(1, 60)
            2 -> r.nextInt(1, 1_441) * 60
            3 -> r.nextInt(1, 25) * 3_600
            else -> r.nextInt(1, 24) * 3_600 + r.nextInt(1, 60) * 60
        }
        PhraseSample(DeviceAction.SetTimer(seconds), TIMER_TEMPLATES.pick(r).format(duration(seconds, r)))
    }

    private fun call(): Arb<PhraseSample> = arbitrary { rs ->
        val r = rs.random
        if (r.nextBoolean()) {
            val name = CONTACTS.pick(r)
            PhraseSample(DeviceAction.MakeCall(contactName = TextNormalizer.normalize(name)), CALL_TEMPLATES.pick(r).format(name))
        } else {
            val (raw, digits) = phone(r)
            PhraseSample(DeviceAction.MakeCall(phoneNumber = digits), CALL_TEMPLATES.pick(r).format(raw))
        }
    }

    private fun whatsApp(): Arb<PhraseSample> = arbitrary { rs ->
        val r = rs.random
        if (r.nextBoolean()) {
            val name = CONTACTS.pick(r)
            PhraseSample(
                DeviceAction.OpenWhatsAppChat(contactName = TextNormalizer.normalize(name)),
                WHATSAPP_NAME_TEMPLATES.pick(r).format(name),
            )
        } else {
            val (raw, digits) = phone(r)
            PhraseSample(DeviceAction.OpenWhatsAppChat(phoneNumber = digits), WHATSAPP_PHONE_TEMPLATES.pick(r).format(raw))
        }
    }

    private fun flashlight(): Arb<PhraseSample> = arbitrary { rs ->
        val on = rs.random.nextBoolean()
        val text = (if (on) FLASHLIGHT_ON else FLASHLIGHT_OFF).pick(rs.random)
        PhraseSample(DeviceAction.SetFlashlight(on), text)
    }

    private fun battery() = fixed(DeviceAction.GetBatteryStatus, BATTERY_TEMPLATES)
    private fun network() = fixed(DeviceAction.GetNetworkStatus, NETWORK_TEMPLATES)
    private fun dateTime() = fixed(DeviceAction.GetCurrentDateTime, DATETIME_TEMPLATES)
    private fun wifi() = fixed(DeviceAction.OpenWifiPanel, WIFI_TEMPLATES)
    private fun bluetooth() = fixed(DeviceAction.OpenBluetoothSettings, BLUETOOTH_TEMPLATES)

    private fun settings(): Arb<PhraseSample> = arbitrary { rs ->
        val r = rs.random
        val screen = SettingsScreen.entries.pick(r)
        val text = if (screen == SettingsScreen.GENERAL) {
            SETTINGS_GENERAL.pick(r)
        } else {
            SETTINGS_TEMPLATES.pick(r).format(SCREEN_WORDS.getValue(screen).pick(r))
        }
        PhraseSample(DeviceAction.OpenSystemSettings(screen), text)
    }

    private fun openApp(): Arb<PhraseSample> = arbitrary { rs ->
        val r = rs.random
        val app = APPS.pick(r)
        PhraseSample(DeviceAction.OpenApp(TextNormalizer.normalize(app)), OPEN_APP_TEMPLATES.pick(r).format(app))
    }

    private fun fixed(action: DeviceAction, templates: List<String>): Arb<PhraseSample> =
        arbitrary { rs -> PhraseSample(action, templates.pick(rs.random)) }

    // -----------------------------------------------------------------------------------------
    // Horários: retorna a expressão já com a preposição ("às 7 e meia", "ao meio-dia", ...)
    // -----------------------------------------------------------------------------------------

    private fun clock(hour: Int, minute: Int, r: Random): String {
        if ((hour == 0 || hour == 12) && r.nextInt(3) == 0) {
            val base = if (hour == 0) "à meia-noite" else "ao meio-dia"
            return if (minute == 0) base else "$base e ${minuteWords(minute, r)}"
        }
        if (hour != 0 && hour != 12 && r.nextInt(3) == 0) {
            val shown = if (hour > 12) hour - 12 else hour
            val period = when (hour) {
                in 1..5 -> listOf("da manhã", "da madrugada").pick(r)
                in 6..11 -> "da manhã"
                in 13..18 -> "da tarde"
                else -> "da noite"
            }
            return "${baseClock(shown, minute, r)} $period"
        }
        return baseClock(hour, minute, r)
    }

    private fun baseClock(hour: Int, minute: Int, r: Random): String {
        val mm = "%02d".format(minute)
        val formats = mutableListOf<() -> String>(
            { "${listOf("às", "para as", "para").pick(r)} ${if (r.nextBoolean()) "%02d".format(hour) else "$hour"}:$mm" },
            { "às " + if (minute == 0) "${hour}h" else "${hour}h$mm" },
        )
        if (minute == 0) {
            formats += { "às ${hourText(hour, r)}" }
            formats += { "às ${hourText(hour, r)} ${if (hour == 1) "hora" else "horas"}" }
        } else {
            formats += {
                var h = hourText(hour, r)
                if (r.nextInt(3) == 0) h += if (hour == 1) " hora" else " horas"
                // "vinte" seguido de "e um".."e nove" viraria 21..29 por extenso: usa dígitos no minuto.
                val m = if (h.endsWith("vinte") && minute < 10) "$minute" else minuteWords(minute, r)
                "às $h e $m"
            }
        }
        return formats.pick(r)()
    }

    private fun hourText(hour: Int, r: Random): String =
        if (hour in 1..23 && r.nextBoolean()) words(hour, feminine = true) else "$hour"

    private fun minuteWords(minute: Int, r: Random): String = when {
        minute == 30 && r.nextBoolean() -> "meia"
        r.nextInt(3) == 0 -> "${number(minute, false, r)} ${if (minute == 1) "minuto" else "minutos"}"
        else -> number(minute, false, r)
    }

    // -----------------------------------------------------------------------------------------
    // Durações
    // -----------------------------------------------------------------------------------------

    private fun duration(seconds: Int, r: Random): String {
        val forms = mutableListOf<() -> String>({ "${number(seconds, false, r)} ${secondsUnit(seconds, r)}" })
        val minutes = seconds / 60
        val rest = seconds % 60
        if (rest == 0) {
            forms += { "${number(minutes, false, r)} ${minutesUnit(minutes, r)}" }
        } else if (minutes > 0) {
            forms += {
                val sep = if (r.nextBoolean()) " e " else " "
                "${number(minutes, false, r)} ${minutesUnit(minutes, r)}$sep${number(rest, false, r)} ${secondsUnit(rest, r)}"
            }
        }
        if (seconds % 3_600 == 0) {
            val h = seconds / 3_600
            forms += { "${number(h, true, r)} ${hoursUnit(h, r)}" }
        } else if (rest == 0 && seconds > 3_600) {
            val h = seconds / 3_600
            val m = (seconds % 3_600) / 60
            forms += {
                val tail = when {
                    m == 30 && r.nextBoolean() -> "meia"
                    r.nextBoolean() -> number(m, false, r)
                    else -> "${number(m, false, r)} ${minutesUnit(m, r)}"
                }
                "${number(h, true, r)} ${hoursUnit(h, r)} e $tail"
            }
        }
        if (seconds == 1_800) forms += { "meia hora" }
        return forms.pick(r)()
    }

    private fun secondsUnit(n: Int, r: Random) = listOf(if (n == 1) "segundo" else "segundos", "seg", "s").pick(r)
    private fun minutesUnit(n: Int, r: Random) = listOf(if (n == 1) "minuto" else "minutos", "min").pick(r)
    private fun hoursUnit(n: Int, r: Random) = listOf(if (n == 1) "hora" else "horas", "h").pick(r)

    // -----------------------------------------------------------------------------------------
    // Números e telefones
    // -----------------------------------------------------------------------------------------

    private fun number(n: Int, feminine: Boolean, r: Random): String =
        if (n in 0..59 && r.nextBoolean()) words(n, feminine) else "$n"

    /** Número de 0 a 59 por extenso ("vinte e três", "uma", "duas"). */
    private fun words(n: Int, feminine: Boolean): String {
        require(n in 0..59)
        fun unit(u: Int) = when {
            feminine && u == 1 -> "uma"
            feminine && u == 2 -> "duas"
            else -> BASE_WORDS[u]
        }
        if (n < 20) return unit(n)
        val tens = TENS_WORDS.getValue(n / 10)
        return if (n % 10 == 0) tens else "$tens e ${unit(n % 10)}"
    }

    /** Telefone formatado e o valor esperado do parser (dígitos, `+` inicial mantido). */
    private fun phone(r: Random): Pair<String, String> {
        val ddd = r.nextInt(11, 100).toString()
        val local = "9" + (1..8).map { r.nextInt(10) }.joinToString("")
        val head = local.take(5)
        val tail = local.drop(5)
        return when (r.nextInt(4)) {
            0 -> "$ddd $head-$tail" to ddd + local
            1 -> "$ddd$local" to ddd + local
            2 -> "+55 ($ddd) $head-$tail" to "+55$ddd$local"
            else -> "+55 $ddd $local" to "+55$ddd$local"
        }
    }

    // -----------------------------------------------------------------------------------------
    // Variação: prefixo de ativação, pontuação, acentos e maiúsculas
    // -----------------------------------------------------------------------------------------

    private val COMBINING_MARKS = Regex("\\p{M}+")

    private fun decorate(text: String, r: Random): String {
        val prefix = if (r.nextInt(4) == 0) listOf("Kasko, ", "Ei Kasko, ", "kasko ").pick(r) else ""
        val suffix = listOf("", "", "?", "!", ".").pick(r)
        return varyCase(varyAccents(prefix + text + suffix, r), r)
    }

    private fun stripAccents(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(COMBINING_MARKS, "")

    private fun varyAccents(text: String, r: Random): String = when (r.nextInt(3)) {
        0 -> text
        1 -> stripAccents(text)
        else -> text.split(" ").joinToString(" ") { if (r.nextBoolean()) stripAccents(it) else it }
    }

    private fun varyCase(text: String, r: Random): String = when (r.nextInt(5)) {
        0 -> text.lowercase()
        1 -> text.uppercase()
        2 -> text.replaceFirstChar { it.uppercase() }
        3 -> text.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        else -> text.map { if (r.nextBoolean()) it.uppercaseChar() else it.lowercaseChar() }.joinToString("")
    }

    private fun <T> List<T>.pick(r: Random): T = this[r.nextInt(size)]

    // -----------------------------------------------------------------------------------------
    // Vocabulário
    // -----------------------------------------------------------------------------------------

    private const val MAX_SECONDS = 86_400

    private val BASE_WORDS = listOf(
        "zero", "um", "dois", "três", "quatro", "cinco", "seis", "sete", "oito", "nove", "dez", "onze", "doze",
        "treze", "catorze", "quinze", "dezesseis", "dezessete", "dezoito", "dezenove",
    )
    private val TENS_WORDS = mapOf(2 to "vinte", 3 to "trinta", 4 to "quarenta", 5 to "cinquenta")

    private val ALARM_TEMPLATES = listOf(
        "cria um alarme %s", "me acorda %s", "coloca o despertador %s", "alarme %s",
        "põe um alarme %s, por favor", "quero um alarme %s",
    )

    private val TIMER_TEMPLATES = listOf(
        "timer de %s", "liga um timer de %s", "coloca o temporizador para %s", "cronômetro de %s",
        "me avisa em %s", "daqui a %s me avisa", "contagem regressiva de %s", "inicia um timer de %s",
    )

    /** Nomes sem palavras-chave do parser (prep., "que", "zap", "ai", "agora", ...). */
    private val CONTACTS = listOf(
        "Maria", "João", "João Silva", "Ana Paula", "Mãe", "Pai", "Vovó", "Dona Neca", "Seu Zé", "Tio Beto",
        "Lúcia", "Ademar", "Fernanda Lima", "Doutor Mário", "Gabriel", "Tia Cecília",
    )

    private val CALL_TEMPLATES = listOf(
        "liga pra %s", "liga para %s", "ligue para %s", "telefona pra %s", "faz uma ligação para %s",
        "liga pro %s agora", "liga pra %s, por favor",
    )

    private val WHATSAPP_NAME_TEMPLATES = listOf(
        "manda mensagem pra %s no WhatsApp", "abre o WhatsApp do %s", "fala com %s no zap",
        "abre a conversa com %s no WhatsApp", "manda um zap pro %s", "envia uma mensagem pelo whats para %s",
    )

    private val WHATSAPP_PHONE_TEMPLATES = listOf(
        "manda mensagem no WhatsApp para %s", "abre conversa no whats com %s", "manda um zap pra %s",
    )

    private val FLASHLIGHT_ON = listOf("liga a lanterna", "acende a lanterna", "ativa o flash", "liga o flash")
    private val FLASHLIGHT_OFF = listOf("desliga a lanterna", "apaga a lanterna", "desativa o flash", "desliga o flash")

    private val BATTERY_TEMPLATES = listOf("quanto tem de bateria", "como está a bateria", "qual o nível da bateria")
    private val NETWORK_TEMPLATES = listOf(
        "tem internet", "estou conectado", "como está a internet", "qual é o status da rede", "estou com sinal",
    )
    private val DATETIME_TEMPLATES = listOf("que horas são", "que dia é hoje", "qual é a data de hoje", "hoje é que dia")
    private val WIFI_TEMPLATES = listOf("abre o Wi-Fi", "liga o wifi", "abre o painel do wi-fi", "ativa o wi fi")
    private val BLUETOOTH_TEMPLATES = listOf(
        "ativa o bluetooth", "abre o Bluetooth", "liga o bluetooth", "abre as configurações de bluetooth",
    )

    private val SETTINGS_GENERAL = listOf("abre as configurações", "abre os ajustes", "mostra as configurações do celular")
    private val SETTINGS_TEMPLATES = listOf(
        "abre as configurações de %s", "mostra os ajustes de %s", "vai nas configurações de %s",
    )
    private val SCREEN_WORDS: Map<SettingsScreen, List<String>> = mapOf(
        SettingsScreen.DISPLAY to listOf("tela", "brilho", "display"),
        SettingsScreen.SOUND to listOf("som", "volume", "áudio"),
        SettingsScreen.BATTERY to listOf("bateria", "energia"),
        SettingsScreen.STORAGE to listOf("armazenamento", "memória", "espaço"),
        SettingsScreen.APPS to listOf("aplicativos", "apps"),
        SettingsScreen.LOCATION to listOf("localização", "GPS"),
    )

    /** Apps sem palavras-chave de outras regras (WhatsApp, configurações, lanterna, ...). */
    private val APPS = listOf(
        "Spotify", "YouTube", "Netflix", "Banco do Brasil", "Mercado Livre", "Google Maps", "Câmera", "Galeria",
        "Calculadora", "Instagram", "Uber", "iFood", "Nubank",
    )

    private val OPEN_APP_TEMPLATES = listOf(
        "abre o %s", "abra o aplicativo %s", "abre o app do %s", "você pode abrir o %s?", "inicia o %s pra mim",
        "abre o %s por favor",
    )
}
