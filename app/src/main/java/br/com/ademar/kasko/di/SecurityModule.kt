package br.com.ademar.kasko.di

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import br.com.ademar.kasko.data.security.keystore.AesGcmCipher
import br.com.ademar.kasko.data.security.keystore.AndroidKeystoreKeyProvider
import br.com.ademar.kasko.data.security.keystore.KeystoreApiKeyStore
import br.com.ademar.kasko.data.security.keystore.SymmetricCipher
import br.com.ademar.kasko.domain.repository.ApiKeyStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SecurityModule {

    @Binds
    @Singleton
    abstract fun bindApiKeyStore(impl: KeystoreApiKeyStore): ApiKeyStore

    companion object {
        /** AES-256-GCM com a chave `kasko_api_key_aes` do Android Keystore (16.1, 16.9). */
        @Provides
        @Singleton
        fun provideSymmetricCipher(): SymmetricCipher = AesGcmCipher(AndroidKeystoreKeyProvider())

        @Provides
        @Singleton
        fun provideKeystoreApiKeyStore(
            @SecureDataStore dataStore: DataStore<Preferences>,
            cipher: SymmetricCipher,
            dispatchers: DispatcherProvider,
        ): KeystoreApiKeyStore = KeystoreApiKeyStore(dataStore, cipher, dispatchers.default)
    }
}
