package br.com.berzerk.coletor.rfid

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import br.com.berzerk.coletor.update.UpdateManager.Companion.compararSemver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.ByteArrayOutputStream

/** Como o DataWedge deste aparelho entrega imagem do leitor de código de barras. */
enum class ModoImager(val workflow: String, val rotulo: String) {
    /** Quadros seguidos (DataWedge 15.0.52+). */
    FLUXO("imager_frames_streaming", "ao vivo"),
    /** O vídeo existe, mas só na tela do próprio DataWedge (11.2+): ela fica aberta e o calor vai por cima. */
    VISOR("free_form_capture", "na tela do DataWedge"),
}

data class EstadoImager(
    val versao: String? = null,
    val modo: ModoImager? = null,
    val querendo: Boolean = false,
    val quadros: Int = 0,
    val luz: Boolean = false,
    /** Última resposta do DataWedge, pra mostrar na tela de teste. */
    val resposta: String = "procurando o DataWedge…",
    /** As últimas respostas, da mais velha pra mais nova: vão no arquivo de "Enviar dados". */
    val historico: List<String> = emptyList(),
)

/** [em] = `SystemClock.elapsedRealtime()` de quando o quadro chegou. */
class QuadroImager(val imagem: Bitmap, val em: Long)

/**
 * Bytes de brilho → pixels ARGB, um a cada [passo]. `Y8` é só brilho; em `YUV` o plano de brilho vem primeiro, então
 * a mesma leitura serve (sai em cinza). [stride] = bytes por linha, que pode passar da largura.
 */
fun brilhoParaArgb(dados: ByteArray, largura: Int, altura: Int, stride: Int, passo: Int): IntArray {
    val w = largura / passo
    val h = altura / passo
    require(w > 0 && h > 0 && stride >= largura && dados.size >= stride * (altura - 1) + largura) { "quadro incompleto" }
    return IntArray(w * h) { i ->
        val y = dados[(i / w) * passo * stride + (i % w) * passo].toInt() and 0xFF
        (0xFF shl 24) or (y shl 16) or (y shl 8) or y
    }
}

/** Escolhe o modo pela versão do DataWedge; `null` = não tem imagem do leitor. */
fun modoDoImager(versaoDataWedge: String): ModoImager? = when {
    compararSemver(versaoDataWedge, "15.0.52") >= 0 -> ModoImager.FLUXO
    compararSemver(versaoDataWedge, "11.2.0") >= 0 -> ModoImager.VISOR
    else -> null
}

/**
 * EXPERIMENTAL (mapa da arara): imagem do leitor de código de barras do topo do TC22, que aponta junto com a antena
 * do RFD40. Não é uma câmera do Android; quem entrega é o DataWedge (Workflow Input). Cria o perfil [PERFIL] só
 * pro próprio app. Contrato: techdocs.zebra.com/datawedge (Workflow Input, SetConfig, RequestFrame).
 */
class ImagerZebra(private val ctx: Context, private val escopo: CoroutineScope, private val aoQuadro: (QuadroImager) -> Unit) {
    private val _estado = MutableStateFlow(EstadoImager())
    val estado: StateFlow<EstadoImager> = _estado

    private var registrado = false
    private var capturando = false
    private var ocupado = false
    private var ultimoPedido = 0L
    private var tentativas = 0
    private var reabrirEm = 0L

    /** A tela do DataWedge está aberta por cima do app. */
    var visorAberto = false; private set
    /** `false` = falta a permissão de desenhar por cima: abrir a câmera só taparia o mapa. */
    var podeAbrirVisor: () -> Boolean = { false }
    /** Acabamos de mandar abrir: se o app for coberto agora, é pela câmera. */
    val esperandoVisor get() = _estado.value.querendo && _estado.value.modo == ModoImager.VISOR && SystemClock.elapsedRealtime() - ultimoInicio < 5_000
    private var ultimoInicio = 0L

    private val receptor = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                ACAO_RESULTADO -> aoResultado(i)
                ACAO_NOTIFICACAO -> i.getBundleExtra("com.symbol.datawedge.api.NOTIFICATION")?.let { aoNotificar(it) }
                acaoImagem -> aoImagem(i)
            }
        }
    }
    private val acaoImagem = "${ctx.packageName}.IMAGEM_DO_LEITOR"

    fun iniciar() {
        if (registrado) return
        val instalado = runCatching { ctx.packageManager.getPackageInfo(DATAWEDGE, 0) }.isSuccess
        if (!instalado) { dizer("este aparelho não tem DataWedge"); return }
        val filtro = IntentFilter().apply {
            addAction(ACAO_RESULTADO)
            addAction(ACAO_NOTIFICACAO)
            addAction(acaoImagem)
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        ContextCompat.registerReceiver(ctx, receptor, filtro, ContextCompat.RECEIVER_EXPORTED)
        registrado = true
        mandar("REGISTER_FOR_NOTIFICATION", pedidoDeAviso())
        mandar("GET_VERSION_INFO", "")
        escopo.launch {
            delay(4_000)
            if (_estado.value.versao == null) dizer("o DataWedge não respondeu")
        }
        escopo.launch { while (isActive) { delay(400); vigiar() } }
    }

    fun liberar() {
        if (!registrado) return
        _estado.update { it.copy(querendo = false) }
        mandar("SOFT_SCAN_TRIGGER", "STOP_SCANNING")
        mandar("UNREGISTER_FOR_NOTIFICATION", pedidoDeAviso())
        // Fora desta tela o botão amarelo volta a ser o leitor de código de barras de sempre.
        ctx.sendBroadcast(intencao("DELETE_PROFILE").putExtra("com.symbol.datawedge.api.DELETE_PROFILE", arrayOf(PERFIL)))
        runCatching { ctx.unregisterReceiver(receptor) }
        registrado = false
    }

    /** Liga a imagem. Se o DataWedge ainda não respondeu, o [vigiar] liga assim que ele responder. */
    fun ligar() {
        tentativas = 0
        _estado.update { it.copy(querendo = true) }
    }

    /** O app foi coberto pela tela do DataWedge. */
    fun visorAbriu() {
        visorAberto = true
        tentativas = 0
        dizer("câmera aberta")
    }

    /** O app voltou a aparecer: a sessão da câmera acabou (no máximo 60 s). Reabre se ainda quer. */
    fun visorFechou() {
        visorAberto = false
        capturando = false
        reabrirEm = SystemClock.elapsedRealtime() + 500
    }

    private fun disparar(valor: String) {
        ultimoInicio = SystemClock.elapsedRealtime()
        mandar("SOFT_SCAN_TRIGGER", valor)
    }

    fun parar() {
        _estado.update { it.copy(querendo = false) }
        capturando = false
        mandar("SOFT_SCAN_TRIGGER", "STOP_SCANNING")
    }

    fun trocarLuz() {
        _estado.update { it.copy(luz = !it.luz) }
        _estado.value.modo?.let { configurar(it) }
    }

    /**
     * Fluxo: a sessão dura no máximo 60 s e um pedido de quadro pode se perder, então religa e pede de novo.
     * Visor: UM disparo abre e deixa aberto. Disparar com ele aberto fotografa e FECHA (era o abre-e-fecha da 0.3.35).
     */
    private fun vigiar() {
        val e = _estado.value
        if (!e.querendo || ocupado) return
        val agora = SystemClock.elapsedRealtime()
        when (e.modo) {
            ModoImager.FLUXO -> {
                if (!capturando && agora - ultimoInicio > 2_500) disparar("START_SCANNING")
                if (capturando && agora - ultimoPedido > 900) pedirQuadro()
            }
            ModoImager.VISOR -> {
                if (visorAberto || agora < reabrirEm || agora - ultimoInicio < 4_000) return
                if (!podeAbrirVisor()) { if (!e.resposta.startsWith("falta")) dizer("falta liberar \"aparecer sobre outros apps\""); return }
                if (tentativas++ < 4) disparar("START_SCANNING") else { _estado.update { it.copy(querendo = false) }; dizer("a tela da câmera não abriu") }
            }
            null -> Unit
        }
    }

    private fun pedirQuadro() {
        ultimoPedido = SystemClock.elapsedRealtime()
        mandar("REQUEST_FRAME", "")
    }

    private fun aoResultado(i: Intent) {
        i.getBundleExtra("com.symbol.datawedge.api.RESULT_GET_VERSION_INFO")?.let { b ->
            val v = b.getString("DATAWEDGE").orEmpty().trim()
            val modo = modoDoImager(v)
            _estado.update { it.copy(versao = v, modo = modo, resposta = if (modo == null) "DataWedge $v não entrega imagem do leitor" else "configurando ${modo.rotulo}") }
            if (modo != null) configurar(modo)
            return
        }
        val comando = i.getStringExtra("COMMAND") ?: return
        val resultado = i.getStringExtra("RESULT").orEmpty()
        val codigo = codigos(i)
        Log.i(TAG, "$comando $resultado $codigo")
        dizer("${comando.substringAfterLast('.')}: $resultado $codigo".trim())
        // O aparelho disse que não faz fluxo: cai pra foto por disparo.
        if (codigo.contains("FEATURE_NOT_SUPPORTED") && _estado.value.modo == ModoImager.FLUXO) {
            capturando = false
            _estado.update { it.copy(modo = ModoImager.VISOR) }
            configurar(ModoImager.VISOR)
        }
    }

    /** `RESULT_INFO` vem como Bundle ou lista de Bundles, conforme o comando. */
    @Suppress("DEPRECATION")
    private fun codigos(i: Intent): String {
        val info = i.extras?.get("RESULT_INFO") ?: return ""
        val lista = (info as? List<*>)?.filterIsInstance<Bundle>() ?: listOfNotNull(info as? Bundle)
        return lista.flatMap { b -> b.keySet().filter { it.contains("CODE") }.mapNotNull { k -> b.get(k)?.toString() } }.joinToString()
    }

    private fun aoNotificar(b: Bundle) {
        if (b.getString("NOTIFICATION_TYPE") != "WORKFLOW_STATUS") return
        val status = b.getString("STATUS").orEmpty()
        Log.i(TAG, "workflow $status")
        dizer("leitor: $status")
        val antes = capturando
        capturando = status == "CAPTURING_STARTED"
        if (capturando && !antes && _estado.value.modo == ModoImager.FLUXO) pedirQuadro()
    }

    private fun aoImagem(i: Intent) {
        val json = i.getStringExtra("com.symbol.datawedge.data") ?: i.getStringExtra("com.symbol.datawedge.decode_data") ?: return
        if (ocupado) return
        ocupado = true
        val em = SystemClock.elapsedRealtime()
        escopo.launch {
            val r = withContext(Dispatchers.IO) { runCatching { lerImagem(json) } }
            ocupado = false
            r.onSuccess { img ->
                if (img != null) {
                    _estado.update { it.copy(quadros = it.quadros + 1) }
                    aoQuadro(QuadroImager(img, em))
                }
            }.onFailure { Log.w(TAG, "quadro", it); dizer("imagem não abriu: ${it.message ?: it.javaClass.simpleName}") }
            if (capturando && _estado.value.querendo) pedirQuadro()
        }
    }

    private fun lerImagem(json: String): Bitmap? {
        val lista = JSONArray(json)
        for (n in 0 until lista.length()) {
            val o = lista.getJSONObject(n)
            val uri = o.optString("uri")
            if (o.has("string_data") || uri.isEmpty()) continue
            val largura = o.getInt("width")
            val altura = o.getInt("height")
            val passo = (largura / LARGURA_ALVO).coerceAtLeast(1)
            val pixels = brilhoParaArgb(lerBytes(uri), largura, altura, o.optInt("stride", largura), passo)
            val bruta = Bitmap.createBitmap(pixels, largura / passo, altura / passo, Bitmap.Config.ARGB_8888)
            val giro = o.optInt("orientation", 0)
            return if (giro == 0) bruta else Bitmap.createBitmap(bruta, 0, 0, bruta.width, bruta.height, Matrix().apply { postRotate(giro.toFloat()) }, true)
        }
        return null
    }

    /** A imagem vem em pedaços: cada linha traz os bytes e o endereço do próximo. */
    private fun lerBytes(inicio: String): ByteArray {
        val saida = ByteArrayOutputStream()
        var uri = inicio
        var pedacos = 0
        while (uri.isNotEmpty() && pedacos++ < 200) {
            // O aviso chega por broadcast aberto: só abre o que é do DataWedge.
            require(uri.startsWith("content://$DATAWEDGE.")) { "endereço estranho" }
            var proximo = ""
            ctx.contentResolver.query(Uri.parse(uri), null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    saida.write(c.getBlob(c.getColumnIndexOrThrow("raw_data")))
                    proximo = c.getString(c.getColumnIndexOrThrow("next_data_uri")).orEmpty()
                }
            }
            uri = proximo
        }
        return saida.toByteArray()
    }

    private fun configurar(modo: ModoImager) {
        val luz = if (_estado.value.luz) "on" else "off"
        val modulo = when (modo) {
            ModoImager.FLUXO -> modulo("ImagerModule", "session_timeout" to "60000", "illumination" to luz, "aim_mode" to "off", "viewfinder_enablement" to "2", "image_capture_mode" to "1")
            ModoImager.VISOR -> modulo("BarcodeTrackerModule", "session_timeout" to "60000", "illumination" to luz, "decode_and_highlight_barcodes" to "1")
        }
        val fluxo = textos("workflow_name" to modo.workflow, "workflow_input_source" to "1").apply { putParcelableArrayList("workflow_params", arrayListOf(modulo)) }
        val entrada = textos(
            "PLUGIN_NAME" to "WORKFLOW", "RESET_CONFIG" to "true", "workflow_input_enabled" to "true",
            "selected_workflow_name" to modo.workflow, "workflow_input_source" to "1",
        ).apply { putParcelableArrayList("PARAM_LIST", arrayListOf(fluxo)) }
        val codigoDeBarras = textos("PLUGIN_NAME" to "BARCODE", "RESET_CONFIG" to "true").apply { putBundle("PARAM_LIST", textos("scanner_input_enabled" to "false")) }
        val teclado = textos("PLUGIN_NAME" to "KEYSTROKE", "RESET_CONFIG" to "true").apply { putBundle("PARAM_LIST", textos("keystroke_output_enabled" to "false")) }
        val saida = textos("PLUGIN_NAME" to "INTENT", "RESET_CONFIG" to "true").apply {
            putBundle(
                "PARAM_LIST",
                textos(
                    "intent_output_enabled" to "true", "intent_action" to acaoImagem, "intent_category" to Intent.CATEGORY_DEFAULT,
                    "intent_use_content_provider" to "true",
                ).apply { putInt("intent_delivery", 2) },
            )
        }
        val app = textos("PACKAGE_NAME" to ctx.packageName).apply { putStringArray("ACTIVITY_LIST", arrayOf("*")) }
        val perfil = textos("PROFILE_NAME" to PERFIL, "PROFILE_ENABLED" to "true", "CONFIG_MODE" to "CREATE_IF_NOT_EXIST", "RESET_CONFIG" to "true").apply {
            putParcelableArrayList("PLUGIN_CONFIG", arrayListOf(codigoDeBarras, entrada, teclado, saida))
            putParcelableArray("APP_LIST", arrayOf(app))
        }
        mandar("SET_CONFIG", perfil)
    }

    private fun modulo(nome: String, vararg p: Pair<String, String>) = textos("module" to nome).apply { putBundle("module_params", textos(*p)) }

    private fun textos(vararg p: Pair<String, String>) = Bundle().apply { p.forEach { (k, v) -> putString(k, v) } }

    private fun pedidoDeAviso() = textos(
        "com.symbol.datawedge.api.APPLICATION_NAME" to ctx.packageName,
        "com.symbol.datawedge.api.NOTIFICATION_TYPE" to "WORKFLOW_STATUS",
    )

    private fun intencao(comando: String) = Intent("com.symbol.datawedge.api.ACTION").setPackage(DATAWEDGE).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        .putExtra("SEND_RESULT", if (comando == "SET_CONFIG") "COMPLETE_RESULT" else "LAST_RESULT").putExtra("COMMAND_IDENTIFIER", comando)

    private fun mandar(comando: String, valor: String) = ctx.sendBroadcast(intencao(comando).putExtra("com.symbol.datawedge.api.$comando", valor))

    private fun mandar(comando: String, valor: Bundle) = ctx.sendBroadcast(intencao(comando).putExtra("com.symbol.datawedge.api.$comando", valor))

    private fun dizer(texto: String) = _estado.update { it.copy(resposta = texto, historico = (it.historico + texto).takeLast(30)) }

    private companion object {
        const val TAG = "Imager"
        const val DATAWEDGE = "com.symbol.datawedge"
        const val PERFIL = "BerzerkMapaArara"
        const val ACAO_RESULTADO = "com.symbol.datawedge.api.RESULT_ACTION"
        const val ACAO_NOTIFICACAO = "com.symbol.datawedge.api.NOTIFICATION_ACTION"
        const val LARGURA_ALVO = 640
    }
}
