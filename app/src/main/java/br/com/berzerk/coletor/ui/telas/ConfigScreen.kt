package br.com.berzerk.coletor.ui.telas

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import br.com.berzerk.coletor.auth.FluxoAcesso
import br.com.berzerk.coletor.core.Config
import br.com.berzerk.coletor.core.Graph
import br.com.berzerk.coletor.rfid.AjustesUrovo
import br.com.berzerk.coletor.rfid.AjustesZebra
import br.com.berzerk.coletor.rfid.RfidReader
import br.com.berzerk.coletor.rfid.TipoLeitor
import br.com.berzerk.coletor.ui.comum.BotaoGrande
import br.com.berzerk.coletor.ui.comum.Cabecalho
import br.com.berzerk.coletor.ui.comum.Cartao
import br.com.berzerk.coletor.ui.comum.ChipCategoria
import br.com.berzerk.coletor.ui.comum.LinhaInfo
import br.com.berzerk.coletor.ui.comum.Rotulo
import br.com.berzerk.coletor.ui.comum.SeletorLeitorDialog
import br.com.berzerk.coletor.ui.comum.descreverLeitor
import br.com.berzerk.coletor.ui.theme.Ambar
import br.com.berzerk.coletor.ui.theme.Texto
import br.com.berzerk.coletor.ui.theme.TextoFraco
import br.com.berzerk.coletor.ui.theme.Verde
import br.com.berzerk.coletor.ui.theme.Vermelho
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ConfigScreen(voltar: () -> Unit, irRegistrar: () -> Unit) {
    val contexto = androidx.compose.ui.platform.LocalContext.current
    val escopo = androidx.compose.runtime.rememberCoroutineScope()
    var avisoSaida by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    val prefs = Graph.prefs
    val tipoLeitor by RfidReader.tipo.collectAsState()
    val potencia by prefs.potencia(tipoLeitor).collectAsState()
    val beep by prefs.beep.collectAsState()
    val potenciaMax by RfidReader.potenciaMax.collectAsState()
    val sync by Graph.itag.status.collectAsState()
    val dispositivo by Graph.registro.info.collectAsState()
    val fluxo by Graph.modo.fluxo.collectAsState()
    val fmt = NumberFormat.getIntegerInstance(Locale("pt", "BR"))

    Column(Modifier.fillMaxSize()) {
        Cabecalho("Configurações", aoVoltar = voltar, rotulo = "Berzerk Nexus")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Cartao {
                Column {
                    Rotulo("Aparelho")
                    Spacer(Modifier.height(6.dp))
                    Text("O Nexus cadastra este aparelho como coletor na primeira leitura; nada a configurar aqui.", color = TextoFraco)
                    LinhaInfo("Modelo", Graph.upload.modelo)
                    LinhaInfo("Id", Graph.upload.dispositivoId.takeLast(8))
                }
            }
            Cartao {
                Column {
                    Rotulo("Login por rosto")
                    Spacer(Modifier.height(6.dp))
                    val d = dispositivo
                    if (d != null) {
                        LinhaInfo("Aparelho registrado", d.nome)
                        LinhaInfo("Registro", d.id.take(8))
                        Text(
                            if (fluxo == FluxoAcesso.ROSTO) "Este aparelho entra pelo rosto. Pra desvincular, revogue no Nexus (Administração → Dispositivos)."
                            else "Registrado, mas o login por rosto não está em uso agora (desligado no Nexus ou conta do aparelho escolhida). Volta ao abrir o app de novo.",
                            color = TextoFraco,
                        )
                    } else {
                        LinhaInfo("Aparelho", "Não registrado")
                        Text("Registrando o aparelho, o login passa a ser pelo rosto, com prova de vida. O código vem do Nexus (Administração → Dispositivos).", color = TextoFraco)
                        TextButton(onClick = irRegistrar) { Text("Registrar este aparelho", color = Texto) }
                    }
                }
            }
            Cartao {
                Column {
                    Rotulo("Leitor")
                    Spacer(Modifier.height(8.dp))
                    val estadoLeitor by RfidReader.estado.collectAsState()
                    val zebraConectado by RfidReader.zebra.conectado.collectAsState()
                    var escolhendoLeitor by remember { mutableStateOf(false) }
                    LinhaInfo("Aparelho", tipoLeitor.rotulo + (zebraConectado?.let { " · ${it.nome}" } ?: ""))
                    val (corLeitor, textoLeitor) = descreverLeitor(estadoLeitor, tipoLeitor)
                    LinhaInfo("Estado", textoLeitor, corValor = corLeitor)
                    TextButton(onClick = { escolhendoLeitor = true }) { Text("Trocar leitor", color = Texto) }
                    if (escolhendoLeitor) SeletorLeitorDialog(aoFechar = { escolhendoLeitor = false })
                    Spacer(Modifier.height(4.dp))
                    Text("Potência: $potencia dBm (máx. $potenciaMax)", color = Texto)
                    Slider(
                        value = potencia.toFloat(), valueRange = 5f..potenciaMax.toFloat(), steps = (potenciaMax - 5 - 1).coerceAtLeast(0),
                        onValueChange = { prefs.setPotencia(tipoLeitor, it.toInt()) },
                        onValueChangeFinished = { RfidReader.setPotencia(prefs.potencia(tipoLeitor).value) },
                    )
                    Text("Menos potência = lê só o que está perto (bom pra conferir uma caixa). Mais = alcance maior. Cada leitor guarda a sua.", color = TextoFraco)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Bipe ao ler", color = Texto)
                        Switch(checked = beep, onCheckedChange = { prefs.setBeep(it); RfidReader.setBeep(it) })
                    }
                }
            }
            if (tipoLeitor == TipoLeitor.ZEBRA) AjustesZebraCartao() else AjustesUrovoCartao()
            Cartao {
                Column {
                    Rotulo("Base de etiquetas (iTag)")
                    Spacer(Modifier.height(8.dp))
                    LinhaInfo("No aparelho", if (sync.totalLocal == 0L) "nada" else "${fmt.format(sync.totalLocal)} EPCs")
                    LinhaInfo("Última atualização", sync.concluidoEm?.let { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")).format(Date(it)) } ?: "nunca")
                    if (sync.rodando) {
                        val pct = sync.pct
                        if (pct != null) LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) else LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp))
                        Text((sync.fase ?: "Baixando…") + (sync.pct?.let { "  ·  $it%" } ?: ""), color = TextoFraco)
                        val pausando = sync.fase == "Pausando…"
                        TextButton(onClick = { Graph.itag.cancelar() }, enabled = !pausando) { Text(if (pausando) "Pausando…" else "Pausar", color = TextoFraco) }
                    } else {
                        if (sync.erro != null) Text(sync.erro!!, color = Vermelho)
                        Spacer(Modifier.height(6.dp))
                        BotaoGrande(if (sync.totalLocal == 0L) "Baixar base" else "Atualizar base", onClick = { Graph.itag.iniciar() })
                        Text("A primeira carga baixa a base inteira num arquivo só (1–2 min no Wi-Fi). Depois só o que mudou.", color = TextoFraco)
                        if (sync.totalLocal > 0L || sync.erro != null) {
                            TextButton(onClick = { Graph.itag.apagarEBaixar() }) { Text("Apagar base e baixar de novo", color = Vermelho) }
                        }
                    }
                }
            }
            Cartao {
                Column {
                    Rotulo("Imagens do catálogo")
                    Spacer(Modifier.height(8.dp))
                    LinhaInfo("No aparelho", if (sync.imagens == 0L) "nenhuma" else "${fmt.format(sync.imagens)} produtos")
                    LinhaInfo("Última atualização", sync.imagensEm?.let { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")).format(Date(it)) } ?: "nunca")
                    if (sync.imagensErro != null) Text(sync.imagensErro!!, color = Vermelho)
                    Spacer(Modifier.height(6.dp))
                    BotaoGrande(
                        if (sync.imagensRodando) "Atualizando…" else "Atualizar imagens",
                        onClick = { Graph.itag.atualizarImagens(forcar = true) },
                        habilitado = !sync.imagensRodando,
                        contorno = true,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("Fotos do catálogo (Shopify/Tiny) usadas na Revisão RFID e no Recebimento. Separadas da base de etiquetas.", color = TextoFraco)
                }
            }
            Cartao {
                Column {
                    Rotulo("Conta do aparelho")
                    Spacer(Modifier.height(6.dp))
                    if (fluxo == FluxoAcesso.ROSTO) Text("Em uso: o login por rosto. A conta do aparelho só entra em ação se o rosto estiver desligado no Nexus.", color = TextoFraco)
                    Text("Sai da conta compartilhada do aparelho e também encerra o operador atual. Abre o navegador por um instante pra encerrar a sessão do Google.", color = TextoFraco)
                    if (avisoSaida != null) Text(avisoSaida!!, color = Vermelho)
                    TextButton(onClick = {
                        escopo.launch {
                            val n = Graph.leiturasNaoEnviadas()
                            if (n > 0) avisoSaida = "Há $n leituras não enviadas. Envie ou zere antes de sair."
                            else { avisoSaida = null; Graph.sairDoAparelho(contexto) }
                        }
                    }) { Text("Sair da conta do aparelho", color = Vermelho) }
                }
            }
            Cartao {
                Column {
                    Rotulo("Sobre")
                    LinhaInfo("Versão", Config.versao)
                    LinhaInfo("Nexus", Config.apiBaseUrl.removeSuffix("/api/").removePrefix("https://"))
                }
            }
        }
    }
}

/**
 * Ajustes finos do RFD40 (o Urovo não expõe): sessão Gen2, população esperada, DPO e perfil de link.
 * Cada toque salva e aplica no sled na hora.
 */
@Composable
private fun AjustesZebraCartao() {
    val prefs = Graph.prefs
    val ajustes by prefs.ajustesZebra.collectAsState()
    val perfis by RfidReader.zebra.perfisLink.collectAsState()
    fun aplicar(novo: AjustesZebra) = RfidReader.ajustesZebra(novo)

    Cartao {
        Column {
            Rotulo("Ajustes do RFD40")
            Spacer(Modifier.height(8.dp))
            Text("Sessão", color = Texto)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AjustesZebra.SESSOES.forEach { s -> ChipCategoria("S$s", selecionado = ajustes.sessao == s) { aplicar(ajustes.copy(sessao = s)) } }
            }
            Text(
                when (ajustes.sessao) {
                    0 -> "S0: cada tag responde sem parar. Rápido com poucas peças; com muitas, o leitor fica preso nas mesmas."
                    1 -> "S1: tag lida fica calada por ~1 s e volta. Equilíbrio pra contar centenas de peças."
                    2 -> "S2: tag lida fica calada até sair do campo. Melhor cobertura em pilhas grandes; a contagem não se repete sozinha."
                    else -> "S3: igual à S2, em outra memória da tag (use se outro leitor estiver usando a S2 por perto)."
                },
                color = TextoFraco,
            )
            Spacer(Modifier.height(8.dp))
            Text("Peças esperadas no campo", color = Texto)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AjustesZebra.POPULACOES.forEach { n -> ChipCategoria("$n", selecionado = ajustes.populacao == n) { aplicar(ajustes.copy(populacao = n)) } }
            }
            Text("Chute do tamanho da pilha: o sled começa o anticolisão já no tamanho certo. Errar pra mais custa pouco.", color = TextoFraco)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Potência dinâmica (DPO)", color = Texto)
                    Text("O sled baixa a potência sozinho quando as tags estão perto. Desligue pra forçar a potência fixa.", color = TextoFraco)
                }
                Switch(checked = ajustes.dpo, onCheckedChange = { aplicar(ajustes.copy(dpo = it)) })
            }
            Spacer(Modifier.height(8.dp))
            Text("Perfil de link", color = Texto)
            LinhaPerfil("Padrão de fábrica", selecionado = ajustes.perfilLink == null) { aplicar(ajustes.copy(perfilLink = null)) }
            if (perfis.isEmpty()) Text("A lista vem do sled quando ele conecta.", color = TextoFraco)
            perfis.forEachIndexed { i, nome -> LinhaPerfil("$i · $nome", selecionado = ajustes.perfilLink == i) { aplicar(ajustes.copy(perfilLink = i)) } }
            Text("Modulação e taxa do rádio. Miller (M4/M8) aguenta mais tags juntas; FM0 é o mais rápido com poucas.", color = TextoFraco)
        }
    }
}

/**
 * Ajustes finos do DT50: modo de cena do SDK da Urovo e, no personalizado, sessão, alvo e
 * população. "Como está" não manda nada pro módulo (comportamento de sempre).
 */
@Composable
private fun AjustesUrovoCartao() {
    val prefs = Graph.prefs
    val ajustes by prefs.ajustesUrovo.collectAsState()
    fun aplicar(novo: AjustesUrovo) = RfidReader.ajustesUrovo(novo)

    Cartao {
        Column {
            Rotulo("Ajustes do DT50")
            Spacer(Modifier.height(8.dp))
            Text("Modo de leitura", color = Texto)
            LinhaPerfil("Como está (padrão do módulo)", selecionado = ajustes.cena == null) { aplicar(ajustes.copy(cena = null)) }
            AjustesUrovo.CENAS.forEach { (valor, rotulo) ->
                LinhaPerfil(rotulo.first, selecionado = ajustes.cena == valor) { aplicar(ajustes.copy(cena = valor)) }
            }
            Text(AjustesUrovo.CENAS.firstOrNull { it.first == ajustes.cena }?.second?.second ?: "Mantém o que o módulo já tem; nada é enviado.", color = TextoFraco)
            if (ajustes.personalizado) {
                Spacer(Modifier.height(8.dp))
                Text("Sessão", color = Texto)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AjustesZebra.SESSOES.forEach { s -> ChipCategoria("S$s", selecionado = ajustes.sessao == s) { aplicar(ajustes.copy(sessao = s)) } }
                }
                Text("S0 responde sem parar; S1 cala ~1 s; S2/S3 calam até sair do campo.", color = TextoFraco)
                Spacer(Modifier.height(8.dp))
                Text("Peças esperadas no campo", color = Texto)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AjustesZebra.POPULACOES.forEach { n -> ChipCategoria("$n", selecionado = ajustes.populacao == n) { aplicar(ajustes.copy(populacao = n)) } }
                }
                Spacer(Modifier.height(8.dp))
                Text("Alvo", color = Texto)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "A", 1 to "B", 2 to "A/B").forEach { (v, r) -> ChipCategoria(r, selecionado = ajustes.alvo == v) { aplicar(ajustes.copy(alvo = v)) } }
                }
                Text("A/B alterna o lado da tag a cada rodada: tags já lidas voltam a responder sem esperar a sessão.", color = TextoFraco)
            }
        }
    }
}

@Composable
private fun LinhaPerfil(texto: String, selecionado: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.RadioButton(
            selected = selecionado, onClick = onClick,
            colors = androidx.compose.material3.RadioButtonDefaults.colors(selectedColor = Verde, unselectedColor = TextoFraco),
        )
        Text(texto, color = Texto, modifier = Modifier.padding(start = 4.dp))
    }
}
