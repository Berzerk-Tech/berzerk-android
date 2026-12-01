package br.com.berzerk.coletor.dispositivo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodigoPareamentoTest {
    @Test
    fun `maiusculas automaticas`() {
        assertEquals("ABCD2345", CodigoPareamento.normalizar("abcd2345"))
    }

    @Test
    fun `colar com espacos e hifen normaliza`() {
        assertEquals("ABCD2345", CodigoPareamento.normalizar(" abcd-2345 \n"))
        assertEquals("ABCD2345", CodigoPareamento.normalizar("ab cd 23 45"))
    }

    @Test
    fun `alfabeto sem 0 O 1 I`() {
        assertEquals("ABCD", CodigoPareamento.normalizar("A0B1C-O-I-D"))
    }

    @Test
    fun `corta em 8 caracteres`() {
        assertEquals("ABCDEFGH", CodigoPareamento.normalizar("ABCDEFGHJKL"))
    }

    @Test
    fun `completo so com 8`() {
        assertFalse(CodigoPareamento.completo(CodigoPareamento.normalizar("ABCD234")))
        assertTrue(CodigoPareamento.completo(CodigoPareamento.normalizar("ABCD2345")))
        assertEquals("", CodigoPareamento.normalizar(""))
    }
}
