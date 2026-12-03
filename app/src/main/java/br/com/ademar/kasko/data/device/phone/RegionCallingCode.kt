package br.com.ademar.kasko.data.device.phone

import android.content.Context
import android.telephony.TelephonyManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject

/** Código de chamada internacional da região do dispositivo, só dígitos (ex.: "55"). */
fun interface RegionCallingCodeProvider {
    fun countryCallingCode(): String
}

/**
 * Região do dispositivo para 8.11, em ordem: país da rede móvel, país do SIM e país do
 * `Locale` padrão. O primeiro ISO conhecido em [CountryCallingCodes] vence; sem nenhum,
 * usa [CountryCallingCodes.DEFAULT] ("55", Brasil, público-alvo do app).
 */
class AndroidRegionCallingCodeProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) : RegionCallingCodeProvider {

    override fun countryCallingCode(): String {
        val telephony = try {
            context.getSystemService(TelephonyManager::class.java)
        } catch (_: RuntimeException) {
            null
        }
        return CountryCallingCodes.resolve(
            listOf(
                { telephony?.networkCountryIso },
                { telephony?.simCountryIso },
                { Locale.getDefault().country },
            ).map { read ->
                try {
                    read()
                } catch (_: RuntimeException) {
                    null
                }
            },
        )
    }
}

/**
 * Tabela ISO 3166-1 alfa-2 → código de chamada (ITU-T E.164), em Kotlin puro.
 *
 * Cobre o Brasil, a lusofonia, as Américas e os países mais comuns; um país fora da tabela
 * cai no próximo candidato e, por fim, em [DEFAULT]. Números com "+" ou "00" já trazem o
 * código do país e não dependem desta tabela.
 */
object CountryCallingCodes {

    const val DEFAULT = "55"

    private val CODES: Map<String, String> = mapOf(
        // Brasil e lusofonia
        "BR" to "55", "PT" to "351", "AO" to "244", "MZ" to "258", "CV" to "238",
        "GW" to "245", "ST" to "239", "TL" to "670",
        // América do Norte (NANP)
        "US" to "1", "CA" to "1", "PR" to "1", "DO" to "1",
        // América Latina
        "AR" to "54", "UY" to "598", "PY" to "595", "CL" to "56", "BO" to "591", "PE" to "51",
        "CO" to "57", "VE" to "58", "EC" to "593", "MX" to "52", "CR" to "506", "PA" to "507",
        "GT" to "502", "CU" to "53",
        // Europa
        "ES" to "34", "FR" to "33", "DE" to "49", "IT" to "39", "GB" to "44", "IE" to "353",
        "NL" to "31", "BE" to "32", "CH" to "41", "AT" to "43", "LU" to "352", "PL" to "48",
        "SE" to "46", "NO" to "47", "DK" to "45", "FI" to "358", "GR" to "30", "RU" to "7",
        "UA" to "380", "RO" to "40", "CZ" to "420", "HU" to "36",
        // Outros
        "JP" to "81", "CN" to "86", "KR" to "82", "IN" to "91", "AU" to "61", "NZ" to "64",
        "ZA" to "27", "IL" to "972", "AE" to "971", "TR" to "90",
    )

    /** Código do país [iso] (sem diferenciar maiúsculas), ou null se vazio/desconhecido. */
    fun forIso(iso: String?): String? = iso?.trim()?.uppercase(Locale.ROOT)?.let { CODES[it] }

    /** Primeiro ISO conhecido em [isoCandidates], senão [DEFAULT]. */
    fun resolve(isoCandidates: List<String?>): String =
        isoCandidates.firstNotNullOfOrNull(::forIso) ?: DEFAULT
}
