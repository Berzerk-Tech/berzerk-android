package br.com.berzerk.coletor.data

import br.com.berzerk.coletor.rfid.ModoImager
import br.com.berzerk.coletor.rfid.brilhoParaArgb
import br.com.berzerk.coletor.rfid.modoDoImager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.hypot
import kotlin.math.sin

/**
 * SIMULAÇÃO, não medida: arara com um tamanho por andar, 30 cm (17° a 1 m) entre andares. Serve pra saber se a
 * conta acha o bolinho quando a física se comporta; a arara de verdade (metal, peça grudada) só o teste no CD diz.
 */
class MapaAraraTest {
    private val andares = listOf("P", "M", "G", "GG", "XG")
    private val k = 0.005

    private fun varrer(rnd: Random, px: Double, py: Double, leituras: Int = 30, ruido: Double = 3.0): List<AmostraMapa> {
        val pico = -45 + rnd.nextGaussian() * 4
        val fase = rnd.nextDouble() * 6.28
        val saida = mutableListOf<AmostraMapa>()
        var tentativas = 0
        while (saida.size < leituras && tentativas++ < 5_000) {
            val x = -35 + rnd.nextDouble() * 70
            val y = -55 + rnd.nextDouble() * 110
            val d = hypot(x - px, y - py)
            // Reflexo: ondulação que depende da direção e não some com mais leituras.
            val reflexo = 2 * sin((x + y) / 9 + fase)
            val rssi = pico - k * d * d + reflexo + rnd.nextGaussian() * ruido
            if (rssi > -66) saida += AmostraMapa(x, y, rssi.toInt())
        }
        return saida
    }

    /** 40 peças por andar; [trocadas] G a mais vão parar no andar do P. */
    private fun arara(rnd: Random, trocadas: Int): List<PecaMapa> {
        val reais = andares.flatMapIndexed { i, t -> List(40) { n -> Triple("$t$n", t, (rnd.nextDouble() * 24 - 12) to (34.0 - 17 * i)) } } +
            List(trocadas) { n -> Triple("X$n", "G", (4 + rnd.nextDouble() * 3) to 34.0) }
        val series = reais.associate { (epc, _, pos) -> epc to varrer(rnd, pos.first, pos.second) }
        val antena = curvaturaDaAntena(series.values)
        return reais.mapNotNull { (epc, t, _) -> posicaoDaEtiqueta(series.getValue(epc), antena)?.let { PecaMapa(epc, "Leg Day", t, it.x, it.y, 30) } }
    }

    @Test fun semRuidoAchaADirecao() {
        val rnd = Random(1)
        val a = List(60) {
            val x = -30 + rnd.nextDouble() * 60
            val y = -30 + rnd.nextDouble() * 60
            AmostraMapa(x, y, (-40 - 0.01 * ((x - 8) * (x - 8) + (y + 5) * (y + 5))).toInt())
        }
        val p = posicaoDaEtiqueta(a, curvaturaDaAntena(listOf(a)))
        assertNotNull(p)
        assertEquals(8.0, p!!.x, 2.0)
        assertEquals(-5.0, p.y, 2.0)
    }

    @Test fun poucasLeiturasNaoPosiciona() = assertNull(posicaoDaEtiqueta(List(MAPA_MIN_LEITURAS - 1) { AmostraMapa(it.toDouble(), 0.0, -50) }, k))

    @Test fun bolinhoDeGNoAndarDoP() {
        var achou = 0
        for (semente in 1L..20L) {
            val r = acharForaDoLugar(arara(Random(semente), trocadas = 10))
            if (r.any { it.tamanho == "G" && it.dentroDe == "P" && it.epcs.count { e -> e.startsWith("X") } >= 5 }) achou++
        }
        println("mapa da arara (simulado): achou o bolinho em $achou de 20")
        assertTrue("achou só $achou de 20", achou >= 18)
    }

    @Test fun araraCertaNaoAcusa() {
        var falsos = 0
        for (semente in 101L..120L) if (acharForaDoLugar(arara(Random(semente), trocadas = 0)).isNotEmpty()) falsos++
        println("mapa da arara (simulado): alarme falso em $falsos de 20")
        assertTrue("alarme falso em $falsos de 20", falsos <= 2)
    }

    @Test fun tamanhosJuntosAvisaEmVezDeAcusar() {
        val pecas = listOf("P", "M").flatMapIndexed { i, t -> List(10) { PecaMapa("$t$it", "Leg Day", t, it.toDouble(), i * 3.0, 30) } }
        assertTrue(acharForaDoLugar(pecas).isEmpty())
        assertEquals(1, tamanhosSemSeparacao(centrosPorTamanho(pecas)).size)
    }

    @Test fun apontaPelaPontaDeCima() {
        // Aparelho deitado, ponta pro norte: rotação identidade.
        val norte = apontarDaMatriz(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f))
        assertEquals(0.0, norte.mira.x, 0.01)
        assertEquals(0.0, norte.mira.y, 0.01)
        assertEquals(0.0, norte.tombo, 0.01)
        // Girado pro leste (direita): o ângulo cresce.
        assertEquals(90.0, apontarDaMatriz(floatArrayOf(0f, 1f, 0f, -1f, 0f, 0f, 0f, 0f, 1f)).mira.x, 0.01)
    }

    @Test fun miraRelativaPassaPelaVoltaDe360() {
        assertEquals(20.0, relativaA(Mira(170.0, 0.0), Mira(-170.0, 0.0)).x, 0.001)
        // Apontando 60° pra cima, o mesmo giro vale metade.
        assertEquals(10.0, relativaA(Mira(0.0, 0.0), Mira(20.0, 60.0)).x, 0.001)
    }

    @Test fun imagemDoLeitorPulaASobraDaLinha() {
        // 4×2 com 2 bytes de sobra por linha (stride 6).
        val dados = byteArrayOf(10, 20, 30, 40, 99, 99, 50, 60, 70, -1, 99, 99)
        val px = brilhoParaArgb(dados, 4, 2, 6, 1)
        assertEquals(listOf(10, 20, 30, 40, 50, 60, 70, 255), px.map { it and 0xFF })
        assertEquals(listOf(10, 30), brilhoParaArgb(dados, 4, 2, 6, 2).map { it and 0xFF })
    }

    @Test fun modoPelaVersaoDoDataWedge() {
        assertEquals(ModoImager.FLUXO, modoDoImager("15.0.52"))
        assertEquals(ModoImager.FLUXO, modoDoImager("16.1.3"))
        assertEquals(ModoImager.VISOR, modoDoImager("15.0.21"))
        assertEquals(ModoImager.VISOR, modoDoImager("11.4.46"))
        assertEquals(ModoImager.VISOR, modoDoImager("13.0.225"))
        assertNull(modoDoImager("8.2.709"))
    }

    @Test fun primeiraLeituraJaViraPontoMasNaoEFirme() {
        assertEquals(Mira(3.0, 4.0), palpiteDaEtiqueta(listOf(AmostraMapa(0.0, 0.0, -70), AmostraMapa(3.0, 4.0, -50))))
        assertNull(palpiteDaEtiqueta(emptyList()))
        assertTrue(!PecaMapa("A", "Leg Day", "G", 0.0, 0.0, MAPA_MIN_LEITURAS - 1).firme)
        assertTrue(PecaMapa("A", "Leg Day", "G", 0.0, 0.0, MAPA_MIN_LEITURAS).firme)
    }

    @Test fun potenciaSobeDesceEPara() {
        assertEquals(23, proximaPotencia(20, emptyList(), 30))
        assertEquals(18, proximaPotencia(20, List(20) { -40 }, 30))
        assertEquals(22, proximaPotencia(20, List(20) { -65 }, 30))
        assertEquals(20, proximaPotencia(20, List(20) { -54 }, 30))
        assertEquals(30, proximaPotencia(30, emptyList(), 30))
        assertEquals(10, proximaPotencia(10, List(20) { -40 }, 30))
    }
}
