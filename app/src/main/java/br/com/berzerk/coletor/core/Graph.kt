package br.com.berzerk.coletor.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.browser.customtabs.CustomTabsIntent
import br.com.berzerk.coletor.api.NexusApi
import br.com.berzerk.coletor.api.NexusClient
import br.com.berzerk.coletor.auth.AuthManager
import br.com.berzerk.coletor.auth.ModoAcesso
import br.com.berzerk.coletor.auth.OperadorSessao
import br.com.berzerk.coletor.auth.SessaoEstado
import br.com.berzerk.coletor.auth.SessaoRosto
import br.com.berzerk.coletor.api.RostoCliente
import br.com.berzerk.coletor.dispositivo.AssinadorKeystore
import br.com.berzerk.coletor.dispositivo.DispositivoInfo
import br.com.berzerk.coletor.dispositivo.RegistroDispositivo
import br.com.berzerk.coletor.dispositivo.RelogioServidor
import br.com.berzerk.coletor.upload.modeloDoAparelho
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import br.com.berzerk.coletor.data.ColetorDb
import br.com.berzerk.coletor.data.ItagSync
import br.com.berzerk.coletor.impressora.Impressora
import br.com.berzerk.coletor.update.UpdateManager
import br.com.berzerk.coletor.upload.UploadService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Composição manual dos singletons do app (sem framework de DI). */
object Graph {
    lateinit var prefs: Prefs; private set
    lateinit var auth: AuthManager; private set
    lateinit var operador: OperadorSessao; private set
    lateinit var relogio: RelogioServidor; private set
    lateinit var assinador: AssinadorKeystore; private set
    lateinit var registro: RegistroDispositivo; private set
    lateinit var modo: ModoAcesso; private set
    lateinit var sessaoRosto: SessaoRosto; private set
    lateinit var client: NexusClient; private set
    lateinit var db: ColetorDb; private set
    lateinit var itag: ItagSync; private set
    lateinit var update: UpdateManager; private set
    lateinit var upload: UploadService; private set
    lateinit var impressora: Impressora; private set
    lateinit var appContext: Context; private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Downloads fora do Nexus (S3 presignado, GitHub Release): SEM Bearer nem header de versão. */
    val httpExterno: OkHttpClient = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(5, TimeUnit.MINUTES).build()

    val api: NexusApi get() = client.api

    private val _aviso = MutableStateFlow<String?>(null)

    /** Aviso curto global (banner no topo do app): "Aparelho registrado…", "Aparelho desvinculado…". */
    val aviso: StateFlow<String?> = _aviso

    fun avisar(texto: String) { _aviso.value = texto }
    fun limparAviso() { _aviso.value = null }

    /** A credencial segue o MODO: aparelho pareado com rosto em uso só tem a sessão `bzr_`; no modo antigo, só a conta Cognito. */
    fun modoRosto(): Boolean = modo.fluxo.value == br.com.berzerk.coletor.auth.FluxoAcesso.ROSTO

    /** Há com que autenticar neste modo (sessão por rosto ativa ou bloqueada / conta Cognito do aparelho logada). */
    fun temAcesso(): Boolean = if (modoRosto()) sessaoRosto.dadosAtuais() != null else auth.sessao.value is SessaoEstado.Logado

    /** Dá pra sincronizar a base e enviar leituras: no modo rosto, sessão ATIVA (bloqueada espera); no antigo, conta logada. */
    fun podeSincronizar(): Boolean =
        if (modoRosto()) sessaoRosto.estado.value is br.com.berzerk.coletor.auth.SessaoRostoEstado.Ativa else auth.sessao.value is SessaoEstado.Logado

    /** Toque, tecla, gatilho ou leitura RFID: mantém viva a sessão do operador antigo e a por rosto. */
    fun registrarAtividade() {
        operador.registrarAtividade()
        sessaoRosto.registrarAtividade()
    }

    /** Pareia o aparelho (código já normalizado), liga o fluxo por rosto e avisa. Falha propaga pra tela. */
    suspend fun registrarAparelho(codigo: String): DispositivoInfo {
        val info = registro.registrar(codigo)
        // Pareou: o operador do fluxo antigo sai (o login Cognito guardado fica: é a saída se o rosto estiver desligado).
        operador.encerrar()
        modo.registradoMudou(true)
        avisar("Aparelho registrado como ${info.nome}.")
        return info
    }

    /** 401 `dispositivo_nao_autorizado` `revogado`/`desconhecido`: o Nexus não reconhece mais este aparelho. */
    private fun aoDesvincularAparelho() {
        registro.desvincularLocal()
        sessaoRosto.encerrar()
        modo.registradoMudou(false)
        avisar("Este aparelho foi desvinculado. Peça um novo código ao administrador.")
    }

    /** 409 `auth_rosto_desligado`: usa o fluxo antigo até o processo morrer (sem apagar o registro). */
    private fun aoRostoDesligado() {
        if (modo.rostoFoiDesligado) return
        modo.marcarRostoDesligado()
        sessaoRosto.encerrar()
        avisar("Login por rosto ainda não está ligado. Entrando pelo modo anterior.")
    }

    /** "Trocar operador"/"Sair" com sessão por rosto: limpa o local na hora e revoga no Nexus (melhor esforço). */
    fun sairDaSessaoRosto() {
        val token = sessaoRosto.token()
        sessaoRosto.encerrar()
        revogarSessaoRosto(token)
    }

    /** `POST auth/rosto/sair` com o token dado (melhor esforço, fire-and-forget; a rota aceita sessão bloqueada). */
    fun revogarSessaoRosto(token: String?) {
        if (token == null) return
        scope.launch {
            runCatching { api.sairRosto("Bearer $token") }
                .onFailure { Log.d("Rosto", "revogação da sessão não confirmada: ${it.javaClass.simpleName}") }
        }
    }

    @Volatile private var saidaPendente: Job? = null

    /**
     * "Sair da conta do aparelho": abre o `/logout` do Cognito num Custom Tab (apaga o cookie do
     * navegador) e SÓ limpa o estado local quando o callback `berzerkrfid://auth/logout` volta
     * ([concluirSaida], chamado pela `MainActivity`) ou após [SAIDA_TIMEOUT_MS]. Sem navegador
     * disponível, limpa na hora.
     */
    fun sairDoAparelho(context: Context) {
        if (saidaPendente?.isActive == true) return
        val uri: Uri = auth.urlDeLogout()
        val abriu = runCatching {
            val tab = CustomTabsIntent.Builder().build()
            tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            tab.launchUrl(context, uri)
        }.onFailure { Log.w("Auth", "logout: sem navegador (${it.javaClass.simpleName})") }.isSuccess
        if (!abriu) { concluirSaida(); return }
        saidaPendente = scope.launch {
            delay(SAIDA_TIMEOUT_MS)
            concluirSaida()
        }
    }

    /** Fecha a saída: encerra o operador e apaga a sessão do Cognito. Idempotente. */
    fun concluirSaida() {
        saidaPendente?.cancel()
        saidaPendente = null
        operador.encerrar()
        // Pelo lock do AuthManager: espera um `renovar()` em andamento terminar antes de apagar os tokens.
        scope.launch { auth.limparSessaoLocal() }
    }

    /** Leituras gravadas e ainda não enviadas (bloqueiam "Sair da conta do aparelho"). */
    suspend fun leiturasNaoEnviadas(): Int = db.leituras().contarNaoEnviadas()

    private const val SAIDA_TIMEOUT_MS = 10_000L

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        prefs = Prefs(app)
        auth = AuthManager(app, prefs)
        operador = OperadorSessao(prefs, { client.api }, scope, logado = { auth.sessao.value is SessaoEstado.Logado })
        relogio = RelogioServidor(prefs.relogioDeslocamentoMs, guardar = { prefs.relogioDeslocamentoMs = it })
        assinador = AssinadorKeystore(prefs.armazemAlias)
        sessaoRosto = SessaoRosto(prefs.armazemSessaoRosto, agoraServidor = relogio::agoraMs)
        registro = RegistroDispositivo(prefs.armazemDispositivo, assinador, modeloDoAparelho()) { client.api.registrarDispositivo(it) }
        modo = ModoAcesso(registro.registrado)
        client = NexusClient(
            auth, operador,
            RostoCliente(sessaoRosto, { registro.idAtual() }, assinador, relogio, ::aoDesvincularAparelho, ::aoRostoDesligado, ::modoRosto),
        )
        db = ColetorDb.abrir(app)
        itag = ItagSync(db, { client.api }, httpExterno, scope, app.cacheDir, ::podeSincronizar)
        update = UpdateManager({ client.api }, httpExterno)
        upload = UploadService(app, { client.api }, prefs, db.leituras())
        impressora = Impressora(app, prefs)
        scope.launch { client.atualizacaoObrigatoria.collect { update.marcarObrigatoria(it) } }
        // Sessão por rosto: a cada 15 s confere a ausência e, havendo atividade, manda o heartbeat (no máximo 1 por minuto).
        scope.launch {
            while (true) {
                delay(15_000)
                sessaoRosto.verificarAusencia()
                if (sessaoRosto.heartbeatPendente()) {
                    sessaoRosto.heartbeatEnviado()
                    launch { runCatching { api.atividadeRosto() } }
                }
            }
        }
        scope.launch { itag.carregarStatus() }
        scope.launch {
            // Leitura da Revisão / "Ler tudo" já enviada a uma pasta vira histórico da pasta (RETOMAR LEITURA); idempotente.
            runCatching { db.leituras().espelharTodasEnviadasNasPastas() }.onFailure { Log.w("Leitura", "espelho nas pastas falhou", it) }
            // Leitura já enviada há mais de 30 dias não precisa ficar no aparelho.
            runCatching { db.leituras().apagarEnviadasAntes(System.currentTimeMillis() - 30L * 24 * 3600_000) }
        }
    }
}
