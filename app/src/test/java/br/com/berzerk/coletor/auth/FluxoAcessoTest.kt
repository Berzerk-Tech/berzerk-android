package br.com.berzerk.coletor.auth

import br.com.berzerk.coletor.api.RegistrarDispositivoBody
import br.com.berzerk.coletor.api.RegistrarDispositivoResponse
import br.com.berzerk.coletor.dispositivo.ArmazemDispositivo
import br.com.berzerk.coletor.dispositivo.DispositivoInfo
import br.com.berzerk.coletor.dispositivo.GerenciadorChaves
import br.com.berzerk.coletor.dispositivo.RegistroDispositivo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private class ChavesFake(var tem: Boolean = false) : GerenciadorChaves {
    var temporaria = false
    var confirmadas = 0
    override fun existe() = tem
    override fun gerarTemporaria(): String { temporaria = true; return "CHAVE-PUBLICA" }
    override fun confirmarTemporaria() { temporaria = false; tem = true; confirmadas++ }
    override fun descartarTemporaria() { temporaria = false }
    override fun apagar() { tem = false; temporaria = false }
}

private class ArmazemDispositivoFake(var info: DispositivoInfo? = null) : ArmazemDispositivo {
    override fun ler() = info
    override fun salvar(info: DispositivoInfo) { this.info = info }
    override fun limpar() { info = null }
}

class FluxoAcessoTest {
    @Test
    fun `aparelho nao registrado usa o fluxo antigo`() {
        assertEquals(FluxoAcesso.ANTIGO, decidirFluxo(registrado = false, rostoDesligado = false, contaDoAparelho = false))
        assertEquals(FluxoAcesso.ANTIGO, ModoAcesso(registrado = false).fluxo.value)
    }

    @Test
    fun `aparelho registrado usa o rosto`() {
        assertEquals(FluxoAcesso.ROSTO, decidirFluxo(registrado = true, rostoDesligado = false, contaDoAparelho = false))
        assertEquals(FluxoAcesso.ROSTO, ModoAcesso(registrado = true).fluxo.value)
    }

    @Test
    fun `registrado com 409 desligado cai no fluxo antigo e nao reabre`() {
        val modo = ModoAcesso(registrado = true)
        modo.marcarRostoDesligado()
        assertEquals(FluxoAcesso.ANTIGO, modo.fluxo.value)
        assertTrue(modo.rostoFoiDesligado)
        // Registrar de novo nao zera a marca (so o processo novo).
        modo.registradoMudou(true)
        assertEquals(FluxoAcesso.ANTIGO, modo.fluxo.value)
    }

    @Test
    fun `entrar com a conta do aparelho vale ate parear de novo`() {
        val modo = ModoAcesso(registrado = true)
        modo.usarContaDoAparelho()
        assertEquals(FluxoAcesso.ANTIGO, modo.fluxo.value)
        modo.registradoMudou(true)
        assertEquals(FluxoAcesso.ROSTO, modo.fluxo.value)
    }

    @Test
    fun `revogado volta ao nao registrado`() {
        val modo = ModoAcesso(registrado = true)
        modo.registradoMudou(false)
        assertEquals(FluxoAcesso.ANTIGO, modo.fluxo.value)
    }

    @Test
    fun `registro sem chave no keystore nao conta como registrado`() {
        val armazem = ArmazemDispositivoFake(DispositivoInfo("id1", "coletor", "CD 1"))
        val registro = RegistroDispositivo(armazem, ChavesFake(tem = false), "Urovo DT50") { RegistrarDispositivoResponse() }
        assertFalse(registro.registrado)
        assertNull(armazem.info)
    }

    @Test
    fun `registro com id e chave conta como registrado`() {
        val armazem = ArmazemDispositivoFake(DispositivoInfo("id1", "coletor", "CD 1"))
        val registro = RegistroDispositivo(armazem, ChavesFake(tem = true), "Urovo DT50") { RegistrarDispositivoResponse() }
        assertTrue(registro.registrado)
        assertEquals("id1", registro.idAtual())
    }

    @Test
    fun `registrar manda a publica e guarda o resultado`() = runBlocking {
        val armazem = ArmazemDispositivoFake()
        val chaves = ChavesFake()
        var enviado: RegistrarDispositivoBody? = null
        val registro = RegistroDispositivo(armazem, chaves, "Urovo DT50") {
            enviado = it
            RegistrarDispositivoResponse("uuid-1", "coletor", "Coletor CD 1")
        }
        val info = registro.registrar("ABCD2345")
        assertEquals("Coletor CD 1", info.nome)
        assertEquals(RegistrarDispositivoBody("ABCD2345", "CHAVE-PUBLICA", "android", "Urovo DT50"), enviado)
        assertTrue(registro.registrado)
        assertEquals("uuid-1", armazem.info?.id)
        assertEquals(1, chaves.confirmadas)
    }

    @Test
    fun `falha no registro apaga so a chave temporaria e mantem a antiga`() = runBlocking {
        val antigo = DispositivoInfo("id-antigo", "coletor", "CD 1")
        val armazem = ArmazemDispositivoFake(antigo)
        val chaves = ChavesFake(tem = true)
        val registro = RegistroDispositivo(armazem, chaves, "m") { throw java.io.IOException("sem rede") }
        try {
            registro.registrar("ABCD2345")
            fail("deveria propagar")
        } catch (e: java.io.IOException) {
            // esperado
        }
        assertTrue("a chave antiga segue valendo", chaves.tem)
        assertFalse("a temporária some", chaves.temporaria)
        assertEquals(antigo, armazem.info)
        assertEquals("id-antigo", registro.idAtual())
    }

    @Test
    fun `desvincular apaga id e chave`() {
        val armazem = ArmazemDispositivoFake(DispositivoInfo("id1", "coletor", "CD 1"))
        val chaves = ChavesFake(tem = true)
        val registro = RegistroDispositivo(armazem, chaves, "m") { RegistrarDispositivoResponse() }
        registro.desvincularLocal()
        assertFalse(registro.registrado)
        assertNull(armazem.info)
        assertFalse(chaves.tem)
    }
}
