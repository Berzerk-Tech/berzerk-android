package br.com.berzerk.coletor.data

import br.com.berzerk.coletor.api.GaiolaConferirResposta
import br.com.berzerk.coletor.api.GaiolaPedidoDto

/**
 * Gaiola ao vivo: cada EPC é perguntado ao Nexus UMA vez, em lotes pequenos, e as respostas são somadas aqui. (Mandar
 * tudo de novo a cada volta ficava mais lento a cada etiqueta lida.) Só memória, usado na main thread.
 */
class GaiolaAcumulador {
    private val lidos = LinkedHashSet<String>()
    private val fila = LinkedHashSet<String>()
    private val achados = LinkedHashMap<String, GaiolaPedidoDto>()
    private var emVoo = 0

    /** Pedidos que apareceram na última resposta que trouxe algum. */
    var ultimos: Set<String> = emptySet(); private set
    var semPedido = 0; private set

    val unicos get() = lidos.size
    /** Etiquetas lidas que o Nexus ainda não respondeu. */
    val conferindo get() = fila.size + emVoo
    val epcs: List<String> get() = lidos.toList()
    /** O achado por último primeiro; um pedido não pula de lugar quando lê mais peças dele. */
    val pedidos: List<GaiolaPedidoDto> get() = achados.values.reversed()

    /** `true` = etiqueta nova. */
    fun leu(epc: String): Boolean {
        val e = epc.trim().uppercase()
        if (!lidos.add(e)) return false
        fila += e
        return true
    }

    fun pegarLote(max: Int): List<String> {
        val lote = fila.take(max)
        fila.removeAll(lote.toSet())
        emVoo += lote.size
        return lote
    }

    /** Os lotes não se repetem, então as peças lidas de um pedido é a soma do que cada lote achou dele. */
    fun respondeu(lote: List<String>, r: GaiolaConferirResposta) {
        emVoo -= lote.size
        semPedido += r.epcsSemPedido
        val novos = r.pedidos.map { it.id }.filter { it !in achados }.toSet()
        for (p in r.pedidos) {
            val antes = achados[p.id]?.tagsLidas ?: 0
            achados[p.id] = p.copy(tagsLidas = (antes + p.tagsLidas).coerceAtMost(p.tagsTotal))
        }
        if (novos.isNotEmpty()) ultimos = novos
    }

    /** Sem resposta: o lote volta pra fila e vai de novo. */
    fun falhou(lote: List<String>) {
        emVoo -= lote.size
        fila += lote
    }
}
