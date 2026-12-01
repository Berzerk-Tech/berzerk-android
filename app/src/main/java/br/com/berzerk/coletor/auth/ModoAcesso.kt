package br.com.berzerk.coletor.auth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Qual login o app usa nesta execução. */
enum class FluxoAcesso {
    /** Conta Cognito do aparelho + "pisque" (`x-berzerk-operador`): como sempre foi. */
    ANTIGO,

    /** Aparelho pareado: rosto com prova de vida → sessão `bzr_`. */
    ROSTO,
}

/**
 * Decisão de fluxo: parear é o que liga o fluxo novo NAQUELE aparelho. Registrado mas com o login por rosto
 * desligado no Nexus (409 `auth_rosto_desligado`) ou com o operador pedindo "Entrar com a conta do aparelho"
 * volta ao fluxo antigo até o processo morrer (as duas marcas são só de memória).
 */
fun decidirFluxo(registrado: Boolean, rostoDesligado: Boolean, contaDoAparelho: Boolean): FluxoAcesso =
    if (registrado && !rostoDesligado && !contaDoAparelho) FluxoAcesso.ROSTO else FluxoAcesso.ANTIGO

class ModoAcesso(registrado: Boolean) {
    private var registrado = registrado
    private var rostoDesligado = false
    private var contaDoAparelho = false

    private val _fluxo = MutableStateFlow(decidir())
    val fluxo: StateFlow<FluxoAcesso> = _fluxo

    /** O Nexus respondeu 409 `auth_rosto_desligado`: não abre prova de vida de novo nesta execução. */
    val rostoFoiDesligado: Boolean get() = rostoDesligado

    @Synchronized fun registradoMudou(valor: Boolean) {
        registrado = valor
        // Acabou de parear: quem quer o fluxo novo não fica preso no "conta do aparelho" pedido antes.
        if (valor) contaDoAparelho = false
        atualizar()
    }
    @Synchronized fun marcarRostoDesligado() { rostoDesligado = true; atualizar() }
    @Synchronized fun usarContaDoAparelho() { contaDoAparelho = true; atualizar() }

    private fun decidir() = decidirFluxo(registrado, rostoDesligado, contaDoAparelho)
    private fun atualizar() { _fluxo.value = decidir() }
}
