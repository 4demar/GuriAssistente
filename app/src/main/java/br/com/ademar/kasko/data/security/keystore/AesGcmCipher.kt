package br.com.ademar.kasko.data.security.keystore

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM sem padding (16.1). O IV é gerado pelo provedor a cada cifragem, o que funciona
 * tanto no Android Keystore (`setRandomizedEncryptionRequired(true)`) quanto na JVM.
 *
 * [keyProvider] é chamado em cada operação; em produção use [AndroidKeystoreKeyProvider].
 */
class AesGcmCipher(private val keyProvider: () -> SecretKey) : SymmetricCipher {

    override fun encrypt(plaintext: ByteArray): EncryptedPayload {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider())
        val ciphertext = cipher.doFinal(plaintext)
        val iv = cipher.iv
        check(iv != null && iv.size == IV_LENGTH_BYTES) { "IV GCM inesperado" }
        return EncryptedPayload(iv = iv, ciphertext = ciphertext)
    }

    override fun decrypt(payload: EncryptedPayload): ByteArray {
        require(payload.iv.size == IV_LENGTH_BYTES) { "IV GCM inválido" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keyProvider(), GCMParameterSpec(TAG_LENGTH_BITS, payload.iv))
        return cipher.doFinal(payload.ciphertext)
    }

    companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH_BYTES = 12
        const val TAG_LENGTH_BITS = 128
    }
}

/**
 * Carrega a chave `kasko_api_key_aes` do Android Keystore, criando-a na primeira vez.
 * A chave nunca sai do Keystore e nenhum material de chave fica no código (16.9).
 */
class AndroidKeystoreKeyProvider(
    private val alias: String = KEY_ALIAS,
) : () -> SecretKey {

    @Synchronized
    override fun invoke(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "kasko_api_key_aes"
        const val KEY_SIZE_BITS = 256
    }
}
