package br.com.berzerk.coletor.data

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot

/*
 * Mapa da arara (EXPERIMENTAL): de que direção cada etiqueta responde mais forte. Conta pura, sem Android.
 * O operador fica parado e varre APONTANDO o leitor; cada leitura vira (direção da mira, RSSI). A antena é
 * direcional, então o RSSI em dB cai mais ou menos como uma parábola ao afastar a mira da etiqueta:
 * rssi = pico - k * distância². O vértice da parábola é a direção da etiqueta.
 */

/** Direção da mira em graus. `x` cresce pra direita, `y` cresce pra cima. */
data class Mira(val x: Double, val y: Double)

data class AmostraMapa(val x: Double, val y: Double, val rssi: Int)

/** Uma etiqueta já posicionada (mesmos graus da [Mira]). */
data class PecaMapa(val epc: String, val modelo: String, val tamanho: String, val x: Double, val y: Double, val leituras: Int)

/** Um bolinho do mesmo modelo e tamanho no meio de outro tamanho. */
data class ForaDoLugar(val modelo: String, val tamanho: String, val dentroDe: String, val x: Double, val y: Double, val epcs: List<String>)

/** Menos leituras que isto não dá pra posicionar a etiqueta. */
const val MAPA_MIN_LEITURAS = 8
/** Um bolinho suspeito precisa de pelo menos tantas etiquetas (uma sozinha erra demais). */
const val MAPA_MIN_BOLINHO = 3
private const val MIN_POR_TAMANHO = 5
/** Queda típica de uma antena de ~70° (dB/grau²), quando a varredura não tem dado pra medir. */
private const val K_PADRAO = 0.005
private const val K_MIN = 0.002
private const val K_MAX = 0.03
/** Puxa a etiqueta com poucas leituras pro meio de onde ela foi lida, em vez de jogar longe. */
private const val AMARRA = 400.0
/** Centros de tamanhos mais perto que isto (graus) não são separáveis. */
private const val SEPARACAO_MIN = 8.0
private const val RAIO_BOLINHO = 9.0

/** Menor diferença entre dois ângulos, em -180..180. */
fun diferencaAngulo(a: Double, b: Double): Double {
    var d = (a - b) % 360.0
    if (d > 180.0) d -= 360.0
    if (d < -180.0) d += 360.0
    return d
}

/**
 * Pra onde o leitor aponta, pela matriz de rotação do Android (aparelho → mundo, 3×3 por linhas).
 * [pelaTraseira] = a antena sai pelas costas do aparelho (-Z); senão, pela ponta de cima (+Y).
 */
fun miraDaMatriz(r: FloatArray, pelaTraseira: Boolean): Mira {
    val c = if (pelaTraseira) 2 else 1
    val s = if (pelaTraseira) -1.0 else 1.0
    val leste = s * r[c]
    val norte = s * r[3 + c]
    val cima = (s * r[6 + c]).coerceIn(-1.0, 1.0)
    return Mira(Math.toDegrees(atan2(leste, norte)), Math.toDegrees(asin(cima)))
}

/** Liga os graus da mira aos pontos da foto (0..1, `y` pra baixo) por dois cantos que o operador mirou. */
data class CalibracaoMapa(val mira1: Mira, val fx1: Double, val fy1: Double, val mira2: Mira, val fx2: Double, val fy2: Double) {
    private val dx = diferencaAngulo(mira2.x, mira1.x)
    private val dy = mira2.y - mira1.y

    /** Mira em graus relativos ao canto 1 (tira a volta de 360°). */
    fun relativa(m: Mira) = Mira(diferencaAngulo(m.x, mira1.x), m.y - mira1.y)

    fun naFoto(x: Double, y: Double): Pair<Double, Double> = (fx1 + x / dx * (fx2 - fx1)) to (fy1 + y / dy * (fy2 - fy1))

    /** `null` = boa; senão, o que o operador precisa refazer. Canto 1 = de cima à esquerda; canto 2 = de baixo à direita. */
    fun problema(): String? = when {
        fx2 - fx1 < 0.15 || fy2 - fy1 < 0.15 -> "Os dois cantos estão perto demais na foto."
        dx < 5.0 || dy > -5.0 -> "A mira não foi do canto de cima à esquerda pro de baixo à direita. Mire de novo, girando o leitor sem sair do lugar."
        else -> null
    }
}

private class Somas(amostras: List<AmostraMapa>) {
    val n = amostras.size.toDouble()
    val mx = amostras.sumOf { it.x } / n
    val my = amostras.sumOf { it.y } / n
    val sxx = amostras.sumOf { (it.x - mx) * (it.x - mx) }
    val syy = amostras.sumOf { (it.y - my) * (it.y - my) }
    val sxy = amostras.sumOf { (it.x - mx) * (it.y - my) }
}

/** Resolve a regressão linear de [v] em x e y (já centrados), com [amarra] na diagonal. */
private fun inclinacoes(s: Somas, amostras: List<AmostraMapa>, v: DoubleArray, amarra: Double): Pair<Double, Double> {
    val mv = v.average()
    var svx = 0.0
    var svy = 0.0
    amostras.forEachIndexed { i, a ->
        svx += (a.x - s.mx) * (v[i] - mv)
        svy += (a.y - s.my) * (v[i] - mv)
    }
    val a = s.sxx + amarra
    val b = s.syy + amarra
    val det = a * b - s.sxy * s.sxy
    if (abs(det) < 1e-9) return 0.0 to 0.0
    return (svx * b - svy * s.sxy) / det to (svy * a - svx * s.sxy) / det
}

private fun quadrados(s: Somas, amostras: List<AmostraMapa>) =
    DoubleArray(amostras.size) { i -> val a = amostras[i]; (a.x - s.mx) * (a.x - s.mx) + (a.y - s.my) * (a.y - s.my) }

/**
 * Quanto o sinal cai por grau² ao desviar a mira. É da ANTENA, igual pra todas as etiquetas, então sai da
 * varredura inteira junta (por etiqueta seria só ruído).
 */
fun curvaturaDaAntena(series: Collection<List<AmostraMapa>>): Double {
    var cima = 0.0
    var baixo = 0.0
    for (amostras in series) {
        if (amostras.size < MAPA_MIN_LEITURAS) continue
        val s = Somas(amostras)
        val q = quadrados(s, amostras)
        val r = DoubleArray(amostras.size) { amostras[it].rssi.toDouble() }
        val (qx, qy) = inclinacoes(s, amostras, q, 1.0)
        val (rx, ry) = inclinacoes(s, amostras, r, 1.0)
        val mq = q.average()
        val mr = r.average()
        amostras.forEachIndexed { i, a ->
            val rq = q[i] - mq - qx * (a.x - s.mx) - qy * (a.y - s.my)
            val rr = r[i] - mr - rx * (a.x - s.mx) - ry * (a.y - s.my)
            cima -= rq * rr
            baixo += rq * rq
        }
    }
    if (baixo < 1e-6) return K_PADRAO
    return (cima / baixo).coerceIn(K_MIN, K_MAX)
}

/** Direção de uma etiqueta (vértice da parábola), ou `null` com leitura de menos. */
fun posicaoDaEtiqueta(amostras: List<AmostraMapa>, k: Double): Mira? {
    if (amostras.size < MAPA_MIN_LEITURAS) return null
    val s = Somas(amostras)
    val q = quadrados(s, amostras)
    // rssi + k·d² é um plano; a inclinação dele aponta pra etiqueta.
    val v = DoubleArray(amostras.size) { amostras[it].rssi + k * q[it] }
    val (bx, by) = inclinacoes(s, amostras, v, AMARRA)
    val x = s.mx + bx / (2 * k)
    val y = s.my + by / (2 * k)
    // Nunca muito além de onde a mira passou: lá é chute.
    return Mira(
        x.coerceIn(amostras.minOf { it.x } - 5.0, amostras.maxOf { it.x } + 5.0),
        y.coerceIn(amostras.minOf { it.y } - 5.0, amostras.maxOf { it.y } + 5.0),
    )
}

private fun mediana(v: List<Double>): Double {
    val o = v.sorted()
    val m = o.size / 2
    return if (o.size % 2 == 1) o[m] else (o[m - 1] + o[m]) / 2
}

/** Centro de cada tamanho na arara. Mediana: um bolinho trocado quase não puxa. */
fun centrosPorTamanho(pecas: List<PecaMapa>): Map<String, Mira> =
    pecas.filter { it.tamanho.isNotEmpty() && it.tamanho != "?" }.groupBy { it.tamanho }
        .filterValues { it.size >= MIN_POR_TAMANHO }
        .mapValues { (_, l) -> Mira(mediana(l.map { it.x }), mediana(l.map { it.y })) }

/** Pares de tamanhos que a varredura não conseguiu separar: ali o "nada fora do lugar" não vale. */
fun tamanhosSemSeparacao(centros: Map<String, Mira>): List<Pair<String, String>> {
    val l = centros.entries.toList()
    return l.indices.flatMap { i -> (i + 1 until l.size).map { j -> l[i] to l[j] } }
        .filter { (a, b) -> hypot(a.value.x - b.value.x, a.value.y - b.value.y) < SEPARACAO_MIN }
        .map { (a, b) -> a.key to b.key }
}

/**
 * Bolinhos no tamanho errado: etiquetas do mesmo modelo e tamanho, juntas, claramente mais perto do centro de
 * OUTRO tamanho do que do seu. O lugar certo de cada tamanho é aprendido da própria arara (onde está a maioria).
 */
fun acharForaDoLugar(pecas: List<PecaMapa>): List<ForaDoLugar> {
    val centros = centrosPorTamanho(pecas)
    if (centros.size < 2) return emptyList()
    fun invadido(tamanho: String, x: Double, y: Double): String? {
        val meu = centros[tamanho] ?: return null
        val (outro, c) = centros.filterKeys { it != tamanho }.minByOrNull { hypot(x - it.value.x, y - it.value.y) } ?: return null
        val separacao = hypot(meu.x - c.x, meu.y - c.y)
        if (separacao < SEPARACAO_MIN) return null
        val folga = hypot(x - meu.x, y - meu.y) - hypot(x - c.x, y - c.y)
        return if (folga > 0.3 * separacao) outro else null
    }
    return pecas.mapNotNull { p -> invadido(p.tamanho, p.x, p.y)?.let { p to it } }
        .groupBy { (p, outro) -> Triple(p.modelo, p.tamanho, outro) }
        .flatMap { (chave, l) ->
            agrupar(l.map { it.first }).filter { it.size >= MAPA_MIN_BOLINHO }.map { g ->
                ForaDoLugar(chave.first, chave.second, chave.third, mediana(g.map { it.x }), mediana(g.map { it.y }), g.map { it.epc })
            }
        }
        .sortedByDescending { it.epcs.size }
}

/** Junta as peças a até [RAIO_BOLINHO] graus de alguma do grupo. */
private fun agrupar(pecas: List<PecaMapa>): List<List<PecaMapa>> {
    val resto = pecas.toMutableList()
    val grupos = mutableListOf<List<PecaMapa>>()
    while (resto.isNotEmpty()) {
        val grupo = mutableListOf(resto.removeAt(0))
        var i = 0
        while (i < grupo.size) {
            val p = grupo[i++]
            val perto = resto.filter { hypot(it.x - p.x, it.y - p.y) <= RAIO_BOLINHO }
            grupo += perto
            resto.removeAll(perto.toSet())
        }
        grupos += grupo
    }
    return grupos
}

const val POTENCIA_MAPA_MIN = 10

/**
 * Ajuste automático da potência ANTES da varredura, pelo pico de RSSI de cada etiqueta na última janela. Forte
 * demais = lê tudo de qualquer direção e o mapa borra; fraco demais = faltam leituras. Igual à atual = está boa.
 */
fun proximaPotencia(atual: Int, picos: List<Int>, max: Int): Int {
    val passo = when {
        picos.size < 5 -> 3
        mediana(picos.map { it.toDouble() }) > -48 -> -2
        mediana(picos.map { it.toDouble() }) < -60 -> 2
        else -> 0
    }
    return (atual + passo).coerceIn(POTENCIA_MAPA_MIN, max.coerceAtLeast(POTENCIA_MAPA_MIN))
}
