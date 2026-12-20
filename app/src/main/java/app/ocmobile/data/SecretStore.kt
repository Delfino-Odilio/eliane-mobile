package app.ocmobile.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Cifra de segredos guardados nas preferências (chaves OpenRouter/ElevenLabs, tokens da
 * ponte com a Muse e do PhoneBridge, senha do servidor, senhas dos aparelhos remotos).
 *
 * AES-GCM com chave gerada e guardada no Android Keystore: a chave nunca sai do aparelho
 * e o valor nas SharedPreferences vira "enc1:<base64(iv+cifrado)>", inútil fora daqui
 * (backup do Android, arquivo copiado, outro app com acesso ao arquivo).
 *
 * Fallback seguro: se o Keystore falhar (aparelho quebrado, chave invalidada), nada trava.
 * [encrypt] devolve null e quem chamou guarda o valor como estava (acesso preservado, só
 * sem a cifra) em vez de perder a chave do usuário; [decrypt] devolve null e o campo volta
 * ao padrão, para a pessoa colar a chave de novo. Na próxima abertura a migração tenta de novo.
 */
object SecretStore {
    private const val ALIAS = "eliane-secrets-v1"
    private const val PREFIX = "enc1:"
    private const val IV_LEN = 12

    fun isEncrypted(v: String): Boolean = v.startsWith(PREFIX)

    @Synchronized
    private fun key(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey ?: run {
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            gen.init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            gen.generateKey()
        }
    }.getOrNull()

    /** Valor cifrado pronto para as prefs, ou null se o Keystore não respondeu (fallback). */
    fun encrypt(plain: String): String? {
        if (plain.isEmpty()) return plain
        val k = key() ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, k)
            PREFIX + Base64.encodeToString(cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        }.getOrNull()
    }

    /** Valor original, ou null se não deu para decifrar (chave perdida/invalidada). */
    fun decrypt(stored: String): String? {
        if (!isEncrypted(stored)) return stored
        val k = key() ?: return null
        return runCatching {
            val raw = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
            require(raw.size > IV_LEN)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, raw.copyOfRange(0, IV_LEN)))
            String(cipher.doFinal(raw.copyOfRange(IV_LEN, raw.size)), Charsets.UTF_8)
        }.getOrNull()
    }
}
