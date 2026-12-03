package br.com.ademar.kasko.domain.usecase

import br.com.ademar.kasko.domain.model.ImportPrecheck
import br.com.ademar.kasko.domain.repository.ImportProgress
import br.com.ademar.kasko.domain.repository.ModelManager
import br.com.ademar.kasko.domain.repository.SelectedFile
import kotlinx.coroutines.flow.Flow

/**
 * Importação de um Local_Model_File (12.2–12.8).
 *
 * [precheck] roda as verificações sem criar arquivos (12.3–12.5, 15.3); [invoke] faz a cópia e
 * a validação. Cancelar o coletor cancela a importação e apaga o arquivo parcial (12.8).
 */
class ImportModelUseCase(private val modelManager: ModelManager) {
    suspend fun precheck(file: SelectedFile, freeBytes: Long): ImportPrecheck =
        modelManager.precheck(file, freeBytes)

    operator fun invoke(file: SelectedFile): Flow<ImportProgress> = modelManager.import(file)
}