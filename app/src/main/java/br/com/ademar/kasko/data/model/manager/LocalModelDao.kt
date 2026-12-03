package br.com.ademar.kasko.data.model.manager

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalModelDao {

    /** Modelos importados, do mais antigo para o mais recente. */
    @Query("SELECT * FROM local_models ORDER BY imported_at_millis ASC, id ASC")
    fun observeAll(): Flow<List<LocalModelEntity>>

    @Query("SELECT * FROM local_models ORDER BY imported_at_millis ASC, id ASC")
    suspend fun getAll(): List<LocalModelEntity>

    @Query("SELECT * FROM local_models WHERE id = :id")
    suspend fun getById(id: String): LocalModelEntity?

    @Upsert
    suspend fun upsert(entity: LocalModelEntity)

    /** Retorna o número de linhas removidas (0 se o id não existir). */
    @Query("DELETE FROM local_models WHERE id = :id")
    suspend fun deleteById(id: String): Int
}
