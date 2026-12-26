package com.onet.vpn.vpn

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class NetworkHandoverMonitor(
    private val connectivityManager: ConnectivityManager,
    private val scope: CoroutineScope,
    private val onUnderlyingNetworksChanged: (Array<Network>?) -> Unit,
    private val onNetworkStatusChanged: (label: String, warning: String?) -> Unit,
    private val onHandover: (Network) -> Unit
) {
    private var upstream: Network? = null
    private var handoverJob: Job? = null
    private var registered = false

    private val request: NetworkRequest by lazy {
        NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
            .build()
    }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val previous = upstream
            upstream = network
            onUnderlyingNetworksChanged(arrayOf(network))
            updateStatus(network)

            if (previous != null && previous != network) {
                scheduleHandover(network)
            }
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            if (upstream == null || upstream == network) {
                upstream = network
                onUnderlyingNetworksChanged(arrayOf(network))
                onNetworkStatusChanged(
                    describeCapabilities(networkCapabilities),
                    detectWarning(networkCapabilities)
                )
            }
        }

        override fun onLost(network: Network) {
            if (upstream == network) {
                upstream = null
                onUnderlyingNetworksChanged(null)
                onNetworkStatusChanged("Sem conexão", "Rede física perdida. Aguardando reconexão...")
            }
        }
    }

    fun register(initialUpstream: Network? = null) {
        if (registered) return
        upstream = initialUpstream
        runCatching {
            connectivityManager.requestNetwork(request, callback)
            registered = true
        }
    }

    fun unregister() {
        handoverJob?.cancel()
        handoverJob = null
        upstream = null
        if (!registered) return
        registered = false
        runCatching {
            connectivityManager.unregisterNetworkCallback(callback)
        }
    }

    private fun scheduleHandover(network: Network) {
        handoverJob?.cancel()
        handoverJob = scope.launch(Dispatchers.IO) {
            try {
                delay(HANDOVER_DEBOUNCE_MS)
                onHandover(network)
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    private fun updateStatus(network: Network) {
        val caps = connectivityManager.getNetworkCapabilities(network)
        onNetworkStatusChanged(describeCapabilities(caps), detectWarning(caps))
    }

    companion object {
        private const val HANDOVER_DEBOUNCE_MS = 1000L

        /**
         * Returns the best active non-VPN physical network (Wi-Fi, Cellular, Ethernet).
         * Prefers validated networks, falling back to any non-VPN internet network.
         */
        @Suppress("DEPRECATION")
        fun findPhysicalNetwork(cm: ConnectivityManager): Network? {
            val active = cm.activeNetwork
            if (active != null) {
                val activeCaps = cm.getNetworkCapabilities(active)
                if (activeCaps != null && !activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    return active
                }
            }

            var fallback: Network? = null
            for (net in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                    return net
                }
                if (fallback == null) {
                    fallback = net
                }
            }
            return fallback
        }

        fun currentNetworkLabel(cm: ConnectivityManager): String {
            val net = findPhysicalNetwork(cm) ?: cm.activeNetwork ?: return "Sem rede"
            return describeCapabilities(cm.getNetworkCapabilities(net))
        }

        fun currentNetworkWarning(cm: ConnectivityManager): String? {
            val net = findPhysicalNetwork(cm) ?: return "Nenhuma rede física ativa (Wi-Fi ou Dados Móveis)."
            return detectWarning(cm.getNetworkCapabilities(net))
        }

        fun describeCapabilities(caps: NetworkCapabilities?): String {
            if (caps == null) return "Offline"
            return when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Dados Móveis"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "Túnel VPN"
                else -> "Rede Ativa"
            }
        }

        fun detectWarning(caps: NetworkCapabilities?): String? {
            if (caps == null) return "Sem conectividade de rede."
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)) {
                return "Portal cativo detectado na rede (${describeCapabilities(caps)}). A operadora pode estar exigindo login ou bloqueando tráfego externo."
            }
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            ) {
                return "Rede ${describeCapabilities(caps)} sem internet validada pelo Android. Se a VPN não responder, verifique o plano/sinal ou teste no Wi-Fi."
            }
            return null
        }
    }
}
