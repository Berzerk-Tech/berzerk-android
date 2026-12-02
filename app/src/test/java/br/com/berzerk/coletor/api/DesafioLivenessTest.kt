package br.com.berzerk.coletor.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesafioLivenessTest {
    @Test fun `so movimento explicito dispensa a luz`() {
        assertFalse(desafioComLuz("movimento"))
        assertTrue(desafioComLuz("luz"))
        assertTrue(desafioComLuz(null))
        assertTrue(desafioComLuz("qualquer-coisa-nova"))
    }

    @Test fun `resposta sem desafio ou com valor novo ainda le`() {
        val sem = JsonCfg.json.decodeFromString<LivenessResponse>("""{"sessionId":"s","regiao":"us-east-1"}""")
        assertNull(sem.desafio)
        assertTrue(desafioComLuz(sem.desafio))
        val mov = JsonCfg.json.decodeFromString<LivenessResponse>("""{"sessionId":"s","desafio":"movimento"}""")
        assertEquals("movimento", mov.desafio)
        assertFalse(desafioComLuz(mov.desafio))
    }
}
