package br.com.ademar.kasko.di

import br.com.ademar.kasko.domain.repository.ApiKeyStore
import br.com.ademar.kasko.domain.repository.CloudLlmDataSource
import br.com.ademar.kasko.domain.repository.ConversationMemory
import br.com.ademar.kasko.domain.repository.HybridAssistantRepository
import br.com.ademar.kasko.domain.repository.LocalLlmDataSource
import br.com.ademar.kasko.domain.repository.ModelManager
import br.com.ademar.kasko.domain.repository.SettingsRepository
import br.com.ademar.kasko.domain.usecase.AcceptPrivacyNoticeUseCase
import br.com.ademar.kasko.domain.usecase.ClearConversationUseCase
import br.com.ademar.kasko.domain.usecase.DeleteModelUseCase
import br.com.ademar.kasko.domain.usecase.ImportModelUseCase
import br.com.ademar.kasko.domain.usecase.ObserveAssistantModeUseCase
import br.com.ademar.kasko.domain.usecase.ObserveConversationUseCase
import br.com.ademar.kasko.domain.usecase.ObserveLocalModelLoadingUseCase
import br.com.ademar.kasko.domain.usecase.ObserveModelsUseCase
import br.com.ademar.kasko.domain.usecase.ObserveSettingsUseCase
import br.com.ademar.kasko.domain.usecase.ObserveApiKeyStateUseCase
import br.com.ademar.kasko.domain.usecase.RemoveApiKeyUseCase
import br.com.ademar.kasko.domain.usecase.RevealApiKeyUseCase
import br.com.ademar.kasko.domain.usecase.SaveApiKeyUseCase
import br.com.ademar.kasko.domain.usecase.SendMessageUseCase
import br.com.ademar.kasko.domain.usecase.SetActiveModelUseCase
import br.com.ademar.kasko.domain.usecase.SetBackgroundListeningUseCase
import br.com.ademar.kasko.domain.usecase.SetForcedOfflineUseCase
import br.com.ademar.kasko.domain.usecase.SetWakeWordEnabledUseCase
import br.com.ademar.kasko.domain.usecase.TestApiKeyUseCase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Casos de uso do `:domain` (Requisito 17.3). O módulo de domínio é Kotlin puro e não usa
 * `@Inject`, então cada caso de uso é fornecido aqui via `@Provides`. Sem escopo: são classes
 * sem estado que só delegam a repositórios já `@Singleton`.
 */
@Module
@InstallIn(SingletonComponent::class)
object UseCaseModule {

    @Provides
    fun provideSendMessage(repository: HybridAssistantRepository) = SendMessageUseCase(repository)

    @Provides
    fun provideClearConversation(memory: ConversationMemory) = ClearConversationUseCase(memory)

    @Provides
    fun provideObserveConversation(memory: ConversationMemory) = ObserveConversationUseCase(memory)

    @Provides
    fun provideObserveAssistantMode(repository: HybridAssistantRepository) =
        ObserveAssistantModeUseCase(repository)

    @Provides
    fun provideObserveLocalModelLoading(repository: HybridAssistantRepository) =
        ObserveLocalModelLoadingUseCase(repository)

    @Provides
    fun provideSaveApiKey(store: ApiKeyStore) = SaveApiKeyUseCase(store)

    @Provides
    fun provideTestApiKey(store: ApiKeyStore, cloud: CloudLlmDataSource) = TestApiKeyUseCase(store, cloud)

    @Provides
    fun provideRemoveApiKey(store: ApiKeyStore) = RemoveApiKeyUseCase(store)

    @Provides
    fun provideObserveApiKeyState(store: ApiKeyStore) = ObserveApiKeyStateUseCase(store)

    @Provides
    fun provideRevealApiKey(store: ApiKeyStore) = RevealApiKeyUseCase(store)

    @Provides
    fun provideImportModel(modelManager: ModelManager) = ImportModelUseCase(modelManager)

    @Provides
    fun provideObserveModels(modelManager: ModelManager) = ObserveModelsUseCase(modelManager)

    @Provides
    fun provideObserveSettings(settings: SettingsRepository) = ObserveSettingsUseCase(settings)

    @Provides
    fun provideSetActiveModel(modelManager: ModelManager) = SetActiveModelUseCase(modelManager)

    @Provides
    fun provideDeleteModel(modelManager: ModelManager) = DeleteModelUseCase(modelManager)

    @Provides
    fun provideSetForcedOffline(
        settings: SettingsRepository,
        repository: HybridAssistantRepository,
        local: LocalLlmDataSource,
    ) = SetForcedOfflineUseCase(settings, repository, local)

    @Provides
    fun provideAcceptPrivacyNotice(settings: SettingsRepository) = AcceptPrivacyNoticeUseCase(settings)

    @Provides
    fun provideSetWakeWordEnabled(settings: SettingsRepository) = SetWakeWordEnabledUseCase(settings)

    @Provides
    fun provideSetBackgroundListening(settings: SettingsRepository) = SetBackgroundListeningUseCase(settings)
}
