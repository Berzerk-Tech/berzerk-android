package br.com.berzerk.coletor.dispositivo

import java.io.File
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Locale
import java.util.TimeZone
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AssinaturaInterceptorTest {
    private lateinit var servidor: MockWebServer
    private lateinit var par: KeyPair
    private val agora = System.currentTimeMillis()
    private val relogio = RelogioServidor(agoraLocal = { agora })
    private var dispositivo: String? = "disp-123"

    private val assinador = object : Assinador {
        override fun assinar(mensagem: ByteArray): ByteArray =
            Signature.getInstance("SHA256withECDSA").run { initSign(par.private); update(mensagem); sign() }
    }

    @Before
    fun preparar() {
        par = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        servidor = MockWebServer().also { it.start() }
    }

    @After
    fun encerrar() = servidor.shutdown()

    private fun cliente() = OkHttpClient.Builder().addInterceptor(AssinaturaInterceptor({ dispositivo }, assinador, relogio)).build()

    private fun url(caminho: String) = servidor.url("/api/$caminho")

    private fun httpDate(ms: Long): String =
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US).apply { timeZone = TimeZone.getTimeZone("GMT") }.format(java.util.Date(ms))

    /** Refaz a verificação como o servidor: método + `originalUrl` (a linha de request) + ts + sha256 do corpo JSON cru. */
    private fun confere(r: RecordedRequest): Boolean {
        val ts = r.getHeader(DispositivoHeaders.TS)!!
        val ehJson = r.getHeader("Content-Type")?.startsWith("application/json") == true
        val corpo = r.body.readByteArray()
        val hash = if (ehJson && corpo.isNotEmpty()) MensagemAssinatura.sha256Hex(corpo) else ""
        val mensagem = "${r.method}\n${r.path}\n$ts\n$hash"
        val chave = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(par.public.encoded))
        return Signature.getInstance("SHA256withECDSA").run {
            initVerify(chave); update(mensagem.toByteArray()); verify(Base64.getDecoder().decode(r.getHeader(DispositivoHeaders.ASSINATURA)!!))
        }
    }

    @Test
    fun `bearer bzr assina com path e query como vao no fio`() {
        servidor.enqueue(MockResponse().setBody("{}"))
        cliente().newCall(Request.Builder().url(url("auth/rosto/usuarios?busca=ana%20l")).header("Authorization", "Bearer bzr_abc").build()).execute().close()
        val r = servidor.takeRequest()
        assertEquals("disp-123", r.getHeader(DispositivoHeaders.ID))
        assertEquals("/api/auth/rosto/usuarios?busca=ana%20l", r.path)
        assertEquals(agora.toString(), r.getHeader(DispositivoHeaders.TS))
        assertTrue(confere(r))
    }

    @Test
    fun `corpo json entra no hash e vai igual pro servidor`() {
        servidor.enqueue(MockResponse().setBody("{}"))
        val json = """{"livenessSessionId":"ab12cd34ef"}"""
        val req = Request.Builder().url(url("auth/rosto/desbloquear")).header("Authorization", "Bearer bzr_abc")
            .post(json.toRequestBody("application/json".toMediaType())).build()
        cliente().newCall(req).execute().close()
        val r = servidor.takeRequest()
        assertEquals(json, r.body.clone().readUtf8())
        assertTrue(confere(r))
    }

    @Test
    fun `corpo nao json assina com hash vazio`() {
        servidor.enqueue(MockResponse().setBody("{}"))
        val req = Request.Builder().url(url("revisao-rfid/leituras")).header("Authorization", "Bearer bzr_abc")
            .post("EPC1\nEPC2".toRequestBody("text/plain; charset=utf-8".toMediaType())).build()
        cliente().newCall(req).execute().close()
        val r = servidor.takeRequest()
        assertTrue(confere(r))
    }

    @Test
    fun `rota assinada sem sessao assina mesmo sem bearer`() {
        servidor.enqueue(MockResponse().setBody("{}"))
        val req = Request.Builder().url(url("auth/rosto/liveness")).post("""{"finalidade":"identificar"}""".toRequestBody("application/json".toMediaType())).build()
        cliente().newCall(req).execute().close()
        val r = servidor.takeRequest()
        assertNotNull(r.getHeader(DispositivoHeaders.ASSINATURA))
        assertTrue(confere(r))
    }

    @Test
    fun `fluxo antigo e aparelho nao registrado nao assinam`() {
        servidor.enqueue(MockResponse().setBody("{}"))
        servidor.enqueue(MockResponse().setBody("{}"))
        servidor.enqueue(MockResponse().setBody("{}"))
        servidor.enqueue(MockResponse().setBody("{}"))
        // Bearer do Cognito (fluxo antigo).
        cliente().newCall(Request.Builder().url(url("separacao/me")).header("Authorization", "Bearer eyJhbGciOi").build()).execute().close()
        // Sem Bearer numa rota que não é de rosto.
        cliente().newCall(Request.Builder().url(url("android/release")).build()).execute().close()
        // Cognito sem assinar também com o aparelho registrado (acima) e sem rota de rosto.
        cliente().newCall(Request.Builder().url(url("revisao-rfid/itag/snapshot")).header("Authorization", "Bearer eyJhbGciOi").build()).execute().close()
        repeat(3) {
            val r = servidor.takeRequest()
            assertNull(r.getHeader(DispositivoHeaders.ID))
            assertNull(r.getHeader(DispositivoHeaders.TS))
            assertNull(r.getHeader(DispositivoHeaders.ASSINATURA))
        }
    }

    @Test
    fun `request que exige assinatura sem aparelho registrado falha como IOException`() {
        dispositivo = null
        val falhou = runCatching {
            cliente().newCall(Request.Builder().url(url("auth/rosto/liveness")).header("Authorization", "Bearer bzr_abc").build()).execute().close()
        }.exceptionOrNull()
        assertTrue(falhou is java.io.IOException)
        assertEquals(0, servidor.requestCount)
    }

    @Test
    fun `falha ao assinar vira IOException e nao sai request`() {
        val quebrado = object : Assinador {
            override fun assinar(mensagem: ByteArray): ByteArray = throw IllegalStateException("chave do dispositivo ausente")
        }
        val c = OkHttpClient.Builder().addInterceptor(AssinaturaInterceptor({ dispositivo }, quebrado, relogio)).build()
        val falhou = runCatching { c.newCall(Request.Builder().url(url("separacao/me")).header("Authorization", "Bearer bzr_abc").build()).execute().close() }.exceptionOrNull()
        assertTrue(falhou is java.io.IOException)
        assertEquals(0, servidor.requestCount)
    }

    @Test
    fun `401 relogio repete uma vez com o deslocamento pelo Date da resposta`() {
        val adiantado = agora + 3_600_000L
        servidor.enqueue(
            MockResponse().setResponseCode(401).addHeader("Date", httpDate(adiantado))
                .setHeader("Content-Type", "application/json")
                .setBody("""{"code":"dispositivo_nao_autorizado","motivo":"relogio"}"""),
        )
        servidor.enqueue(MockResponse().setBody("{}"))
        val req = Request.Builder().url(url("auth/rosto/atividade")).header("Authorization", "Bearer bzr_abc").post(ByteArray(0).toRequestBody(null)).build()
        val resposta = cliente().newCall(req).execute()
        assertEquals(200, resposta.code)
        resposta.close()

        assertEquals(2, servidor.requestCount)
        val primeira = servidor.takeRequest()
        val segunda = servidor.takeRequest()
        assertEquals(agora.toString(), primeira.getHeader(DispositivoHeaders.TS))
        val ts2 = segunda.getHeader(DispositivoHeaders.TS)!!.toLong()
        assertTrue("ts da repetição deveria ficar perto de ${adiantado}: $ts2", kotlin.math.abs(ts2 - adiantado) <= 1_000L)
        assertTrue(confere(segunda))
        assertTrue(relogio.deslocamentoMs in 3_599_000L..3_601_000L)
    }

    @Test
    fun `401 relogio nao repete mais de uma vez`() {
        val corpo = """{"code":"dispositivo_nao_autorizado","motivo":"relogio"}"""
        repeat(3) { servidor.enqueue(MockResponse().setResponseCode(401).addHeader("Date", httpDate(agora)).setBody(corpo)) }
        val req = Request.Builder().url(url("auth/rosto/atividade")).header("Authorization", "Bearer bzr_abc").post(ByteArray(0).toRequestBody(null)).build()
        val resposta = cliente().newCall(req).execute()
        assertEquals(401, resposta.code)
        resposta.close()
        assertEquals(2, servidor.requestCount)
    }

    @Test
    fun `outros 401 nao repetem`() {
        servidor.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":"dispositivo_nao_autorizado","motivo":"assinatura"}"""))
        val req = Request.Builder().url(url("auth/rosto/atividade")).header("Authorization", "Bearer bzr_abc").post(ByteArray(0).toRequestBody(null)).build()
        cliente().newCall(req).execute().close()
        assertEquals(1, servidor.requestCount)
    }

    /** Gera o vetor que o script Node confere com a MESMA chamada de `crypto` do Nexus (`build/vetor-assinatura.json`). */
    @Test
    fun `grava vetor para conferir no node`() {
        servidor.enqueue(MockResponse().setBody("{}"))
        val json = """{"livenessSessionId":"ab12cd34ef"}"""
        val req = Request.Builder().url(url("auth/rosto/identificar?x=a%20b&y=2")).post(json.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        cliente().newCall(req).execute().close()
        val r = servidor.takeRequest()
        val corpo = r.body.readByteArray()
        val ts = r.getHeader(DispositivoHeaders.TS)!!
        val saida = """{"chavePublica":"${Base64.getEncoder().encodeToString(par.public.encoded)}","metodo":"${r.method}","caminho":${jsonString(r.path!!)},"ts":"$ts","corpo":${jsonString(String(corpo))},"corpoContentType":"${r.getHeader("Content-Type")}","assinatura":"${r.getHeader(DispositivoHeaders.ASSINATURA)}"}"""
        File("build").mkdirs()
        File("build/vetor-assinatura.json").writeText(saida)
    }

    private fun jsonString(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
}
