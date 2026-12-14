package br.com.berzerk.coletor.ui.telas

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.com.berzerk.coletor.data.ModeloResumo
import br.com.berzerk.coletor.ui.comum.BotaoGrande
import br.com.berzerk.coletor.ui.comum.FotoProduto
import br.com.berzerk.coletor.ui.theme.Ambar
import br.com.berzerk.coletor.ui.theme.Fundo
import br.com.berzerk.coletor.ui.theme.Texto
import br.com.berzerk.coletor.ui.theme.TextoFraco
import br.com.berzerk.coletor.ui.theme.Vermelho

/**
 * Picking do modelo lido, SÓ CONSULTA (sem substituir estoque): por tamanho, peças lidas × picking (peças em
 * pedidos abertos). Usa a mesma consulta da loja; o estado é o [LojaUi] (Pronto/Erro/Carregando) do ViewModel.
 */
@Composable
fun PickingTela(resumo: ModeloResumo, estado: LojaUi, aoAtualizar: () -> Unit, aoFechar: () -> Unit) {
    BackHandler(onBack = aoFechar)
    Column(Modifier.fillMaxSize().background(Fundo)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                FotoProduto(resumo.imagemUrl, 56.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SeloCategoria(resumo.categoria)
                        Spacer(Modifier.width(8.dp))
                        Text(resumo.modelo, style = MaterialTheme.typography.headlineSmall, color = Texto, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text("Picking × peças lidas", style = MaterialTheme.typography.bodySmall, color = TextoFraco)
                }
                if (estado is LojaUi.Pronto || estado is LojaUi.Erro) {
                    IconButton(onClick = aoAtualizar, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.Refresh, contentDescription = "Atualizar", tint = TextoFraco) }
                }
                IconButton(onClick = aoFechar, modifier = Modifier.size(36.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = TextoFraco) }
            }

            when (estado) {
                LojaUi.Carregando -> Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Texto) }
                is LojaUi.Erro -> {
                    Text(estado.mensagem, color = Vermelho, style = MaterialTheme.typography.bodyMedium)
                    BotaoGrande("TENTAR DE NOVO", aoAtualizar, cor = Texto, corTexto = Fundo)
                }
                is LojaUi.Pronto -> {
                    val dto = estado.dto
                    if (dto.variantes.isEmpty()) {
                        Text("Nenhum tamanho deste modelo encontrado na loja.", color = TextoFraco, style = MaterialTheme.typography.bodyMedium)
                    } else {
                        if (dto.eansNaoCasados.isNotEmpty()) Text("${dto.eansNaoCasados.size} etiquetas sem variante na loja", color = TextoFraco, style = MaterialTheme.typography.bodySmall)
                        CartaoLoja("Peças lidas", "Revisão RFID · esta leitura", dto.totais.lidas, dto.variantes, { it.lidas }, Ambar)
                        CartaoLoja("Picking geral", "Nexus · peças em pedidos abertos", dto.totais.picking, dto.variantes, { it.picking }, Texto)
                    }
                }
                // Nunca acontece aqui (só a tela da loja substitui), mas o `when` é exaustivo.
                is LojaUi.Substituindo, LojaUi.Substituido -> Unit
            }
            Spacer(Modifier.height(4.dp))
        }
        Column(Modifier.fillMaxWidth().background(Fundo).navigationBarsPadding().padding(16.dp)) {
            BotaoGrande("VOLTAR À LEITURA", aoFechar, cor = Texto, corTexto = Fundo)
        }
    }
}
