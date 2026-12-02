package br.com.berzerk.coletor.ui.telas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.Button
import android.widget.LinearLayout
import br.com.berzerk.coletor.core.Graph
import br.com.berzerk.coletor.data.PecaMapa
import br.com.berzerk.coletor.ui.comum.ordenarTamanhos

/** Cor de cada tamanho no mapa da arara (ARGB). */
fun corArgbDoTamanho(t: String): Int = when (t) {
    "P", "PP" -> 0xFF22E06B.toInt()
    "M" -> 0xFF2E9BFF.toInt()
    "G" -> 0xFFFF3B30.toInt()
    "GG" -> 0xFFFFD60A.toInt()
    "XG" -> 0xFFC56BFF.toInt()
    else -> 0xFFB8B8C0.toInt()
}

/**
 * As bolinhas de calor POR CIMA da câmera do DataWedge. Até o DataWedge 15.0.52 o vídeo do leitor do topo só existe
 * na tela dele, que cobre a nossa; então o calor vai numa janela transparente acima de tudo (permissão "aparecer sobre
 * outros apps"), sem receber toque, e os botões numa faixa embaixo. O vídeo ocupa a largura toda da tela, então
 * graus viram pixels pelo campo de visão do leitor.
 */
class CalorSobreCamera(private val ctx: Context, private val aoParar: () -> Unit, private val aoMoverCalor: (Int) -> Unit) {
    private val janelas = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var desenho: Desenho? = null
    private var botoes: View? = null

    val permitido get() = Settings.canDrawOverlays(ctx)
    val aberta get() = desenho != null

    fun mostrar(ui: MapaUi) {
        if (aberta || !permitido) return
        val d = Desenho(ctx).apply { this.ui = ui }
        val parado = LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_KEEP_SCREEN_ON
        val cheia = LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, LayoutParams.TYPE_APPLICATION_OVERLAY,
            parado or LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT,
        )
        val faixa = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, LayoutParams.TYPE_APPLICATION_OVERLAY, parado, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.BOTTOM }
        val b = criarBotoes()
        runCatching {
            janelas.addView(d, cheia)
            desenho = d
            janelas.addView(b, faixa)
            botoes = b
        }.onFailure { Log.w("Mapa", "janela por cima", it); esconder() }
    }

    fun atualizar(ui: MapaUi) {
        val d = desenho ?: return
        d.ui = ui
        d.invalidate()
    }

    fun esconder() {
        desenho?.let { runCatching { janelas.removeView(it) } }
        botoes?.let { runCatching { janelas.removeView(it) } }
        desenho = null
        botoes = null
    }

    @SuppressLint("SetTextI18n")
    private fun criarBotoes(): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        fun botao(texto: String, peso: Float, fundo: Int, acao: () -> Unit) = addView(
            Button(ctx).apply {
                text = texto
                setTextColor(Color.WHITE)
                textSize = 16f
                setBackgroundColor(fundo)
                setOnClickListener { Graph.registrarAtividade(); acao() }
            },
            LinearLayout.LayoutParams(0, (56 * resources.displayMetrics.density).toInt(), peso),
        )
        botao("Calor ↑", 1f, 0xE01F1F23.toInt()) { aoMoverCalor(1) }
        botao("Calor ↓", 1f, 0xE01F1F23.toInt()) { aoMoverCalor(-1) }
        botao("■ PARAR", 1.6f, 0xFFD93A3A.toInt()) { aoParar() }
    }

    private class Desenho(ctx: Context) : View(ctx) {
        var ui = MapaUi()
        private val dp = resources.displayMetrics.density
        private val mancha = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ponto = Paint(Paint.ANTI_ALIAS_FLAG)
        private val borda = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * dp; color = Color.WHITE }
        private val letra = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 16 * dp; isFakeBoldText = true; setShadowLayer(4 * dp, 0f, 0f, Color.BLACK) }

        override fun onDraw(c: Canvas) {
            val escala = (width / VISAO_MAIOR).toFloat()
            val cx = width / 2f
            val cy = height * MEIO_DO_VIDEO
            fun px(x: Double) = cx + (x - ui.cursor.x).toFloat() * escala
            fun py(y: Double) = cy - (y + ui.subirCalor - ui.cursor.y).toFloat() * escala
            val raio = 5 * escala
            val pecas = ui.pecas.filter { naTela(it, ::px, ::py, raio) }
            for (p in pecas) {
                val cor = corArgbDoTamanho(p.tamanho)
                val x = px(p.x)
                val y = py(p.y)
                mancha.shader = RadialGradient(x, y, raio, (cor and 0xFFFFFF) or ((if (p.firme) 0x60 else 0x28) shl 24), cor and 0xFFFFFF, Shader.TileMode.CLAMP)
                c.drawCircle(x, y, raio, mancha)
            }
            // Pontos sólidos por cima das manchas: vermelho sobre verde se mistura e parece o amarelo do GG.
            for (p in pecas) {
                val r = (if (p.firme) 5f else 3f) * dp
                ponto.color = 0xB0000000.toInt()
                c.drawCircle(px(p.x), py(p.y), r + dp, ponto)
                ponto.color = corArgbDoTamanho(p.tamanho)
                c.drawCircle(px(p.x), py(p.y), r, ponto)
            }
            val fora = ui.fora.filter { ui.modelo == null || it.modelo == ui.modelo }
            letra.color = Color.WHITE
            fora.forEachIndexed { i, f ->
                c.drawCircle(px(f.x), py(f.y), raio, borda)
                c.drawText("${i + 1}. ${f.epcs.size} ${f.tamanho} no ${f.dentroDe}", px(f.x) - raio, py(f.y) - raio - 6 * dp, letra)
            }
            c.drawCircle(cx, cy, 12 * dp, borda)
            escrever(c, fora.map { "${it.epcs.size} ${it.modelo} ${it.tamanho} no lugar do ${it.dentroDe}" })
        }

        private fun naTela(p: PecaMapa, px: (Double) -> Float, py: (Double) -> Float, raio: Float): Boolean =
            (ui.modelo == null || p.modelo == ui.modelo) && px(p.x) in -raio..(width + raio) && py(p.y) in -raio..(height + raio)

        private fun escrever(c: Canvas, fora: List<String>) {
            var y = 60 * dp
            letra.color = if (ui.leituras == 0) 0xFFFFC04D.toInt() else 0xFF5BE37D.toInt()
            c.drawText(if (ui.leituras == 0) "Lendo… nenhuma etiqueta ainda" else "${ui.etiquetas} etiquetas · ${ui.leituras} leituras", 14 * dp, y, letra)
            y += 24 * dp
            var x = 14 * dp
            val contagem = ui.pecas.filter { ui.modelo == null || it.modelo == ui.modelo }.groupingBy { it.tamanho }.eachCount()
            for (t in ordenarTamanhos(contagem.keys)) {
                val s = "$t ${contagem[t]}"
                letra.color = corArgbDoTamanho(t)
                c.drawText(s, x, y, letra)
                x += letra.measureText(s) + 14 * dp
            }
            letra.color = 0xFFFF7A70.toInt()
            for (linha in fora.take(4)) { y += 24 * dp; c.drawText(linha, 14 * dp, y, letra) }
        }
    }

    private companion object {
        /** Altura do centro do vídeo na tela do DataWedge (medido no TC22: entre as barras de cima e de baixo). */
        const val MEIO_DO_VIDEO = 0.485f
    }
}
