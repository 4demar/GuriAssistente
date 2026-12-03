package br.com.ademar.kasko.domain.testing.arb

import br.com.ademar.kasko.domain.logic.DeviceActionValidator
import br.com.ademar.kasko.domain.logic.MarkdownDetector
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.domain.model.ChatMessage
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.FallbackCause
import br.com.ademar.kasko.domain.model.Role
import br.com.ademar.kasko.domain.model.SettingsScreen
import br.com.ademar.kasko.domain.repository.CloudResult
import br.com.ademar.kasko.domain.testing.CloudStep
import io.kotest.property.Arb
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.constant
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.enum
import io.kotest.property.arbitrary.filter
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.map
import io.kotest.property.arbitrary.orNull

// ---------------------------------------------------------------------------------------------
// Textos
// ---------------------------------------------------------------------------------------------

private val WORDS = listOf(
    "bah", "tchê", "guri", "chimarrão", "barbaridade", "tri", "legal", "hoje", "amanhã", "chuva",
    "sol", "Porto", "Alegre", "previsão", "música", "ação", "você", "não", "está", "frio", "calor",
    "café", "pão", "água", "às", "horas", "minutos", "10", "25", "três", "coração", "Gramado",
    "também", "então", "olá", "obrigado", "pergunta", "resposta", "avião", "ônibus", "Ñandú",
)

private val NAMES = listOf("Maria", "João", "Ana Paula", "Seu Zé", "Dona Neca", "Ademar", "Lúcia", "Tio Beto")

private val UNICODE_PIECES = listOf(
    "a", "b", "z", "A", "Z", "0", "9", " ", "á", "ã", "ç", "É", "ô", "ü", "ñ", "€", "🧉", "😀",
    "\u00A0", "\t", ",", ".", "!", "?", "'", "\"", "(", ")", "日", "ж", "\n",
)

/** Uma frase sem Markdown: palavras separadas por espaço, vírgulas opcionais e pontuação final. */
fun arbPlainSentence(words: IntRange = 1..12): Arb<String> = arbitrary {
    val picked = Arb.list(Arb.element(WORDS), words).bind()
    val body = picked.mapIndexed { i, w ->
        if (i < picked.lastIndex && Arb.int(0..5).bind() == 0) "$w," else w
    }.joinToString(" ")
    body.replaceFirstChar { it.uppercase() } + Arb.element(".", "!", "?", "").bind()
}

/**
 * Texto sem Markdown segundo [MarkdownDetector] (uma ou mais linhas). Linhas nunca começam com
 * marcadores como "-", "*" ou "1.", que contariam como lista.
 */
fun arbMarkdownFreeText(lines: IntRange = 1..3): Arb<String> =
    Arb.list(arbPlainSentence(), lines)
        .map { it.joinToString("\n") }
        .filter { !MarkdownDetector.containsMarkdown(it) }

/** Texto com ao menos uma construção de Markdown (ênfase, cabeçalho, lista, código, link, tabela, cerca). */
fun arbMarkdownText(): Arb<String> = arbitrary {
    val word = Arb.element(WORDS).bind()
    val before = arbPlainSentence(0..5).bind()
    val after = arbPlainSentence(0..5).bind()
    val construct = when (Arb.int(0..11).bind()) {
        0 -> "$before **$word** $after"
        1 -> "$before *$word* $after"
        2 -> "$before __${word}__ $after"
        3 -> "$before _${word}_ $after"
        4 -> "${"#".repeat(Arb.int(1..6).bind())} $word $after"
        5 -> "$before\n- $word\n- $after"
        6 -> "$before\n${Arb.int(1..9).bind()}. $word"
        7 -> "$before `$word` $after"
        8 -> "$before [$word](https://exemplo.com/$word) $after"
        9 -> "| $word | $after |\n| --- | --- |\n| a | b |"
        10 -> "$before\n```kotlin\nval x = 1\n```\n$after"
        else -> "$before\n* $word"
    }
    construct
}.filter { MarkdownDetector.containsMarkdown(it) }

/** Texto Unicode arbitrário não vazio (acentos, emoji, CJK, quebras de linha). */
fun arbUnicodeText(length: IntRange = 1..120): Arb<String> =
    Arb.list(Arb.element(UNICODE_PIECES), length)
        .map { it.joinToString("") }
        .filter { it.isNotBlank() }

/** Texto de mensagem: mistura de frases comuns, Markdown e Unicode arbitrário. */
fun arbChatText(): Arb<String> = Arb.choice(arbMarkdownFreeText(), arbMarkdownText(), arbUnicodeText())

// ---------------------------------------------------------------------------------------------
// ChatMessage
// ---------------------------------------------------------------------------------------------

/** Epoch ms entre 2000-01-01 e 2100-01-01. */
val TIMESTAMP_RANGE: LongRange = 946_684_800_000L..4_102_444_800_000L

/** `id` = 0 (a memória atribui o id, como o Room). */
fun arbChatMessage(
    role: Arb<Role> = Arb.enum<Role>(),
    text: Arb<String> = arbChatText(),
    mode: Arb<AssistantMode> = Arb.enum<AssistantMode>(),
    timestamp: Arb<Long> = Arb.long(TIMESTAMP_RANGE),
): Arb<ChatMessage> = arbitrary {
    ChatMessage(role = role.bind(), text = text.bind(), timestampMillis = timestamp.bind(), mode = mode.bind())
}

/** Histórico em ordem cronológica (timestamps estritamente crescentes). */
fun arbChatHistory(size: IntRange = 0..15, message: Arb<ChatMessage> = arbChatMessage()): Arb<List<ChatMessage>> =
    arbitrary {
        val msgs = Arb.list(message, size).bind()
        val start = Arb.long(TIMESTAMP_RANGE.first..TIMESTAMP_RANGE.first + 1_000_000_000L).bind()
        val step = Arb.long(1L..120_000L).bind()
        msgs.mapIndexed { i, m -> m.copy(timestampMillis = start + i * step) }
    }

// ---------------------------------------------------------------------------------------------
// Números de telefone
// ---------------------------------------------------------------------------------------------

/**
 * Número formatado e o resultado esperado de `PhoneNumberNormalizer.toWhatsAppNumber(raw, "55")`.
 * [hadCountryCode] indica se [raw] já trazia código de país (`+` ou `00`).
 */
data class PhoneSample(
    val raw: String,
    val expectedDigits: String,
    val countryCode: String,
    val hadCountryCode: Boolean,
)

const val BRAZIL_COUNTRY_CODE = "55"

private fun Arb.Companion.digits(n: Int, first: CharRange = '0'..'9'): Arb<String> = arbitrary {
    buildString {
        append(Arb.element(first.toList()).bind())
        repeat(n - 1) { append(Arb.element(('0'..'9').toList()).bind()) }
    }
}

/** Número brasileiro: DDD sem zero + celular (9 dígitos) ou fixo (8 dígitos), com formatações variadas. */
fun arbBrazilianPhone(): Arb<PhoneSample> = arbitrary {
    val ddd = Arb.digits(2, '1'..'9').filter { '0' !in it }.bind()
    val mobile = Arb.boolean().bind()
    val local = if (mobile) "9" + Arb.digits(8).bind() else Arb.digits(8, '2'..'5').bind()
    val head = local.dropLast(4)
    val tail = local.takeLast(4)
    val withCountry = Arb.boolean().bind()
    val national = when (Arb.int(0..3).bind()) {
        0 -> "($ddd) $head-$tail"
        1 -> "$ddd $head $tail"
        2 -> "$ddd$local"
        else -> "$ddd.$head.$tail"
    }
    val raw = if (withCountry) Arb.element("+55 ", "+55", "0055 ", "00 55 ").bind() + national else national
    PhoneSample(raw, BRAZIL_COUNTRY_CODE + ddd + local, BRAZIL_COUNTRY_CODE, withCountry)
}

/** Número estrangeiro sempre com código de país (`+` ou `00`). */
fun arbInternationalPhone(): Arb<PhoneSample> = arbitrary {
    val cc = Arb.element("1", "44", "49", "351", "54", "598").bind()
    val subscriber = Arb.digits(Arb.int(8..10).bind(), '1'..'9').bind()
    val formatted = when (Arb.int(0..2).bind()) {
        0 -> subscriber
        1 -> subscriber.chunked(3).joinToString(" ")
        else -> subscriber.chunked(4).joinToString("-")
    }
    val prefix = Arb.element("+$cc ", "+$cc", "00$cc ", "00 $cc ").bind()
    PhoneSample(prefix + formatted, cc + subscriber, cc, true)
}

fun arbPhoneSample(): Arb<PhoneSample> = Arb.choice(arbBrazilianPhone(), arbInternationalPhone())

/** Só o texto do número formatado. */
fun arbPhoneNumber(): Arb<String> = arbPhoneSample().map { it.raw }

// ---------------------------------------------------------------------------------------------
// DeviceAction
// ---------------------------------------------------------------------------------------------

private fun arbLabel(maxLength: Int = DeviceActionValidator.MAX_LABEL_LENGTH): Arb<String?> =
    arbPlainSentence(1..6).map { it.take(maxLength) }.orNull(0.3)

private fun arbContactAndNumber(): Arb<Pair<String?, String?>> = arbitrary {
    when (Arb.int(0..2).bind()) {
        0 -> Arb.element(NAMES).bind() to null
        1 -> null to arbPhoneNumber().bind()
        else -> Arb.element(NAMES).bind() to arbPhoneNumber().bind()
    }
}

/** As 12 Device_Actions com parâmetros dentro dos limites do [DeviceActionValidator]. */
fun arbValidDeviceAction(): Arb<DeviceAction> = Arb.choice(
    Arb.element("Spotify", "WhatsApp", "Câmera", "YouTube", "Configurações", "Relógio").map { DeviceAction.OpenApp(it) },
    Arb.constant(DeviceAction.GetBatteryStatus),
    Arb.constant(DeviceAction.GetNetworkStatus),
    Arb.constant(DeviceAction.GetCurrentDateTime),
    arbitrary {
        DeviceAction.SetAlarm(
            Arb.int(DeviceActionValidator.HOUR_RANGE).bind(),
            Arb.int(DeviceActionValidator.MINUTE_RANGE).bind(),
            arbLabel().bind(),
        )
    },
    arbitrary {
        DeviceAction.SetTimer(
            Arb.int(DeviceActionValidator.MIN_DURATION_SECONDS..DeviceActionValidator.MAX_DURATION_SECONDS).bind(),
            arbLabel().bind(),
        )
    },
    arbContactAndNumber().map { (c, n) -> DeviceAction.MakeCall(c, n) },
    arbContactAndNumber().map { (c, n) -> DeviceAction.OpenWhatsAppChat(c, n) },
    Arb.boolean().map { DeviceAction.SetFlashlight(it) },
    Arb.constant(DeviceAction.OpenWifiPanel),
    Arb.constant(DeviceAction.OpenBluetoothSettings),
    Arb.enum<SettingsScreen>().map { DeviceAction.OpenSystemSettings(it) },
)

private fun arbOutOfRange(range: IntRange, span: Int = 1_000): Arb<Int> =
    Arb.choice(Arb.int(range.first - span until range.first), Arb.int(range.last + 1..range.last + span))

private val arbTooLongLabel: Arb<String> = arbitrary {
    val n = Arb.int(DeviceActionValidator.MAX_LABEL_LENGTH + 1..DeviceActionValidator.MAX_LABEL_LENGTH + 200).bind()
    "a".repeat(n)
}

private val arbBlank: Arb<String?> = Arb.element(null, "", " ", "  \t")

/**
 * Device_Actions que o [DeviceActionValidator] rejeita: hora, minuto ou duração fora dos limites,
 * rótulo acima de 100 caracteres, nome de app vazio, ligação/WhatsApp sem contato nem número.
 */
fun arbInvalidDeviceAction(): Arb<DeviceAction> = Arb.choice(
    arbitrary {
        DeviceAction.SetAlarm(arbOutOfRange(DeviceActionValidator.HOUR_RANGE).bind(), Arb.int(0..59).bind())
    },
    arbitrary {
        DeviceAction.SetAlarm(Arb.int(0..23).bind(), arbOutOfRange(DeviceActionValidator.MINUTE_RANGE).bind())
    },
    arbitrary {
        DeviceAction.SetAlarm(Arb.int(0..23).bind(), Arb.int(0..59).bind(), arbTooLongLabel.bind())
    },
    arbOutOfRange(DeviceActionValidator.MIN_DURATION_SECONDS..DeviceActionValidator.MAX_DURATION_SECONDS, 100_000)
        .map { DeviceAction.SetTimer(it) },
    arbitrary { DeviceAction.SetTimer(Arb.int(1..86_400).bind(), arbTooLongLabel.bind()) },
    Arb.element("", " ", "\t ").map { DeviceAction.OpenApp(it) },
    arbitrary { DeviceAction.MakeCall(arbBlank.bind(), arbBlank.bind()) },
    arbitrary { DeviceAction.OpenWhatsAppChat(arbBlank.bind(), arbBlank.bind()) },
)

fun arbDeviceAction(): Arb<DeviceAction> = Arb.choice(arbValidDeviceAction(), arbInvalidDeviceAction())

// ---------------------------------------------------------------------------------------------
// CloudResult
// ---------------------------------------------------------------------------------------------

/** Cloud_Timeout (6.3). */
const val CLOUD_TIMEOUT_MILLIS = 5_000L

fun arbCloudSuccess(): Arb<CloudResult.Success> = arbChatText().map { CloudResult.Success(it) }

fun arbCloudFailure(): Arb<CloudResult.Failure> = Arb.enum<FallbackCause>().map { CloudResult.Failure(it) }

fun arbCloudResult(): Arb<CloudResult> =
    Arb.choice(arbCloudSuccess(), arbCloudFailure(), Arb.constant(CloudResult.ToolLoopLimitExceeded))

/** Atraso: imediato, dentro do Cloud_Timeout ou acima dele (tempo virtual). */
fun arbCloudDelay(): Arb<Long> = Arb.choice(
    Arb.constant(0L),
    Arb.long(1L until CLOUD_TIMEOUT_MILLIS),
    Arb.long(CLOUD_TIMEOUT_MILLIS + 1..CLOUD_TIMEOUT_MILLIS * 4),
)

fun arbCloudStep(result: Arb<CloudResult> = arbCloudResult(), delay: Arb<Long> = arbCloudDelay()): Arb<CloudStep> =
    arbitrary { CloudStep(result.bind(), delay.bind()) }

/** Sequência de passos para alimentar `FakeCloudLlmDataSource.enqueueAll`. */
fun arbCloudSteps(size: IntRange = 1..10, step: Arb<CloudStep> = arbCloudStep()): Arb<List<CloudStep>> =
    Arb.list(step, size)
