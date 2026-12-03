package br.com.ademar.kasko.domain.repository

import br.com.ademar.kasko.domain.model.ImportPrecheck
import br.com.ademar.kasko.domain.model.LocalModelInfo
import kotlinx.coroutines.flow.Flow

interface ModelManager {
    val models: Flow<List<LocalModelInfo>>
    val activeModel: Flow<LocalModelInfo?>

    /** Verificações antes de criar qualquer arquivo (12.3–12.5, 15.3). */
    suspend fun precheck(file: SelectedFile, freeBytes: Long): ImportPrecheck

    /** Cópia + validação; cancelar o coletor cancela a importação e apaga o arquivo parcial (12.8). */
    fun import(source: SelectedFile): Flow<ImportProgress>

    suspend fun setActive(id: String)
    suspend fun delete(id: String)
    fun activeModelPath(): String?
}

/** Arquivo escolhido no seletor do SAF; `uri` é a representação textual do content URI. */
data class SelectedFile(val uri: String, val fileName: String, val sizeBytes: Long)

sealed interface ImportProgress {
    /** `percent` em 0..100 (12.2). */
    data class Copying(val percent: Int) : ImportProgress
    data object Validating : ImportProgress
    data class Done(val model: LocalModelInfo) : ImportProgress
    data class Failed(val reason: ImportFailureReason) : ImportProgress
    data object Cancelled : ImportProgress
}

/** Motivos de falha exibidos ao usuário (12.7, 12.8). */
enum class ImportFailureReason { COPY_FAILED, INCOMPATIBLE, CORRUPTED, VALIDATION_TIMEOUT }
