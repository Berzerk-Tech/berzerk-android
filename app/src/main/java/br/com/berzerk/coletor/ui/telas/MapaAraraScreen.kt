package br.com.berzerk.coletor.ui.telas

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import br.com.berzerk.coletor.rfid.ModoImager
import br.com.berzerk.coletor.rfid.RfidEstado
import br.com.berzerk.coletor.rfid.RfidReader
import br.com.berzerk.coletor.ui.comum.AlertDialog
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
import kotlin.math.roundToInt

/** Campo de visão do SE4710 (leitor do TC22), em graus, no lado maior e no menor da imagem. */
const val VISAO_MAIOR = 42.0
private const val VISAO_MENOR = 28.0

private fun corDoTamanho(t: String): Color = Color(corArgbDoTamanho(t))

@Composable
fun MapaAraraScreen(voltar: () -> Unit) {
    val vm: MapaAraraViewModel = viewModel(key = "mapa-arara", factory = viewModelFactory { initializer { MapaAraraViewModel() } })
    val ui by vm.ui.collectAsState()
    val img by vm.imager.estado.collectAsState()
    val rfid by RfidReader.estado.collectAsState()
    val contexto = LocalContext.current
    var pedirPermissao by remember { mutableStateOf(false) }
    val dono = LocalLifecycleOwner.current
    DisposableEffect(dono) {
        val olho = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_PAUSE) vm.saiuDaFrente()
            if (e == Lifecycle.Event.ON_RESUME) vm.voltouPraFrente()
        }
        dono.lifecycle.addObserver(olho)
        onDispose { dono.lifecycle.removeObserver(olho) }
    }
    var inteira by remember { mutableStateOf(false) }
    val modelos = remember(ui.pecas) { ui.pecas.groupingBy { it.modelo }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val escolhido = ui.modelo?.takeIf { it in modelos }

    if (pedirPermissao) {
        AlertDialog(
            onDismissRequest = { pedirPermissao = false },
            title = { Text("Liberar a câmera ao vivo") },
            text = { Text("Pra desenhar as bolinhas em cima da câmera, o Android pede uma permissão, só na primeira vez. Na próxima tela, ache o Berzerk, ligue \"Permitir sobreposição a outros apps\", volte e comece o mapa.") },
            confirmButton = {
                TextButton(onClick = {
                    pedirPermissao = false
                    val tela = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${contexto.packageName}"))
                    runCatching { contexto.startActivity(tela) }
                }) { Text("Liberar", color = Verde) }
            },
            dismissButton = { TextButton(onClick = { pedirPermissao = false; vm.comecar() }) { Text("Usar sem câmera", color = Texto) } },
        )
    }
    Column(Modifier.fillMaxSize()) {
        Cabecalho(
            titulo = "Mapa da arara",
            subtitulo = "TESTE · ${ui.sensor ?: "sem sensor"} · ${ui.potencia} dBm",
            aoVoltar = { vm.parar(); voltar() },
            acao = { if (ui.iniciado) TextButton(onClick = { inteira = !inteira }) { Text(if (inteira) "Ver de frente" else "Ver inteira", color = Texto) } },
        )
        ui.aviso?.let { Aviso(it, Ambar) }
        if (modelos.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChipCategoria("Todos", escolhido == null) { vm.escolherModelo(null) }
                modelos.take(40).forEach { m -> ChipCategoria(m, escolhido == m) { vm.escolherModelo(m) } }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black).clipToBounds()) {
            Mapa(ui, escolhido, inteira && ui.iniciado)
            Column(Modifier.align(Alignment.TopStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 8.dp)) {
                val (cor, leitura) = when (val r = rfid) {
                    is RfidEstado.Erro -> Vermelho to "RFID: ${r.motivo}"
                    RfidEstado.Desligado, RfidEstado.Iniciando -> Ambar to "RFID: conectando a pistola…"
                    RfidEstado.Pronto -> (if (ui.lendo) Ambar else TextoFraco) to (if (ui.lendo) "RFID: ligando a leitura…" else "RFID: pronto")
                    RfidEstado.Lendo -> if (ui.leituras == 0) Ambar to "RFID: lendo, nenhuma etiqueta ainda" else Verde to "RFID: ${ui.etiquetas} etiquetas · ${ui.leituras} leituras"
                }
                Text(leitura + if (ui.lendo && ui.ajustando) " · ajustando potência" else "", color = cor, style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (img.quadros > 0) "Câmera de cima: ${img.quadros} imagens (${img.modo?.rotulo})" else "Câmera de cima: ${img.resposta}${img.versao?.let { " · DataWedge $it" }.orEmpty()}",
                    color = if (img.quadros > 0) Verde else Ambar, style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (!ui.iniciado) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Fique a 1 metro, aponte pra arara e comece. Depois só gire o punho, devagar, ida e volta, sem sair do lugar.", color = Texto)
                BotaoGrande("Começar o mapa", onClick = { if (precisaPermissao(img.modo, vm)) pedirPermissao = true else vm.comecar() }, cor = Verde)
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.imager.trocarLuz() }) { Text(if (img.luz) "Luz ligada" else "Luz apagada", color = Texto) }
            TextButton(onClick = { vm.moverCalor(1) }) { Text("Calor ↑", color = Texto) }
            TextButton(onClick = { vm.moverCalor(-1) }) { Text("Calor ↓", color = Texto) }
            TextButton(onClick = { vm.mudarPotencia(-1) }) { Text("Potência −", color = Texto) }
            TextButton(onClick = { vm.mudarPotencia(1) }) { Text("Potência +", color = Texto) }
            if (!ui.ajustando) TextButton(onClick = { vm.ligarAjuste() }) { Text("Potência automática", color = Verde) }
        }
        Resultado(ui, escolhido)
        RodapeLeitura(
            lendo = ui.lendo,
            habilitado = true,
            aoZerar = { vm.limpar() },
            aoLer = {
                when {
                    ui.lendo -> vm.parar()
                    precisaPermissao(img.modo, vm) -> pedirPermissao = true
                    else -> vm.comecar()
                }
            },
            zerarHabilitado = ui.leituras > 0,
            conteudoExtra = {
                // Vale mesmo sem leitura: o arquivo leva as respostas do leitor de cima.
                TextButton(onClick = { vm.exportar(contexto)?.let { compartilhar(contexto, it) } }) { Text("Enviar dados", color = Texto) }
            },
        )
    }
}

/** Sem o vídeo dentro do app, as bolinhas vão por cima da tela do DataWedge, e isso o operador precisa liberar. */
private fun precisaPermissao(modo: ModoImager?, vm: MapaAraraViewModel) = modo == ModoImager.VISOR && !vm.podeDesenharPorCima

@Composable
private fun Aviso(texto: String, cor: Color) {
    Text(texto, color = cor, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
}

@Composable
private fun Resultado(ui: MapaUi, modelo: String?) {
    Column(
        Modifier.fillMaxWidth().heightIn(max = 120.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (ui.leituras == 0) {
            Text("Varra devagar, ida e volta, passando um pouco das bordas. Só gire o punho.", color = TextoFraco)
            return@Column
        }
        val contagem = ui.pecas.filter { it.firme && (modelo == null || it.modelo == modelo) }.groupingBy { it.tamanho }.eachCount()
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ordenarTamanhos(contagem.keys).forEach { t -> Text("$t ${contagem[t]}", color = corDoTamanho(t), style = MaterialTheme.typography.titleSmall) }
        }
        Text("${ui.pecas.count { it.firme }} de ${ui.etiquetas} etiquetas localizadas", color = TextoFraco, style = MaterialTheme.typography.bodySmall)
        ui.fora.filter { modelo == null || it.modelo == modelo }.forEachIndexed { i, f ->
            Text("${i + 1}. ${f.epcs.size} ${f.modelo} ${f.tamanho} no lugar do ${f.dentroDe}", color = Vermelho, style = MaterialTheme.typography.titleSmall)
        }
        if (ui.colados.isNotEmpty()) {
            val pares = ui.colados.joinToString { (a, b) -> "$a e $b" }
            Text("Não deu pra separar: $pares. Varra mais ou chegue mais perto.", color = Ambar, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * O mapa em graus: imagens do leitor no fundo, manchas por cima. De frente = anda junto com a pistola, como câmera;
 * [inteira] = encaixa tudo que já foi visto, com a mira passeando por cima.
 */
@Composable
private fun Mapa(ui: MapaUi, modelo: String?, inteira: Boolean) {
    val imagens = remember(ui.fundo) { ui.fundo.map { it to it.imagem.asImageBitmap() } }
    Canvas(Modifier.fillMaxSize()) {
        val sobe = ui.subirCalor
        var centroX = ui.cursor.x
        var centroY = ui.cursor.y
        var escala = size.width / (VISAO_MAIOR * 1.1)
        if (inteira) {
            val xs = ui.fundo.flatMap { listOf(it.x - VISAO_MAIOR / 2, it.x + VISAO_MAIOR / 2) } + ui.pecas.map { it.x } + ui.cursor.x
            val ys = ui.fundo.flatMap { listOf(it.y - VISAO_MENOR / 2, it.y + VISAO_MENOR / 2) } + ui.pecas.map { it.y + sobe } + ui.cursor.y
            centroX = (xs.min() + xs.max()) / 2
            centroY = (ys.min() + ys.max()) / 2
            escala = minOf(size.width / (xs.max() - xs.min() + 12), size.height / (ys.max() - ys.min() + 12))
        }
        val meio = Offset(size.width / 2, size.height / 2)
        fun ponto(x: Double, y: Double) = Offset(meio.x + ((x - centroX) * escala).toFloat(), meio.y - ((y - centroY) * escala).toFloat())

        // Grade de 10 em 10 graus: sem imagem, é ela que mostra a tela andando com a pistola.
        val linha = Color.White.copy(alpha = 0.16f)
        for (g in -18..18) {
            val v = ponto(g * 10.0, g * 10.0)
            drawLine(linha, Offset(v.x, 0f), Offset(v.x, size.height))
            drawLine(linha, Offset(0f, v.y), Offset(size.width, v.y))
        }
        imagens.forEach { (p, img) ->
            val deitada = p.imagem.width >= p.imagem.height
            val w = ((if (deitada) VISAO_MAIOR else VISAO_MENOR) * escala).roundToInt()
            val h = ((if (deitada) VISAO_MENOR else VISAO_MAIOR) * escala).roundToInt()
            val c = ponto(p.x, p.y)
            rotate(-p.tombo.toFloat(), c) {
                drawImage(img, dstOffset = IntOffset((c.x - w / 2f).roundToInt(), (c.y - h / 2f).roundToInt()), dstSize = IntSize(w, h))
            }
        }
        if (ui.pecas.isNotEmpty()) drawRect(Color.Black.copy(alpha = 0.35f))

        val raio = (6.0 * escala).toFloat()
        ui.pecas.filter { modelo == null || it.modelo == modelo }.forEach { p ->
            val c = ponto(p.x, p.y + sobe)
            val cor = corDoTamanho(p.tamanho)
            drawCircle(Brush.radialGradient(listOf(cor.copy(alpha = if (p.firme) 0.34f else 0.12f), cor.copy(alpha = 0f)), c, raio), raio, c)
        }
        // Pontos sólidos por cima de TODAS as manchas: mancha vermelha sobre verde se mistura e parece o amarelo do GG.
        ui.pecas.filter { modelo == null || it.modelo == modelo }.forEach { p ->
            val c = ponto(p.x, p.y + sobe)
            val r = (if (p.firme) 4.5f else 2.5f).dp.toPx()
            drawCircle(Color.Black.copy(alpha = 0.7f), r + 1.dp.toPx(), c)
            drawCircle(corDoTamanho(p.tamanho), r, c)
        }
        val tinta = Paint().apply {
            color = Color.White.toArgb()
            textSize = 16.dp.toPx()
            isFakeBoldText = true
            isAntiAlias = true
            setShadowLayer(6f, 0f, 0f, Color.Black.toArgb())
        }
        ui.fora.filter { modelo == null || it.modelo == modelo }.forEachIndexed { i, f ->
            val c = ponto(f.x, f.y + sobe)
            drawCircle(Color.White, raio, c, style = Stroke(3.dp.toPx()))
            drawContext.canvas.nativeCanvas.drawText("${i + 1}. ${f.epcs.size} ${f.tamanho} no ${f.dentroDe}", c.x - raio, c.y - raio - 6.dp.toPx(), tinta)
        }
        alvo(ponto(ui.cursor.x, ui.cursor.y))
    }
}

private fun DrawScope.alvo(o: Offset) {
    val r = 14.dp.toPx()
    drawCircle(Color.White, r, o, style = Stroke(2.dp.toPx()))
    drawLine(Color.White, o - Offset(r * 1.5f, 0f), o + Offset(r * 1.5f, 0f), 1.5.dp.toPx())
    drawLine(Color.White, o - Offset(0f, r * 1.5f), o + Offset(0f, r * 1.5f), 1.5.dp.toPx())
}

private fun compartilhar(contexto: Context, arquivo: File) {
    val uri = FileProvider.getUriForFile(contexto, "${contexto.packageName}.fileprovider", arquivo)
    val envio = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { contexto.startActivity(Intent.createChooser(envio, "Enviar dados da varredura")) }
}
