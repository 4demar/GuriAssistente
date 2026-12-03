package br.com.ademar.kasko.di

import android.content.Context
import br.com.ademar.kasko.core.log.SafeLogger
import br.com.ademar.kasko.domain.voice.SttEngine
import br.com.ademar.kasko.domain.voice.TtsEngine
import br.com.ademar.kasko.domain.voice.WakeWordDetector
import br.com.ademar.kasko.voice.service.AndroidWakeWordServiceController
import br.com.ademar.kasko.voice.service.WakeWordServiceController
import br.com.ademar.kasko.voice.stt.AndroidSttEngine
import br.com.ademar.kasko.voice.tts.AndroidTtsEngine
import br.com.ademar.kasko.voice.wakeword.SpeechWakeWordDetector
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Liga as interfaces de voz do domínio às implementações Android (Requisito 17.3).
 *
 * Todas são singletons: o `WakeWordForegroundService` e a UI compartilham o mesmo detector
 * (que expõe `pause()`/`resume()` no tipo concreto), e há um único motor de TTS e de STT.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class VoiceModule {

    @Binds
    @Singleton
    abstract fun bindTtsEngine(impl: AndroidTtsEngine): TtsEngine

    @Binds
    @Singleton
    abstract fun bindSttEngine(impl: AndroidSttEngine): SttEngine

    @Binds
    @Singleton
    abstract fun bindWakeWordDetector(impl: SpeechWakeWordDetector): WakeWordDetector

    @Binds
    @Singleton
    abstract fun bindWakeWordServiceController(impl: AndroidWakeWordServiceController): WakeWordServiceController

    companion object {

        @Provides
        @Singleton
        fun provideAndroidSttEngine(
            @ApplicationContext context: Context,
            logger: SafeLogger,
        ): AndroidSttEngine = AndroidSttEngine(context, logger)

        @Provides
        @Singleton
        fun provideSpeechWakeWordDetector(
            @ApplicationContext context: Context,
            logger: SafeLogger,
        ): SpeechWakeWordDetector = SpeechWakeWordDetector(context, logger)
    }
}
