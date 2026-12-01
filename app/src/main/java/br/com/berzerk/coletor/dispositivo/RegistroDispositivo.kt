package br.com.berzerk.coletor.dispositivo

import br.com.berzerk.coletor.api.RegistrarDispositivoBody
import br.com.berzerk.coletor.api.RegistrarDispositivoResponse
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Aparelho pareado: o que o Nexus devolveu em `POST dispositivos/registrar`. Nada disso é segredo. */
data class DispositivoInfo(val id: String, val tipo: String, val nome: String)

/** Onde o registro mora (`Prefs` cifrado em produção, memória nos testes). */
interface ArmazemDispositivo {
    fun ler(): DispositivoInfo?
    fun salvar(info: DispositivoInfo)
    fun limpar()
}

/** O par de chaves do aparelho (Keystore em produção). */
interface GerenciadorChaves {
    fun existe(): Boolean

    /** Gera um par NOVO à parte (a chave atual segue valendo) e devolve a pública, SPKI DER em base64. */
    fun gerarTemporaria(): String

    /** O registro deu certo: a chave nova passa a ser a do aparelho e a antiga é apagada. */
    fun confirmarTemporaria()

    /** O registro falhou: apaga só a chave nova. */
    fun descartarTemporaria()

    /** Apaga tudo (aparelho desvinculado). */
    fun apagar()
}

/**
 * Registro do aparelho no Nexus (pareamento por código de 10 min gerado em Administração → Dispositivos).
 * "Registrado" = tem id gravado E a chave no Keystore (se a chave sumiu, o registro local não serve: limpa).
 * Pra desvincular não há ação no app: revoga-se no Nexus e o 401 `dispositivo_nao_autorizado` (`revogado`/
 * `desconhecido`) chama [desvincularLocal].
 */
class RegistroDispositivo(
    private val armazem: ArmazemDispositivo,
    private val chaves: GerenciadorChaves,
    private val modelo: String,
    private val chamarRegistrar: suspend (RegistrarDispositivoBody) -> RegistrarDispositivoResponse,
) {
    private val _info = MutableStateFlow(carregar())
    val info: StateFlow<DispositivoInfo?> = _info

    val registrado: Boolean get() = _info.value != null
    fun idAtual(): String? = _info.value?.id

    private fun carregar(): DispositivoInfo? {
        val salvo = armazem.ler() ?: return null
        if (!chaves.existe()) {
            // Prefs restaurado/copiado sem a chave do Keystore: registro inútil.
            armazem.limpar()
            return null
        }
        return salvo
    }

    /**
     * Gera o par NOVO à parte, manda a pública com o [codigo] (já normalizado) e só então troca pela atual e guarda o
     * resultado. Qualquer falha apaga só a temporária (a chave antiga e o estado ficam como estavam) e propaga.
     */
    suspend fun registrar(codigo: String): DispositivoInfo {
        val publica = chaves.gerarTemporaria()
        val resp = try {
            chamarRegistrar(RegistrarDispositivoBody(codigo, publica, PLATAFORMA, modelo))
        } catch (e: Throwable) {
            chaves.descartarTemporaria()
            throw e
        }
        if (resp.dispositivoId.isBlank()) {
            chaves.descartarTemporaria()
            throw IllegalStateException("O Nexus não devolveu o id do aparelho.")
        }
        chaves.confirmarTemporaria()
        val info = DispositivoInfo(resp.dispositivoId, resp.tipo, resp.nome)
        armazem.salvar(info)
        _info.value = info
        return info
    }

    /** Apaga id e chave locais (revogado/desconhecido no Nexus). */
    fun desvincularLocal() {
        armazem.limpar()
        chaves.apagar()
        _info.value = null
    }

    companion object {
        const val PLATAFORMA = "android"
    }
}
