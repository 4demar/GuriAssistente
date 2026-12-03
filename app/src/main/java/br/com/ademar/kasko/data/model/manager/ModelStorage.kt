package br.com.ademar.kasko.data.model.manager

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import javax.inject.Inject

/** Leitura do arquivo escolhido no seletor do SAF. Isola o `ContentResolver` para testes na JVM. */
interface ModelFileSource {
    /** Abre o conteúdo de [uri] para leitura. Falhas de acesso lançam `IOException`. */
    fun openInputStream(uri: String): InputStream

    /** Tamanho em bytes informado pelo provedor (`OpenableColumns.SIZE`), ou `null` se desconhecido. */
    fun querySize(uri: String): Long?
}

/** Armazenamento interno dos Local_Model_Files (`filesDir/models`). */
interface StorageInfo {
    val modelsDir: File

    /** Espaço livre, em bytes, no volume de [modelsDir] (12.5). */
    fun freeBytes(): Long
}

class ContentResolverModelFileSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : ModelFileSource {

    override fun openInputStream(uri: String): InputStream =
        context.contentResolver.openInputStream(Uri.parse(uri))
            ?: throw FileNotFoundException("content provider returned no stream")

    override fun querySize(uri: String): Long? = runCatching {
        context.contentResolver.query(Uri.parse(uri), arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0).takeIf { it >= 0 } else null
        }
    }.getOrNull()
}

class FilesDirStorageInfo @Inject constructor(
    @ApplicationContext private val context: Context,
) : StorageInfo {

    override val modelsDir: File get() = File(context.filesDir, MODELS_DIR)

    override fun freeBytes(): Long = StatFs(context.filesDir.path).availableBytes

    private companion object {
        const val MODELS_DIR = "models"
    }
}
