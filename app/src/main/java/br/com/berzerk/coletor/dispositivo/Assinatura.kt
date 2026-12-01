package br.com.berzerk.coletor.dispositivo

import java.security.MessageDigest
import java.util.Base64

/** Headers da assinatura do dispositivo (`DISPOSITIVO_*_HEADER` de `@berzerk/contracts`, `auth-rosto.ts`). */
object DispositivoHeaders {
    const val ID = "x-berzerk-dispositivo"
    const val TS = "x-berzerk-dispositivo-ts"
    const val ASSINATURA = "x-berzerk-dispositivo-assinatura"
    val todos = listOf(ID, TS, ASSINATURA)
}

/**
 * Mensagem que o dispositivo assina (`mensagemParaAssinatura` do Nexus):
 * `"<METODO>\n<caminho com /api e ?query, como vai na linha de request>\n<ts>\n<sha256 hex do corpo JSON cru>"`.
 * Sem corpo (ou corpo que não é JSON) o último campo é a string vazia, NÃO o sha256 de "".
 */
object MensagemAssinatura {
    fun montar(metodo: String, caminho: String, ts: Long, corpoSha256Hex: String): String =
        "${metodo.uppercase()}\n$caminho\n$ts\n$corpoSha256Hex"

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** Hash do corpo pra mensagem: vazio (sem bytes) ou não-JSON = `""`. */
    fun hashDoCorpo(contentType: String?, bytes: ByteArray?): String =
        if (bytes == null || bytes.isEmpty() || !ehJson(contentType)) "" else sha256Hex(bytes)

    /** `application/json` com ou sem parâmetros (`; charset=utf-8`). */
    fun ehJson(contentType: String?): Boolean =
        contentType?.substringBefore(';')?.trim()?.equals("application/json", ignoreCase = true) == true

    /** Assinatura DER → base64 sem quebras. */
    fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
}

/** Código de pareamento: 8 caracteres, alfabeto sem 0/O/1/I. Aceita colar com espaços, hífen e minúsculas. */
object CodigoPareamento {
    const val TAMANHO = 8
    private val ALFABETO = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toSet()

    /** Só as letras/números válidos, em maiúsculas, até [TAMANHO] (digitação ao vivo). */
    fun normalizar(bruto: String): String =
        bruto.uppercase().filter { it in ALFABETO }.take(TAMANHO)

    fun completo(normalizado: String): Boolean = normalizado.length == TAMANHO
}
