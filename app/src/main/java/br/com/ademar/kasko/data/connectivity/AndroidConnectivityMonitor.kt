package br.com.ademar.kasko.data.connectivity

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import br.com.ademar.kasko.domain.model.NetworkStatus
import br.com.ademar.kasko.domain.repository.ConnectivityMonitor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Monitora a rede padrão do sistema via `registerDefaultNetworkCallback`.
 *
 * [isValidatedInternet] reflete `NET_CAPABILITY_VALIDATED` da rede padrão (6.1, 6.2).
 * [currentStatus] lê as capacidades atuais de `activeNetwork` em vez de confiar só no
 * valor em cache, para que um pedido logo após uma troca de rede veja o estado correto.
 *
 * O callback fica registrado durante toda a vida do processo (instância única).
 */
@Singleton
class AndroidConnectivityMonitor @Inject constructor(
    @ApplicationContext context: Context,
) : ConnectivityMonitor {

    private val connectivityManager: ConnectivityManager? =
        context.getSystemService(ConnectivityManager::class.java)

    private val validated = MutableStateFlow(false)

    @Volatile
    private var defaultNetwork: Network? = null

    override val isValidatedInternet: StateFlow<Boolean> = validated.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            defaultNetwork = network
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            defaultNetwork = network
            validated.value = NetworkStatusMapper.map(caps).validated
        }

        override fun onLost(network: Network) {
            // Só zera se a rede perdida ainda for a padrão conhecida.
            if (defaultNetwork == null || defaultNetwork == network) {
                defaultNetwork = null
                validated.value = false
            }
        }
    }

    init {
        validated.value = currentStatus().validated
        try {
            connectivityManager?.registerDefaultNetworkCallback(callback)
        } catch (_: RuntimeException) {
            // SecurityException ou limite de callbacks: segue com leituras sob demanda
            // em currentStatus(), sem atualização automática do fluxo.
        }
    }

    override fun currentStatus(): NetworkStatus {
        val status = readActiveStatus()
        validated.value = status.validated
        return status
    }

    private fun readActiveStatus(): NetworkStatus = try {
        val cm = connectivityManager
        val network = cm?.activeNetwork
        if (cm == null || network == null) {
            NetworkStatusMapper.NONE
        } else {
            NetworkStatusMapper.map(cm.getNetworkCapabilities(network))
        }
    } catch (_: RuntimeException) {
        NetworkStatusMapper.NONE
    }
}
