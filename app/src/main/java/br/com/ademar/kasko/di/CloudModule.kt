package br.com.ademar.kasko.di

import br.com.ademar.kasko.data.cloud.gemini.GeminiRestCloudLlmDataSource
import br.com.ademar.kasko.data.cloud.gemini.createGeminiHttpClient
import br.com.ademar.kasko.domain.repository.CloudLlmDataSource
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import javax.inject.Singleton

/** Cliente HTTP da API Gemini e a fonte de nuvem (Requisito 17.3). */
@Module
@InstallIn(SingletonComponent::class)
abstract class CloudModule {

    @Binds
    @Singleton
    abstract fun bindCloudLlmDataSource(impl: GeminiRestCloudLlmDataSource): CloudLlmDataSource

    companion object {

        /** Um único cliente (pool de conexões OkHttp) para todo o app; HTTPS obrigatório. */
        @Provides
        @Singleton
        fun provideHttpClient(): HttpClient = createGeminiHttpClient()
    }
}
