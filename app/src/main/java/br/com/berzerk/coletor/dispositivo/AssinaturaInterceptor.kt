package br.com.berzerk.coletor.dispositivo

import br.com.berzerk.coletor.api.JsonCfg
import br.com.berzerk.coletor.api.RostoCodigos
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer
import java.io.IOException

/**
 * Assina a request com a chave do dispositivo (headers `x-berzerk-dispositivo*`), SÓ quando o aparelho está
 * registrado E (a request leva Bearer `bzr_` OU é uma rota assinada sem sessão: liveness, identificar, usuarios,
 * liberar). Não assina o fluxo antigo nem `httpExterno`.
 *
 * A mensagem segue o servidor (`dispositivo-assinatura.ts` do Nexus): método, caminho como vai na linha de
 * request (`encodedPath` + `?encodedQuery`, prefixo `/api` incluso), `ts` pelo relógio do Nexus e sha256 hex do
 * corpo só se for JSON (bytes exatos enviados; sem corpo ou não-JSON = vazio).
 *
 * Fica DEPOIS do `errosInterceptor` na cadeia: o 401 `relogio` é tratado aqui (offset pelo `Date` da resposta e
 * UMA repetição) antes de o erro virar `ApiException`.
 */
class AssinaturaInterceptor(
    private val dispositivoId: () -> String?,
    private val assinador: Assinador,
    private val relogio: RelogioServidor,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        if (!deveAssinar(original)) return chain.proceed(original)
        // Request que precisa de assinatura sem aparelho registrado (desvinculado no meio do voo): falha como IOException.
        val id = dispositivoId() ?: throw IOException("Aparelho desvinculado: a request não pode ser assinada.")

        val resposta = chain.proceed(assinar(original, id))
        relogio.atualizarPor(resposta.headers.getDate("Date"))
        // Repetir exige reler o corpo; corpo one-shot (nunca o do Retrofit) não repete.
        if (resposta.code == 401 && ehRelogio(resposta) && original.body?.isOneShot() != true) {
            resposta.close()
            return chain.proceed(assinar(original, id))
        }
        return resposta
    }

    private fun ehRelogio(resposta: Response): Boolean = runCatching {
        val corpo = resposta.peekBody(64 * 1024).string()
        val o = JsonCfg.json.parseToJsonElement(corpo) as? JsonObject
        o?.get("code")?.jsonPrimitive?.content == RostoCodigos.DISPOSITIVO_NAO_AUTORIZADO &&
            o["motivo"]?.jsonPrimitive?.content == RostoCodigos.MOTIVO_RELOGIO
    }.getOrDefault(false)

    /**
     * Falha de assinatura (chave apagada no meio, Keystore indisponível...) vira IOException: o OkHttp só trata
     * IOException como falha de request; qualquer outra exceção relançada na thread do dispatcher derrubaria o app.
     */
    private fun assinar(request: Request, id: String): Request = try {
        assinarOuLancar(request, id)
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        throw IOException("Não foi possível assinar a request com a chave do aparelho (${e.javaClass.simpleName}).", e)
    }

    private fun assinarOuLancar(request: Request, id: String): Request {
        val ts = relogio.agoraMs()
        var req = request
        var bytes: ByteArray? = null
        val corpo = request.body
        if (corpo != null && MensagemAssinatura.ehJson(corpo.contentType()?.toString())) {
            // Assina os bytes EXATOS e manda esses mesmos bytes (o body original pode não ser relido igual).
            val buffer = Buffer()
            corpo.writeTo(buffer)
            bytes = buffer.readByteArray()
            req = request.newBuilder().method(request.method, bytes.toRequestBody(corpo.contentType())).build()
        }
        val mensagem = MensagemAssinatura.montar(
            metodo = request.method,
            caminho = caminhoDaLinhaDeRequest(request),
            ts = ts,
            corpoSha256Hex = MensagemAssinatura.hashDoCorpo(corpo?.contentType()?.toString(), bytes),
        )
        val assinatura = MensagemAssinatura.base64(assinador.assinar(mensagem.toByteArray(Charsets.UTF_8)))
        return req.newBuilder()
            .header(DispositivoHeaders.ID, id)
            .header(DispositivoHeaders.TS, ts.toString())
            .header(DispositivoHeaders.ASSINATURA, assinatura)
            .build()
    }

    companion object {
        private val ROTAS_ASSINADAS_SEM_SESSAO = listOf(
            "/auth/rosto/liveness",
            "/auth/rosto/identificar",
            "/auth/rosto/usuarios",
            "/auth/rosto/liberar",
        )

        /** Path + `?query` exatamente como o OkHttp escreve na linha de request. */
        fun caminhoDaLinhaDeRequest(request: Request): String =
            request.url.encodedPath + (request.url.encodedQuery?.let { "?$it" } ?: "")

        fun deveAssinar(request: Request): Boolean {
            val auth = request.header("Authorization")
            if (auth != null && auth.startsWith("Bearer ${PREFIXO_TOKEN_ROSTO}")) return true
            if (auth != null) return false
            val caminho = request.url.encodedPath.trimEnd('/')
            return ROTAS_ASSINADAS_SEM_SESSAO.any { caminho.endsWith(it) }
        }

        const val PREFIXO_TOKEN_ROSTO = "bzr_"
    }
}
