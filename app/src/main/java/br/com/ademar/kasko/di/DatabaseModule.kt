package br.com.ademar.kasko.di

import android.content.Context
import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import br.com.ademar.kasko.core.log.SafeLogger
import br.com.ademar.kasko.data.memory.room.KaskoDatabase
import br.com.ademar.kasko.data.memory.room.MessageDao
import br.com.ademar.kasko.data.memory.room.RoomConversationMemory
import br.com.ademar.kasko.data.model.manager.LocalModelDao
import br.com.ademar.kasko.domain.repository.ConversationMemory
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DatabaseModule {

    @Binds
    @Singleton
    abstract fun bindConversationMemory(impl: RoomConversationMemory): ConversationMemory

    companion object {
        private const val TAG = "KaskoDatabase"

        /**
         * [KaskoDatabase.open] faz E/S de disco. O singleton é criado na primeira injeção;
         * quem injeta o banco (ou um DAO) deve fazê-lo fora da thread principal ou por
         * `Lazy`/`Provider`, para que a abertura aconteça num dispatcher de E/S.
         */
        @Provides
        @Singleton
        fun provideDatabase(
            @ApplicationContext context: Context,
            logger: SafeLogger,
        ): KaskoDatabase = KaskoDatabase.open(context) { cause ->
            logger.w(TAG, "Banco ilegível; apagado e recriado vazio", cause)
        }

        @Provides
        @Singleton
        fun provideMessageDao(database: KaskoDatabase): MessageDao = database.messageDao()

        @Provides
        @Singleton
        fun provideLocalModelDao(database: KaskoDatabase): LocalModelDao = database.localModelDao()

        @Provides
        @Singleton
        fun provideRoomConversationMemory(
            dao: MessageDao,
            dispatchers: DispatcherProvider,
            logger: SafeLogger,
        ): RoomConversationMemory = RoomConversationMemory(dao, dispatchers, logger)
    }
}
