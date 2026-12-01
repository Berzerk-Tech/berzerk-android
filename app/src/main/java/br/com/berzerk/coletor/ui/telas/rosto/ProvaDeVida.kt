package br.com.berzerk.coletor.ui.telas.rosto

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import br.com.berzerk.coletor.api.ApiException
import br.com.berzerk.coletor.api.LivenessBody
import br.com.berzerk.coletor.api.LivenessResponse
import br.com.berzerk.coletor.api.RostoCodigos
import br.com.berzerk.coletor.api.mensagemRosto
import br.com.berzerk.coletor.core.Graph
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
                fase = FaseProva.Detectando(resp.sessionId, resp.regiao, CredenciaisDoNexus(resp.credenciais))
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

    /** Voltar durante a prova de vida. */
    fun cancelar() {
        if (fase is FaseProva.Detectando) falhar("Verificação cancelada.")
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

/** O componente da AWS em tela cheia (só aparece na fase `Detectando`). Voltar cancela a verificação. */
@Composable
fun DetectorDeProvaDeVida(controle: ProvaDeVidaControle, modifier: Modifier = Modifier) {
    val fase = controle.fase as? FaseProva.Detectando ?: return
    BackHandler(true) { controle.cancelar() }
    androidx.compose.foundation.layout.Box(modifier) {
        FaceLivenessDetector(
            sessionId = fase.sessionId,
            region = fase.regiao,
            credentialsProvider = fase.credenciais,
            disableStartView = false,
            onComplete = Action { controle.completou(fase.sessionId) },
            onError = Consumer { controle.falhou(it) },
        )
    }
}
