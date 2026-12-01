package br.com.berzerk.coletor.core

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import br.com.berzerk.coletor.auth.ArmazemSessaoRosto
import br.com.berzerk.coletor.auth.DadosSessaoRosto
import br.com.berzerk.coletor.auth.SessaoRostoSalva
import br.com.berzerk.coletor.auth.UsuarioRosto
import br.com.berzerk.coletor.dispositivo.ArmazemDispositivo
import br.com.berzerk.coletor.dispositivo.DispositivoInfo
import br.com.berzerk.coletor.rfid.AjustesUrovo
import br.com.berzerk.coletor.rfid.AjustesZebra
import br.com.berzerk.coletor.rfid.TipoLeitor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Preferências do aparelho, cifradas (AES-256, chave no Keystore do Android):
 * sessão do Cognito, id do coletor e ajustes do leitor. Nada disso sai do
 * aparelho nem aparece em log.
 */
class Prefs(context: Context) {
    private val prefs: SharedPreferences = run {
        val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context,
            "berzerk_coletor_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    var authStateJson: String?
        get() = prefs.getString(K_AUTH_STATE, null)
        set(v) = prefs.edit().putString(K_AUTH_STATE, v).apply()

    /** Id (uuid) deste aparelho como coletor no Nexus, devolvido em toda resposta de leitura. Não é segredo. */
    var coletorId: String?
        get() = prefs.getString(K_COLETOR_ID, null)?.takeIf { it.isNotBlank() }
        set(v) = prefs.edit().putString(K_COLETOR_ID, v).apply()

    /** Última lista de pastas (sessões de contagem) vinda do Nexus: o seletor do SALVAR sem rede. Não é segredo. */
    var pastasJson: String?
        get() = prefs.getString(K_PASTAS, null)
        set(v) = prefs.edit().putString(K_PASTAS, v).apply()

    /** Pastas que o Nexus recusou por fechadas (409): as linhas delas podem ser reatribuídas no SALVAR. */
    var pastasFechadas: Set<String>
        get() = prefs.getStringSet(K_PASTAS_FECHADAS, emptySet())?.toSet().orEmpty()
        set(v) = prefs.edit().putStringSet(K_PASTAS_FECHADAS, v).apply()

    /** Conjuntos de modelos lidos juntos na Revisão (JSON referência → chaves), pra retomar leitura pendente. Não é segredo. */
    var revisaoConjuntos: String?
        get() = prefs.getString(K_REV_CONJUNTOS, null)
        set(v) = prefs.edit().apply { if (v == null) remove(K_REV_CONJUNTOS) else putString(K_REV_CONJUNTOS, v) }.apply()

    var revisaoUltimaReferencia: String?
        get() = prefs.getString(K_REV_ULTIMA, null)?.takeIf { it.isNotBlank() }
        set(v) = prefs.edit().apply { if (v == null) remove(K_REV_ULTIMA) else putString(K_REV_ULTIMA, v) }.apply()

    /** Hardware de leitura escolhido pelo operador (`TipoLeitor.chave`); nulo = padrão do aparelho. */
    var leitorTipo: String?
        get() = prefs.getString(K_LEITOR_TIPO, null)?.takeIf { it.isNotBlank() }
        set(v) = prefs.edit().apply { if (v == null) remove(K_LEITOR_TIPO) else putString(K_LEITOR_TIPO, v) }.apply()

    /** Endereço Bluetooth do RFD40 escolhido (nulo = primeiro pareado). Não é segredo. */
    var leitorZebraEndereco: String?
        get() = prefs.getString(K_LEITOR_ZEBRA, null)?.takeIf { it.isNotBlank() }
        set(v) = prefs.edit().apply { if (v == null) remove(K_LEITOR_ZEBRA) else putString(K_LEITOR_ZEBRA, v) }.apply()

    /** Impressora Niimbot pareada (mac BLE e nome de exibição). Não são segredo. */
    var impressoraMac: String?
        get() = prefs.getString(K_IMP_MAC, null)?.takeIf { it.isNotBlank() }
        set(v) = prefs.edit().apply { if (v == null) remove(K_IMP_MAC) else putString(K_IMP_MAC, v) }.apply()

    var impressoraNome: String?
        get() = prefs.getString(K_IMP_NOME, null)?.takeIf { it.isNotBlank() }
        set(v) = prefs.edit().apply { if (v == null) remove(K_IMP_NOME) else putString(K_IMP_NOME, v) }.apply()

    /** Largura e altura do rolo de etiqueta, em mm (padrão 80×100). */
    var etiquetaLarguraMm: Int
        get() = prefs.getInt(K_ETQ_LARGURA, 80)
        set(v) = prefs.edit().putInt(K_ETQ_LARGURA, v).apply()

    var etiquetaAlturaMm: Int
        get() = prefs.getInt(K_ETQ_ALTURA, 100)
        set(v) = prefs.edit().putInt(K_ETQ_ALTURA, v).apply()

    /** Tipo de papel (`LabelType` da Niimbot; 1 = com gap, o padrão da B31). */
    var impressoraPapel: Int
        get() = prefs.getInt(K_IMP_PAPEL, 1)
        set(v) = prefs.edit().putInt(K_IMP_PAPEL, v).apply()

    /** Densidade 1..5. */
    var impressoraDensidade: Int
        get() = prefs.getInt(K_IMP_DENSIDADE, 3)
        set(v) = prefs.edit().putInt(K_IMP_DENSIDADE, v).apply()

    /** Nome de um `ModoImpressao`. */
    var impressoraModo: String
        get() = prefs.getString(K_IMP_MODO, "AUTO") ?: "AUTO"
        set(v) = prefs.edit().putString(K_IMP_MODO, v).apply()

    /** Cópias por tamanho selecionado (1..20). */
    var impressaoQtdPorToque: Int
        get() = prefs.getInt(K_IMP_QTD, 1)
        set(v) = prefs.edit().putInt(K_IMP_QTD, v).apply()

    /** Nome e EAN em cima do tamanho (true) ou embaixo (false, padrão). */
    var etiquetaTextoEmCima: Boolean
        get() = prefs.getBoolean(K_ETQ_TEXTO_EM_CIMA, false)
        set(v) = prefs.edit().putBoolean(K_ETQ_TEXTO_EM_CIMA, v).apply()

    /** Envio rápido: várias linhas da etiqueta por escrita BLE (até o MTU). Desligue se a B31 sair com linhas faltando. */
    var impressoraAgruparLinhas: Boolean
        get() = prefs.getBoolean(K_IMP_AGRUPAR, true)
        set(v) = prefs.edit().putBoolean(K_IMP_AGRUPAR, v).apply()

    private val _potencia = MutableStateFlow(prefs.getInt(K_POTENCIA, POTENCIA_PADRAO))
    val potencia: StateFlow<Int> = _potencia
    fun setPotencia(dbm: Int) {
        prefs.edit().putInt(K_POTENCIA, dbm).apply()
        _potencia.value = dbm
    }

    /** Potência do RFD40, separada da do Urovo: o sled vai no máximo dele por padrão (30 dBm). */
    private val _potenciaZebra = MutableStateFlow(prefs.getInt(K_POTENCIA_ZEBRA, POTENCIA_ZEBRA_PADRAO))
    val potenciaZebra: StateFlow<Int> = _potenciaZebra
    fun setPotenciaZebra(dbm: Int) {
        prefs.edit().putInt(K_POTENCIA_ZEBRA, dbm).apply()
        _potenciaZebra.value = dbm
    }

    /** Potência salva pro leitor em uso (cada hardware tem a sua). */
    fun potencia(tipo: TipoLeitor): StateFlow<Int> = if (tipo == TipoLeitor.ZEBRA) potenciaZebra else potencia
    fun setPotencia(tipo: TipoLeitor, dbm: Int) = if (tipo == TipoLeitor.ZEBRA) setPotenciaZebra(dbm) else setPotencia(dbm)

    private val _ajustesZebra = MutableStateFlow(
        AjustesZebra(
            sessao = prefs.getInt(K_ZEBRA_SESSAO, 1),
            populacao = prefs.getInt(K_ZEBRA_POPULACAO, 100),
            dpo = prefs.getBoolean(K_ZEBRA_DPO, true),
            perfilLink = prefs.getInt(K_ZEBRA_PERFIL, -1).takeIf { it >= 0 },
        ),
    )
    /** Ajustes finos do RFD40 (sessão, população, DPO, perfil de link). */
    val ajustesZebra: StateFlow<AjustesZebra> = _ajustesZebra
    fun setAjustesZebra(a: AjustesZebra) {
        prefs.edit()
            .putInt(K_ZEBRA_SESSAO, a.sessao).putInt(K_ZEBRA_POPULACAO, a.populacao)
            .putBoolean(K_ZEBRA_DPO, a.dpo).putInt(K_ZEBRA_PERFIL, a.perfilLink ?: -1)
            .apply()
        _ajustesZebra.value = a
    }

    private val _ajustesUrovo = MutableStateFlow(
        AjustesUrovo(
            cena = prefs.getInt(K_UROVO_CENA, -1).takeIf { it >= 0 },
            sessao = prefs.getInt(K_UROVO_SESSAO, 1),
            populacao = prefs.getInt(K_UROVO_POPULACAO, 100),
            alvo = prefs.getInt(K_UROVO_ALVO, 0),
        ),
    )
    /** Ajustes finos do DT50 (modo de cena; no personalizado, sessão/população/alvo). */
    val ajustesUrovo: StateFlow<AjustesUrovo> = _ajustesUrovo
    fun setAjustesUrovo(a: AjustesUrovo) {
        prefs.edit()
            .putInt(K_UROVO_CENA, a.cena ?: -1).putInt(K_UROVO_SESSAO, a.sessao)
            .putInt(K_UROVO_POPULACAO, a.populacao).putInt(K_UROVO_ALVO, a.alvo)
            .apply()
        _ajustesUrovo.value = a
    }

    private val _beep = MutableStateFlow(prefs.getBoolean(K_BEEP, true))
    val beep: StateFlow<Boolean> = _beep
    fun setBeep(v: Boolean) {
        prefs.edit().putBoolean(K_BEEP, v).apply()
        _beep.value = v
    }

    /** Sessão de operador gravada (tudo opcional: sem token = sem sessão). */
    data class OperadorSalvo(
        val token: String,
        val expiraEm: Long,
        val id: String,
        val nome: String,
        val username: String,
        val ultimaAtividade: Long,
    )

    fun operadorSalvo(): OperadorSalvo? {
        val token = prefs.getString(K_OP_TOKEN, null)?.takeIf { it.isNotBlank() } ?: return null
        return OperadorSalvo(
            token = token,
            expiraEm = prefs.getLong(K_OP_EXPIRA, 0L),
            id = prefs.getString(K_OP_ID, "") ?: "",
            nome = prefs.getString(K_OP_NOME, "") ?: "",
            username = prefs.getString(K_OP_USERNAME, "") ?: "",
            ultimaAtividade = prefs.getLong(K_OP_ATIVIDADE, 0L),
        )
    }

    fun salvarOperador(o: OperadorSalvo) {
        prefs.edit()
            .putString(K_OP_TOKEN, o.token)
            .putLong(K_OP_EXPIRA, o.expiraEm)
            .putString(K_OP_ID, o.id)
            .putString(K_OP_NOME, o.nome)
            .putString(K_OP_USERNAME, o.username)
            .putLong(K_OP_ATIVIDADE, o.ultimaAtividade)
            .apply()
    }

    fun limparOperador() {
        prefs.edit().remove(K_OP_TOKEN).remove(K_OP_EXPIRA).remove(K_OP_ID).remove(K_OP_NOME).remove(K_OP_USERNAME).remove(K_OP_ATIVIDADE).apply()
    }

    fun atualizarAtividadeOperador(epochMs: Long) {
        prefs.edit().putLong(K_OP_ATIVIDADE, epochMs).apply()
    }

    /** Aparelho pareado no Nexus (login por rosto). Id, tipo e nome não são segredo; a chave privada fica no Keystore. */
    val armazemDispositivo = object : ArmazemDispositivo {
        override fun ler(): DispositivoInfo? {
            val id = prefs.getString(K_DISP_ID, null)?.takeIf { it.isNotBlank() } ?: return null
            return DispositivoInfo(id, prefs.getString(K_DISP_TIPO, "") ?: "", prefs.getString(K_DISP_NOME, "") ?: "")
        }

        override fun salvar(info: DispositivoInfo) {
            prefs.edit().putString(K_DISP_ID, info.id).putString(K_DISP_TIPO, info.tipo).putString(K_DISP_NOME, info.nome).apply()
        }

        override fun limpar() {
            prefs.edit().remove(K_DISP_ID).remove(K_DISP_TIPO).remove(K_DISP_NOME).apply()
        }
    }

    /** Qual alias do Keystore guarda a chave do aparelho (há dois, alternados no registro). */
    val armazemAlias = object : br.com.berzerk.coletor.dispositivo.ArmazemAlias {
        override fun ler(): String? = prefs.getString(K_DISP_ALIAS, null)
        override fun gravar(alias: String?) {
            prefs.edit().apply { if (alias == null) remove(K_DISP_ALIAS) else putString(K_DISP_ALIAS, alias) }.apply()
        }
    }

    /** Deslocamento `hora do Nexus − hora do aparelho` (ms), pra assinar com o relógio certo mesmo com o aparelho desajustado. */
    var relogioDeslocamentoMs: Long
        get() = prefs.getLong(K_RELOGIO_DESLOC, 0L)
        set(v) = prefs.edit().putLong(K_RELOGIO_DESLOC, v).apply()

    /** Sessão por rosto (`bzr_…`): token e dados só aqui (cifrado), nunca em log. */
    val armazemSessaoRosto = object : ArmazemSessaoRosto {
        override fun ler(): SessaoRostoSalva? {
            val token = prefs.getString(K_SR_TOKEN, null)?.takeIf { it.isNotBlank() } ?: return null
            val inatividade = prefs.getInt(K_SR_INATIVIDADE, -1).takeIf { it >= 0 }
            return SessaoRostoSalva(
                token = token,
                dados = DadosSessaoRosto(
                    usuario = UsuarioRosto(prefs.getString(K_SR_USUARIO_ID, "") ?: "", prefs.getString(K_SR_USUARIO_NOME, "") ?: ""),
                    expiraEm = prefs.getLong(K_SR_EXPIRA, 0L),
                    inatividadeMinutos = inatividade,
                    tipoDispositivo = prefs.getString(K_SR_TIPO, "") ?: "",
                ),
                ultimaAtividade = prefs.getLong(K_SR_ATIVIDADE, 0L),
                bloqueada = prefs.getBoolean(K_SR_BLOQUEADA, false),
            )
        }

        override fun salvar(s: SessaoRostoSalva) {
            prefs.edit()
                .putString(K_SR_TOKEN, s.token)
                .putString(K_SR_USUARIO_ID, s.dados.usuario.id)
                .putString(K_SR_USUARIO_NOME, s.dados.usuario.nome)
                .putLong(K_SR_EXPIRA, s.dados.expiraEm)
                .putInt(K_SR_INATIVIDADE, s.dados.inatividadeMinutos ?: -1)
                .putString(K_SR_TIPO, s.dados.tipoDispositivo)
                .putLong(K_SR_ATIVIDADE, s.ultimaAtividade)
                .putBoolean(K_SR_BLOQUEADA, s.bloqueada)
                .apply()
        }

        override fun atualizarAtividade(epochMs: Long) {
            prefs.edit().putLong(K_SR_ATIVIDADE, epochMs).apply()
        }

        override fun limpar() {
            prefs.edit().remove(K_SR_TOKEN).remove(K_SR_USUARIO_ID).remove(K_SR_USUARIO_NOME).remove(K_SR_EXPIRA)
                .remove(K_SR_INATIVIDADE).remove(K_SR_TIPO).remove(K_SR_ATIVIDADE).remove(K_SR_BLOQUEADA).apply()
        }
    }

    companion object {
        private const val K_DISP_ID = "dispositivo_id"
        private const val K_DISP_ALIAS = "dispositivo_alias_keystore"
        private const val K_DISP_TIPO = "dispositivo_tipo"
        private const val K_DISP_NOME = "dispositivo_nome"
        private const val K_RELOGIO_DESLOC = "relogio_deslocamento_ms"
        private const val K_SR_TOKEN = "sessao_rosto_token"
        private const val K_SR_USUARIO_ID = "sessao_rosto_usuario_id"
        private const val K_SR_USUARIO_NOME = "sessao_rosto_usuario_nome"
        private const val K_SR_EXPIRA = "sessao_rosto_expira_em"
        private const val K_SR_INATIVIDADE = "sessao_rosto_inatividade_min"
        private const val K_SR_TIPO = "sessao_rosto_tipo_dispositivo"
        private const val K_SR_ATIVIDADE = "sessao_rosto_ultima_atividade"
        private const val K_SR_BLOQUEADA = "sessao_rosto_bloqueada"
        private const val K_OP_TOKEN = "operador_token"
        private const val K_OP_EXPIRA = "operador_expira_em"
        private const val K_OP_ID = "operador_id"
        private const val K_OP_NOME = "operador_nome"
        private const val K_OP_USERNAME = "operador_username"
        private const val K_OP_ATIVIDADE = "operador_ultima_atividade"
        private const val K_AUTH_STATE = "auth_state"
        private const val K_COLETOR_ID = "coletor_id"
        private const val K_PASTAS = "pastas_json"
        private const val K_PASTAS_FECHADAS = "pastas_fechadas"
        private const val K_REV_CONJUNTOS = "revisao_conjuntos"
        private const val K_REV_ULTIMA = "revisao_ultima_referencia"
        private const val K_LEITOR_TIPO = "leitor_tipo"
        private const val K_LEITOR_ZEBRA = "leitor_zebra_endereco"
        private const val K_IMP_MAC = "impressora_mac"
        private const val K_IMP_NOME = "impressora_nome"
        private const val K_ETQ_LARGURA = "etiqueta_largura_mm"
        private const val K_ETQ_ALTURA = "etiqueta_altura_mm"
        private const val K_IMP_PAPEL = "impressora_papel"
        private const val K_IMP_DENSIDADE = "impressora_densidade"
        private const val K_IMP_MODO = "impressora_modo"
        private const val K_ETQ_TEXTO_EM_CIMA = "etiqueta_texto_em_cima"
        private const val K_IMP_AGRUPAR = "impressora_agrupar_linhas"
        private const val K_IMP_QTD = "impressao_qtd_por_toque"
        private const val K_POTENCIA = "potencia_dbm"
        private const val K_POTENCIA_ZEBRA = "potencia_zebra_dbm"
        private const val K_ZEBRA_SESSAO = "zebra_sessao"
        private const val K_ZEBRA_POPULACAO = "zebra_populacao"
        private const val K_ZEBRA_DPO = "zebra_dpo"
        private const val K_ZEBRA_PERFIL = "zebra_perfil_link"
        private const val K_UROVO_CENA = "urovo_cena"
        private const val K_UROVO_SESSAO = "urovo_sessao"
        private const val K_UROVO_POPULACAO = "urovo_populacao"
        private const val K_UROVO_ALVO = "urovo_alvo"
        private const val K_BEEP = "beep"
        const val POTENCIA_PADRAO = 26
        const val POTENCIA_ZEBRA_PADRAO = 30
    }
}
