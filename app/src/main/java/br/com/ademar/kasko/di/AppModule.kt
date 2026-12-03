package br.com.ademar.kasko.di

import br.com.ademar.kasko.BuildConfig
import br.com.ademar.kasko.core.coroutines.DefaultDispatcherProvider
import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import br.com.ademar.kasko.core.log.AndroidLogSink
import br.com.ademar.kasko.core.log.SafeLogger
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDispatcherProvider(): DispatcherProvider = DefaultDispatcherProvider()

    @Provides
    @Singleton
    fun provideSafeLogger(): SafeLogger =
        SafeLogger(isDebugBuild = BuildConfig.DEBUG, sink = AndroidLogSink)
}
