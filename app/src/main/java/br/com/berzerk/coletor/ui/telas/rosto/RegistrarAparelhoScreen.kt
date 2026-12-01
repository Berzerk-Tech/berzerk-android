package br.com.berzerk.coletor.ui.telas.rosto

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import br.com.berzerk.coletor.api.mensagemRosto
import br.com.berzerk.coletor.core.Graph
import br.com.berzerk.coletor.dispositivo.CodigoPareamento
import br.com.berzerk.coletor.ui.comum.BotaoGrande
import br.com.berzerk.coletor.ui.comum.Cabecalho
import br.com.berzerk.coletor.ui.comum.Cartao
import br.com.berzerk.coletor.ui.comum.Rotulo
import br.com.berzerk.coletor.ui.theme.Destrutivo
import br.com.berzerk.coletor.ui.theme.Texto
import br.com.berzerk.coletor.ui.theme.TextoFraco
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Pareia o aparelho no Nexus com o código de 8 caracteres (Nexus → Administração → Dispositivos, vale 10 min).
 * Gera a chave no Keystore e manda só a pública. Registrado, o `App` leva pra tela de rosto (o aviso
 * "Aparelho registrado como …" aparece no banner global).
 */
@Composable
fun RegistrarAparelhoScreen(voltar: () -> Unit) {
    val escopo = rememberCoroutineScope()
    var codigo by remember { mutableStateOf("") }
    var carregando by remember { mutableStateOf(false) }
    var erro by remember { mutableStateOf<String?>(null) }

    fun registrar() {
        if (carregando || !CodigoPareamento.completo(codigo)) return
        carregando = true
        erro = null
        escopo.launch {
            try {
                Graph.registrarAparelho(codigo)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                erro = e.mensagemRosto()
            } finally {
                carregando = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Cabecalho("Registrar aparelho", aoVoltar = voltar, rotulo = "Berzerk Nexus")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Cartao {
                Column {
                    Rotulo("Código do aparelho")
                    Spacer(Modifier.height(8.dp))
                    Text("O administrador gera o código no Nexus, em Administração → Dispositivos. Ele vale 10 minutos e só pode ser usado uma vez.", color = TextoFraco)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = codigo,
                        // Aceita colar com espaço/hífen/minúsculas: normaliza a cada mudança.
                        onValueChange = { codigo = CodigoPareamento.normalizar(it) },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("XXXXXXXX", color = TextoFraco) },
                        singleLine = true,
                        enabled = !carregando,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        colors = coresDoCampo(),
                    )
                }
            }
            if (carregando) {
                CircularProgressIndicator(color = Texto, strokeWidth = 2.dp, modifier = Modifier.padding(8.dp))
            } else {
                BotaoGrande("Registrar", onClick = ::registrar, habilitado = CodigoPareamento.completo(codigo))
            }
            erro?.let { Text(it, color = Destrutivo) }
            Text(
                "Depois de registrado, o aparelho entra pelo rosto (sem login da conta do aparelho). A chave fica protegida no aparelho e só o administrador desvincula, no Nexus.",
                color = TextoFraco,
            )
        }
    }
}
