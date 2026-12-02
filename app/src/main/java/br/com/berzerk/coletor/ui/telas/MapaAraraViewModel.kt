package br.com.berzerk.coletor.ui.telas

import android.content.Context
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.berzerk.coletor.core.Graph
import br.com.berzerk.coletor.data.AmostraMapa
import br.com.berzerk.coletor.data.Apontar
import br.com.berzerk.coletor.data.ForaDoLugar
import br.com.berzerk.coletor.data.Mira
import br.com.berzerk.coletor.data.POTENCIA_MAPA_MIN
import br.com.berzerk.coletor.data.PecaMapa
import br.com.berzerk.coletor.data.acharForaDoLugar
import br.com.berzerk.coletor.data.apontarDaMatriz
import br.com.berzerk.coletor.data.centrosPorTamanho
import br.com.berzerk.coletor.data.curvaturaDaAntena
import br.com.berzerk.coletor.data.parseNomeItag
import br.com.berzerk.coletor.data.posicaoDaEtiqueta
import br.com.berzerk.coletor.data.proximaPotencia
import br.com.berzerk.coletor.data.relativaA
import br.com.berzerk.coletor.data.tamanhoDaEtiqueta
import br.com.berzerk.coletor.data.tamanhosSemSeparacao
import br.com.berzerk.coletor.rfid.AjustesZebra
import br.com.berzerk.coletor.rfid.ImagerZebra
import br.com.berzerk.coletor.rfid.Leitura
import br.com.berzerk.coletor.rfid.QuadroImager
import br.com.berzerk.coletor.rfid.RfidEstado
import br.com.berzerk.coletor.rfid.RfidReader
import br.com.berzerk.coletor.rfid.TipoLeitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/** Uma imagem do leitor, no lugar pra onde ele apontava (graus). */
class PedacoMapa(val imagem: Bitmap, val x: Double, val y: Double, val tombo: Double)

data class MapaUi(
    /** `false` = achando a potência; `true` = potência travada, montando o mapa. */
    val varrendo: Boolean = false,
    val potencia: Int = 20,
    val ajustando: Boolean = true,
    val potenciaBoa: Boolean = false,
    val etiquetas: Int = 0,
    val leituras: Int = 0,
    val pecas: List<PecaMapa> = emptyList(),
    val fora: List<ForaDoLugar> = emptyList(),
    val colados: List<Pair<String, String>> = emptyList(),
    /** Fundo do mapa: imagens do leitor, da mais velha pra mais nova. */
    val fundo: List<PedacoMapa> = emptyList(),
    /** Pra onde aponta agora. */
    val cursor: Mira = Mira(0.0, 0.0),
    /** Empurra o calor pra cima/baixo (graus): a antena fica abaixo do leitor de cima. */
    val subirCalor: Int = 0,
    val sensor: String? = null,
    val aviso: String? = null,
)

/**
 * Mapa da arara (EXPERIMENTAL). Kit RFD40 + TC22: antena e leitor de código de barras apontam juntos pela ponta do
 * aparelho, então o giroscópio diz pra onde os DOIS olham. As imagens do leitor ([ImagerZebra]) montam o fundo e cada
 * etiqueta vira uma mancha na direção de onde responde mais forte (`data/MapaArara.kt`). Sem imagem, o mapa funciona
 * em fundo escuro. Nada vai pro Nexus nem pro Room. Ao sair, potência e ajustes do leitor voltam ao que eram.
 */
class MapaAraraViewModel : ViewModel(), SensorEventListener {
    private val _ui = MutableStateFlow(MapaUi())
    val ui: StateFlow<MapaUi> = _ui
    val imager = ImagerZebra(Graph.appContext, viewModelScope, ::aoQuadro)

    private class Giro(val em: Long, val matriz: FloatArray)

    private val sensores = Graph.appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    /** Histórico curto: leitura e imagem chegam atrasadas e precisam da mira de quando aconteceram. */
    private val giros = ArrayDeque<Giro>()
    private var zero: Mira? = null

    private val series = LinkedHashMap<String, MutableList<AmostraMapa>>()
    private val rotulos = HashMap<String, Pair<String, String>>()
    private val semCadastro = HashSet<String>()
    private val picos = HashMap<String, Int>()
    private val bruto = StringBuilder()
    private var total = 0
    private var mudou = false
    private var geracao = 0

    init {
        // O de JOGO não usa bússola: a arara é de metal e puxa o norte. Só interessa o giro relativo.
        val s = sensores.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sensores.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (s == null) {
            _ui.update { it.copy(aviso = "Este aparelho não informa pra onde está apontando. O mapa não funciona nele.") }
        } else {
            sensores.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME)
            _ui.update { it.copy(sensor = if (s.type == Sensor.TYPE_GAME_ROTATION_VECTOR) "giroscópio" else "bússola") }
        }
        prepararLeitor()
        imager.iniciar()
        viewModelScope.launch { RfidReader.leituras.collect { aoLer(it) } }
        viewModelScope.launch { while (isActive) { delay(60); moverCursor() } }
        viewModelScope.launch { while (isActive) { delay(800); if (mudou) { mudou = false; calcular() } } }
        viewModelScope.launch { while (isActive) { delay(1_500); ajustarPotencia() } }
    }

    private fun prepararLeitor() {
        RfidReader.parar()
        RfidReader.setPotencia(_ui.value.potencia)
        // S0 = a etiqueta responde sem parar (no normal ela cala depois de lida); sem DPO, que muda a potência sozinho.
        if (RfidReader.tipo.value == TipoLeitor.ZEBRA) {
            RfidReader.zebra.aplicarAjustes(AjustesZebra(sessao = 0, populacao = 100, dpo = false, perfilLink = Graph.prefs.ajustesZebra.value.perfilLink))
        }
    }

    private fun restaurarLeitor() {
        RfidReader.parar()
        RfidReader.setPotencia(Graph.prefs.potencia(RfidReader.tipo.value).value)
        if (RfidReader.tipo.value == TipoLeitor.ZEBRA) RfidReader.zebra.aplicarAjustes(Graph.prefs.ajustesZebra.value)
    }

    // ---- pra onde aponta ----

    override fun onSensorChanged(e: SensorEvent) {
        val m = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(m, e.values)
        giros.addLast(Giro(SystemClock.elapsedRealtime(), m))
        while (giros.size > 150) giros.removeAt(0)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /** Mira em graus a partir de onde o mapa começou. */
    private fun apontarEm(quando: Long): Apontar? {
        val a = giros.minByOrNull { abs(it.em - quando) }?.let { apontarDaMatriz(it.matriz) } ?: return null
        val z = zero ?: a.mira.also { zero = it }
        return Apontar(relativaA(z, a.mira), a.tombo)
    }

    private fun moverCursor() {
        val a = apontarEm(SystemClock.elapsedRealtime()) ?: return
        _ui.update { it.copy(cursor = a.mira) }
    }

    private fun aoQuadro(q: QuadroImager) {
        val a = apontarEm(q.em - ATRASO_IMAGEM_MS) ?: return
        val novo = PedacoMapa(q.imagem, a.mira.x, a.mira.y, a.tombo)
        // Um pedaço por região: o novo substitui o que cobria quase o mesmo lugar.
        _ui.update { ui ->
            val resto = ui.fundo.filter { abs(it.x - novo.x) > 12 || abs(it.y - novo.y) > 8 }
            ui.copy(fundo = resto.takeLast(MAX_PEDACOS - 1) + novo)
        }
    }

    // ---- leitura ----

    private fun aoLer(l: Leitura) {
        if (!_ui.value.varrendo) { picos[l.epc] = maxOf(picos[l.epc] ?: -200, l.rssi); return }
        val idade = (System.currentTimeMillis() - l.em).coerceAtLeast(0)
        val m = apontarEm(SystemClock.elapsedRealtime() - idade - ATRASO_LEITOR_MS)?.mira ?: return
        val lista = series.getOrPut(l.epc) { mutableListOf() }
        total++
        if (lista.size >= MAX_AMOSTRAS) return
        lista += AmostraMapa(m.x, m.y, l.rssi)
        bruto.append(l.em).append(';').append(l.epc).append(';').append(l.rssi).append(';').append(m.x).append(';').append(m.y).append('\n')
        mudou = true
    }

    private suspend fun calcular() {
        val minha = geracao
        val novos = series.keys.filter { it !in rotulos && it !in semCadastro }
        for (bloco in novos.chunked(500)) {
            val achados = runCatching { Graph.db.epcs().buscar(bloco) }.getOrNull() ?: continue
            for (e in achados) {
                val (categoria, modelo) = parseNomeItag(e.nome, e.tamanho)
                rotulos[e.epc] = "$categoria - $modelo" to tamanhoDaEtiqueta(e.nome, e.tamanho).ifEmpty { "?" }
            }
            semCadastro += bloco - achados.map { it.epc }.toSet()
        }
        val copia = series.mapValues { it.value.toList() }
        val nomes = HashMap(rotulos)
        val (pecas, fora, colados) = withContext(Dispatchers.Default) {
            val k = curvaturaDaAntena(copia.values)
            val p = copia.mapNotNull { (epc, a) ->
                val (modelo, tamanho) = nomes[epc] ?: ("Sem cadastro" to "?")
                posicaoDaEtiqueta(a, k)?.let { PecaMapa(epc, modelo, tamanho, it.x, it.y, a.size) }
            }
            Triple(p, acharForaDoLugar(p), tamanhosSemSeparacao(centrosPorTamanho(p)))
        }
        if (minha != geracao) return
        _ui.update { it.copy(etiquetas = copia.size, leituras = total, pecas = pecas, fora = fora, colados = colados) }
    }

    /** Antes da varredura, com a pistola ligada: para, muda a potência e volta a ler, até o sinal ficar bom. */
    private suspend fun ajustarPotencia() {
        val ui = _ui.value
        if (ui.varrendo) return
        val janela = picos.values.toList()
        picos.clear()
        _ui.update { it.copy(etiquetas = janela.size) }
        if (!ui.ajustando || RfidReader.estado.value !is RfidEstado.Lendo) return
        val nova = proximaPotencia(ui.potencia, janela, RfidReader.potenciaMax.value)
        _ui.update { it.copy(potencia = nova, potenciaBoa = nova == ui.potencia && janela.size >= 5) }
        if (nova != ui.potencia) trocarPotencia(nova)
    }

    private suspend fun trocarPotencia(dbm: Int) {
        val lia = RfidReader.estado.value is RfidEstado.Lendo
        RfidReader.parar()
        delay(250)
        RfidReader.setPotencia(dbm)
        delay(150)
        picos.clear()
        if (lia) RfidReader.comecar()
    }

    // ---- ações da tela ----

    fun mudarPotencia(delta: Int) {
        val nova = (_ui.value.potencia + delta).coerceIn(POTENCIA_MAPA_MIN, RfidReader.potenciaMax.value.coerceAtLeast(POTENCIA_MAPA_MIN))
        _ui.update { it.copy(potencia = nova, ajustando = false, potenciaBoa = false) }
        viewModelScope.launch { trocarPotencia(nova) }
    }

    fun ligarAjuste() = _ui.update { it.copy(ajustando = true, potenciaBoa = false) }

    /** Trava a potência e começa o mapa do zero, com a frente atual no meio. */
    fun comecarVarredura() {
        limpar()
        _ui.update { it.copy(varrendo = true) }
        if (RfidReader.estado.value !is RfidEstado.Lendo) RfidReader.gatilho(true)
    }

    fun voltarProAjuste() {
        RfidReader.parar()
        limpar()
        _ui.update { it.copy(varrendo = false, potenciaBoa = false) }
    }

    fun moverCalor(graus: Int) = _ui.update { it.copy(subirCalor = (it.subirCalor + graus).coerceIn(-30, 30)) }

    fun limpar() {
        geracao++
        series.clear()
        picos.clear()
        bruto.setLength(0)
        total = 0
        mudou = false
        zero = null
        _ui.update { it.copy(etiquetas = 0, leituras = 0, pecas = emptyList(), fora = emptyList(), colados = emptyList(), fundo = emptyList()) }
    }

    /** CSV com as leituras cruas, pra estudar a varredura fora do aparelho. */
    fun exportar(contexto: Context): File? = runCatching {
        val pasta = File(contexto.cacheDir, "mapa").apply { mkdirs() }
        val arquivo = File(pasta, "mapa-arara-${System.currentTimeMillis()}.csv")
        val img = imager.estado.value
        arquivo.bufferedWriter().use { w ->
            w.write("# potencia=${_ui.value.potencia} sensor=${_ui.value.sensor} datawedge=${img.versao} modo=${img.modo} quadros=${img.quadros} resposta=${img.resposta} subirCalor=${_ui.value.subirCalor}\n")
            w.write("quando;epc;rssi;x;y;modelo;tamanho\n")
            bruto.lineSequence().filter { it.isNotEmpty() }.forEach { linha ->
                val n = rotulos[linha.split(';')[1]]
                w.write("$linha;${n?.first.orEmpty()};${n?.second.orEmpty()}\n")
            }
        }
        arquivo
    }.getOrNull()

    override fun onCleared() {
        sensores.unregisterListener(this)
        imager.liberar()
        restaurarLeitor()
        super.onCleared()
    }

    private companion object {
        /** Do ar até o app. Chutes iniciais: varrer ida e volta cancela o que sobrar. */
        const val ATRASO_LEITOR_MS = 120L
        const val ATRASO_IMAGEM_MS = 120L
        const val MAX_AMOSTRAS = 600
        const val MAX_PEDACOS = 40
    }
}
