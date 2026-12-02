package br.com.berzerk.coletor.ui.telas

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import br.com.berzerk.coletor.api.GaiolaConferirBody
import br.com.berzerk.coletor.api.GaiolaFechamentoDto
import br.com.berzerk.coletor.api.GaiolaPedidoDetalheDto
import br.com.berzerk.coletor.api.GaiolaPedidoDto
import br.com.berzerk.coletor.api.GaiolaSalvarBody
import br.com.berzerk.coletor.api.mensagemCurta
import br.com.berzerk.coletor.core.Graph
import br.com.berzerk.coletor.rfid.RfidEstado
import br.com.berzerk.coletor.rfid.RfidReader
import br.com.berzerk.coletor.ui.comum.AlertDialog
import br.com.berzerk.coletor.ui.comum.Cabecalho
import br.com.berzerk.coletor.ui.comum.Cartao
import br.com.berzerk.coletor.ui.comum.Contador
import br.com.berzerk.coletor.ui.comum.RodapeLeitura
import br.com.berzerk.coletor.ui.comum.Rotulo
import br.com.berzerk.coletor.ui.comum.formatarDataHora
import br.com.berzerk.coletor.ui.comum.formatarInteiro
import br.com.berzerk.coletor.ui.theme.Ambar
import br.com.berzerk.coletor.ui.theme.Texto
import br.com.berzerk.coletor.ui.theme.TextoFraco
import br.com.berzerk.coletor.ui.theme.Verde
import br.com.berzerk.coletor.ui.theme.Vermelho
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Status "normais" de um pedido numa gaiola: separado/embalado (`awaiting_pickup`) ou expedido (`shipped`). */
private val STATUS_OK = setOf("awaiting_pickup", "shipped")

private fun rotuloStatus(status: String): String = when (status) {
    "awaiting_pickup" -> "separado"
    "shipped" -> "expedido"
    "cancelled" -> "CANCELADO"
    "separating" -> "em separação"
    "ready" -> "na fila"
    else -> status
}

data class GaiolaUi(
    val lidas: Int = 0,
    val unicos: Int = 0,
    val pedidos: List<GaiolaPedidoDto> = emptyList(),
    val epcsSemPedido: Int = 0,
    val consultando: Boolean = false,
    val erro: String? = null,
    val salvando: Boolean = false,
    val salvo: GaiolaFechamentoDto? = null,
    val erroSalvar: String? = null,
)

/**
 * Gaiola por RFID: leitura LIVRE, só em memória (não grava no Room nem manda pra pasta). A cada 2 s, se entrou EPC
 * novo, manda TODOS os EPCs pro Nexus (`gaiola/conferir`), que devolve os pedidos. SALVAR grava o fechamento
 * (romaneio) no Nexus, que recalcula os pedidos do zero.
 */
class GaiolaViewModel : ViewModel() {
    private val _ui = MutableStateFlow(GaiolaUi())
    val ui: StateFlow<GaiolaUi> = _ui

    private val epcs = LinkedHashSet<String>()
    private var leituras = 0
    private var mudou = false
    private var geracao = 0

    init {
        viewModelScope.launch {
            RfidReader.leituras.collect { l ->
                leituras++
                if (epcs.add(l.epc.uppercase())) mudou = true
                _ui.update { it.copy(lidas = leituras, unicos = epcs.size) }
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(2_000)
                if (mudou) {
                    mudou = false
                    consultar()
                }
            }
        }
    }

    private suspend fun consultar() {
        if (epcs.isEmpty()) return
        val minha = geracao
        _ui.update { it.copy(consultando = true) }
        runCatching { Graph.api.gaiolaConferir(GaiolaConferirBody(epcs.toList())) }
            .onSuccess { r ->
                if (minha == geracao) _ui.update { it.copy(pedidos = r.pedidos, epcsSemPedido = r.epcsSemPedido, consultando = false, erro = null) }
            }
            .onFailure { e ->
                mudou = true // tenta de novo no próximo ciclo
                if (minha == geracao) _ui.update { it.copy(consultando = false, erro = e.mensagemCurta()) }
            }
    }

    fun zerar() {
        geracao++
        epcs.clear()
        leituras = 0
        mudou = false
        _ui.value = GaiolaUi()
    }

    fun salvar(nome: String, observacao: String) {
        if (epcs.isEmpty() || _ui.value.salvando) return
        viewModelScope.launch {
            RfidReader.parar()
            _ui.update { it.copy(salvando = true, erroSalvar = null) }
            runCatching {
                Graph.api.gaiolaSalvar(GaiolaSalvarBody(epcs.toList(), nome.trim(), observacao.trim().takeIf { it.isNotEmpty() }))
            }
                .onSuccess { f -> _ui.update { it.copy(salvando = false, salvo = f) } }
                .onFailure { e -> _ui.update { it.copy(salvando = false, erroSalvar = e.mensagemCurta()) } }
        }
    }

    fun fecharSalvo() = _ui.update { it.copy(salvo = null) }

    override fun onCleared() {
        RfidReader.parar()
        super.onCleared()
    }
}

@Composable
fun GaiolaScreen(voltar: () -> Unit, irFechamentos: () -> Unit) {
    val vm: GaiolaViewModel = viewModel(key = "gaiola", factory = viewModelFactory { initializer { GaiolaViewModel() } })
    val ui by vm.ui.collectAsState()
    val rfid by RfidReader.estado.collectAsState()
    val lendo = rfid is RfidEstado.Lendo
    var pedidoAberto by remember { mutableStateOf<String?>(null) }
    var salvarAberto by remember { mutableStateOf(false) }
    var confirmaZerar by remember { mutableStateOf(false) }
    val alertas = ui.pedidos.count { it.status !in STATUS_OK }

    Column(Modifier.fillMaxSize()) {
        Cabecalho(
            titulo = "Gaiola",
            subtitulo = "Leitura livre → pedidos",
            aoVoltar = { RfidReader.parar(); voltar() },
            acao = { TextButton(onClick = irFechamentos) { Text("Fechamentos", color = Texto) } },
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Contador("Pedidos", ui.pedidos.size, Verde, Modifier.weight(1f))
            Contador("Peças lidas", ui.unicos, Texto, Modifier.weight(1f))
            Contador("Sem pedido", ui.epcsSemPedido, if (ui.epcsSemPedido > 0) Ambar else TextoFraco, Modifier.weight(1f))
        }
        if (alertas > 0) {
            Text(
                "$alertas pedido(s) fora do normal (não separado/expedido). Confira antes de entregar.",
                color = Vermelho, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        if (ui.erro != null) {
            Text("Nexus: ${ui.erro}", color = Ambar, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ui.pedidos.isEmpty()) {
                item {
                    Text(
                        if (ui.unicos == 0) "Aperte LER e passe o coletor pela gaiola. Os pedidos aparecem aqui." else if (ui.consultando) "Procurando os pedidos…" else "Nenhuma peça lida é de pedido.",
                        color = TextoFraco,
                    )
                }
            }
            items(ui.pedidos, key = { it.id }) { p -> CartaoPedidoGaiola(p) { pedidoAberto = p.id } }
        }
        RodapeLeitura(
            lendo = lendo,
            habilitado = true,
            aoZerar = { confirmaZerar = true },
            aoLer = { RfidReader.gatilho(!lendo) },
            zerarHabilitado = ui.unicos > 0 && !ui.salvando,
            aoSalvar = { RfidReader.parar(); salvarAberto = true },
            salvarHabilitado = ui.pedidos.isNotEmpty() && !ui.salvando,
            salvando = ui.salvando,
        )
    }

    if (confirmaZerar) {
        AlertDialog(
            onDismissRequest = { confirmaZerar = false },
            title = { Text("Zerar a leitura?") },
            text = { Text("As ${formatarInteiro(ui.unicos)} peças lidas e a lista de pedidos somem deste aparelho. Nada foi salvo no Nexus.") },
            confirmButton = { TextButton(onClick = { vm.zerar(); confirmaZerar = false }) { Text("Zerar", color = Vermelho) } },
            dismissButton = { TextButton(onClick = { confirmaZerar = false }) { Text("Cancelar", color = Texto) } },
        )
    }
    if (salvarAberto && ui.salvo == null) {
        SalvarGaiolaDialog(
            pedidos = ui.pedidos.size,
            salvando = ui.salvando,
            erro = ui.erroSalvar,
            aoSalvar = { nome, obs -> vm.salvar(nome, obs) },
            aoCancelar = { if (!ui.salvando) salvarAberto = false },
        )
    }
    ui.salvo?.let { f ->
        AlertDialog(
            onDismissRequest = { vm.fecharSalvo(); salvarAberto = false },
            title = { Text("Fechamento salvo") },
            text = {
                Text(
                    "Romaneio nº ${f.manifestNumber} · ${f.nome}\n${formatarInteiro(f.orderCount)} pedidos.\n\n" +
                        "No Nexus: Expedição → Romaneios, com a folha pra transportadora assinar.",
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.fecharSalvo(); salvarAberto = false; vm.zerar() }) { Text("Nova leitura", color = Verde) }
            },
            dismissButton = { TextButton(onClick = { vm.fecharSalvo(); salvarAberto = false }) { Text("Ficar", color = Texto) } },
        )
    }
    pedidoAberto?.let { id -> PedidoGaiolaDialog(id) { pedidoAberto = null } }
}

@Composable
private fun CartaoPedidoGaiola(p: GaiolaPedidoDto, aoTocar: () -> Unit) {
    val ok = p.status in STATUS_OK
    Cartao(Modifier.fillMaxWidth().clickable(onClick = aoTocar)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Pedido ${p.numero ?: "—"} · ${p.tinyAccount}", style = MaterialTheme.typography.titleSmall, color = Texto)
                Text(p.clienteNome ?: "Cliente sem nome", color = TextoFraco, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${rotuloStatus(p.status)}${p.trackingNumber?.let { " · $it" } ?: ""}",
                    color = if (ok) TextoFraco else Vermelho, style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                "${p.tagsLidas}/${p.tagsTotal} pç",
                style = MaterialTheme.typography.titleSmall,
                color = if (p.tagsLidas >= p.tagsTotal) Verde else Ambar,
            )
        }
    }
}

@Composable
private fun SalvarGaiolaDialog(pedidos: Int, salvando: Boolean, erro: String?, aoSalvar: (String, String) -> Unit, aoCancelar: () -> Unit) {
    var nome by remember { mutableStateOf("") }
    var obs by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = aoCancelar,
        title = { Text("Salvar fechamento") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${formatarInteiro(pedidos)} pedidos vão pro romaneio. O Nexus confere de novo pelas peças lidas.", color = TextoFraco)
                OutlinedTextField(value = nome, onValueChange = { nome = it.take(80) }, singleLine = true, label = { Text("Nome (ex.: Gaiola 3 · J&T)") }, enabled = !salvando)
                OutlinedTextField(value = obs, onValueChange = { obs = it.take(500) }, label = { Text("Observação (opcional)") }, enabled = !salvando)
                if (erro != null) Text(erro, color = Vermelho, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = nome.isNotBlank() && !salvando, onClick = { aoSalvar(nome, obs) }) { Text(if (salvando) "Salvando…" else "Salvar", color = Verde) }
        },
        dismissButton = { TextButton(enabled = !salvando, onClick = aoCancelar) { Text("Cancelar", color = Texto) } },
    )
}

/** Detalhe de um pedido (cliente, rastreio e itens), lido na hora do Nexus. */
@Composable
private fun PedidoGaiolaDialog(id: String, aoFechar: () -> Unit) {
    var detalhe by remember(id) { mutableStateOf<GaiolaPedidoDetalheDto?>(null) }
    var erro by remember(id) { mutableStateOf<String?>(null) }
    LaunchedEffect(id) {
        runCatching { Graph.api.gaiolaPedido(id) }.onSuccess { detalhe = it }.onFailure { erro = it.mensagemCurta() }
    }
    AlertDialog(
        onDismissRequest = aoFechar,
        title = { Text(detalhe?.let { "Pedido ${it.numero ?: "—"}" } ?: "Pedido") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val d = detalhe
                when {
                    erro != null -> Text(erro!!, color = Vermelho)
                    d == null -> Text("Carregando…", color = TextoFraco)
                    else -> {
                        Text(d.clienteNome ?: "Cliente sem nome", style = MaterialTheme.typography.titleSmall, color = Texto)
                        Text("${d.tinyAccount} · ${rotuloStatus(d.status)}", color = if (d.status in STATUS_OK) TextoFraco else Vermelho)
                        d.trackingNumber?.let { Text("Rastreio $it", color = TextoFraco) }
                        d.separatedAt?.let { Text("Separado ${formatarDataHora(it)}", color = TextoFraco) }
                        d.shippedAt?.let { Text("Expedido ${formatarDataHora(it)}", color = TextoFraco) }
                        Spacer(Modifier.padding(top = 4.dp))
                        Rotulo("Itens · ${d.tagsTotal} peças com etiqueta")
                        d.itens.forEach { i ->
                            Text("${i.quantidade}× ${i.nome ?: i.ean ?: "item"}${i.tamanho?.let { " · $it" } ?: ""}", color = Texto)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = aoFechar) { Text("Fechar", color = Texto) } },
    )
}

/* ------------------------------------------------------------------ fechamentos */

data class FechamentosUi(val carregando: Boolean = true, val lista: List<GaiolaFechamentoDto> = emptyList(), val erro: String? = null)

class GaiolaFechamentosViewModel : ViewModel() {
    private val _ui = MutableStateFlow(FechamentosUi())
    val ui: StateFlow<FechamentosUi> = _ui

    init { carregar() }

    fun carregar() {
        viewModelScope.launch {
            _ui.update { it.copy(carregando = true) }
            runCatching { Graph.api.gaiolaFechamentos() }
                .onSuccess { r -> _ui.value = FechamentosUi(carregando = false, lista = r.fechamentos) }
                .onFailure { e -> _ui.update { it.copy(carregando = false, erro = e.mensagemCurta()) } }
        }
    }
}

@Composable
fun GaiolaFechamentosScreen(voltar: () -> Unit) {
    val vm: GaiolaFechamentosViewModel = viewModel(key = "gaiola-fechamentos", factory = viewModelFactory { initializer { GaiolaFechamentosViewModel() } })
    val ui by vm.ui.collectAsState()
    var aberto by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        Cabecalho(titulo = "Fechamentos", subtitulo = "Gaiolas salvas (romaneios)", aoVoltar = voltar, acao = { TextButton(onClick = vm::carregar) { Text("Atualizar", color = Texto) } })
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                ui.carregando && ui.lista.isEmpty() -> item { Text("Carregando…", color = TextoFraco) }
                ui.erro != null && ui.lista.isEmpty() -> item { Text(ui.erro!!, color = Vermelho) }
                ui.lista.isEmpty() -> item { Text("Nenhum fechamento ainda.", color = TextoFraco) }
            }
            items(ui.lista, key = { it.id }) { f ->
                Cartao(Modifier.fillMaxWidth().clickable { aberto = f.id }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${f.nome} · romaneio ${f.manifestNumber}", style = MaterialTheme.typography.titleSmall, color = Texto)
                            Text("${formatarDataHora(f.closedAt)}${f.closedByName?.let { " · $it" } ?: ""}", color = TextoFraco, style = MaterialTheme.typography.bodySmall)
                        }
                        Text("${formatarInteiro(f.orderCount)} ped.", style = MaterialTheme.typography.titleSmall, color = Verde)
                    }
                }
            }
        }
    }
    aberto?.let { id -> FechamentoDialog(id) { aberto = null } }
}

@Composable
private fun FechamentoDialog(id: String, aoFechar: () -> Unit) {
    var f by remember(id) { mutableStateOf<GaiolaFechamentoDto?>(null) }
    var erro by remember(id) { mutableStateOf<String?>(null) }
    LaunchedEffect(id) {
        runCatching { Graph.api.gaiolaFechamento(id) }.onSuccess { f = it }.onFailure { erro = it.mensagemCurta() }
    }
    AlertDialog(
        onDismissRequest = aoFechar,
        title = { Text(f?.let { "${it.nome} · romaneio ${it.manifestNumber}" } ?: "Fechamento") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val d = f
                when {
                    erro != null -> Text(erro!!, color = Vermelho)
                    d == null -> Text("Carregando…", color = TextoFraco)
                    else -> {
                        Text("${formatarInteiro(d.orderCount)} pedidos · ${formatarDataHora(d.closedAt)}", color = TextoFraco)
                        d.observacao?.let { Text(it, color = TextoFraco) }
                        d.pedidos.forEach { p ->
                            Text("${p.numero ?: "—"} · ${p.clienteNome ?: "—"}${p.trackingNumber?.let { " · $it" } ?: ""}", color = Texto, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = aoFechar) { Text("Fechar", color = Texto) } },
    )
}
