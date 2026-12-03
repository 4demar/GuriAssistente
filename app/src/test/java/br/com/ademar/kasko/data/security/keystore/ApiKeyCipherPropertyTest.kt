package br.com.ademar.kasko.data.security.keystore

import androidx.datastore.core.DataStore
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.edit
import br.com.ademar.kasko.domain.logic.ApiKeyValidator
import br.com.ademar.kasko.domain.repository.ApiKeyReadResult
import br.com.ademar.kasko.domain.repository.ApiKeySaveResult
import br.com.ademar.kasko.domain.repository.ApiKeyState
import io.kotest.property.Arb
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.filter
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.checkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import br.com.ademar.kasko.testutil.WindowsTolerantFileSystem
import okio.Path.Companion.toOkioPath
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** Propriedade da cifra da API Key na JVM, com chave AES de [KeyGenerator] (sem Keystore). */
class ApiKeyCipherPropertyTest {

    @TempDir
    lateinit var tempDir: File

    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var store: KeystoreApiKeyStore

    @BeforeEach
    fun setUp() {
        dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        // OkioStorage: o FileStorage padrão usa File.renameTo, que falha no Windows com destino existente.
        dataStore = PreferenceDataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = WindowsTolerantFileSystem,
                serializer = PreferencesSerializer,
                producePath = { File(tempDir, "secure.preferences_pb").toOkioPath() },
            ),
            scope = dataStoreScope,
        )
        val secretKey: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        store = KeystoreApiKeyStore(dataStore, AesGcmCipher { secretKey })
    }

    @AfterEach
    fun tearDown() {
        dataStoreScope.cancel()
    }

    /** Onde alterar um byte do valor gravado. */
    private enum class Target { IV, CIPHERTEXT }

    private data class Tamper(val target: Target, val indexSeed: Int, val mask: Int)

    // Feature: kasko-hybrid-assistant, Property 25: Ida e volta da cifra da API Key
    /** **Validates: Requirements 16.1, 16.10** */
    @Test
    fun property25_validKeyRoundTripsEncryptedAndTamperingYieldsCorrupted(): Unit = runBlocking<Unit> {
        checkAll(100, arbRawApiKey(), arbTamper()) { raw, tamper ->
            val key = raw.trim()

            // Ida e volta: salvar apara, cifra e a leitura devolve a chave aparada.
            assertInstanceOf(ApiKeySaveResult.Saved::class.java, store.save(raw))
            assertEquals(ApiKeyReadResult.Present(key), store.read())

            // O valor gravado não contém a chave em texto puro (chaves curtas podem coincidir por acaso).
            val prefs = dataStore.data.first()
            val iv = Base64.getDecoder().decode(prefs[KeystoreApiKeyStore.KEY_IV]!!)
            val ct = Base64.getDecoder().decode(prefs[KeystoreApiKeyStore.KEY_CT]!!)
            assertEquals(AesGcmCipher.IV_LENGTH_BYTES, iv.size)
            if (key.length >= MIN_KEY_FOR_PLAINTEXT_CHECK) {
                assertFalse(prefs[KeystoreApiKeyStore.KEY_CT]!!.contains(key))
                assertFalse(ct.containsSubsequence(key.toByteArray(Charsets.UTF_8)))
            }

            // Alterar um byte do IV ou do ciphertext: leitura retorna Corrupted e apaga os valores.
            dataStore.edit { p ->
                val bytes = if (tamper.target == Target.IV) iv.copyOf() else ct.copyOf()
                val i = Math.floorMod(tamper.indexSeed, bytes.size)
                bytes[i] = (bytes[i].toInt() xor tamper.mask).toByte()
                val encoded = Base64.getEncoder().encodeToString(bytes)
                if (tamper.target == Target.IV) p[KeystoreApiKeyStore.KEY_IV] = encoded
                else p[KeystoreApiKeyStore.KEY_CT] = encoded
            }
            assertEquals(ApiKeyReadResult.Corrupted, store.read())
            val after = dataStore.data.first()
            assertNull(after[KeystoreApiKeyStore.KEY_IV])
            assertNull(after[KeystoreApiKeyStore.KEY_CT])
            assertEquals(ApiKeyState.Corrupted, store.state.first())
        }
    }

    private fun arbTamper(): Arb<Tamper> = arbitrary {
        Tamper(
            target = Arb.element(Target.entries).bind(),
            indexSeed = Arb.int(0..Int.MAX_VALUE).bind(),
            mask = Arb.int(1..255).bind(),
        )
    }

    /**
     * Chave digitada: núcleo Unicode arbitrário (code points válidos, sem surrogates soltos),
     * opcionalmente cercado de espaços; 1–256 caracteres após aparar.
     */
    private fun arbRawApiKey(): Arb<String> = arbitrary {
        val core = Arb.list(arbCodePoint(), 1..256).bind()
            .joinToString("") { String(Character.toChars(it)) }
            .take(ApiKeyValidator.MAX_LENGTH)
            .let { if (it.isNotEmpty() && it.last().isHighSurrogate()) it.dropLast(1) else it }
        val pad = Arb.element("", " ", "  ", "\t", "\n ", "\u00A0")
        val padded = Arb.boolean().bind()
        if (padded) pad.bind() + core + pad.bind() else core
    }.filter { it.trim().length in 1..ApiKeyValidator.MAX_LENGTH }

    private fun arbCodePoint(): Arb<Int> = Arb.choice(
        Arb.int(0x21..0x7E), // ASCII imprimível, como chaves reais
        Arb.int(0x20..0xD7FF),
        Arb.int(0xE000..0xFFFD),
        Arb.int(0x10000..0x10FFFF),
        Arb.element('á'.code, 'ç'.code, 'ñ'.code, '日'.code, 0x1F9C9, ' '.code),
    )

    private fun ByteArray.containsSubsequence(needle: ByteArray): Boolean {
        if (needle.isEmpty() || needle.size > size) return false
        return (0..size - needle.size).any { start -> needle.indices.all { this[start + it] == needle[it] } }
    }

    private companion object {
        const val MIN_KEY_FOR_PLAINTEXT_CHECK = 8
    }
}
