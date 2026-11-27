package br.com.ademar.guri.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import br.com.ademar.guri.data.security.keystore.createSecurePreferencesDataStore
import br.com.ademar.guri.data.settings.datastore.DataStoreSettingsRepository
import br.com.ademar.guri.data.settings.datastore.createSettingsDataStore
import br.com.ademar.guri.domain.repository.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Cada arquivo DataStore deve ter uma única instância por processo, por isso tudo é singleton. */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataStoreModule {

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: DataStoreSettingsRepository): SettingsRepository

    companion object {
        @Provides
        @Singleton
        @SettingsDataStore
        fun provideSettingsDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
            createSettingsDataStore(context)

        @Provides
        @Singleton
        @SecureDataStore
        fun provideSecureDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
            createSecurePreferencesDataStore(context)
    }
}
