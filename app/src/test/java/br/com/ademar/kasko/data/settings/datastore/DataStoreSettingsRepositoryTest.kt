package br.com.ademar.kasko.data.settings.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import br.com.ademar.kasko.testutil.WindowsTolerantFileSystem
import br.com.ademar.kasko.domain.model.SettingsSnapshot
import br.com.ademar.kasko.domain.model.ThemePreference
import io.kotest.property.Arb
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.enum
import io.kotest.property.arbitrary.orNull
import io.kotest.property.arbitrary.string
import io.kotest.property.checkAll
import java.io.File
import java.nio.file.Path
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toOkioPath
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class DataStoreSettingsRepositoryTest {

    @TempDir
    lateinit var tempDir: Path

    private val scopes = mutableListOf<CoroutineScope>()

    @AfterEach
    fun tearDown() {
        scopes.forEach { it.cancel() }
    }

    private fun newFile(): File = tempDir.resolve("settings-${UUID.randomUUID()}.preferences_pb").toFile()

    // Armazenamento Okio no teste: o FileStorage padrão usa File.renameTo, que falha no Windows quando
    // o destino já existe (no Android/Linux funciona). O formato do arquivo e o corruption handler são os mesmos.
    // O move ainda passa por WindowsTolerantFileSystem para tolerar bloqueios transitórios do Windows.
    private fun dataStore(
        file: File,
        scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes += it },
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        storage = OkioStorage(
            fileSystem = WindowsTolerantFileSystem,
            serializer = PreferencesSerializer,
            producePath = { file.toOkioPath() },
        ),
        corruptionHandler = settingsCorruptionHandler(),
        scope = scope,
    )

    @Test
    fun `sem preferencias salvas retorna padroes desligados e tema escuro`() = runTest {
        val repo = DataStoreSettingsRepository(dataStore(newFile()))

        assertEquals(SettingsSnapshot(), repo.settings.first())
    }

    @Test
    fun `grava e le todas as chaves`() = runTest {
        val repo = DataStoreSettingsRepository(dataStore(newFile()))

        repo.setForcedOffline(true)
        repo.setWakeWordEnabled(true)
        repo.setBackgroundListeningEnabled(true)
        repo.setPrivacyConsent(true)
        repo.setActiveModelId("gemma-2b")
        repo.setThemePreference(ThemePreference.LIGHT)

        assertEquals(
            SettingsSnapshot(
                forcedOffline = true,
                wakeWordEnabled = true,
                backgroundListeningEnabled = true,
                privacyConsentAccepted = true,
                activeModelId = "gemma-2b",
                themePreference = ThemePreference.LIGHT,
            ),
            repo.settings.first(),
        )

        repo.setActiveModelId(null)
        repo.setThemePreference(null)
        val cleared = repo.settings.first()
        assertEquals(null, cleared.activeModelId)
        assertEquals(null, cleared.themePreference)
    }

    @Test
    fun `arquivo corrompido e substituido por preferencias vazias`() = runTest {
        val file = newFile()
        file.writeBytes(byteArrayOf(0x7F, 0x01, 0x02, 0x03, 0x04, 0x05))
        val repo = DataStoreSettingsRepository(dataStore(file))

        assertEquals(SettingsSnapshot(), repo.settings.first())

        repo.setPrivacyConsent(true)
        assertEquals(true, repo.settings.first().privacyConsentAccepted)
    }

    @Test
    fun `valores persistem entre instancias do DataStore`() = runTest {
        checkAll(
            25,
            Arb.boolean(),
            Arb.boolean(),
            Arb.boolean(),
            Arb.boolean(),
            Arb.string(1..20).orNull(),
            Arb.enum<ThemePreference>().orNull(),
        ) { offline, wake, background, consent, modelId, theme ->
            val file = newFile()
            val writerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val writer = DataStoreSettingsRepository(dataStore(file, writerScope))
            writer.setForcedOffline(offline)
            writer.setWakeWordEnabled(wake)
            writer.setBackgroundListeningEnabled(background)
            writer.setPrivacyConsent(consent)
            writer.setActiveModelId(modelId)
            writer.setThemePreference(theme)
            // Fecha a primeira instância antes de abrir outra no mesmo arquivo.
            writerScope.coroutineContext[Job]!!.cancelAndJoin()

            val reader = DataStoreSettingsRepository(dataStore(file))
            assertEquals(
                SettingsSnapshot(offline, wake, background, consent, modelId, theme),
                reader.settings.first(),
            )
        }
    }
}
