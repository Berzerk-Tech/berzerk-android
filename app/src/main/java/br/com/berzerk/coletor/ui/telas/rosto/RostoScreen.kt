package br.com.berzerk.coletor.ui.telas.rosto

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.dp
import br.com.berzerk.coletor.api.LivenessSessaoBody
import br.com.berzerk.coletor.core.Config
import br.com.berzerk.coletor.core.Graph
import br.com.berzerk.coletor.ui.comum.BotaoGrande
import br.com.berzerk.coletor.ui.comum.Rotulo
import br.com.berzerk.coletor.ui.comum.Simbolo
import br.com.berzerk.coletor.ui.comum.gradeDeFundo
import br.com.berzerk.coletor.ui.theme.Borda
import br.com.berzerk.coletor.ui.theme.Destrutivo
import br.com.berzerk.coletor.ui.theme.Fundo
import br.com.berzerk.coletor.ui.theme.Texto
import br.com.berzerk.coletor.ui.theme.TextoFraco

/**
 * Entrada do aparelho pareado: rosto com prova de vida → sessão `bzr_` (sem login Cognito). A prova de vida só
 * abre quando a pessoa toca no botão (cada tentativa custa uma sessão no Rekognition). A navegação pra Home é
 * do `App` (a sessão ficou Ativa).
 */
@Composable
fun RostoScreen(irLiberar: () -> Unit) {
    val dispositivo by Graph.registro.info.collectAsState()
    val controle = rememberProvaDeVida("identificar") { livenessId ->
        val resp = Graph.api.identificarRosto(LivenessSessaoBody(livenessId))
        if (!Graph.sessaoRosto.iniciar(resp)) throw IllegalStateException("O Nexus não devolveu a sessão. Tente de novo.")
    }

    if (controle.fase is FaseProva.Detectando) {
        DetectorDeProvaDeVida(controle, Modifier.fillMaxSize().background(Fundo).systemBarsPadding())
        return
    }

    Column(Modifier.fillMaxSize().background(Fundo)) {
        Box(Modifier.fillMaxWidth().weight(0.8f).clipToBounds().gradeDeFundo()) {
            Simbolo(Modifier.size(300.dp).align(Alignment.BottomEnd).offset(x = 70.dp, y = 90.dp), cor = Texto.copy(alpha = 0.05f))
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 28.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Simbolo(Modifier.padding(top = 20.dp).height(36.dp).width(33.dp))
                Column(Modifier.padding(bottom = 28.dp)) {
                    Rotulo("Berzerk Nexus")
                    Spacer(Modifier.height(10.dp))
                    Text("COLETOR", style = MaterialTheme.typography.displayLarge, color = Texto)
                    Spacer(Modifier.height(10.dp))
                    Text(dispositivo?.nome?.let { "Aparelho: $it" } ?: "Recebimento e leitura RFID no coletor do CD.", style = MaterialTheme.typography.bodyMedium, color = TextoFraco)
                }
            }
        }
        HorizontalDivider(color = Borda)
        Column(Modifier.fillMaxWidth().weight(1.2f).padding(horizontal = 28.dp, vertical = 28.dp)) {
            Rotulo("Entrar")
            Spacer(Modifier.height(8.dp))
            Text("OLHE PRA CÂMERA", style = MaterialTheme.typography.displaySmall, color = Texto)
            Spacer(Modifier.height(8.dp))
            Text("Você vai ver uma verificação rápida de rosto (com piscadas de luz na tela).", style = MaterialTheme.typography.bodySmall, color = TextoFraco)
            Spacer(Modifier.height(24.dp))
            if (controle.ocupada) {
                Row(Modifier.fillMaxWidth().height(52.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = Texto, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                }
            } else {
                BotaoGrande(if (controle.erro != null) "Tentar de novo" else "Entrar com o rosto", onClick = controle::tocar)
            }
            controle.erro?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = Destrutivo)
            }
            Spacer(Modifier.weight(1f))
            HorizontalDivider(color = Borda)
            TextButton(onClick = irLiberar, enabled = !controle.ocupada) {
                Text("Rosto não reconhecido? Liberar com supervisor", color = TextoFraco, style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { Graph.modo.usarContaDoAparelho() }, enabled = !controle.ocupada, modifier = Modifier.weight(1f)) {
                    Text("Entrar com a conta do aparelho", color = TextoFraco, style = MaterialTheme.typography.bodySmall)
                }
                Text(Config.versao, style = MaterialTheme.typography.bodySmall, color = TextoFraco)
            }
        }
    }
}
