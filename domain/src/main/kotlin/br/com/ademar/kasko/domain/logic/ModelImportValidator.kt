package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.ImportPrecheck
import java.util.Locale

/**
 * Verificações prévias de importação de modelo local, executadas antes de criar qualquer arquivo
 * (Requisitos 12.3, 12.4, 12.5, 15.2, 15.3, 15.4).
 *
 * Ordem: extensão → tamanho máximo → espaço livre → alerta de tamanho → aceite.
 */
object ModelImportValidator {
    const val MAX_BYTES = 1_610_612_736L       // 1,5 GiB
    const val WARN_BYTES = 1_288_490_189L      // 1,2 GiB (1,2 × 1024³, arredondado para baixo)
    const val FREE_SPACE_MARGIN = 209_715_200L // 200 MiB

    private val ACCEPTED_EXTENSIONS = listOf(".task", ".bin")

    fun precheck(fileName: String, sizeBytes: Long, freeBytes: Long): ImportPrecheck {
        val lower = fileName.lowercase(Locale.ROOT)
        if (ACCEPTED_EXTENSIONS.none { lower.endsWith(it) }) return ImportPrecheck.InvalidExtension
        if (sizeBytes > MAX_BYTES) return ImportPrecheck.TooLarge
        val required = sizeBytes + FREE_SPACE_MARGIN
        if (freeBytes < required) return ImportPrecheck.InsufficientSpace(required)
        if (sizeBytes > WARN_BYTES) return ImportPrecheck.RequiresSizeConfirmation
        return ImportPrecheck.Accept
    }
}
