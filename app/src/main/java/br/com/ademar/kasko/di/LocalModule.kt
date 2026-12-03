package br.com.ademar.kasko.di

import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import br.com.ademar.kasko.data.local.mediapipe.LlmEngineFactory
import br.com.ademar.kasko.data.local.mediapipe.LocalModelConfig
import br.com.ademar.kasko.data.local.mediapipe.MediaPipeLlmEngineFactory
import br.com.ademar.kasko.data.local.mediapipe.MediaPipeLocalLlmDataSource
import br.com.ademar.kasko.data.model.manager.ContentResolverModelFileSource
import br.com.ademar.kasko.data.model.manager.FilesDirStorageInfo
import br.com.ademar.kasko.data.model.manager.ModelFileSource
import br.com.ademar.kasko.data.model.manager.ModelManagerImpl
import br.com.ademar.kasko.data.model.manager.StorageInfo
import br.com.ademar.kasko.domain.repository.LocalLlmDataSource
import br.com.ademar.kasko.domain.repository.ModelManager
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Modelo local: motor MediaPipe, fonte de dados local e gerenciador de modelos
 * (Requisitos 7.4, 17.3).
 *
 * [LocalLlmDataSource] precisa ser único no processo: guarda o motor carregado e recebe
 * `onTrimMemory` da `KaskoApplication`. Por isso é provido com `@Singleton`. O ciclo
 * [MediaPipeLocalLlmDataSource] → [ModelManager] → [LocalLlmDataSource] é quebrado em
 * [ModelManagerImpl] com `dagger.Lazy`.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class LocalModule {

    @Binds
    abstract fun bindLlmEngineFactory(impl: MediaPipeLlmEngineFactory): LlmEngineFactory

    @Binds
    abstract fun bindModelManager(impl: ModelManagerImpl): ModelManager

    @Binds
    abstract fun bindModelFileSource(impl: ContentResolverModelFileSource): ModelFileSource

    @Binds
    abstract fun bindStorageInfo(impl: FilesDirStorageInfo): StorageInfo

    companion object {
        @Provides
        @Singleton
        fun provideLocalLlmDataSource(
            engineFactory: LlmEngineFactory,
            modelManager: ModelManager,
            dispatchers: DispatcherProvider,
        ): LocalLlmDataSource = MediaPipeLocalLlmDataSource(
            engineFactory = engineFactory,
            modelManager = modelManager,
            dispatchers = dispatchers,
            config = LocalModelConfig(),
        )
    }
}
