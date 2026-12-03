package br.com.ademar.kasko.data.device.contacts

import br.com.ademar.kasko.core.log.LogSink
import br.com.ademar.kasko.core.log.SafeLogger
import br.com.ademar.kasko.data.device.PermissionChecker
import br.com.ademar.kasko.domain.model.CallTarget
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.FailureReason
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ContactResolverTest {

    private val logger = SafeLogger(isDebugBuild = false, sink = LogSink { _, _, _, _ -> })
    private var queries = 0
    private var granted = true
    private var phones: () -> List<ContactPhone> = {
        listOf(ContactPhone("João", "11 98765-4321"), ContactPhone("Pedro A", "1"), ContactPhone("Pedro B", "22"))
    }

    private val resolver = ContactResolver(
        permissions = PermissionChecker { permission ->
            assertEquals("android.permission.READ_CONTACTS", permission)
            granted
        },
        source = ContactSource { queries++; phones() },
        logger = logger,
    )

    @Test
    fun `numero informado dispensa a agenda e a permissao`() = runTest {
        granted = false
        assertEquals(
            ContactResolution.Resolved(CallTarget("Fulano", "11 5555-0000")),
            resolver.resolve(" Fulano ", " 11 5555-0000 "),
        )
        assertEquals(0, queries)
    }

    @Test
    fun `nome unico resolve pelo contato`() = runTest {
        assertEquals(ContactResolution.Resolved(CallTarget("João", "11 98765-4321")), resolver.resolve("joao", null))
    }

    @Test
    fun `sem READ_CONTACTS falha com motivo e nome sem consultar`() = runTest {
        granted = false
        val result = (resolver.resolve("João", null) as ContactResolution.Unresolved).result
        result as DeviceActionResult.Failure
        assertEquals(FailureReason.CONTACTS_PERMISSION_DENIED, result.reason)
        assertTrue(result.description.contains("\"João\""), result.description)
        assertTrue(result.description.contains(ContactResolver.NUMBER_HINT), result.description)
        assertEquals(0, queries)
    }

    @Test
    fun `SecurityException na consulta vira permissao negada`() = runTest {
        phones = { throw SecurityException("revogada") }
        val result = (resolver.resolve("João", null) as ContactResolution.Unresolved).result
        assertEquals(FailureReason.CONTACTS_PERMISSION_DENIED, (result as DeviceActionResult.Failure).reason)
    }

    @Test
    fun `contato ausente falha com o nome`() = runTest {
        val result = (resolver.resolve("Zé", null) as ContactResolution.Unresolved).result
        result as DeviceActionResult.Failure
        assertEquals(FailureReason.CONTACT_NOT_FOUND, result.reason)
        assertTrue(result.description.contains("\"Zé\""))
    }

    @Test
    fun `varios contatos devolvem candidatos com nome e numero`() = runTest {
        val result = (resolver.resolve("pedro", null) as ContactResolution.Unresolved).result
        result as DeviceActionResult.Candidates
        assertEquals(listOf("Pedro A" to "1", "Pedro B" to "22"), result.options.map { it.label to it.phoneNumber })
    }
}
