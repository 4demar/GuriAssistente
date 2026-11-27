package br.com.ademar.guri.data.memory.room

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import br.com.ademar.guri.data.model.manager.LocalModelDao
import br.com.ademar.guri.data.model.manager.LocalModelEntity

@Database(
    entities = [MessageEntity::class, LocalModelEntity::class],
    version = GuriDatabase.VERSION,
    exportSchema = true,
)
abstract class GuriDatabase : RoomDatabase() {

    abstract fun messageDao(): MessageDao

    abstract fun localModelDao(): LocalModelDao

    companion object {
        const val VERSION = 1
        const val NAME = "guri.db"

        /**
         * Migrações explícitas entre versões do esquema (esquemas exportados em `app/schemas`).
         * `fallbackToDestructiveMigration` não é usado: uma migração ausente gera
         * `IllegalStateException`, tratada em [open] como banco ilegível.
         */
        val MIGRATIONS: Array<Migration> = emptyArray()

        /**
         * Abre o banco e força a abertura do arquivo já aqui, para que dados ilegíveis
         * apareçam agora e não na primeira consulta. Se a abertura lançar [SQLiteException]
         * (arquivo corrompido) ou [IllegalStateException] (esquema divergente ou migração
         * ausente), apaga o arquivo e recria o banco vazio (Requisito 10.7).
         *
         * Faz E/S de disco: chamar fora da thread principal.
         *
         * @param onReset chamado com a causa quando o banco é apagado e recriado.
         */
        fun open(
            context: Context,
            name: String = NAME,
            onReset: (Throwable) -> Unit = {},
        ): GuriDatabase {
            val appContext = context.applicationContext
            val first = build(appContext, name)
            return try {
                first.forceOpen()
            } catch (e: SQLiteException) {
                recreate(appContext, name, first, e, onReset)
            } catch (e: IllegalStateException) {
                recreate(appContext, name, first, e, onReset)
            }
        }

        private fun recreate(
            context: Context,
            name: String,
            broken: GuriDatabase,
            cause: Throwable,
            onReset: (Throwable) -> Unit,
        ): GuriDatabase {
            runCatching { broken.close() }
            context.deleteDatabase(name)
            onReset(cause)
            return build(context, name).forceOpen()
        }

        private fun build(context: Context, name: String): GuriDatabase =
            Room.databaseBuilder(context, GuriDatabase::class.java, name)
                .addMigrations(*MIGRATIONS)
                .build()

        private fun GuriDatabase.forceOpen(): GuriDatabase = apply {
            openHelper.writableDatabase
        }
    }
}
