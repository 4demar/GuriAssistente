package br.com.ademar.kasko.data.security.keystore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import br.com.ademar.kasko.domain.logic.ApiKeyMasker
import br.com.ademar.kasko.domain.repository.ApiKeyReadResult
import br.com.ademar.kasko.domain.repository.ApiKeySaveResult
import br.com.ademar.kasko.domain.repository.ApiKeyState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import br.com.ademar.kasko.testutil.WindowsTolerantFileSystem
import okio.Path.Companion.toOkioPath
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class KeystoreApiKeyStoreTest {

    @TempDir
    lateinit var tempDir: File

    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var secretKey: SecretKey
    private lateinit var store: KeystoreApiKeyStore

    @BeforeEach
    fun setUp() {
        dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        // OkioStorage no teste: o FileStorage padrão usa File.renameTo, que falha no Windows quando
        // o destino já existe (no Android funciona). O formato do arquivo é o mesmo.
        dataStore = PreferenceDataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = WindowsTolerantFileSystem,
                serializer = PreferencesSerializer,
                producePath = { File(tempDir, "secure.preferences_pb").toOkioPath() },
            ),
            scope = dataStoreScope,
        )
        secretKey = newAesKey()
        store = KeystoreApiKeyStore(dataStore, AesGcmCipher { secretKey })
    }

    @AfterEach
    fun tearDown() {
        dataStoreScope.cancel()
    }

    @Test
    fun `save trims, encrypts and read returns the original key`() = runTest {
        val result = store.save("  AIzaSyExampleKey1234  ")

        assertEquals(ApiKeySaveResult.Saved(ApiKeyMasker.mask("AIzaSyExampleKey1234")), result)
        assertEquals(ApiKeyReadResult.Present("AIzaSyExampleKey1234"), store.read())
        assertEquals(ApiKeyState.Present(ApiKeyMasker.mask("AIzaSyExampleKey1234")), store.state.first())
    }

    @Test
    fun `stored values never contain the plaintext key`() = runTest {
        store.save("AIzaSyExampleKey1234")

        val prefs = dataStore.data.first()
        val iv = prefs[KeystoreApiKeyStore.KEY_IV]!!
        val ct = prefs[KeystoreApiKeyStore.KEY_CT]!!
        assertEquals(AesGcmCipher.IV_LENGTH_BYTES, Base64.getDecoder().decode(iv).size)
        assertFalse(ct.contains("AIzaSy"))
        assertFalse(File(tempDir, "secure.preferences_pb").readText(Charsets.ISO_8859_1).contains("AIzaSy"))
    }

    @Test
    fun `empty and too long keys are rejected and keep the previous key`() = runTest {
        store.save("previous-key-1234")

        assertEquals(ApiKeySaveResult.Empty, store.save("   "))
        assertEquals(ApiKeySaveResult.TooLong, store.save("a".repeat(257)))
        assertEquals(ApiKeyReadResult.Present("previous-key-1234"), store.read())
    }

    @Test
    fun `encryption failure returns StorageFailed and keeps the previous key`() = runTest {
        store.save("previous-key-1234")
        val failing = KeystoreApiKeyStore(dataStore, AesGcmCipher { error("keystore indisponível") })

        assertEquals(ApiKeySaveResult.StorageFailed, failing.save("new-key-5678"))
        assertEquals(ApiKeyReadResult.Present("previous-key-1234"), store.read())
    }

    @Test
    fun `corrupted ciphertext returns Corrupted and clears stored values`() = runTest {
        store.save("AIzaSyExampleKey1234")
        dataStore.edit { prefs ->
            val ct = Base64.getDecoder().decode(prefs[KeystoreApiKeyStore.KEY_CT]!!)
            ct[0] = (ct[0].toInt() xor 0x01).toByte()
            prefs[KeystoreApiKeyStore.KEY_CT] = Base64.getEncoder().encodeToString(ct)
        }

        assertEquals(ApiKeyReadResult.Corrupted, store.read())
        val prefs = dataStore.data.first()
        assertNull(prefs[KeystoreApiKeyStore.KEY_IV])
        assertNull(prefs[KeystoreApiKeyStore.KEY_CT])
        assertEquals(ApiKeyState.Corrupted, store.state.first())

        store.save("fresh-key-0000")
        assertEquals(ApiKeyReadResult.Present("fresh-key-0000"), store.read())
    }

    @Test
    fun `lost keystore key returns Corrupted`() = runTest {
        store.save("AIzaSyExampleKey1234")
        secretKey = newAesKey()

        assertEquals(ApiKeyReadResult.Corrupted, store.read())
        assertNull(dataStore.data.first()[KeystoreApiKeyStore.KEY_CT])
    }

    @Test
    fun `remove clears the key and state becomes None`() = runTest {
        store.save("AIzaSyExampleKey1234")

        store.remove()

        assertEquals(ApiKeyReadResult.None, store.read())
        assertEquals(ApiKeyState.None, store.state.first())
    }

    @Test
    fun `cipher uses a fresh IV per encryption and round trips`() {
        val cipher = AesGcmCipher { secretKey }
        val first = cipher.encrypt("same".toByteArray())
        val second = cipher.encrypt("same".toByteArray())

        assertNotEquals(first.iv.toList(), second.iv.toList())
        assertArrayEquals("same".toByteArray(), cipher.decrypt(first))
    }

    private fun newAesKey(): SecretKey =
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
}
