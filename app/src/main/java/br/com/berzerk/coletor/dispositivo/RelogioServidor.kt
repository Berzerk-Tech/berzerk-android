package br.com.berzerk.coletor.dispositivo

import java.util.Date

/**
 * Relógio do Nexus: o coletor costuma estar com a hora errada e a assinatura só vale numa janela de ±120 s.
 * Guarda o deslocamento `servidor − aparelho`, atualizado pelo header `Date` de qualquer resposta da API.
 * [guardar] persiste (só quando o valor muda mais de 1 s, pra não gravar em toda resposta).
 */
class RelogioServidor(
    deslocamentoInicialMs: Long = 0L,
    private val agoraLocal: () -> Long = System::currentTimeMillis,
    private val guardar: (Long) -> Unit = {},
) {
    @Volatile var deslocamentoMs: Long = deslocamentoInicialMs
        private set

    /** Hora do servidor, em epoch ms. */
    fun agoraMs(): Long = agoraLocal() + deslocamentoMs

    /** `Date` da resposta (já parseado pelo OkHttp). Ausente = não mexe. */
    fun atualizarPor(data: Date?) {
        if (data == null) return
        val novo = data.time - agoraLocal()
        if (kotlin.math.abs(novo - deslocamentoMs) > 1_000L) {
            deslocamentoMs = novo
            guardar(novo)
        } else {
            deslocamentoMs = novo
        }
    }
}
