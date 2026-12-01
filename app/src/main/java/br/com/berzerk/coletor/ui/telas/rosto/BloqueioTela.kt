package br.com.berzerk.coletor.ui.telas.rosto

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import br.com.berzerk.coletor.api.LivenessSessaoBody
import br.com.berzerk.coletor.auth.DadosSessaoRosto
import br.com.berzerk.coletor.auth.ResultadoDesbloqueio
import br.com.berzerk.coletor.core.Graph
import br.com.berzerk.coletor.ui.comum.BotaoGrande
import br.com.berzerk.coletor.upload.EnvioPendentesWorker
import br.com.berzerk.coletor.ui.comum.Rotulo
import br.com.berzerk.coletor.ui.theme.Destrutivo
import br.com.berzerk.coletor.ui.theme.Fundo
import br.com.berzerk.coletor.ui.theme.Texto
import br.com.berzerk.coletor.ui.theme.TextoFraco

/**
 * Bloqueio por ausência: é uma JANELA própria de tela cheia (fica por cima até dos diálogos que já estavam abertos; os
 * diálogos do app não abrem enquanto bloqueado, ver `DialogosDoApp`), sem destruir a pilha de navegação nem os ViewModels (a
 * pessoa volta exatamente onde estava). Come todo toque e o botão voltar; o gatilho do leitor é ignorado
 * (`MainActivity`/`RfidReader`). Desbloquear = prova de vida; o mesmo rosto volta pra onde estava e OUTRO rosto
 * vira sessão nova (o `App` reinicia a navegação na Home).
 */
@Composable
fun BloqueioTela(dados: DadosSessaoRosto) {
    val controle = rememberProvaDeVida("desbloquear") { livenessId ->
        val resp = Graph.api.desbloquearRosto(LivenessSessaoBody(livenessId))
        val tokenAntigo = Graph.sessaoRosto.token()
        when (Graph.sessaoRosto.desbloquear(resp)) {
            ResultadoDesbloqueio.INVALIDO -> throw IllegalStateException("O Nexus não devolveu a sessão. Tente de novo.")
            // Outro rosto: a sessão bloqueada da pessoa anterior não pode ficar viva no Nexus.
            ResultadoDesbloqueio.OUTRO_USUARIO -> Graph.revogarSessaoRosto(tokenAntigo)
            ResultadoDesbloqueio.MESMO_USUARIO -> Unit
        }
        // O backoff do envio de leituras pode estar longe (parou durante o bloqueio): reenfileira já.
        EnvioPendentesWorker.enfileirar(Graph.appContext, substituir = true)
    }

    // Janela própria, tela cheia, sem fechar por voltar nem por toque fora. O detector de prova de vida fica dentro dela.
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        if (controle.fase is FaseProva.Detectando) {
            DetectorDeProvaDeVida(controle, Modifier.fillMaxSize().background(Fundo).systemBarsPadding())
            return@Dialog
        }
        Column(
            Modifier.fillMaxSize().background(Fundo).systemBarsPadding().padding(28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.Start,
        ) {
            Rotulo("Berzerk Nexus")
            Spacer(Modifier.height(10.dp))
            Text("BLOQUEADO", style = MaterialTheme.typography.displayLarge, color = Texto)
            Spacer(Modifier.height(10.dp))
            Text(dados.usuario.nome, style = MaterialTheme.typography.titleMedium, color = Texto)
            Text("Sessão bloqueada por ausência.", style = MaterialTheme.typography.bodyMedium, color = TextoFraco)
            Spacer(Modifier.height(28.dp))
            if (controle.ocupada) {
                CircularProgressIndicator(color = Texto, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
            } else {
                BotaoGrande("Desbloquear com o rosto", onClick = controle::tocar)
                Spacer(Modifier.height(12.dp))
                BotaoGrande("Sair", onClick = { Graph.sairDaSessaoRosto() }, contorno = true, modifier = Modifier.fillMaxWidth())
            }
            controle.erro?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = Destrutivo)
            }
        }
    }
}
