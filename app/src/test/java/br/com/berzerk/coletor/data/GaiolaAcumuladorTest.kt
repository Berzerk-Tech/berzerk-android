package br.com.berzerk.coletor.data

import br.com.berzerk.coletor.api.GaiolaConferirResposta
import br.com.berzerk.coletor.api.GaiolaPedidoDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GaiolaAcumuladorTest {
    /** Nexus de mentira: 3 peças por pedido (`E<pedido>-<peça>`); `X…` não é de pedido nenhum. */
    private fun nexus(lote: List<String>): GaiolaConferirResposta {
        val (soltos, dePedido) = lote.partition { it.startsWith("X") }
        val pedidos = dePedido.groupBy { it.substringBefore('-') }.map { (id, tags) -> GaiolaPedidoDto(id = id, numero = id, tagsTotal = 3, tagsLidas = tags.size) }
        return GaiolaConferirResposta(totalEpcs = lote.size, epcsSemPedido = soltos.size, pedidos = pedidos)
    }

    @Test fun cadaEtiquetaVaiUmaVezSoEOsPedidosSomam() {
        val a = GaiolaAcumulador()
        val tags = (1..400).flatMap { p -> (1..3).map { "E$p-$it" } } + (1..50).map { "X$it" }
        var enviadas = 0
        // Lidas embaralhadas e repetidas, como no leitor.
        (tags.shuffled(java.util.Random(7)) + tags).forEachIndexed { i, t ->
            a.leu(t)
            if (i % 40 == 0) a.pegarLote(150).takeIf { it.isNotEmpty() }?.let { enviadas += it.size; a.respondeu(it, nexus(it)) }
        }
        while (true) { val l = a.pegarLote(150); if (l.isEmpty()) break; enviadas += l.size; a.respondeu(l, nexus(l)) }
        assertEquals(1250, a.unicos)
        assertEquals(1250, enviadas)
        assertEquals(400, a.pedidos.size)
        assertTrue(a.pedidos.all { it.tagsLidas == 3 })
        assertEquals(50, a.semPedido)
        assertEquals(0, a.conferindo)
    }

    @Test fun falhaDeRedeDevolveOLoteSemContarDuasVezes() {
        val a = GaiolaAcumulador()
        listOf("E1-1", "E1-2").forEach { a.leu(it) }
        val lote = a.pegarLote(10)
        assertEquals(2, a.conferindo)
        a.falhou(lote)
        assertEquals(2, a.conferindo)
        val denovo = a.pegarLote(10)
        assertEquals(lote, denovo)
        a.respondeu(denovo, nexus(denovo))
        assertEquals(2, a.pedidos.single().tagsLidas)
        assertFalse(a.leu("e1-1 "))
    }

    @Test fun oUltimoAchadoFicaEmCimaENaoPula() {
        val a = GaiolaAcumulador()
        listOf("E1-1", "E2-1", "E1-2").forEach { t -> a.leu(t); a.pegarLote(1).let { a.respondeu(it, nexus(it)) } }
        assertEquals(listOf("E2", "E1"), a.pedidos.map { it.id })
        assertEquals(setOf("E2"), a.ultimos)
    }
}
