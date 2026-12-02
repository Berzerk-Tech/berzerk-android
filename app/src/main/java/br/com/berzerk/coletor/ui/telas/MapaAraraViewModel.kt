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
import br.com.berzerk.coletor.data.CalibracaoMapa
import br.com.berzerk.coletor.data.ForaDoLugar
import br.com.berzerk.coletor.data.Mira
import br.com.berzerk.coletor.data.POTENCIA_MAPA_MIN
import br.com.berzerk.coletor.data.PecaMapa
import br.com.berzerk.coletor.data.acharForaDoLugar
import br.com.berzerk.coletor.data.centrosPorTamanho
import br.com.berzerk.coletor.data.curvaturaDaAntena
import br.com.berzerk.coletor.data.miraDaMatriz
import br.com.berzerk.coletor.data.parseNomeItag
import br.com.berzerk.coletor.data.posicaoDaEtiqueta
import br.com.berzerk.coletor.data.proximaPotencia
import br.com.berzerk.coletor.data.tamanhoDaEtiqueta
import br.com.berzerk.coletor.data.tamanhosSemSeparacao
import br.com.berzerk.coletor.rfid.AjustesZebra
import br.com.berzerk.coletor.rfid.Leitura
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

enum class PassoMapa { CAMERA, CANTO_1, CANTO_2, VARRER }

data class MapaUi(
    val passo: PassoMapa = PassoMapa.CAMERA,
    val foto: Bitmap? = null,
    /** Cantos da arara na foto (0..1), que o operador ajusta tocando. */
    val canto1: Pair<Float, Float> = 0.12f to 0.12f,
    val canto2: Pair<Float, Float> = 0.88f to 0.88f,
    val potencia: Int = 20,
    val ajustando: Boolean = true,
    val potenciaBoa: Boolean = false,
    val etiquetas: Int = 0,
    val leituras: Int = 0,
    val pecas: List<PecaMapa> = emptyList(),
    val fora: List<ForaDoLugar> = emptyList(),
    val colados: List<Pair<String, String>> = emptyList(),
    /** Onde o leitor aponta agora, na foto. */
    val cursor: Pair<Float, Float>? = null,
    val calibracao: CalibracaoMapa? = null,
    val pelaTraseira: Boolean = false,
    val sensor: String? = null,
    val aviso: String? = null,
)

/**
 * Mapa da arara (EXPERIMENTAL, só no app de teste). Câmera + pistola ligada acham a potência → foto → o operador
 * mira os dois cantos da arara (casa os graus do giroscópio com a foto) → varre sem sair do lugar. Conta em
 * `data/MapaArara.kt`. Nada vai pro Nexus nem pro Room. Ao sair, potência e ajustes do leitor voltam ao que eram.
 */
class MapaAraraViewModel : ViewModel(), SensorEventListener {
    private val _ui = MutableStateFlow(MapaUi())
    val ui: StateFlow<MapaUi> = _ui

    private class Giro(val em: Long, val matriz: FloatArray)

    private val sensores = Graph.appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    /** Histórico curto: a leitura chega do sled atrasada e precisa da mira de quando aconteceu. */
    private val giros = ArrayDeque<Giro>()

    private val series = LinkedHashMap<String, MutableList<AmostraMapa>>()
    private val rotulos = HashMap<String, Pair<String, String>>()
    private val semCadastro = HashSet<String>()
    private val picos = HashMap<String, Int>()
    private val bruto = StringBuilder()
    private var miraCanto1: Mira? = null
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
        viewModelScope.launch { RfidReader.leituras.collect { aoLer(it) } }
        viewModelScope.launch { while (isActive) { delay(80); moverCursor() } }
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

    // ---- sensor ----

    override fun onSensorChanged(e: SensorEvent) {
        val m = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(m, e.values)
        giros.addLast(Giro(SystemClock.elapsedRealtime(), m))
        while (giros.size > 150) giros.removeAt(0)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun miraEm(quando: Long): Mira? = giros.minByOrNull { abs(it.em - quando) }?.let { miraDaMatriz(it.matriz, _ui.value.pelaTraseira) }

    private fun moverCursor() {
        val c = _ui.value.calibracao ?: return
        val r = c.relativa(miraEm(SystemClock.elapsedRealtime()) ?: return)
        val (x, y) = c.naFoto(r.x, r.y)
        _ui.update { it.copy(cursor = x.toFloat() to y.toFloat()) }
    }

    // ---- leitura ----

    private fun aoLer(l: Leitura) {
        val ui = _ui.value
        if (ui.passo == PassoMapa.CAMERA) picos[l.epc] = maxOf(picos[l.epc] ?: -200, l.rssi)
        val c = ui.calibracao
        if (ui.passo != PassoMapa.VARRER || c == null) return
        val idade = (System.currentTimeMillis() - l.em).coerceAtLeast(0)
        val r = c.relativa(miraEm(SystemClock.elapsedRealtime() - idade - ATRASO_LEITOR_MS) ?: return)
        val lista = series.getOrPut(l.epc) { mutableListOf() }
        total++
        if (lista.size >= MAX_AMOSTRAS) return
        lista += AmostraMapa(r.x, r.y, l.rssi)
        bruto.append(l.em).append(';').append(l.epc).append(';').append(l.rssi).append(';').append(r.x).append(';').append(r.y).append('\n')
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

    /** Só no passo da câmera, com a pistola ligada: para, muda a potência e volta a ler, até o sinal ficar bom. */
    private suspend fun ajustarPotencia() {
        val ui = _ui.value
        if (ui.passo != PassoMapa.CAMERA) return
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
        // Fotografou no meio da troca: a pistola fica parada.
        if (lia && _ui.value.passo == PassoMapa.CAMERA) RfidReader.comecar()
    }

    // ---- ações da tela ----

    fun mudarPotencia(delta: Int) {
        val nova = (_ui.value.potencia + delta).coerceIn(POTENCIA_MAPA_MIN, RfidReader.potenciaMax.value.coerceAtLeast(POTENCIA_MAPA_MIN))
        _ui.update { it.copy(potencia = nova, ajustando = false, potenciaBoa = false) }
        viewModelScope.launch { trocarPotencia(nova) }
    }

    fun ligarAjuste() = _ui.update { it.copy(ajustando = true, potenciaBoa = false) }

    /** Muda de onde sai a antena; a mira já feita não vale mais. */
    fun trocarSaidaDaAntena() {
        _ui.update { it.copy(pelaTraseira = !it.pelaTraseira) }
        if (_ui.value.foto != null) refazerMira()
    }

    fun fotografou(foto: Bitmap?) {
        if (foto == null) { _ui.update { it.copy(aviso = "A câmera ainda não abriu. Tente de novo.") }; return }
        RfidReader.parar()
        _ui.update { it.copy(foto = foto, passo = PassoMapa.CANTO_1, aviso = null) }
    }

    fun tocouNaFoto(x: Float, y: Float) = _ui.update {
        when (it.passo) {
            PassoMapa.CANTO_1 -> it.copy(canto1 = x to y)
            PassoMapa.CANTO_2 -> it.copy(canto2 = x to y)
            else -> it
        }
    }

    /** "Estou mirando aqui": guarda a direção do leitor pro canto marcado. */
    fun confirmarCanto() {
        val ui = _ui.value
        val m = miraEm(SystemClock.elapsedRealtime())
        if (m == null) { _ui.update { it.copy(aviso = "O aparelho ainda não disse pra onde aponta. Mexa ele um pouco.") }; return }
        if (abs(m.y) > 65) {
            _ui.update { it.copy(aviso = "O leitor parece apontar pro teto ou pro chão. Se ele está mirando a arara, toque em \"Antena\" lá em cima.") }
            return
        }
        if (ui.passo == PassoMapa.CANTO_1) {
            miraCanto1 = m
            _ui.update { it.copy(passo = PassoMapa.CANTO_2, aviso = null) }
            return
        }
        val m1 = miraCanto1 ?: return
        val c = CalibracaoMapa(m1, ui.canto1.first.toDouble(), ui.canto1.second.toDouble(), m, ui.canto2.first.toDouble(), ui.canto2.second.toDouble())
        val problema = c.problema()
        if (problema != null) { _ui.update { it.copy(passo = PassoMapa.CANTO_1, aviso = problema) }; return }
        limpar()
        _ui.update { it.copy(calibracao = c, passo = PassoMapa.VARRER, aviso = null) }
    }

    fun refazerMira() {
        RfidReader.parar()
        limpar()
        _ui.update { it.copy(passo = PassoMapa.CANTO_1, calibracao = null, cursor = null, aviso = null) }
    }

    fun novaFoto() {
        RfidReader.parar()
        limpar()
        _ui.update { it.copy(passo = PassoMapa.CAMERA, foto = null, calibracao = null, cursor = null, aviso = null, potenciaBoa = false) }
    }

    fun limpar() {
        geracao++
        series.clear()
        picos.clear()
        bruto.setLength(0)
        total = 0
        mudou = false
        _ui.update { it.copy(etiquetas = 0, leituras = 0, pecas = emptyList(), fora = emptyList(), colados = emptyList()) }
    }

    /** CSV com as leituras cruas, pra estudar a varredura fora do aparelho. */
    fun exportar(contexto: Context): File? = runCatching {
        val pasta = File(contexto.cacheDir, "mapa").apply { mkdirs() }
        val arquivo = File(pasta, "mapa-arara-${System.currentTimeMillis()}.csv")
        arquivo.bufferedWriter().use { w ->
            w.write("# potencia=${_ui.value.potencia} sensor=${_ui.value.sensor} traseira=${_ui.value.pelaTraseira}\n")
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
        restaurarLeitor()
        super.onCleared()
    }

    private companion object {
        /** Do ar até o app pelo Bluetooth. Chute inicial: varrer ida e volta cancela o que sobrar. */
        const val ATRASO_LEITOR_MS = 120L
        const val MAX_AMOSTRAS = 600
    }
}
