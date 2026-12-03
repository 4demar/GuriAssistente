package br.com.ademar.kasko.testutil

import java.nio.file.AccessDeniedException
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.Path

/**
 * FileSystem de teste para o OkioStorage do DataStore.
 *
 * No Windows, antivírus/indexador podem segurar por alguns milissegundos o arquivo recém-gravado,
 * e o rename `.tmp -> destino` falha com AccessDeniedException. Aqui o move é repetido algumas
 * vezes; no Android/Linux o primeiro move já funciona. O formato dos arquivos não muda.
 */
object WindowsTolerantFileSystem : ForwardingFileSystem(FileSystem.SYSTEM) {
    private const val MAX_ATTEMPTS = 40
    private const val RETRY_DELAY_MS = 25L

    override fun atomicMove(source: Path, target: Path) {
        var attempt = 0
        while (true) {
            try {
                return super.atomicMove(source, target)
            } catch (e: AccessDeniedException) {
                if (++attempt >= MAX_ATTEMPTS) throw e
                Thread.sleep(RETRY_DELAY_MS)
            }
        }
    }
}
