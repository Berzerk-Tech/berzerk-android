package br.com.berzerk.coletor.ui.telas.rosto

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import br.com.berzerk.coletor.api.LiberarBody
import br.com.berzerk.coletor.api.UsuarioRostoDto
import br.com.berzerk.coletor.api.mensagemRosto
import br.com.berzerk.coletor.core.Graph
import br.com.berzerk.coletor.ui.comum.BotaoGrande
import br.com.berzerk.coletor.ui.comum.Cabecalho
import br.com.berzerk.coletor.ui.comum.Cartao
import br.com.berzerk.coletor.ui.comum.Rotulo
import br.com.berzerk.coletor.ui.theme.Destrutivo
import br.com.berzerk.coletor.ui.theme.Fundo
import br.com.berzerk.coletor.ui.theme.Texto
import br.com.berzerk.coletor.ui.theme.TextoFraco
import kotlinx.coroutines.delay

/** Mínimo e máximo do motivo no Nexus (`liberarRequestSchema`). */
private const val MOTIVO_MIN = 3
private const val MOTIVO_MAX = 300

/**
 * Contingência: o rosto da pessoa não passou e um SUPERVISOR libera. Buscar a pessoa → motivo → o supervisor
 * olha pra câmera (prova de vida com finalidade `liberar`) → a sessão nasce em nome da PESSOA. O `App` leva pra
 * Home quando a sessão fica Ativa.
 */
@Composable
fun LiberarScreen(voltar: () -> Unit) {
    var busca by remember { mutableStateOf("") }
    var resultados by remember { mutableStateOf<List<UsuarioRostoDto>>(emptyList()) }
    var buscando by remember { mutableStateOf(false) }
    var erroBusca by remember { mutableStateOf<String?>(null) }
    var alvo by remember { mutableStateOf<UsuarioRostoDto?>(null) }
    var motivo by remember { mutableStateOf("") }

    // Debounce de 400 ms; só busca com 3+ letras (o Nexus recusa menos que isso).
    LaunchedEffect(busca) {
        val termo = busca.trim()
        if (termo.length < 3) {
            resultados = emptyList(); erroBusca = null; buscando = false
            return@LaunchedEffect
        }
        delay(400)
        buscando = true
        try {
            resultados = Graph.api.usuariosParaLiberar(termo).itens
            erroBusca = null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            resultados = emptyList()
            erroBusca = e.mensagemRosto()
        } finally {
            buscando = false
        }
    }

    val motivoLimpo = motivo.trim()
    val motivoOk = motivoLimpo.length in MOTIVO_MIN..MOTIVO_MAX
    val controle = rememberProvaDeVida("liberar") { livenessId ->
        val pessoa = alvo ?: throw IllegalStateException("Escolha quem vai ser liberado.")
        val resp = Graph.api.liberarRosto(LiberarBody(livenessId, pessoa.id, motivoLimpo))
        if (!Graph.sessaoRosto.iniciar(resp.comoSessao())) throw IllegalStateException("O Nexus não devolveu a sessão. Tente de novo.")
    }

    if (controle.fase is FaseProva.Detectando) {
        DetectorDeProvaDeVida(controle, Modifier.fillMaxSize().background(Fundo).systemBarsPadding())
        return
    }

    Column(Modifier.fillMaxSize()) {
        Cabecalho("Liberar com supervisor", aoVoltar = voltar, rotulo = "Contingência")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Cartao {
                Column {
                    Rotulo("1 · Quem vai entrar")
                    Spacer(Modifier.height(8.dp))
                    val escolhido = alvo
                    if (escolhido != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(escolhido.nome, color = Texto, modifier = Modifier.weight(1f))
                            TextButton(onClick = { alvo = null }, enabled = !controle.ocupada) { Text("Trocar", color = TextoFraco) }
                        }
                    } else {
                        OutlinedTextField(
                            value = busca,
                            onValueChange = { busca = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Nome (mínimo 3 letras)", color = TextoFraco) },
                            singleLine = true,
                            colors = coresDoCampo(),
                        )
                        if (buscando) CircularProgressIndicator(color = Texto, strokeWidth = 2.dp, modifier = Modifier.padding(top = 8.dp).size(20.dp))
                        erroBusca?.let { Text(it, color = Destrutivo, modifier = Modifier.padding(top = 8.dp)) }
                        resultados.forEach { u ->
                            Text(
                                u.nome, color = Texto,
                                modifier = Modifier.fillMaxWidth().clickable { alvo = u }.padding(vertical = 12.dp),
                            )
                        }
                        if (!buscando && erroBusca == null && busca.trim().length >= 3 && resultados.isEmpty()) {
                            Text("Ninguém encontrado.", color = TextoFraco, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
            }
            Cartao {
                Column {
                    Rotulo("2 · Motivo")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = motivo,
                        onValueChange = { motivo = it.take(MOTIVO_MAX) },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Ex.: câmera não reconheceu, touca/máscara", color = TextoFraco) },
                        minLines = 2,
                        colors = coresDoCampo(),
                    )
                }
            }
            Cartao {
                Column {
                    Rotulo("3 · Supervisor")
                    Spacer(Modifier.height(8.dp))
                    Text("O supervisor olha pra câmera. A sessão abre em nome de ${alvo?.nome ?: "quem foi escolhido"} e a liberação fica registrada com o motivo.", color = TextoFraco)
                }
            }
            if (controle.ocupada) {
                CircularProgressIndicator(color = Texto, strokeWidth = 2.dp, modifier = Modifier.padding(8.dp))
            } else {
                BotaoGrande("Supervisor, olhe para a câmera", onClick = controle::tocar, habilitado = alvo != null && motivoOk)
            }
            controle.erro?.let { Text(it, color = Destrutivo) }
        }
    }
}
