package br.com.ademar.kasko.data.connectivity

import android.annotation.SuppressLint
import android.net.NetworkCapabilities
import br.com.ademar.kasko.domain.model.NetworkStatus
import br.com.ademar.kasko.domain.model.NetworkType

/**
 * Retrato das capacidades de uma rede, sem tipos Android, para que o mapeamento
 * seja testável na JVM.
 */
internal data class CapabilitiesSnapshot(
    val wifi: Boolean = false,
    val cellular: Boolean = false,
    val ethernet: Boolean = false,
    /** Qualquer outro transporte (Bluetooth, USB, LoWPAN, satélite...). */
    val otherTransport: Boolean = false,
    val internet: Boolean = false,
    val validated: Boolean = false,
)

/**
 * Converte as capacidades da rede padrão em [NetworkStatus].
 *
 * Regras:
 * - Sem rede (`null`) → `NONE`, `validated = false` (8.6).
 * - Prioridade de transporte: Wi-Fi > celular > Ethernet > outros. Uma VPN herda os
 *   transportes da rede subjacente, então é classificada por eles.
 * - Ethernet e outros transportes com `NET_CAPABILITY_INTERNET` são reportados como
 *   `WIFI`: o domínio só conhece WIFI/CELLULAR/NONE, e para o usuário essas redes se
 *   comportam como uma conexão local não móvel. Informar `NONE` seria falso.
 * - Transporte desconhecido sem capacidade de internet → `NONE`.
 * - `validated` exige `NET_CAPABILITY_VALIDATED` e nunca é `true` quando o tipo é `NONE`.
 */
internal object NetworkStatusMapper {

    val NONE = NetworkStatus(NetworkType.NONE, validated = false)

    fun map(snapshot: CapabilitiesSnapshot?): NetworkStatus {
        if (snapshot == null) return NONE
        val type = when {
            snapshot.wifi -> NetworkType.WIFI
            snapshot.cellular -> NetworkType.CELLULAR
            snapshot.ethernet -> NetworkType.WIFI
            snapshot.otherTransport && snapshot.internet -> NetworkType.WIFI
            else -> NetworkType.NONE
        }
        if (type == NetworkType.NONE) return NONE
        return NetworkStatus(type, validated = snapshot.validated)
    }

    fun snapshotOf(caps: NetworkCapabilities?): CapabilitiesSnapshot? {
        if (caps == null) return null
        val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val cellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val ethernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val other = OTHER_TRANSPORTS.any { caps.hasTransport(it) }
        return CapabilitiesSnapshot(
            wifi = wifi,
            cellular = cellular,
            ethernet = ethernet,
            otherTransport = other,
            internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        )
    }

    fun map(caps: NetworkCapabilities?): NetworkStatus = map(snapshotOf(caps))

    // Constantes inteiras embutidas na compilação; em versões antigas `hasTransport`
    // apenas retorna false para transportes que o sistema não conhece.
    @SuppressLint("InlinedApi")
    private val OTHER_TRANSPORTS = intArrayOf(
        NetworkCapabilities.TRANSPORT_BLUETOOTH,
        NetworkCapabilities.TRANSPORT_WIFI_AWARE,
        NetworkCapabilities.TRANSPORT_LOWPAN,
        NetworkCapabilities.TRANSPORT_USB,
        NetworkCapabilities.TRANSPORT_THREAD,
        NetworkCapabilities.TRANSPORT_SATELLITE,
    )
}
