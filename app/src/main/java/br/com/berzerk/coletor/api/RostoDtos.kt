package br.com.berzerk.coletor.api

import kotlinx.serialization.Serializable

// Espelho de `packages/contracts/src/auth-rosto.ts` do Nexus (login por rosto com prova de vida).
// Respostas com default (API nova × app velho não quebra o parse); corpos SEM default de propósito:
// o `Json` do app não codifica campo igual ao default.

@Serializable
data class RegistrarDispositivoBody(val codigo: String, val chavePublica: String, val plataforma: String, val modelo: String)

@Serializable
data class RegistrarDispositivoResponse(val dispositivoId: String = "", val tipo: String = "", val nome: String = "")

@Serializable
data class LivenessBody(val finalidade: String)

@Serializable
data class LivenessCredenciaisDto(
    val accessKeyId: String = "",
    val secretAccessKey: String = "",
    val sessionToken: String = "",
    val expiraEm: String = "",
)

@Serializable
data class LivenessResponse(
    val sessionId: String = "",
    val regiao: String = "",
    val credenciais: LivenessCredenciaisDto = LivenessCredenciaisDto(),
    /** `luz` (com luzes coloridas) ou `movimento`. Ausente ou desconhecido = `luz` (ver [desafioComLuz]). */
    val desafio: String? = null,
)

/** O desafio com luzes coloridas é o padrão: só `movimento` explícito dispensa o aviso de fotossensibilidade. */
fun desafioComLuz(desafio: String?): Boolean = desafio != "movimento"

@Serializable
data class LivenessSessaoBody(val livenessSessionId: String)

@Serializable
data class UsuarioRostoDto(val id: String = "", val nome: String = "")

/** `sessaoRostoResponseSchema`: `inatividadeMinutos` nulo = sem bloqueio por ausência. */
@Serializable
data class SessaoRostoResponse(
    val token: String = "",
    val expiraEm: String = "",
    val usuario: UsuarioRostoDto = UsuarioRostoDto(),
    val inatividadeMinutos: Int? = null,
    val tipoDispositivo: String = "",
)

/** `desbloquearResponseSchema`: com `mesmoUsuario = false` vem uma sessão nova (campos de [SessaoRostoResponse]). */
@Serializable
data class DesbloquearResponse(
    /** Sem o campo (contrato divergente) NÃO se presume o mesmo usuário: vale [mesmoUsuarioEfetivo]. */
    val mesmoUsuario: Boolean? = null,
    val expiraEm: String = "",
    val token: String = "",
    val usuario: UsuarioRostoDto = UsuarioRostoDto(),
    val inatividadeMinutos: Int? = null,
    val tipoDispositivo: String = "",
) {
    /** `mesmoUsuario` do servidor; se faltar, é outro usuário quando veio token novo. */
    val mesmoUsuarioEfetivo: Boolean get() = mesmoUsuario ?: token.isBlank()

    fun comoSessao() = SessaoRostoResponse(token, expiraEm, usuario, inatividadeMinutos, tipoDispositivo)
}

@Serializable
data class UsuariosParaLiberarResponse(val itens: List<UsuarioRostoDto> = emptyList())

/** `liberarRequestSchema`: `motivo` 3 a 300 caracteres. */
@Serializable
data class LiberarBody(val livenessSessionId: String, val usuarioId: String, val motivo: String)

@Serializable
data class LiberarResponse(
    val token: String = "",
    val expiraEm: String = "",
    val usuario: UsuarioRostoDto = UsuarioRostoDto(),
    val inatividadeMinutos: Int? = null,
    val tipoDispositivo: String = "",
    val liberadaPor: UsuarioRostoDto = UsuarioRostoDto(),
) {
    fun comoSessao() = SessaoRostoResponse(token, expiraEm, usuario, inatividadeMinutos, tipoDispositivo)
}

/** Códigos (`code` do corpo) do login por rosto (`AUTH_ROSTO_ERROS` do Nexus). */
object RostoCodigos {
    const val DESLIGADO = "auth_rosto_desligado"
    const val DISPOSITIVO_NAO_AUTORIZADO = "dispositivo_nao_autorizado"
    const val SESSAO_INVALIDA = "sessao_rosto_invalida"
    const val SESSAO_BLOQUEADA = "sessao_rosto_bloqueada"
    const val FORA_DO_ESCOPO = "sessao_rosto_fora_do_escopo"
    const val LIVENESS_INVALIDA = "liveness_invalida"
    const val LIVENESS_EM_ANDAMENTO = "liveness_em_andamento"
    const val PROVA_REPROVADA = "prova_de_vida_reprovada"
    const val LIVENESS_INDISPONIVEL = "liveness_indisponivel"
    const val PAREAMENTO_INVALIDO = "pareamento_invalido"
    const val PAREAMENTO_MUITAS_TENTATIVAS = "pareamento_muitas_tentativas"
    const val LIBERACAO_NAO_PERMITIDA = "liberacao_nao_permitida"
    const val LIVENESS_MUITAS_TENTATIVAS = "liveness_muitas_tentativas"
    const val USUARIOS_MUITAS_TENTATIVAS = "usuarios_muitas_tentativas"
    const val FACIAL_MUITAS_TENTATIVAS = "facial_muitas_tentativas"
    const val ROSTO_NAO_RECONHECIDO = "rosto_nao_reconhecido"
    const val OPERADOR_INATIVO = "operador_inativo"

    /** `motivo` do 401 `dispositivo_nao_autorizado` que apaga o registro local. */
    val MOTIVOS_DESVINCULADO = setOf("revogado", "desconhecido")
    const val MOTIVO_RELOGIO = "relogio"
}
