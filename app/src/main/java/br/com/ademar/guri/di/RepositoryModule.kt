package br.com.ademar.guri.di

import br.com.ademar.guri.data.repository.HybridAssistantRepositoryImpl
import br.com.ademar.guri.domain.logic.MarkdownResponseSanitizer
import br.com.ademar.guri.domain.logic.OfflineIntentParser
import br.com.ademar.guri.domain.logic.RegexOfflineIntentParser
import br.com.ademar.guri.domain.logic.ResponseSanitizer
import br.com.ademar.guri.domain.repository.HybridAssistantRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Repositório híbrido e lógica pura de domínio usada no roteamento (Requisito 17.3).
 *
 * - [HybridAssistantRepository] → [HybridAssistantRepositoryImpl], `@Singleton` porque guarda o
 *   estado da `FallbackPolicy` (modo ativo) e o `Mutex` que serializa os pedidos.
 * - [ResponseSanitizer] e [OfflineIntentParser] vêm do módulo `:domain`, que é Kotlin puro e não
 *   usa `@Inject`; por isso são fornecidos via `@Provides`.
 *
 * `Clock` NÃO é vinculado aqui: já está em [TimeModule] (`Clock` → `AndroidClock`); vinculá-lo de
 * novo geraria binding duplicado no Dagger.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindHybridAssistantRepository(impl: HybridAssistantRepositoryImpl): HybridAssistantRepository

    companion object {

        @Provides
        @Singleton
        fun provideResponseSanitizer(): ResponseSanitizer = MarkdownResponseSanitizer()

        @Provides
        @Singleton
        fun provideOfflineIntentParser(): OfflineIntentParser = RegexOfflineIntentParser()
    }
}
