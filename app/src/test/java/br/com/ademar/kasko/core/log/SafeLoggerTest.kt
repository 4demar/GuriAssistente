package br.com.ademar.kasko.core.log

import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.string
import io.kotest.property.arbitrary.stringPattern
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Validates: Requirements 16.2 */
class SafeLoggerTest {

    private data class Line(val level: LogLevel, val tag: String, val message: String, val throwable: Throwable?)

    private val lines = mutableListOf<Line>()
    private val sink = LogSink { level, tag, message, throwable -> lines += Line(level, tag, message, throwable) }

    private val apiKey = "AIzaSyD-1234567890abcdefghijklmnopqrstu"

    @Test
    fun `release drops conversation text passed as sensitive`() {
        SafeLogger(isDebugBuild = false, sink = sink).i("Chat", "Resposta gerada", sensitive = "bah, tchê, tudo certo")

        assertEquals("Resposta gerada", lines.single().message)
    }

    @Test
    fun `release masks api key and phone number in message`() {
        val logger = SafeLogger(isDebugBuild = false, sink = sink)

        logger.w("Cloud", "GET https://host/v1?key=$apiKey falhou")
        logger.i("Call", "Ligando para +55 (51) 99999-8888")
        logger.e("Cloud", "Chave $apiKey inválida")

        lines.forEach { line ->
            assertFalse(line.message.contains(apiKey), line.message)
            assertFalse(line.message.contains("99999-8888"), line.message)
        }
        assertEquals("Ligando para ${SafeLogger.REDACTED}", lines[1].message)
    }

    @Test
    fun `release logs only exception class name and suppresses debug`() {
        val logger = SafeLogger(isDebugBuild = false, sink = sink)

        logger.d("Any", "detalhe")
        logger.e("Cloud", "Falha", IllegalStateException("texto do usuário: oi"))

        val line = lines.single()
        assertEquals("Falha [IllegalStateException]", line.message)
        assertNull(line.throwable)
    }

    @Test
    fun `debug logs everything unchanged`() {
        val error = RuntimeException("x")
        SafeLogger(isDebugBuild = true, sink = sink).e("Cloud", "key=$apiKey", error, sensitive = "oi")

        assertEquals("key=$apiKey | oi", lines.single().message)
        assertTrue(lines.single().throwable === error)
    }

    @Test
    fun `short numbers are kept`() {
        assertEquals("HTTP 403 após 5000 ms", SafeLogger.redact("HTTP 403 após 5000 ms"))
    }

    @Test
    fun `release output never contains sensitive text, api key or phone`() = runTest {
        val keys = Arb.stringPattern("AIza[0-9A-Za-z_]{35}")
        val phones = Arb.int(10_000_000..999_999_999)
        checkAll(100, Arb.string(1..40), keys, phones) { text, key, phone ->
            lines.clear()
            val logger = SafeLogger(isDebugBuild = false, sink = sink)
            val conversation = "conversa-$text"

            logger.i("T", "chave $key telefone 51$phone", sensitive = conversation)

            val message = lines.single().message
            assertFalse(message.contains(conversation))
            assertFalse(message.contains(key))
            assertFalse(message.contains("51$phone"))
        }
    }
}
