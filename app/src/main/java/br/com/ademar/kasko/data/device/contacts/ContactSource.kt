package br.com.ademar.kasko.data.device.contacts

import android.content.Context
import android.provider.ContactsContract
import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Um número de telefone de um contato, como está gravado na agenda. */
data class ContactPhone(val displayName: String, val number: String)

/**
 * Fonte dos números dos contatos do dispositivo.
 *
 * Pode lançar `SecurityException` se `READ_CONTACTS` for revogada durante a consulta;
 * quem chama ([ContactResolver]) trata.
 */
fun interface ContactSource {
    suspend fun phones(): List<ContactPhone>
}

/**
 * Lê `ContactsContract.CommonDataKinds.Phone` (nome de exibição + número) em [DispatcherProvider.io].
 *
 * A comparação sem acentos é feita em Kotlin ([ContactMatcher]), porque o SQLite do provedor
 * não ignora acentos; por isso a consulta traz todos os números e o filtro é feito em memória.
 */
class AndroidContactSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatchers: DispatcherProvider,
) : ContactSource {

    override suspend fun phones(): List<ContactPhone> = withContext(dispatchers.io) {
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        val cursor = context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            null,
            null,
            null,
        ) ?: return@withContext emptyList()
        cursor.use {
            val nameIndex = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numberIndex = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            if (nameIndex < 0 || numberIndex < 0) return@withContext emptyList()
            buildList {
                while (it.moveToNext()) {
                    val name = it.getString(nameIndex)
                    val number = it.getString(numberIndex)
                    if (!name.isNullOrBlank() && !number.isNullOrBlank()) add(ContactPhone(name, number))
                }
            }
        }
    }
}
