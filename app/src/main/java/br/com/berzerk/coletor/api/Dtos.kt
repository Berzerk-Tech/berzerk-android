package br.com.berzerk.coletor.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// Espelho dos contratos zod de `@berzerk/contracts` (packages/contracts/src/
// revisao-rfid.ts, separacao.ts, android.ts). Todo campo opcional tem default:
// a API pode ganhar campo antes do app (e vice-versa) sem quebrar o parse.

@Serializable
data class OperadorDto(val id: String = "", val nome: String = "", val username: String = "")

@Serializable
data class FacialIdentificarResponse(
    val token: String = "",
    val expiraEm: String = "",
    val operador: OperadorDto = OperadorDto(),
)

/** `code` dos erros de `POST android/operador/identificar` e do 403 de sessão. */
object FacialCodigos {
    const val ROSTO_NAO_DETECTADO = "rosto_nao_detectado"
    const val VARIOS_ROSTOS = "varios_rostos"
    const val ROSTO_NAO_RECONHECIDO = "rosto_nao_reconhecido"
    const val OPERADOR_INATIVO = "operador_inativo"
    const val SESSAO_INVALIDA = "operador_sessao_invalida"
}

@Serializable
data class MeDto(
    val actorId: String,
    val email: String? = null,
    val nome: String? = null,
    val permissions: List<String> = emptyList(),
    val postos: List<String> = emptyList(),
) {
    fun tem(permissao: String): Boolean = permissions.contains("*") || permissions.contains(permissao)
    val rotulo: String get() = nome?.takeIf { it.isNotBlank() } ?: email ?: actorId
}

@Serializable
data class LoteElegivelDto(
    val loteId: String,
    val codigo: String,
    val produto: String? = null,
    val cor: String? = null,
    val oficina: String? = null,
    val estampa: String? = null,
    val statusKey: String = "",
    val statusNome: String = "",
    val aguardandoRecebimento: Boolean = false,
    val esperadoTotal: Int = 0,
    // Opcionais: o Nexus novo manda; app velho × API velha segue parseando.
    val imagemUrl: String? = null,
    val esperadoPorTamanho: Map<String, Int> = emptyMap(),
    val galpaoCheckinEm: String? = null,
)

@Serializable
data class LotesElegiveisResponse(val lotes: List<LoteElegivelDto> = emptyList())

@Serializable
data class SupervisorDto(val id: String, val nome: String, val temPin: Boolean = false)

@Serializable
data class SupervisoresResponse(val supervisores: List<SupervisorDto> = emptyList())

@Serializable
data class ConferirResponse(val sessaoId: String)

/** Outro lote visto na sessão (`conferenciaLoteOutroLoteDtoSchema`) — objeto, não string. */
@Serializable
data class OutroLoteDto(val loteId: String = "", val codigo: String = "", val produto: String? = null, val cor: String? = null, val total: Int = 0)

/** Produto sem lote visto na sessão (`conferenciaLoteOutroProdutoDtoSchema`). */
@Serializable
data class OutroProdutoDto(val sku: String? = null, val ean13: String? = null, val nome: String? = null, val total: Int = 0)

@Serializable
data class TamanhoForaDto(val tamanho: String, val pct: Double = 0.0)

@Serializable
data class VarianteDto(val tamanho: String, val ean13: String, val sku: String? = null)

@Serializable
data class ConferenciaLoteItemDto(
    val loteId: String,
    val codigo: String,
    val produto: String? = null,
    val cor: String? = null,
    val status: String = "pendente",
    val statusKey: String? = null,
    val statusNome: String? = null,
    val confirmadoEm: String? = null,
    val confirmadoPor: String? = null,
    val esperadoPorTamanho: Map<String, Int> = emptyMap(),
    val etiquetadoPorTamanho: Map<String, Int> = emptyMap(),
    val lidoPorTamanho: Map<String, Int> = emptyMap(),
    val diferencaPorTamanho: Map<String, Int> = emptyMap(),
    val cortePorTamanho: Map<String, Int>? = null,
    val costuraPorTamanho: Map<String, Int>? = null,
    val esperadoTotal: Int = 0,
    val etiquetadoTotal: Int = 0,
    val lidoTotal: Int = 0,
    val lidoNaSessaoTotal: Int = 0,
    val lidoDentroDoEsperado: Int = 0,
    val corteTotal: Int = 0,
    val silkTotal: Int = 0,
    val defeitosSilk: Int = 0,
    val costuraTotal: Int? = null,
    val diverge: Boolean = false,
    val divergenciaPct: Double? = null,
    val toleranciaPct: Double? = null,
    val exigePin: Boolean? = null,
    val toleranciaTamanhoPct: Double? = null,
    val tamanhosForaDaTolerancia: List<TamanhoForaDto>? = null,
    val divergenciaCausa: String? = null,
    val divergenciaMotivo: String? = null,
    val divergenciaLiberadaPor: String? = null,
    val primeiraLeituraEm: String? = null,
    val ultimaLeituraEm: String? = null,
    val totalEpcsOutroLote: Int = 0,
    val outrosLotes: List<OutroLoteDto> = emptyList(),
    val totalEpcsDesconhecidos: Int = 0,
    val outrosProdutos: List<OutroProdutoDto> = emptyList(),
    val totalEpcsSemCadastro: Int = 0,
    val esperadoFonte: String? = null,
    val galpaoCheckinEm: String? = null,
    val imagemUrl: String? = null,
    val variantes: List<VarianteDto> = emptyList(),
) {
    val confirmado: Boolean get() = status == "confirmado"
}

@Serializable
data class ConferenciaTotaisDto(
    val esperado: Int = 0,
    val etiquetado: Int = 0,
    val lido: Int = 0,
    val lotesConfirmados: Int = 0,
    val lotesPendentes: Int = 0,
)

@Serializable
data class ConferenciaResumoDto(
    val sessao: JsonElement? = null,
    val lotes: List<ConferenciaLoteItemDto> = emptyList(),
    val totais: ConferenciaTotaisDto = ConferenciaTotaisDto(),
)

/** Causas fechadas de `justificativa.causa` (contrato `revisao-rfid.ts`). */
enum class CausaDivergencia(val chave: String, val rotulo: String) {
    ETIQUETA_DANIFICADA("etiqueta_danificada", "Etiqueta danificada"),
    PECA_FALTANDO("peca_faltando", "Peça faltando"),
    ERRO_SILK("erro_silk", "Erro de silk"),
    ERRO_COSTURA("erro_costura", "Erro de costura"),
    ERRO_LEITURA("erro_leitura", "Erro de leitura"),
    OUTRO("outro", "Outro"),
}

@Serializable
data class JustificativaDto(val causa: String, val motivo: String)

@Serializable
data class LiberacaoDto(val supervisorId: String, val pin: String, val motivo: String)

@Serializable
data class ConfirmarBody(
    val aceitarDivergencia: Boolean? = null,
    val divergenciaVista: Map<String, Int>? = null,
    val justificativa: JustificativaDto? = null,
    val liberacao: LiberacaoDto? = null,
)

@Serializable
data class ConfirmarResponse(
    val lote: ConferenciaLoteItemDto,
    val sessaoConcluida: Boolean = false,
    val sessaoFechada: Boolean = false,
)

/** Corpo dos 422 `conferencia_diverge` / `conferencia_exige_pin` / `conferencia_exige_justificativa`. */
@Serializable
data class DivergenciaErro(
    val error: String,
    val loteId: String? = null,
    val esperadoPorTamanho: Map<String, Int> = emptyMap(),
    val etiquetadoPorTamanho: Map<String, Int> = emptyMap(),
    val lidoPorTamanho: Map<String, Int> = emptyMap(),
    val diferencaPorTamanho: Map<String, Int> = emptyMap(),
    val esperadoTotal: Int = 0,
    val lidoTotal: Int = 0,
    val divergenciaPct: Double? = null,
    val toleranciaPct: Double? = null,
    val toleranciaTamanhoPct: Double? = null,
    val tamanhosForaDaTolerancia: List<TamanhoForaDto> = emptyList(),
    val desbloqueiaEm: String? = null,
    val message: String? = null,
)

@Serializable
data class ItagEpcDto(
    val epc: String,
    val ean13: String? = null,
    val nome: String? = null,
    val tamanho: String? = null,
    val cor: String? = null,
    val referencia: String? = null,
    val codigoItag: Int? = null,
    val dataGerado: String,
)

@Serializable
data class ItagEpcsResponse(val epcs: List<ItagEpcDto> = emptyList(), val proximoCursor: String? = null)

@Serializable
data class ItagImagemDto(val ean13: String, val sku: String? = null, val imagemUrl: String)

@Serializable
data class ItagImagensResponse(val imagens: List<ItagImagemDto> = emptyList())

@Serializable
data class ApkDto(val url: String, val nomeArquivo: String = "", val sha256: String? = null)

/** `GET /android/release` (contrato `android.ts`, nexus). */
@Serializable
data class AndroidReleaseDto(
    val versao: String,
    val versionCode: Int? = null,
    val publicadoEm: String? = null,
    val notas: String? = null,
    val apk: ApkDto? = null,
    val paginaReleases: String = "",
)

/** `426 Upgrade Required` — `appDesatualizadoErrorSchema`. */
@Serializable
data class AppDesatualizadoErro(
    val error: String = "app_desatualizado",
    val versaoMinima: String,
    val versaoAtual: String? = null,
    val mensagem: String = "",
)

/** `POST /revisao-rfid/leituras` (mesmo shape do upload legado): `coletor` = NOME do aparelho que o Nexus cadastrou/achou, `coletorId` o uuid. */
@Serializable
data class UploadResponse(
    val ok: Boolean = true,
    val aceito: Boolean? = null,
    val uploadId: String? = null,
    val coletor: String? = null,
    val coletorId: String? = null,
    val epcs: Int = 0,
    val novos: Int? = null,
    val duplicado: Boolean? = null,
    /** Só em `POST revisao-rfid/sessoes/{id}/leituras`: total de EPCs da sessão depois deste envio. */
    val totalSessao: Int? = null,
)

/** `GET /revisao-rfid/itag/snapshot`: 200 com `url` presignada (15 min) ou 202 `{ gerando: true }`. */
@Serializable
data class ItagSnapshotDto(
    val gerando: Boolean = false,
    val url: String? = null,
    val geradoEm: String? = null,
    val maxDataGerado: String? = null,
    val linhas: Long? = null,
    val bytes: Long? = null,
    val sha256: String? = null,
)

// --- Inventário (sessões `contagem`) --- contratos `revisao-rfid.ts` e `revisao-rfid-inventario.ts` ---

/** `rfidSessaoDtoSchema` (só o que o coletor usa). `status`: `aberta` | `fechada`. */
@Serializable
data class RfidSessaoDto(
    val id: String = "",
    val tipo: String = "",
    val nome: String = "",
    val status: String = "",
    val abertaEm: String = "",
    val fechadaEm: String? = null,
    val coletorIds: List<String> = emptyList(),
    val totalEpcs: Int = 0,
    /** Ainda não existe no Nexus; quando vier, vence `totalEpcs` na tela. */
    val totalPecas: Int? = null,
) {
    val aberta: Boolean get() = status == "aberta"
    val pecas: Int get() = totalPecas ?: totalEpcs
}

@Serializable
data class ListarSessoesResponse(val sessoes: List<RfidSessaoDto> = emptyList())

/** `abrirSessaoBodySchema`: sem defaults de propósito (o json do app não envia campo igual ao default). */
@Serializable
data class AbrirSessaoBody(val tipo: String, val nome: String, val coletorIds: List<String>)

@Serializable
data class InventarioTamanhoDto(
    val tamanho: String? = null,
    val sku: String? = null,
    val ean13: String? = null,
    val contado: Int = 0,
    val jaSaiu: Int = 0,
    val reservado: Int = 0,
    val reservadoNaoLiberado: Int = 0,
    val disponivel: Int = 0,
)

@Serializable
data class CategoriaLojaDto(val id: String = "", val nome: String = "")

@Serializable
data class InventarioProdutoDto(
    val chave: String = "",
    val produtoId: String? = null,
    val nome: String? = null,
    val cor: String? = null,
    val imagemUrl: String? = null,
    val categoriaLoja: CategoriaLojaDto? = null,
    val situacaoLoja: String? = null,
    val contado: Int = 0,
    val jaSaiu: Int = 0,
    val reservado: Int = 0,
    val reservadoNaoLiberado: Int = 0,
    val disponivel: Int = 0,
    val tamanhos: List<InventarioTamanhoDto> = emptyList(),
    /** Quem leu este produto na sessão (com sobreposição: a soma pode passar de `contado`). Nexus ≥ a versão que expõe `porColetor`; ausente no Nexus velho e no cache antigo. */
    val porColetor: List<InventarioPorColetorDto> = emptyList(),
)

@Serializable
data class InventarioPorColetorDto(
    val coletorId: String = "",
    val nome: String = "",
    /** EPCs distintos deste produto lidos por este coletor na sessão. */
    val contado: Int = 0,
)

@Serializable
data class InventarioTotaisDto(
    val contado: Int = 0,
    val jaSaiu: Int = 0,
    val reservado: Int = 0,
    val reservadoNaoLiberado: Int = 0,
    val disponivel: Int = 0,
    val modelos: Int = 0,
    val semCadastro: Int = 0,
    val reservadoSemVinculo: Int = 0,
    val jaSaiuSemLinha: Int? = null,
)

/** `GET revisao-rfid/sessoes/{id}/inventario` (`inventarioSessaoDtoSchema`). */
@Serializable
data class InventarioSessaoDto(
    val sessaoId: String = "",
    val referenciaEm: String = "",
    val calculadoEm: String = "",
    val totais: InventarioTotaisDto = InventarioTotaisDto(),
    val produtos: List<InventarioProdutoDto> = emptyList(),
)

/** `GET revisao-rfid/sessoes/{id}/cabecalho` (fatia leve do resumo): só a sessão interessa ao coletor. */
@Serializable
data class CabecalhoSessaoDto(val sessao: RfidSessaoDto = RfidSessaoDto())

// --- Estoque da loja × picking × RFID (revisao-rfid/estoque-loja/*) ---
// Campos do BODY sem default de propósito: o Json não codifica defaults (encodeDefaults = false).

@Serializable
data class LidaEanDto(val ean: String, val qtd: Int)

@Serializable
data class ConsultaEstoqueLojaBody(val lidas: List<LidaEanDto>, val margemPct: Int)

@Serializable
data class ProdutoLojaDto(
    val id: String = "",
    val nome: String = "",
    val imagemUrl: String? = null,
    /** Só no histórico (Nexus ≥ 0.10.4): EANs das variantes, pra achar o modelo local e reler. */
    val eans: List<String> = emptyList(),
)

@Serializable
data class VarianteLojaDto(
    val varianteId: String = "",
    /** Nulos quando a variante não tem tamanho/EAN cadastrado (a tela mostra "?"). */
    val tamanho: String? = null,
    val ean: String? = null,
    val cor: String? = null,
    /** null = variante sem vínculo na Shopify. */
    val estoqueLoja: Int? = null,
    val lidas: Int = 0,
    val picking: Int = 0,
    val novo: Int = 0,
)

@Serializable
data class TotaisLojaDto(val estoqueLoja: Int = 0, val lidas: Int = 0, val picking: Int = 0, val novo: Int = 0)

@Serializable
data class OutroProdutoLojaDto(val id: String = "", val nome: String = "", val eans: Int = 0)

@Serializable
data class EstoqueLojaDto(
    val produto: ProdutoLojaDto = ProdutoLojaDto(),
    val margemPct: Int = 5,
    val maisDeUmaCor: Boolean = false,
    val podeSubstituir: Boolean = false,
    val variantes: List<VarianteLojaDto> = emptyList(),
    val totais: TotaisLojaDto = TotaisLojaDto(),
    val eansNaoCasados: List<String> = emptyList(),
    val outrosProdutos: List<OutroProdutoLojaDto> = emptyList(),
    val consultadoEm: String = "",
    /**
     * Só no RECÁLCULO de uma substituição do histórico (sem leitura nova): `picking` é o picking geral de
     * agora e `lidas` é a leitura original já sem o que foi separado desde então (conta do Nexus).
     */
    val recalculo: RecalculoLojaDto? = null,
)

@Serializable
data class RecalculoLojaDto(val auditoriaId: String = "", val leituraEm: String = "", val pedidosNovos: Int = 0)

/** Lidas e picking por variante: vai na trilha pra dar pra recalcular depois sem reler. */
@Serializable
data class PorVarianteLojaDto(val varianteId: String, val lidas: Int, val picking: Int)

@Serializable
data class QuantidadeLojaDto(val varianteId: String, val quantidade: Int, val de: Int)

@Serializable
data class OrigemSubstituicaoDto(
    val lidas: Int,
    val picking: Int,
    val margemPct: Int,
    val dispositivo: String,
    // Com default nulo: só vão no JSON quando preenchidos (encodeDefaults = false, explicitNulls = false).
    val porVariante: List<PorVarianteLojaDto>? = null,
    val recalculoDe: String? = null,
)

@Serializable
data class SubstituirEstoqueLojaBody(val quantidades: List<QuantidadeLojaDto>, val origem: OrigemSubstituicaoDto)

@Serializable
data class VarianteSubstituidaDto(val varianteId: String = "", val quantidade: Int = 0)

@Serializable
data class SubstituirEstoqueLojaResponse(val variantes: List<VarianteSubstituidaDto> = emptyList())

// --- Histórico das substituições (revisao-rfid/estoque-loja/historico) ---

@Serializable
data class VarianteHistoricoDto(val tamanho: String? = null, val de: Int? = null, val para: Int? = null)

@Serializable
data class SubstituicaoHistoricoDto(
    val id: String = "",
    val em: String = "",
    val produto: ProdutoLojaDto = ProdutoLojaDto(),
    val ator: String? = null,
    val dispositivo: String? = null,
    val lidas: Int = 0,
    val picking: Int = 0,
    val margemPct: Int = 0,
    val variantes: List<VarianteHistoricoDto> = emptyList(),
    val totalDe: Int = 0,
    val totalPara: Int = 0,
    /** Nexus ≥ 0.10.6: dá pra recalcular com os pedidos de agora sem reler. */
    val recalculavel: Boolean = false,
    /** Esta substituição já foi um recálculo de outra. */
    val recalculada: Boolean = false,
)

@Serializable
data class HistoricoEstoqueLojaDto(val itens: List<SubstituicaoHistoricoDto> = emptyList())

// --- Gaiola por RFID (Nexus `revisao-rfid/gaiola/*`, docs/revisao-rfid.md "Gaiola por RFID") ---

@Serializable
data class GaiolaConferirBody(val epcs: List<String>)

@Serializable
data class GaiolaPedidoDto(
    val id: String = "",
    val numero: String? = null,
    val tinyAccount: String = "",
    val clienteNome: String? = null,
    /** `awaiting_pickup`/`shipped` = normal; outro status o app destaca. */
    val status: String = "",
    val trackingNumber: String? = null,
    val tagsTotal: Int = 0,
    val tagsLidas: Int = 0,
)

@Serializable
data class GaiolaConferirResposta(
    val totalEpcs: Int = 0,
    val epcsSemPedido: Int = 0,
    val pedidos: List<GaiolaPedidoDto> = emptyList(),
)

@Serializable
data class GaiolaItemDto(val nome: String? = null, val tamanho: String? = null, val ean: String? = null, val quantidade: Int = 0)

@Serializable
data class GaiolaPedidoDetalheDto(
    val id: String = "",
    val numero: String? = null,
    val tinyAccount: String = "",
    val clienteNome: String? = null,
    val status: String = "",
    val trackingNumber: String? = null,
    val tagsTotal: Int = 0,
    val tagsLidas: Int = 0,
    val separatedAt: String? = null,
    val shippedAt: String? = null,
    val itens: List<GaiolaItemDto> = emptyList(),
)

@Serializable
data class GaiolaSalvarBody(val epcs: List<String>, val nome: String, val observacao: String? = null)

@Serializable
data class GaiolaFechamentoPedidoDto(
    val orderId: String? = null,
    val numero: String? = null,
    val tinyAccount: String = "",
    val clienteNome: String? = null,
    val trackingNumber: String? = null,
)

@Serializable
data class GaiolaFechamentoDto(
    val id: String = "",
    val manifestNumber: Int = 0,
    val nome: String = "",
    val orderCount: Int = 0,
    val closedAt: String = "",
    val closedByName: String? = null,
    val observacao: String? = null,
    val pedidos: List<GaiolaFechamentoPedidoDto> = emptyList(),
)

@Serializable
data class GaiolaFechamentosResposta(val fechamentos: List<GaiolaFechamentoDto> = emptyList())
