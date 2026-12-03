package br.com.ademar.kasko.domain.repository

import br.com.ademar.kasko.domain.model.NetworkStatus
import kotlinx.coroutines.flow.StateFlow

interface ConnectivityMonitor {
    /** true quando há rede com internet validada pelo sistema (6.1). */
    val isValidatedInternet: StateFlow<Boolean>

    /** Tipo (WIFI, CELLULAR, NONE) + validated. */
    fun currentStatus(): NetworkStatus
}
