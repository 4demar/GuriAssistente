package br.com.ademar.guri.di

import br.com.ademar.guri.BuildConfig
import br.com.ademar.guri.core.coroutines.DefaultDispatcherProvider
import br.com.ademar.guri.core.coroutines.DispatcherProvider
import br.com.ademar.guri.core.log.AndroidLogSink
import br.com.ademar.guri.core.log.SafeLogger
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
