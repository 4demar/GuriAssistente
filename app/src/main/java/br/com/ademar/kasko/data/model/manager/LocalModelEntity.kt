package br.com.ademar.kasko.data.model.manager

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Local_Model_File importado (Requisito 12.9). O modelo ativo não é guardado aqui:
 * vem de `active_model_id` no DataStore de configurações.
 */
@Entity(tableName = "local_models")
data class LocalModelEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "imported_at_millis") val importedAtMillis: Long,
    val path: String,
)
