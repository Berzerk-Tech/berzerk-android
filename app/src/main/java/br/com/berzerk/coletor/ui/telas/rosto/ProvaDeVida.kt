package br.com.berzerk.coletor.ui.telas.rosto

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import br.com.berzerk.coletor.api.ApiException
import br.com.berzerk.coletor.api.LivenessBody
import br.com.berzerk.coletor.api.LivenessResponse
import br.com.berzerk.coletor.api.RostoCodigos
import br.com.berzerk.coletor.api.desafioComLuz
import br.com.berzerk.coletor.api.mensagemRosto
import br.com.berzerk.coletor.core.Graph
import br.com.berzerk.coletor.ui.comum.BotaoGrande
import br.com.berzerk.coletor.ui.comum.Rotulo
import br.com.berzerk.coletor.ui.theme.BerzerkTheme
import br.com.berzerk.coletor.ui.theme.Texto
import br.com.berzerk.coletor.ui.theme.TextoFraco
import com.amplifyframework.auth.AWSCredentials
import com.amplifyframework.auth.AWSCredentialsProvider
import com.amplifyframework.core.Action
import com.amplifyframework.core.Consumer
import com.amplifyframework.ui.liveness.model.FaceLivenessDetectionException
import com.amplifyframework.ui.liveness.ui.FaceLivenessDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

/** Em que ponto está a prova de vida desta tela. */
sealed interface FaseProva {
    data object Ociosa : FaseProva
    data object Abrindo : FaseProva
    /** Desafio com luzes: aviso de fotossensibilidade nosso (a tela inicial da AWS, que o trazia, está desligada) antes da câmera. */
    data class AvisoLuz(val prova: Detectando) : FaseProva
    data class Detectando(val sessionId: String, val regiao: String, val credenciais: AWSCredentialsProvider<AWSCredentials>) : FaseProva
    data object Verificando : FaseProva
}

/** Credenciais STS temporárias que o Nexus devolveu em `POST auth/rosto/liveness` (sem Cognito Identity Pool nem Amplify.configure). */
class CredenciaisDoNexus(private val dto: br.com.berzerk.coletor.api.LivenessCredenciaisDto) : AWSCredentialsProvider<AWSCredentials> {
    override fun fetchAWSCredentials(onSuccess: Consumer<AWSCredentials>, onError: Consumer<com.amplifyframework.auth.AuthException>) {
        // `expiraEm` ilegível: 10 min a partir de agora (as do Nexus duram 15).
        val expira = runCatching { Instant.parse(dto.expiraEm).epochSecond }.getOrDefault(Instant.now().epochSecond + 600)
        onSuccess.accept(requireNotNull(AWSCredentials.createAWSCredentials(dto.accessKeyId, dto.secretAccessKey, dto.sessionToken, expira)))
    }
}

/**
 * Uma prova de vida: abre a sessão no Nexus (`auth/rosto/liveness`, custa dinheiro: só quando a pessoa toca, nunca
 * sozinho), mostra o componente da AWS e, ao completar, chama [executar] com o `livenessSessionId`
 * (identificar, desbloquear ou liberar). Cada tentativa abre uma sessão NOVA. [executar] lança pra reprovar.
 * Depois de `auth_rosto_desligado` (flag do app) não abre mais nenhuma sessão nesta execução.
 */
class ProvaDeVidaControle(
    private val finalidade: String,
    private val escopo: CoroutineScope,
    private val executar: suspend (livenessSessionId: String) -> Unit,
    private val temPermissaoDeCamera: () -> Boolean,
    private val pedirPermissaoDeCamera: () -> Unit,
) {
    var fase: FaseProva by mutableStateOf(FaseProva.Ociosa); private set
    var erro: String? by mutableStateOf(null); private set
    val ocupada: Boolean get() = fase !is FaseProva.Ociosa

    /** Aviso de luz ou câmera: telas que ocupam a janela inteira (ver [DetectorDeProvaDeVida]). */
    val emTelaCheia: Boolean get() = fase is FaseProva.AvisoLuz || fase is FaseProva.Detectando

    /** Toque do botão: câmera liberada → abre; senão pede a permissão e abre se concederem. */
    fun tocar() {
        if (ocupada) return
        erro = null
        if (temPermissaoDeCamera()) abrir() else pedirPermissaoDeCamera()
    }

    fun permissaoRespondida(concedida: Boolean) {
        if (concedida) abrir() else erro = "Sem a câmera não dá pra fazer a prova de vida. Libere a câmera nas configurações do aparelho."
    }

    private fun abrir() {
        if (ocupada) return
        if (Graph.modo.rostoFoiDesligado) {
            erro = "Login por rosto ainda não está ligado."
            return
        }
        fase = FaseProva.Abrindo
        escopo.launch {
            try {
                val resp: LivenessResponse = Graph.api.abrirLiveness(LivenessBody(finalidade))
                if (resp.sessionId.isBlank()) throw IllegalStateException("O Nexus não devolveu a sessão de prova de vida.")
                val detectando = FaseProva.Detectando(resp.sessionId, resp.regiao, CredenciaisDoNexus(resp.credenciais))
                fase = if (desafioComLuz(resp.desafio)) FaseProva.AvisoLuz(detectando) else detectando
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                falhar(e.mensagemRosto())
            }
        }
    }

    fun completou(sessionId: String) {
        if (fase !is FaseProva.Detectando) return
        fase = FaseProva.Verificando
        escopo.launch {
            try {
                // 409 `liveness_em_andamento`: o Nexus ainda não fechou o resultado e NÃO consumiu a sessão; repete o mesmo id.
                var tentativa = 0
                while (true) {
                    try {
                        executar(sessionId)
                        break
                    } catch (e: ApiException) {
                        if (e.codigo == RostoCodigos.LIVENESS_EM_ANDAMENTO && ++tentativa < TENTATIVAS_EM_ANDAMENTO) {
                            delay(1_000)
                            continue
                        }
                        throw e
                    }
                }
                fase = FaseProva.Ociosa
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                falhar(e.mensagemRosto())
            }
        }
    }

    fun falhou(e: FaceLivenessDetectionException) {
        if (fase !is FaseProva.Detectando) return
        falhar(
            when (e) {
                is FaceLivenessDetectionException.UserCancelledException -> "Verificação cancelada."
                is FaceLivenessDetectionException.CameraPermissionDeniedException -> "Sem a câmera não dá pra fazer a prova de vida. Libere a câmera nas configurações do aparelho."
                is FaceLivenessDetectionException.SessionTimedOutException -> "A verificação demorou demais. Tente de novo e siga as instruções na tela."
                is FaceLivenessDetectionException.AccessDeniedException -> "O aparelho não conseguiu abrir a verificação (acesso negado). Tente de novo."
                is FaceLivenessDetectionException.SessionNotFoundException -> "A verificação expirou. Tente de novo."
                is FaceLivenessDetectionException.UnsupportedChallengeTypeException -> "Este aparelho não suporta esta verificação. Fale com o time de tecnologia."
                else -> "A verificação não terminou (${e.message}). Tente de novo."
            },
        )
    }

    /** "Continuar" no aviso de luz: só então a câmera abre. */
    fun continuarAposAviso() {
        (fase as? FaseProva.AvisoLuz)?.let { fase = it.prova }
    }

    /** Voltar ou "Cancelar" durante o aviso de luz ou a prova de vida. */
    fun cancelar() {
        if (emTelaCheia) falhar("Verificação cancelada.")
    }

    private fun falhar(mensagem: String) {
        erro = mensagem
        fase = FaseProva.Ociosa
    }

    companion object {
        private const val TENTATIVAS_EM_ANDAMENTO = 8
    }
}

@Composable
fun rememberProvaDeVida(finalidade: String, executar: suspend (String) -> Unit): ProvaDeVidaControle {
    val contexto = LocalContext.current
    val escopo = rememberCoroutineScope()
    val executarAtual by rememberUpdatedState(executar)
    var controle: ProvaDeVidaControle? by remember { mutableStateOf(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { controle?.permissaoRespondida(it) }
    return remember(finalidade) {
        ProvaDeVidaControle(
            finalidade = finalidade,
            escopo = escopo,
            executar = { executarAtual(it) },
            temPermissaoDeCamera = { ContextCompat.checkSelfPermission(contexto, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED },
            pedirPermissaoDeCamera = { launcher.launch(Manifest.permission.CAMERA) },
        ).also { controle = it }
    }
}

/**
 * Telas da prova de vida em janela inteira: o aviso de luz (só no desafio com luzes) e o componente da AWS.
 * Voltar ou Cancelar encerra nas duas.
 */
@Composable
fun DetectorDeProvaDeVida(controle: ProvaDeVidaControle, modifier: Modifier = Modifier) {
    val fase = controle.fase
    if (fase !is FaseProva.AvisoLuz && fase !is FaseProva.Detectando) return
    BackHandler(true) { controle.cancelar() }
    // O detector da AWS lê o MaterialTheme do entorno; o BerzerkTheme aqui garante o tema do app também quando o detector abre dentro de um Dialog.
    BerzerkTheme {
        Box(modifier) {
            when (fase) {
                is FaseProva.AvisoLuz -> AvisoDeLuz(onContinuar = controle::continuarAposAviso, onCancelar = controle::cancelar)
                is FaseProva.Detectando -> FaceLivenessDetector(
                    sessionId = fase.sessionId,
                    region = fase.regiao,
                    credentialsProvider = fase.credenciais,
                    // A tela inicial da AWS ("Iniciar verificação") sai: a pessoa já tocou no botão do app, e o aviso de luz é o `AvisoDeLuz`.
                    disableStartView = true,
                    onComplete = Action { controle.completou(fase.sessionId) },
                    onError = Consumer { controle.falhou(it) },
                )
                else -> Unit
            }
        }
    }
}

@Composable
private fun AvisoDeLuz(onContinuar: () -> Unit, onCancelar: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center) {
        Rotulo("Verificação do rosto")
        Spacer(Modifier.height(10.dp))
        Text("AVISO DE LUZ", style = MaterialTheme.typography.displaySmall, color = Texto)
        Spacer(Modifier.height(10.dp))
        Text("A tela vai piscar em cores por alguns segundos.", style = MaterialTheme.typography.titleMedium, color = Texto)
        Spacer(Modifier.height(6.dp))
        Text(
            "Se você tem epilepsia ou sensibilidade a luzes, toque em Cancelar e fale com o supervisor.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextoFraco,
        )
        Spacer(Modifier.height(28.dp))
        BotaoGrande("Continuar", onClick = onContinuar)
        Spacer(Modifier.height(12.dp))
        BotaoGrande("Cancelar", onClick = onCancelar, contorno = true)
    }
}
