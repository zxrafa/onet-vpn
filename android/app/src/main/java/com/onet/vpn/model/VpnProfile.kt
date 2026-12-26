package com.onet.vpn.model

import java.util.UUID

data class VpnProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val serverAddress: String,
    val port: Int,
    val uuid: String,
    val wsPath: String = "/ws",
    val wsHost: String = "",
    val sni: String = "",
    val tlsEnabled: Boolean = true,
    val allowInsecure: Boolean = false,
    val pinnedPeerCertSha256: String = "",
    val fingerprint: String = DEFAULT_FINGERPRINT,
    val transport: String = "ws",
    val flow: String = "",
    val mtu: Int = DEFAULT_MTU,
    val primaryDns: String = DEFAULT_PRIMARY_DNS,
    val secondaryDns: String = DEFAULT_SECONDARY_DNS,
    val dualStackIpv6: Boolean = true,
    val autoReconnect: Boolean = true
) {
    companion object {
        const val DEFAULT_MTU = 1400
        const val DEFAULT_PRIMARY_DNS = "1.1.1.1"
        const val DEFAULT_SECONDARY_DNS = "8.8.8.8"
        const val DEFAULT_IPV6_DNS = "2606:4700:4700::1111"
        // Compact 517-byte TLS ClientHello (fits in a single TCP segment on 4G/5G networks)
        const val DEFAULT_FINGERPRINT = "ios"
    }
}

sealed interface VpnState {
    data object Disconnected : VpnState
    data object Connecting : VpnState
    data object Connected : VpnState
    data object Reconnecting : VpnState
    data class Error(val message: String) : VpnState
}

data class VpnRuntimeStats(
    val pingMs: Long? = null,
    val isMeasuringPing: Boolean = false,
    val uplinkBytes: Long = 0L,
    val downlinkBytes: Long = 0L,
    val connectedSinceMs: Long? = null,
    val activeNetworkLabel: String = "Verificando...",
    val networkWarning: String? = null,
    val coreVersion: String = "",
    val lastEvent: String = "Pronto para conectar",
    val isRunningDiagnostic: Boolean = false,
    val diagnosticReport: String? = null
)
