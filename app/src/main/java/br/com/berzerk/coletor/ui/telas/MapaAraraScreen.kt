package br.com.berzerk.coletor.ui.telas

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import br.com.berzerk.coletor.rfid.RfidEstado
import br.com.berzerk.coletor.rfid.RfidReader
import br.com.berzerk.coletor.ui.comum.BotaoGrande
import br.com.berzerk.coletor.ui.comum.Cabecalho
import br.com.berzerk.coletor.ui.comum.ChipCategoria
import br.com.berzerk.coletor.ui.comum.RodapeLeitura
import br.com.berzerk.coletor.ui.comum.ordenarTamanhos
import br.com.berzerk.coletor.ui.theme.Ambar
import br.com.berzerk.coletor.ui.theme.Texto
import br.com.berzerk.coletor.ui.theme.TextoFraco
import br.com.berzerk.coletor.ui.theme.Verde
import br.com.berzerk.coletor.ui.theme.Vermelho
import java.io.File

/** Uma cor por tamanho. */
private fun corDoTamanho(t: String): Color = when (t) {
    "P", "PP" -> Color(0xFF22E06B)
    "M" -> Color(0xFF2E9BFF)
    "G" -> Color(0xFFFF3B30)
    "GG" -> Color(0xFFFFD60A)
    "XG" -> Color(0xFFC56BFF)
    else -> Color(0xFFB8B8C0)
}

@Composable
fun MapaAraraScreen(voltar: () -> Unit) {
    val vm: MapaAraraViewModel = viewModel(key = "mapa-arara", factory = viewModelFactory { initializer { MapaAraraViewModel() } })
    val ui by vm.ui.collectAsState()
    val rfid by RfidReader.estado.collectAsState()
    val lendo = rfid is RfidEstado.Lendo
    val contexto = LocalContext.current
    val preview = remember {
        PreviewView(contexto).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var modelo by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        Cabecalho(
            titulo = "Mapa da arara",
            subtitulo = "Teste · ${ui.sensor ?: "sem sensor"} · ${ui.potencia} dBm",
            aoVoltar = { RfidReader.parar(); voltar() },
            acao = { TextButton(onClick = { vm.trocarSaidaDaAntena() }) { Text(if (ui.pelaTraseira) "Antena: costas" else "Antena: ponta", color = Texto) } },
        )
        (rfid as? RfidEstado.Erro)?.let { Aviso(it.motivo, Vermelho) }
        ui.aviso?.let { Aviso(it, Ambar) }

        when (ui.passo) {
            PassoMapa.CAMERA -> {
                Box(Modifier.weight(1f).fillMaxWidth()) { CameraTraseira(preview) }
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val estado = when {
                        !lendo && !ui.ajustando -> "Potência na mão. Ligue a pistola pra conferir o sinal."
                        ui.potenciaBoa -> "Potência boa. ${ui.etiquetas} etiquetas respondendo."
                        !lendo -> "Ligue a pistola apontando pra arara. A potência se ajusta sozinha."
                        ui.ajustando -> "Ajustando a potência… ${ui.etiquetas} etiquetas"
                        else -> "Potência na mão · ${ui.etiquetas} etiquetas"
                    }
                    Text(estado, color = if (ui.potenciaBoa) Verde else Texto)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { vm.mudarPotencia(-1) }) { Text("−", style = MaterialTheme.typography.titleLarge, color = Texto) }
                        Text("${ui.potencia} dBm", color = Texto)
                        TextButton(onClick = { vm.mudarPotencia(1) }) { Text("+", style = MaterialTheme.typography.titleLarge, color = Texto) }
                        if (!ui.ajustando) TextButton(onClick = { vm.ligarAjuste() }) { Text("Automático", color = Verde) }
                    }
                    BotaoGrande(if (lendo) "Parar pistola" else "Ligar pistola", onClick = { RfidReader.gatilho(!lendo) }, contorno = true)
                    BotaoGrande("Fotografar a arara inteira", onClick = { vm.fotografou(preview.bitmap) }, cor = Verde)
                }
            }
            PassoMapa.CANTO_1, PassoMapa.CANTO_2 -> {
                FotoComMapa(ui, null, Modifier.weight(1f), aoTocar = { x, y -> vm.tocouNaFoto(x, y) })
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (ui.passo == PassoMapa.CANTO_1) {
                            "1. Toque na foto no canto de CIMA, à ESQUERDA da arara. Depois aponte a pistola pra ele."
                        } else {
                            "2. Agora o canto de BAIXO, à DIREITA. Gire o leitor sem sair do lugar."
                        },
                        color = Texto,
                    )
                    BotaoGrande("Estou mirando aqui", onClick = { vm.confirmarCanto() }, cor = Verde)
                    BotaoGrande("Outra foto", onClick = { vm.novaFoto() }, contorno = true)
                }
            }
            PassoMapa.VARRER -> {
                val modelos = remember(ui.pecas) { ui.pecas.groupingBy { it.modelo }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
                val escolhido = modelo?.takeIf { it in modelos }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipCategoria("Todos", escolhido == null) { modelo = null }
                    modelos.take(40).forEach { m -> ChipCategoria(m, escolhido == m) { modelo = m } }
                }
                FotoComMapa(ui, escolhido, Modifier.weight(1f), aoTocar = null)
                Resultado(ui, escolhido)
                RodapeLeitura(
                    lendo = lendo,
                    habilitado = true,
                    aoZerar = { vm.limpar() },
                    aoLer = { RfidReader.gatilho(!lendo) },
                    zerarHabilitado = ui.leituras > 0,
                    conteudoExtra = {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(onClick = { vm.refazerMira() }) { Text("Refazer mira", color = Texto) }
                            TextButton(onClick = { vm.novaFoto() }) { Text("Outra foto", color = Texto) }
                            TextButton(enabled = ui.leituras > 0, onClick = { vm.exportar(contexto)?.let { compartilhar(contexto, it) } }) { Text("Enviar dados", color = Texto) }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun Aviso(texto: String, cor: Color) {
    Text(texto, color = cor, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
}

@Composable
private fun Resultado(ui: MapaUi, modelo: String?) {
    Column(
        Modifier.fillMaxWidth().heightIn(max = 130.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (ui.leituras == 0) {
            Text("Aperte LER e varra a arara devagar, ida e volta, passando um pouco das bordas. Não saia do lugar.", color = TextoFraco)
            return@Column
        }
        val contagem = ui.pecas.filter { modelo == null || it.modelo == modelo }.groupingBy { it.tamanho }.eachCount()
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ordenarTamanhos(contagem.keys).forEach { t -> Text("$t ${contagem[t]}", color = corDoTamanho(t), style = MaterialTheme.typography.titleSmall) }
        }
        Text("${ui.pecas.size} de ${ui.etiquetas} etiquetas localizadas · ${ui.leituras} leituras", color = TextoFraco, style = MaterialTheme.typography.bodySmall)
        ui.fora.filter { modelo == null || it.modelo == modelo }.forEachIndexed { i, f ->
            Text("${i + 1}. ${f.epcs.size} ${f.modelo} ${f.tamanho} no lugar do ${f.dentroDe}", color = Vermelho, style = MaterialTheme.typography.titleSmall)
        }
        if (ui.colados.isNotEmpty()) {
            val pares = ui.colados.joinToString { (a, b) -> "$a e $b" }
            Text("Não deu pra separar: $pares. Varra mais ou chegue mais perto.", color = Ambar, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** A foto com as manchas de calor, os bolinhos suspeitos e a mira por cima. */
@Composable
private fun FotoComMapa(ui: MapaUi, modelo: String?, modifier: Modifier, aoTocar: ((Float, Float) -> Unit)?) {
    val foto = ui.foto ?: return
    val imagem = remember(foto) { foto.asImageBitmap() }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val toque = if (aoTocar == null) {
            Modifier
        } else {
            Modifier.pointerInput(Unit) {
                detectTapGestures { p -> aoTocar((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f)) }
            }
        }
        Box(Modifier.aspectRatio(foto.width.toFloat() / foto.height).then(toque)) {
            Image(imagem, contentDescription = "Foto da arara", contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize()) {
                val c = ui.calibracao
                if (c == null) {
                    alvo(ui.canto1, ui.passo == PassoMapa.CANTO_1)
                    if (ui.passo == PassoMapa.CANTO_2) alvo(ui.canto2, true)
                } else {
                    fun ponto(x: Double, y: Double): Offset = c.naFoto(x, y).let { (fx, fy) -> Offset(fx.toFloat() * size.width, fy.toFloat() * size.height) }
                    drawRect(Color.Black.copy(alpha = 0.45f))
                    val raio = size.width * 0.085f
                    ui.pecas.filter { modelo == null || it.modelo == modelo }.forEach { p ->
                        val centro = ponto(p.x, p.y)
                        val cor = corDoTamanho(p.tamanho)
                        drawCircle(Brush.radialGradient(listOf(cor.copy(alpha = 0.34f), cor.copy(alpha = 0f)), centro, raio), raio, centro)
                        drawCircle(cor, 2.dp.toPx(), centro)
                    }
                    val tinta = Paint().apply {
                        color = Color.White.toArgb()
                        textSize = 16.dp.toPx()
                        isFakeBoldText = true
                        isAntiAlias = true
                        setShadowLayer(6f, 0f, 0f, Color.Black.toArgb())
                    }
                    ui.fora.filter { modelo == null || it.modelo == modelo }.forEachIndexed { i, f ->
                        val centro = ponto(f.x, f.y)
                        drawCircle(Color.White, raio, centro, style = Stroke(3.dp.toPx()))
                        drawContext.canvas.nativeCanvas.drawText(
                            "${i + 1}. ${f.epcs.size} ${f.tamanho} no ${f.dentroDe}",
                            (centro.x - raio).coerceAtLeast(0f), centro.y - raio - 6.dp.toPx(), tinta,
                        )
                    }
                    ui.cursor?.let { alvo(it, false) }
                }
            }
        }
    }
}

private fun DrawScope.alvo(p: Pair<Float, Float>, forte: Boolean) {
    val o = Offset(p.first.coerceIn(0f, 1f) * size.width, p.second.coerceIn(0f, 1f) * size.height)
    val cor = if (forte) Verde else Color.White
    val r = 16.dp.toPx()
    drawCircle(cor, r, o, style = Stroke(2.5.dp.toPx()))
    drawLine(cor, o - Offset(r * 1.5f, 0f), o + Offset(r * 1.5f, 0f), 2.dp.toPx())
    drawLine(cor, o - Offset(0f, r * 1.5f), o + Offset(0f, r * 1.5f), 2.dp.toPx())
}

@Composable
private fun CameraTraseira(preview: PreviewView) {
    val contexto = LocalContext.current
    val dono = LocalLifecycleOwner.current
    var pode by remember { mutableStateOf(ContextCompat.checkSelfPermission(contexto, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var falhou by remember { mutableStateOf(false) }
    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { pode = it }
    LaunchedEffect(Unit) { if (!pode) pedir.launch(Manifest.permission.CAMERA) }
    if (!pode || falhou) {
        Aviso(if (falhou) "A câmera não abriu." else "Libere a câmera pra fotografar a arara.", Ambar)
        return
    }
    DisposableEffect(dono) {
        var provider: ProcessCameraProvider? = null
        var saiu = false
        val futuro = ProcessCameraProvider.getInstance(contexto)
        futuro.addListener({
            if (!saiu) {
                runCatching {
                    val p = futuro.get().also { provider = it }
                    val uso = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                    p.unbindAll()
                    p.bindToLifecycle(dono, CameraSelector.DEFAULT_BACK_CAMERA, uso)
                }.onFailure { falhou = true }
            }
        }, ContextCompat.getMainExecutor(contexto))
        onDispose {
            saiu = true
            provider?.unbindAll()
        }
    }
    AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
}

private fun compartilhar(contexto: Context, arquivo: File) {
    val uri = FileProvider.getUriForFile(contexto, "${contexto.packageName}.fileprovider", arquivo)
    val envio = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { contexto.startActivity(Intent.createChooser(envio, "Enviar dados da varredura")) }
}
