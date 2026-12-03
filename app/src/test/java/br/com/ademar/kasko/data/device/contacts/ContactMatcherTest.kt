package br.com.ademar.kasko.data.device.contacts

import br.com.ademar.kasko.core.text.TextNormalizer
import br.com.ademar.kasko.domain.model.CallTarget
import br.com.ademar.kasko.domain.model.Candidate
import io.kotest.property.Arb
import io.kotest.property.arbitrary.bind
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ContactMatcherTest {

    @Test
    fun `igualdade ignora maiusculas, acentos e espacos`() {
        val phones = listOf(ContactPhone("João  Silva", "11 98765-4321"), ContactPhone("Maria", "11 1111-1111"))
        assertEquals(
            ContactMatch.Single(CallTarget("João  Silva", "11 98765-4321")),
            ContactMatcher.match("  joao silva ", phones),
        )
    }

    @Test
    fun `igualdade tem prioridade sobre contem`() {
        val phones = listOf(ContactPhone("Ana", "111111111"), ContactPhone("Ana Paula", "222222222"))
        assertEquals(ContactMatch.Single(CallTarget("Ana", "111111111")), ContactMatcher.match("ana", phones))
    }

    @Test
    fun `sem igualdade usa contem e devolve candidatos em ordem alfabetica`() {
        val phones = listOf(
            ContactPhone("Pedro Souza", "333"),
            ContactPhone("Pedro Álvares", "111"),
            ContactPhone("Maria", "999"),
        )
        assertEquals(
            ContactMatch.Ambiguous(listOf(Candidate("Pedro Álvares", "111"), Candidate("Pedro Souza", "333"))),
            ContactMatcher.match("pedro", phones),
        )
    }

    @Test
    fun `contato com dois numeros vira candidatos`() {
        val phones = listOf(ContactPhone("Mãe", "11 2222-2222"), ContactPhone("Mãe", "11 99999-9999"))
        val match = ContactMatcher.match("mae", phones)
        assertEquals(
            ContactMatch.Ambiguous(listOf(Candidate("Mãe", "11 2222-2222"), Candidate("Mãe", "11 99999-9999"))),
            match,
        )
    }

    @Test
    fun `mesmo numero repetido com formatacao diferente conta uma vez`() {
        val phones = listOf(ContactPhone("Mãe", "(11) 99999-9999"), ContactPhone("mae", "11999999999"))
        assertEquals(ContactMatch.Single(CallTarget("Mãe", "(11) 99999-9999")), ContactMatcher.match("Mãe", phones))
    }

    @Test
    fun `no maximo 5 candidatos`() {
        val phones = (1..8).map { ContactPhone("Carlos $it", "1000000$it") }
        val match = ContactMatcher.match("carlos", phones) as ContactMatch.Ambiguous
        assertEquals((1..5).map { Candidate("Carlos $it", "1000000$it") }, match.candidates)
    }

    @Test
    fun `nenhum, nome vazio ou entradas sem digitos devolvem NotFound com o nome aparado`() {
        val phones = listOf(ContactPhone("Bruno", "sem número"))
        assertEquals(ContactMatch.NotFound("Bruno"), ContactMatcher.match(" Bruno ", phones))
        assertEquals(ContactMatch.NotFound("Zé"), ContactMatcher.match("Zé", emptyList()))
        assertEquals(ContactMatch.NotFound(""), ContactMatcher.match("   ", listOf(ContactPhone("Ana", "123"))))
    }

    @Test
    fun `candidatos sao no maximo 5, ordenados e todos correspondem ao nome`() = runTest {
        val names = listOf("Ana", "Ána Lúcia", "Bruno", "bruna", "Ana Maria", "Lúcia", "ANA", "Carla Ana")
        val phone = Arb.bind(Arb.element(names), Arb.int(100..999)) { n, d -> ContactPhone(n, "11 9$d-0000") }
        checkAll(Arb.list(phone, 0..12), Arb.element("ana", "bru", "lucia", "carla", "x")) { phones, query ->
            when (val m = ContactMatcher.match(query, phones)) {
                is ContactMatch.Ambiguous -> {
                    assertTrue(m.candidates.size in 2..ContactMatcher.MAX_CANDIDATES, "$m")
                    val keys = m.candidates.map { TextNormalizer.normalize(it.label) }
                    assertEquals(keys.sorted(), keys)
                    assertTrue(keys.all { it.contains(query) })
                }
                is ContactMatch.Single -> assertTrue(TextNormalizer.normalize(m.target.displayName!!).contains(query))
                is ContactMatch.NotFound ->
                    assertTrue(phones.none { TextNormalizer.normalize(it.displayName).contains(query) })
            }
        }
    }
}
