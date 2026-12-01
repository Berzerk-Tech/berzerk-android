package br.com.berzerk.coletor.auth

import br.com.berzerk.coletor.api.DesbloquearResponse
import br.com.berzerk.coletor.api.SessaoRostoResponse
import br.com.berzerk.coletor.api.UsuarioRostoDto
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class ArmazemFake : ArmazemSessaoRosto {
    var salvo: SessaoRostoSalva? = null
    override fun ler() = salvo
    override fun salvar(s: SessaoRostoSalva) { salvo = s }
    override fun atualizarAtividade(epochMs: Long) { salvo = salvo?.copy(ultimaAtividade = epochMs) }
    override fun limpar() { salvo = null }
}

class SessaoRostoTest {
    private val minuto = 60_000L
    private var agora = 1_800_000_000_000L
    private val armazem = ArmazemFake()

    @Before
    fun zerar() { agora = 1_800_000_000_000L; armazem.salvo = null }

    private fun sessao() = SessaoRosto(armazem, agoraLocal = { agora }, agoraServidor = { agora })

    private fun resposta(token: String = "bzr_abc", usuario: String = "u1", nome: String = "Ana", inatividade: Int? = 10, expiraEmMs: Long = agora + 12 * 60 * minuto) =
        SessaoRostoResponse(token, Instant.ofEpochMilli(expiraEmMs).toString(), UsuarioRostoDto(usuario, nome), inatividade, "coletor")

    @Test
    fun `iniciar vira ativa e guarda o token`() {
        val s = sessao()
        assertTrue(s.iniciar(resposta()))
        val e = s.estado.value as SessaoRostoEstado.Ativa
        assertEquals("Ana", e.dados.usuario.nome)
        assertEquals("bzr_abc", s.token())
        assertEquals("bzr_abc", armazem.salvo?.token)
        assertEquals(1, s.geracao.value)
    }

    @Test
    fun `resposta sem token nao inicia`() {
        val s = sessao()
        assertFalse(s.iniciar(resposta(token = "")))
        assertTrue(s.estado.value is SessaoRostoEstado.Nenhuma)
    }

    @Test
    fun `restaura sessao valida`() {
        sessao().iniciar(resposta())
        agora += 2 * minuto
        val s = sessao()
        assertTrue(s.estado.value is SessaoRostoEstado.Ativa)
        assertEquals("bzr_abc", s.token())
    }

    @Test
    fun `restaura vencida como nenhuma e apaga`() {
        sessao().iniciar(resposta(expiraEmMs = agora + 5 * minuto))
        agora += 6 * minuto
        val s = sessao()
        assertTrue(s.estado.value is SessaoRostoEstado.Nenhuma)
        assertNull(s.token())
        assertNull(armazem.salvo)
    }

    @Test
    fun `restaura com ausencia estourada como bloqueada`() {
        sessao().iniciar(resposta(inatividade = 10))
        agora += 11 * minuto
        val s = sessao()
        assertTrue(s.estado.value is SessaoRostoEstado.Bloqueada)
        assertTrue(armazem.salvo!!.bloqueada)
        // E continua bloqueada na próxima abertura mesmo que o relógio ande pouco.
        assertTrue(sessao().estado.value is SessaoRostoEstado.Bloqueada)
    }

    @Test
    fun `atividade renova e a ausencia bloqueia`() {
        val s = sessao()
        s.iniciar(resposta(inatividade = 10))
        agora += 9 * minuto
        s.registrarAtividade()
        agora += 9 * minuto
        s.verificarAusencia()
        assertTrue(s.estado.value is SessaoRostoEstado.Ativa)
        agora += 2 * minuto
        s.verificarAusencia()
        assertTrue(s.estado.value is SessaoRostoEstado.Bloqueada)
        // Token segue valendo (desbloquear/sair).
        assertEquals("bzr_abc", s.token())
    }

    @Test
    fun `toque depois do limite nao revive a sessao`() {
        val s = sessao()
        s.iniciar(resposta(inatividade = 5))
        agora += 6 * minuto
        s.registrarAtividade()
        assertTrue(s.estado.value is SessaoRostoEstado.Bloqueada)
    }

    @Test
    fun `sem limite nunca bloqueia por ausencia`() {
        val s = sessao()
        s.iniciar(resposta(inatividade = null))
        agora += 5 * 60 * minuto
        s.verificarAusencia()
        assertTrue(s.estado.value is SessaoRostoEstado.Ativa)
        val zero = sessao()
        zero.iniciar(resposta(inatividade = 0))
        agora += 5 * 60 * minuto
        zero.verificarAusencia()
        assertTrue(zero.estado.value is SessaoRostoEstado.Ativa)
    }

    @Test
    fun `sessao expirada acaba mesmo com atividade`() {
        val s = sessao()
        s.iniciar(resposta(inatividade = null, expiraEmMs = agora + 3 * minuto))
        agora += 4 * minuto
        s.verificarAusencia()
        assertTrue(s.estado.value is SessaoRostoEstado.Nenhuma)
    }

    @Test
    fun `401 bloqueada marca bloqueada so para o token atual`() {
        val s = sessao()
        s.iniciar(resposta())
        s.marcarBloqueada("bzr_outro")
        assertTrue(s.estado.value is SessaoRostoEstado.Ativa)
        s.marcarBloqueada("bzr_abc")
        assertTrue(s.estado.value is SessaoRostoEstado.Bloqueada)
    }

    @Test
    fun `401 invalida limpa so para o token atual`() {
        val s = sessao()
        s.iniciar(resposta())
        s.invalidar("bzr_velho")
        assertTrue(s.estado.value is SessaoRostoEstado.Ativa)
        s.invalidar("bzr_abc")
        assertTrue(s.estado.value is SessaoRostoEstado.Nenhuma)
        assertNull(s.token())
        assertNull(armazem.salvo)
    }

    @Test
    fun `desbloquear com o mesmo usuario volta a ativa e atualiza expiraEm`() {
        val s = sessao()
        s.iniciar(resposta(inatividade = 10))
        agora += 11 * minuto
        s.verificarAusencia()
        assertTrue(s.estado.value is SessaoRostoEstado.Bloqueada)
        val geracao = s.geracao.value

        val novaExpira = agora + 12 * 60 * minuto
        val r = s.desbloquear(DesbloquearResponse(mesmoUsuario = true, expiraEm = Instant.ofEpochMilli(novaExpira).toString()))
        assertEquals(ResultadoDesbloqueio.MESMO_USUARIO, r)
        val e = s.estado.value as SessaoRostoEstado.Ativa
        assertEquals(novaExpira, e.dados.expiraEm)
        assertEquals("bzr_abc", s.token())
        assertEquals(geracao, s.geracao.value)
        assertFalse(armazem.salvo!!.bloqueada)
        // Contou como atividade: não bloqueia de novo na hora.
        agora += 5 * minuto
        s.verificarAusencia()
        assertTrue(s.estado.value is SessaoRostoEstado.Ativa)
    }

    @Test
    fun `desbloquear com outro usuario troca a sessao e sobe a geracao`() {
        val s = sessao()
        s.iniciar(resposta(usuario = "u1", nome = "Ana"))
        agora += 11 * minuto
        s.verificarAusencia()
        val geracao = s.geracao.value
        val r = s.desbloquear(
            DesbloquearResponse(
                mesmoUsuario = false, expiraEm = Instant.ofEpochMilli(agora + 60 * minuto).toString(), token = "bzr_novo",
                usuario = UsuarioRostoDto("u2", "Beto"), inatividadeMinutos = 10, tipoDispositivo = "coletor",
            ),
        )
        assertEquals(ResultadoDesbloqueio.OUTRO_USUARIO, r)
        val e = s.estado.value as SessaoRostoEstado.Ativa
        assertEquals("Beto", e.dados.usuario.nome)
        assertEquals("bzr_novo", s.token())
        assertEquals(geracao + 1, s.geracao.value)
    }

    @Test
    fun `desbloquear sem sessao e invalido`() {
        val s = sessao()
        assertEquals(ResultadoDesbloqueio.INVALIDO, s.desbloquear(DesbloquearResponse(mesmoUsuario = true, expiraEm = "")))
    }

    @Test
    fun `encerrar limpa tudo`() {
        val s = sessao()
        s.iniciar(resposta())
        s.encerrar()
        assertTrue(s.estado.value is SessaoRostoEstado.Nenhuma)
        assertNull(s.token())
        assertNull(armazem.salvo)
    }

    @Test
    fun `heartbeat so com atividade e no maximo uma vez por minuto`() {
        val s = sessao()
        s.iniciar(resposta(inatividade = 30))
        assertFalse(s.heartbeatPendente())
        agora += 10_000
        s.registrarAtividade()
        assertFalse("ainda dentro do minuto do login", s.heartbeatPendente())
        agora += 51_000
        s.registrarAtividade()
        assertTrue(s.heartbeatPendente())
        s.heartbeatEnviado()
        assertFalse(s.heartbeatPendente())
        agora += 30_000
        s.registrarAtividade()
        assertFalse("menos de 1 min do último", s.heartbeatPendente())
        agora += 31_000
        assertTrue(s.heartbeatPendente())
        // Sem atividade nova não manda.
        s.heartbeatEnviado()
        agora += 5 * minuto
        assertFalse(s.heartbeatPendente())
    }

    @Test
    fun `bloqueada nao manda heartbeat`() {
        val s = sessao()
        s.iniciar(resposta(inatividade = 30))
        agora += 2 * minuto
        s.registrarAtividade()
        s.marcarBloqueada("bzr_abc")
        assertFalse(s.heartbeatPendente())
    }
}
