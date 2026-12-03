package br.com.ademar.kasko.domain.logic

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class SizeFormatterTest {

    private val mib = 1L shl 20
    private val gib = 1L shl 30

    @Test
    fun `abaixo de 1 GiB usa MB sem casas decimais`() {
        assertEquals("0 MB", SizeFormatter.format(0))
        assertEquals("0 MB", SizeFormatter.format(mib / 2 - 1))
        assertEquals("1 MB", SizeFormatter.format(mib / 2))
        assertEquals("1 MB", SizeFormatter.format(mib))
        assertEquals("500 MB", SizeFormatter.format(500 * mib))
        assertEquals("1024 MB", SizeFormatter.format(gib - 1))
    }

    @Test
    fun `a partir de 1 GiB usa GB com duas casas e virgula`() {
        assertEquals("1,00 GB", SizeFormatter.format(gib))
        assertEquals("1,50 GB", SizeFormatter.format(ModelImportValidator.MAX_BYTES))
        assertEquals("1,20 GB", SizeFormatter.format(ModelImportValidator.WARN_BYTES))
        assertEquals("1,05 GB", SizeFormatter.format(gib + gib / 20))
        assertEquals("2,00 GB", SizeFormatter.format(2 * gib - 1))
        assertEquals("10,25 GB", SizeFormatter.format(10 * gib + gib / 4))
    }

    @Test
    fun `valores grandes nao estouram`() {
        assertEquals("8589934592,00 GB", SizeFormatter.format(Long.MAX_VALUE))
    }

    @Test
    fun `rejeita bytes negativos`() {
        assertThrows<IllegalArgumentException> { SizeFormatter.format(-1) }
    }
}
