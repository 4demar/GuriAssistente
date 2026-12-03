package br.com.ademar.kasko.data.security.keystore

/**
 * Cifra simétrica autenticada usada pelo [KeystoreApiKeyStore]. Separada por interface para
 * permitir testes de ida e volta na JVM com uma chave AES comum, sem Android Keystore.
 */
interface SymmetricCipher {
    /** Cifra [plaintext] com um IV novo e aleatório. Lança exceção se a cifragem falhar. */
    fun encrypt(plaintext: ByteArray): EncryptedPayload

    /** Decifra e autentica [payload]. Lança exceção se a chave faltar ou os dados não forem autênticos. */
    fun decrypt(payload: EncryptedPayload): ByteArray
}

/** IV e ciphertext (com a tag GCM ao final) produzidos por [SymmetricCipher.encrypt]. */
class EncryptedPayload(val iv: ByteArray, val ciphertext: ByteArray) {
    override fun toString(): String = "EncryptedPayload(iv=${iv.size}B, ciphertext=${ciphertext.size}B)"
}
