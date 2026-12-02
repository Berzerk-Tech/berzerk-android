package br.com.berzerk.coletor.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import br.com.berzerk.coletor.ui.theme.Fundo
import br.com.berzerk.coletor.ui.theme.Borda
import br.com.berzerk.coletor.ui.theme.Texto
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.navArgument
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import br.com.berzerk.coletor.auth.FluxoAcesso
import br.com.berzerk.coletor.auth.OperadorEstado
import br.com.berzerk.coletor.auth.SessaoEstado
import br.com.berzerk.coletor.auth.SessaoRostoEstado
import br.com.berzerk.coletor.core.Graph
import br.com.berzerk.coletor.ui.telas.AtualizacaoOverlay
import br.com.berzerk.coletor.ui.telas.ConferenciaScreen
import br.com.berzerk.coletor.ui.telas.ConfigScreen
import br.com.berzerk.coletor.ui.telas.FacialScreen
import br.com.berzerk.coletor.ui.telas.AlvoLeitura
import br.com.berzerk.coletor.ui.telas.HistoricoEstoqueLojaScreen
import br.com.berzerk.coletor.ui.telas.HomeScreen
import br.com.berzerk.coletor.ui.telas.GaiolaFechamentosScreen
import br.com.berzerk.coletor.ui.telas.GaiolaScreen
import br.com.berzerk.coletor.ui.telas.InventarioListaScreen
import br.com.berzerk.coletor.ui.telas.InventarioSessaoScreen
import br.com.berzerk.coletor.ui.telas.LeituraColetorScreen
import br.com.berzerk.coletor.ui.telas.PreviaSessoes
import br.com.berzerk.coletor.upload.EnvioPendentesWorker
import br.com.berzerk.coletor.ui.telas.LeituraScreen
import br.com.berzerk.coletor.ui.telas.MapaAraraScreen
import br.com.berzerk.coletor.ui.telas.LoginScreen
import br.com.berzerk.coletor.ui.telas.MeCache
import br.com.berzerk.coletor.ui.telas.rosto.BloqueioTela
import br.com.berzerk.coletor.ui.telas.rosto.LiberarScreen
import br.com.berzerk.coletor.ui.telas.rosto.RegistrarAparelhoScreen
import br.com.berzerk.coletor.ui.telas.rosto.RostoScreen
import br.com.berzerk.coletor.rfid.RfidReader
import br.com.berzerk.coletor.ui.telas.RecebimentoScreen
import br.com.berzerk.coletor.ui.telas.RevisaoModeloScreen
import br.com.berzerk.coletor.ui.telas.SelecaoRevisao
import br.com.berzerk.coletor.ui.telas.RevisaoScreen
import br.com.berzerk.coletor.ui.telas.impressao.ImpressaoAjustesScreen
import br.com.berzerk.coletor.ui.telas.impressao.ImpressaoListaScreen
import br.com.berzerk.coletor.ui.telas.impressao.ImpressaoProdutoScreen
import br.com.berzerk.coletor.ui.theme.Preto
import kotlinx.coroutines.delay

object Rotas {
    const val LOGIN = "login"
    const val ROSTO = "rosto"
    const val LIBERAR = "liberar"
    const val REGISTRAR = "registrar"
    const val FACIAL = "facial"
    const val HOME = "home"
    const val RECEBIMENTO = "recebimento"
    const val CONFERENCIA = "conferencia/{loteId}"
    const val REVISAO = "revisao"
    const val REVISAO_VARIOS = "revisao-varios"
    const val REVISAO_MODELO = "revisao/{chave}"
    const val LEITURA = "leitura"
    const val GAIOLA = "gaiola"
    const val MAPA_ARARA = "mapa-arara"
    const val GAIOLA_FECHAMENTOS = "gaiola/fechamentos"
    const val ESTOQUE_LOJA_HISTORICO = "estoque-loja/historico?produtoId={produtoId}"
    fun historicoEstoqueLoja(produtoId: String? = null) = "estoque-loja/historico" + (produtoId?.takeIf { it.isNotBlank() }?.let { "?produtoId=${Uri.encode(it)}" } ?: "")
    const val CONFIG = "config"
    const val IMPRESSAO = "impressao"
    const val IMPRESSAO_PRODUTO = "impressao/p/{chave}"
    const val IMPRESSAO_AJUSTES = "impressao/ajustes"
    const val INVENTARIO = "inventario"
    const val INVENTARIO_SESSAO = "inventario/{sessaoId}"
    const val INVENTARIO_LEITURA = "inventario/{sessaoId}/ler?nome={nome}"
    fun inventarioSessao(sessaoId: String) = "inventario/$sessaoId"
    fun inventarioLeitura(sessaoId: String, nome: String) = "inventario/$sessaoId/ler?nome=${Uri.encode(nome)}"
    fun conferencia(loteId: String) = "conferencia/$loteId"
    fun revisaoModelo(chave: String) = "revisao/${Uri.encode(chave)}"
    fun impressaoProduto(chave: String) = "impressao/p/${Uri.encode(chave)}"
}

/** Rotas por onde se passa ANTES de ter sessão por rosto: a sessão ficar Nenhuma ali não manda ninguém pra tela de rosto. */
private val ROTAS_DE_ENTRADA = setOf(Rotas.ROSTO, Rotas.LIBERAR, Rotas.REGISTRAR)

@Composable
fun App() {
    val nav: NavHostController = rememberNavController()
    val sessao by Graph.auth.sessao.collectAsState()
    val operador by Graph.operador.estado.collectAsState()
    val fluxo by Graph.modo.fluxo.collectAsState()
    val rosto by Graph.sessaoRosto.estado.collectAsState()
    val geracaoRosto by Graph.sessaoRosto.geracao.collectAsState()
    val aviso by Graph.aviso.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    // Dá pra buscar a base e enviar leitura: conta do aparelho logada OU sessão por rosto ativa (bloqueada espera).
    val podeSincronizar = if (fluxo == FluxoAcesso.ROSTO) rosto is SessaoRostoEstado.Ativa else sessao is SessaoEstado.Logado

    LaunchedEffect(Unit) { Graph.update.verificar() }
    // Base iTag: atualiza sozinha ao logar/abrir, ao voltar pro primeiro plano e a cada hora (régua de 24 h dentro do ItagSync).
    LaunchedEffect(podeSincronizar) { if (podeSincronizar) Graph.itag.atualizarSeVelha() }
    // Leitura que ficou sem enviar (rede caiu, app fechado): o worker manda quando houver rede.
    LaunchedEffect(podeSincronizar) { if (podeSincronizar) EnvioPendentesWorker.enfileirar(Graph.appContext) }
    LaunchedEffect(sessao, fluxo) {
        // Conta do aparelho caiu (refresh recusado, "Sair da conta do aparelho"): leva a sessão de operador junto e volta pro login.
        // Só vale no fluxo antigo: aparelho pareado não usa a conta Cognito.
        if (fluxo == FluxoAcesso.ANTIGO && sessao is SessaoEstado.Deslogado) {
            Graph.operador.encerrar()
            val rota = nav.currentDestination?.route
            if (rota != Rotas.LOGIN && rota != Rotas.REGISTRAR) nav.navigate(Rotas.LOGIN) { popUpTo(0) { inclusive = true } }
        }
    }
    LaunchedEffect(operador) {
        // Operador saiu (trocar, inatividade, expirou, 403): só a tela facial, a conta do aparelho segue.
        val rota = nav.currentDestination?.route
        if (fluxo == FluxoAcesso.ANTIGO && operador is OperadorEstado.Nenhum && sessao is SessaoEstado.Logado && rota != null &&
            rota != Rotas.LOGIN && rota != Rotas.FACIAL && rota != Rotas.REGISTRAR
        ) {
            nav.navigate(Rotas.FACIAL) { popUpTo(0) { inclusive = true } }
        }
    }
    // Troca de fluxo no meio da execução (parear o aparelho, trava do rosto desligada no Nexus, aparelho desvinculado,
    // "Entrar com a conta do aparelho"): leva pra entrada do fluxo novo, sem pilha.
    var fluxoVisto by remember { mutableStateOf(fluxo) }
    LaunchedEffect(fluxo) {
        if (fluxo == fluxoVisto) return@LaunchedEffect
        fluxoVisto = fluxo
        val destino = when (fluxo) {
            FluxoAcesso.ROSTO -> if (Graph.sessaoRosto.dadosAtuais() != null) Rotas.HOME else Rotas.ROSTO
            FluxoAcesso.ANTIGO -> when {
                Graph.auth.sessao.value !is SessaoEstado.Logado -> Rotas.LOGIN
                Graph.operador.estado.value is OperadorEstado.Ativo -> Rotas.HOME
                else -> Rotas.FACIAL
            }
        }
        nav.navigate(destino) { popUpTo(0) { inclusive = true } }
    }
    // Sessão por rosto: entrou (tela de rosto/liberação → Home), outra pessoa assumiu (reinicia a navegação e some o
    // que era do usuário anterior), acabou (volta pra tela de rosto) ou bloqueou (a leitura para; o overlay cobre o app).
    var geracaoVista by remember { mutableStateOf(geracaoRosto) }
    LaunchedEffect(rosto, geracaoRosto, fluxo) {
        if (fluxo != FluxoAcesso.ROSTO) return@LaunchedEffect
        val rota = nav.currentDestination?.route ?: return@LaunchedEffect
        if (geracaoRosto != geracaoVista) {
            geracaoVista = geracaoRosto
            MeCache.limpar()
            if (rosto is SessaoRostoEstado.Ativa) nav.navigate(Rotas.HOME) { popUpTo(0) { inclusive = true } }
            return@LaunchedEffect
        }
        when (rosto) {
            is SessaoRostoEstado.Ativa -> if (rota in setOf(Rotas.ROSTO, Rotas.LIBERAR)) nav.navigate(Rotas.HOME) { popUpTo(0) { inclusive = true } }
            SessaoRostoEstado.Nenhuma -> if (rota !in ROTAS_DE_ENTRADA) nav.navigate(Rotas.ROSTO) { popUpTo(0) { inclusive = true } }
            is SessaoRostoEstado.Bloqueada -> RfidReader.parar()
        }
    }
    // Inatividade de 15 min (fluxo antigo): confere a cada 30 s e ao voltar pro app. A cada 120 voltas (1 h) confere a base também.
    LaunchedEffect(Unit) {
        var voltas = 0
        while (true) {
            delay(30_000)
            if (Graph.operador.inativoOuExpirado()) Graph.operador.encerrar()
            Graph.sessaoRosto.verificarAusencia()
            if (++voltas % 120 == 0 && Graph.podeSincronizar()) Graph.itag.atualizarSeVelha()
        }
    }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                if (Graph.operador.inativoOuExpirado()) Graph.operador.encerrar()
                Graph.sessaoRosto.verificarAusencia()
                if (Graph.podeSincronizar()) Graph.itag.atualizarSeVelha()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    // Calculado UMA vez: startDestination diferente recria o grafo e zera a pilha. Toda transição
    // depois disso é por navigate (callbacks das telas e os LaunchedEffect acima).
    val inicio = remember {
        when {
            Graph.modo.fluxo.value == FluxoAcesso.ROSTO -> if (Graph.sessaoRosto.dadosAtuais() != null) Rotas.HOME else Rotas.ROSTO
            Graph.auth.sessao.value !is SessaoEstado.Logado -> Rotas.LOGIN
            Graph.operador.estado.value is OperadorEstado.Ativo -> Rotas.HOME
            else -> Rotas.FACIAL
        }
    }

    Box(Modifier.fillMaxSize().background(Preto)) {
        NavHost(navController = nav, startDestination = inicio) {
            composable(Rotas.LOGIN) {
                LoginScreen(
                    aoEntrar = { nav.navigate(Rotas.FACIAL) { popUpTo(Rotas.LOGIN) { inclusive = true } } },
                    irRegistrar = { nav.navigate(Rotas.REGISTRAR) },
                )
            }
            composable(Rotas.ROSTO) { RostoScreen(irLiberar = { nav.navigate(Rotas.LIBERAR) }) }
            composable(Rotas.LIBERAR) { LiberarScreen(voltar = { nav.popBackStack() }) }
            composable(Rotas.REGISTRAR) { RegistrarAparelhoScreen(voltar = { nav.popBackStack() }) }
            composable(Rotas.FACIAL) { FacialScreen(aoConcluir = { nav.navigate(Rotas.HOME) { popUpTo(Rotas.FACIAL) { inclusive = true } } }) }
            composable(Rotas.HOME) {
                HomeScreen(
                    irRecebimento = { nav.navigate(Rotas.RECEBIMENTO) },
                    irRevisao = { nav.navigate(Rotas.REVISAO) },
                    irInventario = { nav.navigate(Rotas.INVENTARIO) },
                    irImpressao = { nav.navigate(Rotas.IMPRESSAO) },
                    irGaiola = { nav.navigate(Rotas.GAIOLA) },
                    irMapaArara = { nav.navigate(Rotas.MAPA_ARARA) },
                    irConfig = { nav.navigate(Rotas.CONFIG) },
                )
            }
            composable(Rotas.RECEBIMENTO) {
                RecebimentoScreen(voltar = { nav.popBackStack() }, abrirLote = { nav.navigate(Rotas.conferencia(it)) })
            }
            composable(Rotas.CONFERENCIA) { entrada ->
                val loteId = entrada.arguments?.getString("loteId") ?: return@composable
                ConferenciaScreen(loteId = loteId, voltar = { nav.popBackStack() }, irConfig = { nav.navigate(Rotas.CONFIG) })
            }
            composable(Rotas.REVISAO) {
                RevisaoScreen(
                    voltar = { nav.popBackStack() },
                    irConfig = { nav.navigate(Rotas.CONFIG) },
                    irLeitura = { nav.navigate(Rotas.LEITURA) },
                    irHistorico = { nav.navigate(Rotas.historicoEstoqueLoja()) },
                    abrirModelo = { nav.navigate(Rotas.revisaoModelo(it)) },
                    lerSelecionados = { SelecaoRevisao.guardar(it); nav.navigate(Rotas.REVISAO_VARIOS) },
                )
            }
            composable(Rotas.REVISAO_VARIOS) {
                // Processo recriado: a seleção em memória se perdeu; tenta o último conjunto salvo.
                val chaves = SelecaoRevisao.chaves.ifEmpty { SelecaoRevisao.ultimaReferencia()?.let { SelecaoRevisao.chavesDe(it) }.orEmpty() }
                if (chaves.isEmpty()) {
                    LaunchedEffect(Unit) { nav.popBackStack() }
                } else {
                    LeituraColetorScreen(AlvoLeitura.Modelos.de(chaves), voltar = { nav.popBackStack() }, aoAbrirHistorico = { nav.navigate(Rotas.historicoEstoqueLoja(it)) })
                }
            }
            composable(Rotas.REVISAO_MODELO) { entrada ->
                val chave = entrada.arguments?.getString("chave") ?: return@composable
                RevisaoModeloScreen(chave = chave, voltar = { nav.popBackStack() }, aoAbrirHistorico = { nav.navigate(Rotas.historicoEstoqueLoja(it)) })
            }
            composable(
                Rotas.ESTOQUE_LOJA_HISTORICO,
                arguments = listOf(navArgument("produtoId") { type = NavType.StringType; defaultValue = "" }),
            ) { entrada ->
                HistoricoEstoqueLojaScreen(
                    voltar = { nav.popBackStack() },
                    produtoId = entrada.arguments?.getString("produtoId")?.takeIf { it.isNotBlank() },
                    // Reler: tira o histórico e qualquer leitura aberta por baixo (a leitura local do modelo foi zerada).
                    aoReler = { chave -> nav.navigate(Rotas.revisaoModelo(chave)) { popUpTo(Rotas.REVISAO) } },
                )
            }
            composable(Rotas.LEITURA) { LeituraScreen(voltar = { nav.popBackStack() }) }
            composable(Rotas.GAIOLA) { GaiolaScreen(voltar = { nav.popBackStack() }, irFechamentos = { nav.navigate(Rotas.GAIOLA_FECHAMENTOS) }) }
            composable(Rotas.MAPA_ARARA) { MapaAraraScreen(voltar = { nav.popBackStack() }) }
            composable(Rotas.GAIOLA_FECHAMENTOS) { GaiolaFechamentosScreen(voltar = { nav.popBackStack() }) }
            composable(Rotas.INVENTARIO) {
                InventarioListaScreen(
                    voltar = { nav.popBackStack() },
                    abrir = { PreviaSessoes.guardar(it); nav.navigate(Rotas.inventarioSessao(it.id)) },
                )
            }
            composable(Rotas.INVENTARIO_SESSAO) { entrada ->
                val sessaoId = entrada.arguments?.getString("sessaoId") ?: return@composable
                InventarioSessaoScreen(
                    sessaoId = sessaoId,
                    voltar = { nav.popBackStack() },
                    ler = { nav.navigate(Rotas.inventarioLeitura(it.id, it.nome)) },
                )
            }
            composable(
                Rotas.INVENTARIO_LEITURA,
                arguments = listOf(navArgument("nome") { type = NavType.StringType; defaultValue = "" }),
            ) { entrada ->
                val sessaoId = entrada.arguments?.getString("sessaoId") ?: return@composable
                val nome = entrada.arguments?.getString("nome").orEmpty()
                LeituraColetorScreen(
                    alvo = AlvoLeitura.Inventario(sessaoId, nome),
                    voltar = { nav.popBackStack() },
                )
            }
            composable(Rotas.IMPRESSAO) {
                ImpressaoListaScreen(
                    voltar = { nav.popBackStack() },
                    abrirProduto = { nav.navigate(Rotas.impressaoProduto(it)) },
                    irAjustes = { nav.navigate(Rotas.IMPRESSAO_AJUSTES) },
                )
            }
            composable(Rotas.IMPRESSAO_PRODUTO) { entrada ->
                val chave = entrada.arguments?.getString("chave") ?: return@composable
                ImpressaoProdutoScreen(chave = chave, voltar = { nav.popBackStack() }, irAjustes = { nav.navigate(Rotas.IMPRESSAO_AJUSTES) })
            }
            composable(Rotas.IMPRESSAO_AJUSTES) { ImpressaoAjustesScreen(voltar = { nav.popBackStack() }) }
            composable(Rotas.CONFIG) { ConfigScreen(voltar = { nav.popBackStack() }, irRegistrar = { nav.navigate(Rotas.REGISTRAR) }) }
        }
        AtualizacaoOverlay()
        // Bloqueio por ausência: POR CIMA de tudo e sem mexer na pilha (a pessoa volta onde estava).
        (rosto as? SessaoRostoEstado.Bloqueada)?.let { BloqueioTela(it.dados) }
        AvisoGlobal(aviso)
    }
}

/** Banner curto no topo (registro do aparelho, desvinculado, login por rosto desligado). Some em 8 s ou ao tocar. */
@Composable
private fun AvisoGlobal(aviso: String?) {
    LaunchedEffect(aviso) {
        if (aviso != null) {
            delay(8_000)
            if (Graph.aviso.value == aviso) Graph.limparAviso()
        }
    }
    if (aviso == null) return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier.statusBarsPadding().padding(12.dp).fillMaxWidth()
                .background(Fundo, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                .border(1.dp, Borda, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                .clickable { Graph.limparAviso() }
                .padding(14.dp),
        ) { Text(aviso, color = Texto, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium) }
    }
}
