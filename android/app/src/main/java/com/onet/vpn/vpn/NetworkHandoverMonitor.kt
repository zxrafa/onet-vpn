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
    private val onNetworkLabelChanged: (String) -> Unit,
    private val onHandover: () -> Unit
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
            updateLabel(network)

            if (previous != null && previous != network) {
                scheduleHandover()
            }
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            onUnderlyingNetworksChanged(arrayOf(network))
            onNetworkLabelChanged(describeCapabilities(networkCapabilities))
        }

        override fun onLost(network: Network) {
            if (upstream == network) {
                upstream = null
                onUnderlyingNetworksChanged(null)
                onNetworkLabelChanged("Sem conexão")
            }
        }
    }

    fun register() {
        if (registered) return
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

    private fun scheduleHandover() {
        handoverJob?.cancel()
        handoverJob = scope.launch(Dispatchers.IO) {
            try {
                delay(HANDOVER_DEBOUNCE_MS)
                onHandover()
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    private fun updateLabel(network: Network) {
        val caps = connectivityManager.getNetworkCapabilities(network)
        onNetworkLabelChanged(describeCapabilities(caps))
    }

    companion object {
        private const val HANDOVER_DEBOUNCE_MS = 1000L

        fun currentNetworkLabel(cm: ConnectivityManager): String {
            val active = cm.activeNetwork ?: return "Sem rede"
            return describeCapabilities(cm.getNetworkCapabilities(active))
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
    }
}
