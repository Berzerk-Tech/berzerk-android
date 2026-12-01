package br.com.berzerk.coletor.api

import br.com.berzerk.coletor.auth.ArmazemSessaoRosto
import br.com.berzerk.coletor.auth.SessaoRosto
import br.com.berzerk.coletor.auth.SessaoRostoEstado
import br.com.berzerk.coletor.auth.SessaoRostoSalva
import br.com.berzerk.coletor.dispositivo.Assinador
import br.com.berzerk.coletor.dispositivo.DispositivoHeaders
import br.com.berzerk.coletor.dispositivo.RelogioServidor
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class ArmazemMemoria : ArmazemSessaoRosto {
    var salvo: SessaoRostoSalva? = null
    override fun ler() = salvo
    override fun salvar(s: SessaoRostoSalva) { salvo = s }
    override fun atualizarAtividade(epochMs: Long) {}
    override fun limpar() { salvo = null }
}

private class CognitoFake : CognitoFonte {
    var idTokenChamadas = 0
    var renovarChamadas = 0
    override suspend fun idTokenValido(): String? { idTokenChamadas++; return "COGNITO" }
    override suspend fun renovar(): String? { renovarChamadas++; return "COGNITO-NOVO" }
}

private class OperadorFake : OperadorFonte {
    var tokenChamadas = 0
    override fun tokenValido(): String? { tokenChamadas++; return "OPERADOR" }
    override fun encerrarSe(token: String?) {}
}

/** O `NexusClient` MONTADO (todos os interceptors e o authenticator) contra um MockWebServer. */
class NexusClientTest {
    private lateinit var servidor: MockWebServer
    private val cognito = CognitoFake()
    private val operador = OperadorFake()
    private var modoRosto = true
    private var desvinculado = 0
    private var desligado = 0
    private var dispositivo: String? = "disp-1"
    private val sessao = SessaoRosto(ArmazemMemoria())
    private val par = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private var assinador: Assinador = object : Assinador {
        override fun assinar(mensagem: ByteArray): ByteArray =
            Signature.getInstance("SHA256withECDSA").run { initSign(par.private); update(mensagem); sign() }
    }

    @Before fun preparar() { servidor = MockWebServer().also { it.start() } }
    @After fun encerrar() = servidor.shutdown()

    private fun cliente() = NexusClient(
        cognito, operador,
        RostoCliente(sessao, { dispositivo }, object : Assinador { override fun assinar(mensagem: ByteArray) = assinador.assinar(mensagem) }, RelogioServidor(), { desvinculado++ }, { desligado++ }, { modoRosto }),
        baseUrl = servidor.url("/api/").toString(),
    )

    private fun entrarComRosto() {
        sessao.iniciar(SessaoRostoResponse("bzr_abc", Instant.now().plusSeconds(3600).toString(), UsuarioRostoDto("u1", "Ana"), 10, "coletor"))
    }

    @Test
    fun `bearer bzr tem prioridade e nao leva Cognito nem operador`() {
        entrarComRosto()
        servidor.enqueue(MockResponse().setBody("""{"actorId":"x"}"""))
        runBlocking { cliente().api.me() }
        val r = servidor.takeRequest()
        assertEquals("Bearer bzr_abc", r.getHeader("Authorization"))
        assertNull(r.getHeader("x-berzerk-operador"))
        assertNotNull(r.getHeader(DispositivoHeaders.ASSINATURA))
        assertEquals(0, cognito.idTokenChamadas)
        assertEquals(0, operador.tokenChamadas)
    }

    @Test
    fun `modo rosto sem sessao sai sem credencial nenhuma`() {
        modoRosto = true
        servidor.enqueue(MockResponse().setBody("""{"actorId":"x"}"""))
        runBlocking { cliente().api.me() }
        val r = servidor.takeRequest()
        assertNull(r.getHeader("Authorization"))
        assertNull(r.getHeader("x-berzerk-operador"))
        assertNull(r.getHeader(DispositivoHeaders.ID))
        assertEquals(0, cognito.idTokenChamadas)
        assertEquals(0, operador.tokenChamadas)
    }

    @Test
    fun `modo antigo segue com Cognito e operador sem assinar`() {
        modoRosto = false
        servidor.enqueue(MockResponse().setBody("""{"actorId":"x"}"""))
        runBlocking { cliente().api.me() }
        val r = servidor.takeRequest()
        assertEquals("Bearer COGNITO", r.getHeader("Authorization"))
        assertEquals("OPERADOR", r.getHeader("x-berzerk-operador"))
        assertNull(r.getHeader(DispositivoHeaders.ASSINATURA))
    }

    @Test
    fun `401 com bearer bzr nao renova o Cognito nem repete`() {
        entrarComRosto()
        servidor.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":"outro_erro"}"""))
        val erro = runCatching { runBlocking { cliente().api.me() } }.exceptionOrNull()
        assertTrue(erro is ApiException && erro.status == 401)
        assertEquals(0, cognito.renovarChamadas)
        assertEquals(1, servidor.requestCount)
    }

    @Test
    fun `401 comum no modo antigo ainda renova uma vez`() {
        modoRosto = false
        servidor.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        servidor.enqueue(MockResponse().setBody("""{"actorId":"x"}"""))
        runBlocking { cliente().api.me() }
        assertEquals(1, cognito.renovarChamadas)
        servidor.takeRequest()
        assertEquals("Bearer COGNITO-NOVO", servidor.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun `401 sessao bloqueada marca bloqueada`() {
        entrarComRosto()
        servidor.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":"sessao_rosto_bloqueada"}"""))
        val erro = runCatching { runBlocking { cliente().api.me() } }.exceptionOrNull()
        assertTrue(erro is ApiException)
        assertTrue(sessao.estado.value is SessaoRostoEstado.Bloqueada)
        assertEquals("bzr_abc", sessao.token())
    }

    @Test
    fun `401 sessao invalida limpa a sessao`() {
        entrarComRosto()
        servidor.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":"sessao_rosto_invalida"}"""))
        runCatching { runBlocking { cliente().api.me() } }
        assertTrue(sessao.estado.value is SessaoRostoEstado.Nenhuma)
        assertNull(sessao.token())
    }

    @Test
    fun `403 fora do escopo e erro de tela e nao derruba a sessao`() {
        entrarComRosto()
        servidor.enqueue(MockResponse().setResponseCode(403).setBody("""{"code":"sessao_rosto_fora_do_escopo"}"""))
        val erro = runCatching { runBlocking { cliente().api.me() } }.exceptionOrNull() as ApiException
        assertEquals("Esta função não está liberada neste aparelho.", erro.mensagemCurta())
        assertTrue(sessao.estado.value is SessaoRostoEstado.Ativa)
    }

    @Test
    fun `409 desligado ja no liveness marca desligado`() {
        servidor.enqueue(MockResponse().setResponseCode(409).setBody("""{"code":"auth_rosto_desligado"}"""))
        val erro = runCatching { runBlocking { cliente().api.abrirLiveness(LivenessBody("identificar")) } }.exceptionOrNull()
        assertTrue(erro is ApiException && erro.status == 409)
        assertEquals(1, desligado)
        // A rota assinada sem sessão sai sem Bearer e assinada.
        val r = servidor.takeRequest()
        assertNull(r.getHeader("Authorization"))
        assertNotNull(r.getHeader(DispositivoHeaders.ASSINATURA))
    }

    @Test
    fun `401 dispositivo revogado desvincula`() {
        entrarComRosto()
        servidor.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":"dispositivo_nao_autorizado","motivo":"revogado"}"""))
        runCatching { runBlocking { cliente().api.me() } }
        assertEquals(1, desvinculado)
    }

    @Test
    fun `falha de assinatura vira IOException e nao derruba`() {
        entrarComRosto()
        assinador = object : Assinador { override fun assinar(mensagem: ByteArray): ByteArray = throw IllegalStateException("chave ausente") }
        val erro = runCatching { runBlocking { cliente().api.me() } }.exceptionOrNull()
        assertTrue("era $erro", erro is IOException)
        assertEquals(0, servidor.requestCount)
    }
}
