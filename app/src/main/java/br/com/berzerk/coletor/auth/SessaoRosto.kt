package br.com.berzerk.coletor.auth

import br.com.berzerk.coletor.api.DesbloquearResponse
import br.com.berzerk.coletor.api.SessaoRostoResponse
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant

data class UsuarioRosto(val id: String, val nome: String)

data class DadosSessaoRosto(
    val usuario: UsuarioRosto,
    /** Epoch ms (hora do servidor) em que a sessão `bzr_` expira. */
    val expiraEm: Long,
    /** `null` ou 0 = sem bloqueio por ausência. */
    val inatividadeMinutos: Int?,
    val tipoDispositivo: String,
)

sealed interface SessaoRostoEstado {
    data object Nenhuma : SessaoRostoEstado
    data class Ativa(val dados: DadosSessaoRosto) : SessaoRostoEstado

    /** Bloqueada por ausência: o token segue valendo só pra desbloquear/sair; o app fica sob a tela de bloqueio. */
    data class Bloqueada(val dados: DadosSessaoRosto) : SessaoRostoEstado
}

/** O que sai gravado em `Prefs` (cifrado). O token nunca vai pra log. */
data class SessaoRostoSalva(
    val token: String,
    val dados: DadosSessaoRosto,
    val ultimaAtividade: Long,
    val bloqueada: Boolean,
)

interface ArmazemSessaoRosto {
    fun ler(): SessaoRostoSalva?
    fun salvar(s: SessaoRostoSalva)
    fun atualizarAtividade(epochMs: Long)
    fun limpar()
}

/** Como terminou [SessaoRosto.desbloquear]. */
enum class ResultadoDesbloqueio { MESMO_USUARIO, OUTRO_USUARIO, INVALIDO }

/**
 * Sessão por rosto (`bzr_…`). Estados: [SessaoRostoEstado.Nenhuma] / Ativa / Bloqueada.
 * - Persistida: ao abrir, `expiraEm` vencido = Nenhuma; ausência já estourada = Bloqueada.
 * - Bloqueio por ausência pelo `inatividadeMinutos` do servidor (toque, tecla e gatilho/leitura contam como
 *   atividade); toque DEPOIS do limite não revive: quem tocou pode ser outra pessoa.
 * - Heartbeat (`POST auth/rosto/atividade`): com atividade desde o último envio, no máximo 1x por minuto.
 * Relógios injetáveis: [agoraLocal] pra ausência (o relógio do aparelho basta), [agoraServidor] pra `expiraEm`.
 */
class SessaoRosto(
    private val armazem: ArmazemSessaoRosto,
    private val agoraLocal: () -> Long = System::currentTimeMillis,
    private val agoraServidor: () -> Long = agoraLocal,
) {
    @Volatile private var token: String? = null
    private var ultimaAtividade = 0L
    private var ultimaGravacao = 0L
    private var ultimoHeartbeat = 0L
    private var atividadePendente = false

    private val _estado = MutableStateFlow<SessaoRostoEstado>(SessaoRostoEstado.Nenhuma)
    val estado: StateFlow<SessaoRostoEstado> = _estado

    /** Sobe a cada sessão nova (identificar, liberar, desbloquear com outra pessoa): quem guarda estado por usuário reage. */
    private val _geracao = MutableStateFlow(0)
    val geracao: StateFlow<Int> = _geracao

    init {
        val salvo = armazem.ler()
        if (salvo != null) {
            if (salvo.token.isBlank() || salvo.dados.expiraEm <= agoraServidor()) {
                armazem.limpar()
            } else {
                token = salvo.token
                ultimaAtividade = salvo.ultimaAtividade
                ultimaGravacao = salvo.ultimaAtividade
                _estado.value = if (salvo.bloqueada || excedeu(salvo.dados, salvo.ultimaAtividade, agoraLocal())) {
                    if (!salvo.bloqueada) persistirBloqueio(salvo)
                    SessaoRostoEstado.Bloqueada(salvo.dados)
                } else {
                    SessaoRostoEstado.Ativa(salvo.dados)
                }
            }
        }
    }

    /** Token pra mandar no `Authorization` (Ativa ou Bloqueada); `null` sem sessão. */
    fun token(): String? = token

    fun dadosAtuais(): DadosSessaoRosto? = when (val e = _estado.value) {
        is SessaoRostoEstado.Ativa -> e.dados
        is SessaoRostoEstado.Bloqueada -> e.dados
        SessaoRostoEstado.Nenhuma -> null
    }

    val bloqueada: Boolean get() = _estado.value is SessaoRostoEstado.Bloqueada

    /** Grava a sessão devolvida por `identificar`/`liberar`/`desbloquear` (outro rosto) e marca atividade agora. `false` = sem token. */
    @Synchronized
    fun iniciar(resp: SessaoRostoResponse): Boolean {
        if (resp.token.isBlank()) return false
        val agora = agoraLocal()
        val dados = DadosSessaoRosto(
            usuario = UsuarioRosto(resp.usuario.id, resp.usuario.nome),
            // `expiraEm` ilegível: assume as 12 h do servidor (o 401 corrige se errar).
            expiraEm = lerInstante(resp.expiraEm) ?: (agoraServidor() + 12 * 3_600_000L),
            inatividadeMinutos = resp.inatividadeMinutos,
            tipoDispositivo = resp.tipoDispositivo,
        )
        token = resp.token
        ultimaAtividade = agora
        ultimaGravacao = agora
        ultimoHeartbeat = agora
        atividadePendente = false
        armazem.salvar(SessaoRostoSalva(resp.token, dados, agora, bloqueada = false))
        _estado.value = SessaoRostoEstado.Ativa(dados)
        _geracao.value = _geracao.value + 1
        return true
    }

    /**
     * Resposta do `POST auth/rosto/desbloquear`: mesmo rosto = volta a Ativa (atualiza `expiraEm`);
     * outro rosto = sessão NOVA (a antiga fica bloqueada no servidor) e quem chama reinicia a navegação.
     */
    @Synchronized
    fun desbloquear(resp: DesbloquearResponse): ResultadoDesbloqueio {
        val atual = _estado.value
        if (resp.mesmoUsuarioEfetivo) {
            val dados = (atual as? SessaoRostoEstado.Bloqueada)?.dados ?: (atual as? SessaoRostoEstado.Ativa)?.dados
                ?: return ResultadoDesbloqueio.INVALIDO
            val novo = dados.copy(expiraEm = lerInstante(resp.expiraEm) ?: dados.expiraEm)
            val agora = agoraLocal()
            ultimaAtividade = agora
            ultimaGravacao = agora
            ultimoHeartbeat = agora
            atividadePendente = false
            armazem.salvar(SessaoRostoSalva(token ?: return ResultadoDesbloqueio.INVALIDO, novo, agora, bloqueada = false))
            _estado.value = SessaoRostoEstado.Ativa(novo)
            return ResultadoDesbloqueio.MESMO_USUARIO
        }
        return if (iniciar(resp.comoSessao())) ResultadoDesbloqueio.OUTRO_USUARIO else ResultadoDesbloqueio.INVALIDO
    }

    /** Toque/tecla/gatilho/leitura. Rede NÃO chama isto. */
    @Synchronized
    fun registrarAtividade() {
        val ativa = _estado.value as? SessaoRostoEstado.Ativa ?: return
        val agora = agoraLocal()
        if (ativa.dados.expiraEm <= agoraServidor()) {
            limpar()
            return
        }
        if (excedeu(ativa.dados, ultimaAtividade, agora)) {
            bloquearLocal(ativa.dados)
            return
        }
        ultimaAtividade = agora
        atividadePendente = true
        if (agora - ultimaGravacao >= GRAVACAO_MIN_MS) {
            ultimaGravacao = agora
            armazem.atualizarAtividade(agora)
        }
    }

    /** Checagem periódica (loop de 30 s e volta ao primeiro plano): vence a sessão ou estoura a ausência. */
    @Synchronized
    fun verificarAusencia() {
        when (val e = _estado.value) {
            is SessaoRostoEstado.Ativa -> when {
                e.dados.expiraEm <= agoraServidor() -> limpar()
                excedeu(e.dados, ultimaAtividade, agoraLocal()) -> bloquearLocal(e.dados)
            }
            is SessaoRostoEstado.Bloqueada -> if (e.dados.expiraEm <= agoraServidor()) limpar()
            SessaoRostoEstado.Nenhuma -> Unit
        }
    }

    /** 401 `sessao_rosto_bloqueada` da request que levou [tokenUsado]: só vale se ainda é a sessão atual. */
    @Synchronized
    fun marcarBloqueada(tokenUsado: String?) {
        val ativa = _estado.value as? SessaoRostoEstado.Ativa ?: return
        if (tokenUsado == null || tokenUsado != token) return
        bloquearLocal(ativa.dados)
    }

    /** 401 `sessao_rosto_invalida` da request que levou [tokenUsado]: limpa (request velha não derruba sessão nova). */
    @Synchronized
    fun invalidar(tokenUsado: String?) {
        if (tokenUsado != null && tokenUsado == token) limpar()
    }

    /** "Sair"/"Trocar operador"/trava desligada: limpa só o local (a revogação remota é de quem chama). */
    @Synchronized
    fun encerrar() = limpar()

    /** Há atividade desde o último heartbeat e já passou 1 min dele? Só com sessão Ativa. */
    @Synchronized
    fun heartbeatPendente(): Boolean =
        _estado.value is SessaoRostoEstado.Ativa && atividadePendente && agoraLocal() - ultimoHeartbeat >= HEARTBEAT_MIN_MS

    @Synchronized
    fun heartbeatEnviado() {
        atividadePendente = false
        ultimoHeartbeat = agoraLocal()
    }

    private fun bloquearLocal(dados: DadosSessaoRosto) {
        token?.let { persistirBloqueio(SessaoRostoSalva(it, dados, ultimaAtividade, bloqueada = false)) }
        _estado.value = SessaoRostoEstado.Bloqueada(dados)
    }

    private fun persistirBloqueio(s: SessaoRostoSalva) = armazem.salvar(s.copy(bloqueada = true))

    private fun limpar() {
        token = null
        atividadePendente = false
        armazem.limpar()
        _estado.value = SessaoRostoEstado.Nenhuma
    }

    private fun excedeu(dados: DadosSessaoRosto, ultima: Long, agora: Long): Boolean {
        val min = dados.inatividadeMinutos ?: return false
        if (min <= 0) return false
        return agora - ultima > min * 60_000L
    }

    private fun lerInstante(iso: String): Long? = runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()

    companion object {
        private const val GRAVACAO_MIN_MS = 30_000L
        const val HEARTBEAT_MIN_MS = 60_000L
    }
}
