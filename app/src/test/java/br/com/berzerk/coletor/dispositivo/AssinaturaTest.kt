package br.com.berzerk.coletor.dispositivo

import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mensagem assinada e a conta de assinatura/verificação (a mesma `crypto.verify` do Nexus: SHA-256, DER). */
class AssinaturaTest {
    @Test
    fun `mensagem com query e sem corpo termina em campo vazio`() {
        val m = MensagemAssinatura.montar("get", "/api/auth/rosto/usuarios?busca=ana%20l", 1796000000000L, "")
        assertEquals("GET\n/api/auth/rosto/usuarios?busca=ana%20l\n1796000000000\n", m)
    }

    @Test
    fun `mensagem com corpo json usa sha256 hex dos bytes`() {
        val corpo = """{"livenessSessionId":"ab12cd34ef"}""".toByteArray()
        val hash = MensagemAssinatura.hashDoCorpo("application/json", corpo)
        assertEquals(64, hash.length)
        assertEquals(MensagemAssinatura.sha256Hex(corpo), hash)
        val m = MensagemAssinatura.montar("POST", "/api/auth/rosto/identificar", 1796000000000L, hash)
        assertEquals("POST\n/api/auth/rosto/identificar\n1796000000000\n$hash", m)
    }

    @Test
    fun `sha256 de vetor conhecido`() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", MensagemAssinatura.sha256Hex("abc".toByteArray()))
    }

    @Test
    fun `json com charset tambem conta`() {
        val corpo = "{}".toByteArray()
        assertEquals(MensagemAssinatura.sha256Hex(corpo), MensagemAssinatura.hashDoCorpo("application/json; charset=UTF-8", corpo))
        assertEquals(MensagemAssinatura.sha256Hex(corpo), MensagemAssinatura.hashDoCorpo("Application/JSON", corpo))
    }

    @Test
    fun `corpo nao json ou vazio ou ausente vira string vazia`() {
        assertEquals("", MensagemAssinatura.hashDoCorpo("text/plain; charset=utf-8", "EPC1\nEPC2".toByteArray()))
        assertEquals("", MensagemAssinatura.hashDoCorpo("multipart/form-data; boundary=x", "abc".toByteArray()))
        assertEquals("", MensagemAssinatura.hashDoCorpo("application/json", ByteArray(0)))
        assertEquals("", MensagemAssinatura.hashDoCorpo("application/json", null))
        assertEquals("", MensagemAssinatura.hashDoCorpo(null, "x".toByteArray()))
    }

    @Test
    fun `assinatura do aparelho confere com a verificacao do servidor`() {
        val par = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val mensagem = MensagemAssinatura.montar("POST", "/api/auth/rosto/liveness", 1796000000000L, MensagemAssinatura.sha256Hex("""{"finalidade":"identificar"}""".toByteArray()))
        val assinatura = Signature.getInstance("SHA256withECDSA").run { initSign(par.private); update(mensagem.toByteArray()); sign() }
        val b64 = MensagemAssinatura.base64(assinatura)
        assertFalse(b64.contains("\n"))

        // O que o Nexus faz: chave pública SPKI DER em base64 + assinatura DER em base64.
        val publicaB64 = Base64.getEncoder().encodeToString(par.public.encoded)
        val chave = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicaB64)))
        val ok = Signature.getInstance("SHA256withECDSA").run { initVerify(chave); update(mensagem.toByteArray()); verify(Base64.getDecoder().decode(b64)) }
        assertTrue(ok)
        // Mensagem alterada (outro ts) não confere.
        val adulterada = MensagemAssinatura.montar("POST", "/api/auth/rosto/liveness", 1796000000001L, MensagemAssinatura.sha256Hex("""{"finalidade":"identificar"}""".toByteArray()))
        val ruim = Signature.getInstance("SHA256withECDSA").run { initVerify(chave); update(adulterada.toByteArray()); verify(Base64.getDecoder().decode(b64)) }
        assertFalse(ruim)
    }
}
