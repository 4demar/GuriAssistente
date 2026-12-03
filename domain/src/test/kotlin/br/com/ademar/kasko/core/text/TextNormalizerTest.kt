package br.com.ademar.kasko.core.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TextNormalizerTest {

    @Test
    fun `remove acentos e converte para minusculas`() {
        assertEquals("ligacao para joao", TextNormalizer.normalize("Ligação para JOÃO"))
        assertEquals("configuracoes de localizacao", TextNormalizer.normalize("Configurações de Localização"))
    }

    @Test
    fun `colapsa espacos internos e remove das extremidades`() {
        assertEquals("abre o spotify", TextNormalizer.normalize("  Abre \t o\n  Spotify   "))
    }

    @Test
    fun `texto vazio ou so com espacos vira vazio`() {
        assertEquals("", TextNormalizer.normalize(""))
        assertEquals("", TextNormalizer.normalize("   \n\t "))
    }

    @Test
    fun `e idempotente`() {
        val once = TextNormalizer.normalize("  Ó Kasko, Ça Va?  ")
        assertEquals("o kasko, ca va?", once)
        assertEquals(once, TextNormalizer.normalize(once))
    }
}
