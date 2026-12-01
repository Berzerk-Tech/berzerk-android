package br.com.berzerk.coletor.api

import kotlinx.serialization.json.jsonPrimitive

/** Motivo do 403 `liberacao_nao_permitida` (`LiberacaoMotivo` do Nexus). */
fun mensagemLiberacao(motivo: String?): String = when (motivo) {
    "sem_permissao" -> "Este rosto não tem permissão para liberar outras pessoas."
    "a_si_mesmo" -> "O supervisor não pode liberar a si mesmo."
    "alvo_invalido" -> "Essa pessoa não pode ser liberada (inativa ou sem cadastro)."
    "rosto_nao_reconhecido" -> "O rosto do supervisor não foi reconhecido."
    "ator_invalido" -> "Quem está liberando não pode fazer isso."
    "escalada" -> "Essa pessoa tem permissões que o supervisor não tem."
    else -> "Liberação não permitida."
}

/** Texto do `motivo` do 401 `dispositivo_nao_autorizado`. */
fun mensagemDispositivo(motivo: String?): String = when (motivo) {
    "revogado", "desconhecido" -> "Este aparelho foi desvinculado. Peça um novo código ao administrador."
    "relogio" -> "A hora do aparelho está muito diferente da do Nexus. Acerte o relógio."
    "outro_dispositivo" -> "Sessão aberta em outro aparelho. Identifique-se de novo."
    else -> "Este aparelho não foi autorizado pelo Nexus."
}

/** Mensagem pra tela de rosto/registro/liberação, a partir de erro de API ou de rede. Cai em [mensagemCurta]. */
fun Throwable.mensagemRosto(): String {
    if (this is ApiException) {
        val motivo = runCatching { corpoJson?.get("motivo")?.jsonPrimitive?.content }.getOrNull()
        when (codigo) {
            RostoCodigos.DESLIGADO -> return "Login por rosto ainda não está ligado."
            RostoCodigos.PROVA_REPROVADA -> return "A prova de vida não passou. Tente de novo olhando de frente, com boa luz."
            RostoCodigos.ROSTO_NAO_RECONHECIDO -> return "Rosto não reconhecido. Tente de novo ou peça a liberação de um supervisor."
            RostoCodigos.OPERADOR_INATIVO -> return "Este cadastro está inativo. Fale com o administrador."
            RostoCodigos.LIVENESS_INVALIDA -> return "A verificação expirou ou já foi usada. Tente de novo."
            RostoCodigos.LIVENESS_EM_ANDAMENTO -> return "O Nexus ainda está processando a verificação. Tente de novo."
            RostoCodigos.LIVENESS_INDISPONIVEL -> return "A prova de vida está indisponível no momento. Tente de novo em instantes."
            RostoCodigos.LIVENESS_MUITAS_TENTATIVAS, RostoCodigos.FACIAL_MUITAS_TENTATIVAS, RostoCodigos.USUARIOS_MUITAS_TENTATIVAS ->
                return "Muitas tentativas. Aguarde alguns minutos."
            RostoCodigos.PAREAMENTO_INVALIDO -> return "Código inválido, vencido ou já usado. Peça um novo ao administrador."
            RostoCodigos.PAREAMENTO_MUITAS_TENTATIVAS -> return "Muitas tentativas de registro. Aguarde alguns minutos."
            RostoCodigos.LIBERACAO_NAO_PERMITIDA -> return mensagemLiberacao(motivo)
            RostoCodigos.SESSAO_INVALIDA -> return "Sessão expirada. Identifique-se de novo."
            RostoCodigos.SESSAO_BLOQUEADA -> return "Sessão bloqueada por ausência."
            RostoCodigos.FORA_DO_ESCOPO -> return "Esta função não está liberada neste aparelho."
            RostoCodigos.DISPOSITIVO_NAO_AUTORIZADO -> return mensagemDispositivo(motivo)
        }
        if (status == 429) return "Muitas tentativas. Aguarde alguns minutos."
        if (status == 503) return "Nexus indisponível. Tente de novo em instantes."
    }
    return mensagemCurta()
}
