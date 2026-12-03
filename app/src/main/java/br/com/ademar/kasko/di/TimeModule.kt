package br.com.ademar.kasko.di

import br.com.ademar.kasko.core.time.AndroidClock
import br.com.ademar.kasko.domain.repository.Clock
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Liga o [Clock] do domínio ao relógio do Android. É o único `@Binds` de [Clock] no grafo:
 * o `RepositoryModule` (tarefa 14.13) não deve repeti-lo.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class TimeModule {

    @Binds
    abstract fun bindClock(impl: AndroidClock): Clock
}
