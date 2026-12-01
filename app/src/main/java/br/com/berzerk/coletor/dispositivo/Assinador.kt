package br.com.berzerk.coletor.dispositivo

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.ProviderException
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/** Quem assina as requests: a chave privada nunca sai daqui. Nos testes, um par JCA comum. */
interface Assinador {
    /** `SHA256withECDSA` (saída DER) sobre os bytes da mensagem. */
    fun assinar(mensagem: ByteArray): ByteArray
}

/** Onde fica gravado qual dos dois aliases do Keystore é o ATIVO (o outro é o da chave nova, ainda não confirmada). */
interface ArmazemAlias {
    fun ler(): String?
    fun gravar(alias: String?)
}

/**
 * Par EC P-256 no AndroidKeyStore (só `PURPOSE_SIGN`, SHA-256, sem exigir autenticação do usuário). Tenta
 * StrongBox e cai pro TEE comum se o aparelho não tem. A pública sai como SPKI DER em base64 sem quebras
 * (o formato que o Nexus guarda e verifica).
 *
 * Dois aliases alternados: a chave NOVA nasce no alias inativo ([gerarTemporaria]) e só vira a ativa depois do
 * registro dar certo ([confirmarTemporaria]); falha apaga só a temporária e a chave antiga segue valendo.
 */
class AssinadorKeystore(private val alias: ArmazemAlias) : Assinador, GerenciadorChaves {
    private fun store(): KeyStore = KeyStore.getInstance(PROVEDOR).apply { load(null) }

    private fun ativo(): String = alias.ler()?.takeIf { it == ALIAS_A || it == ALIAS_B } ?: ALIAS_A
    private fun inativo(): String = if (ativo() == ALIAS_A) ALIAS_B else ALIAS_A

    override fun existe(): Boolean = runCatching { store().containsAlias(ativo()) }.getOrDefault(false)

    override fun gerarTemporaria(): String {
        val destino = inativo()
        apagarAlias(destino)
        val par = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) gerarCom(destino, strongBox = true) else gerarCom(destino, strongBox = false)
        } catch (e: StrongBoxUnavailableException) {
            gerarCom(destino, strongBox = false)
        } catch (e: ProviderException) {
            // Alguns aparelhos devolvem ProviderException (e não StrongBoxUnavailableException) sem StrongBox.
            apagarAlias(destino)
            gerarCom(destino, strongBox = false)
        }
        return Base64.getEncoder().encodeToString(par.public.encoded)
    }

    override fun confirmarTemporaria() {
        val antigo = ativo()
        alias.gravar(inativo())
        apagarAlias(antigo)
    }

    override fun descartarTemporaria() = apagarAlias(inativo())

    private fun gerarCom(destino: String, strongBox: Boolean): java.security.KeyPair {
        val spec = KeyGenParameterSpec.Builder(destino, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(false)
            .apply { if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setIsStrongBoxBacked(true) }
            .build()
        val gerador = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, PROVEDOR)
        gerador.initialize(spec)
        return gerador.generateKeyPair()
    }

    override fun assinar(mensagem: ByteArray): ByteArray {
        val privada = store().getKey(ativo(), null) as? PrivateKey ?: throw IllegalStateException("chave do dispositivo ausente")
        return Signature.getInstance("SHA256withECDSA").run {
            initSign(privada)
            update(mensagem)
            sign()
        }
    }

    /** Apaga as duas chaves (aparelho desvinculado). */
    override fun apagar() {
        apagarAlias(ALIAS_A)
        apagarAlias(ALIAS_B)
        alias.gravar(null)
    }

    private fun apagarAlias(nome: String) {
        runCatching { store().deleteEntry(nome) }
    }

    companion object {
        private const val PROVEDOR = "AndroidKeyStore"
        private const val ALIAS_A = "berzerk_dispositivo_ec_p256"
        private const val ALIAS_B = "berzerk_dispositivo_ec_p256_b"
    }
}
