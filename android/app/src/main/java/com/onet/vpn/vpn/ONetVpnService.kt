package com.onet.vpn.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import com.onet.vpn.MainActivity
import com.onet.vpn.R
import com.onet.vpn.core.XrayConfigBuilder
import com.onet.vpn.data.ProfileRepository
import com.onet.vpn.model.VpnProfile
import com.onet.vpn.model.VpnState
import go.Seq
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean

class ONetVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()
    private val coreInitialized = AtomicBoolean(false)

    private var coreController: CoreController? = null
    private var vpnInterface: ParcelFileDescriptor? = null
    private var activeProfile: VpnProfile? = null
    private var networkMonitor: NetworkHandoverMonitor? = null
    private var statsJob: Job? = null
    private var isTunnelRunning = false

    private val coreCallback = object : CoreCallbackHandler {
        override fun startup(): Long {
            Log.i(TAG, "Xray-core started")
            return 0L
        }

        override fun shutdown(): Long {
            Log.i(TAG, "Xray-core stopped")
            return 0L
        }

        override fun onEmitStatus(status: Long, message: String?): Long {
            val safeMsg = message.orEmpty()
            Log.d(TAG, "Xray status=$status msg=$safeMsg")
            if (safeMsg.isNotBlank()) {
                VpnStateHolder.updateStats { it.copy(lastEvent = safeMsg) }
            }
            return 0L
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        initCoreEnvIfNeeded()
        val cm = getSystemService(ConnectivityManager::class.java)
        if (cm != null) {
            VpnStateHolder.updateStats {
                it.copy(activeNetworkLabel = NetworkHandoverMonitor.currentNetworkLabel(cm))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: SERVICE_INTERFACE
        when (action) {
            ACTION_DISCONNECT -> {
                serviceScope.launch {
                    disconnectInternal("Desconectado pelo usuário")
                    stopSelf()
                }
                return START_NOT_STICKY
            }

            ACTION_MEASURE_PING -> {
                serviceScope.launch { measurePingInternal() }
                return if (isTunnelRunning) START_STICKY else START_NOT_STICKY
            }

            ACTION_CONNECT, SERVICE_INTERFACE -> {
                startForegroundCompat(buildNotification("Conectando...", "Preparando túnel seguro"))
                serviceScope.launch {
                    connectInternal(isReconnect = false)
                }
                return START_STICKY
            }

            else -> return START_NOT_STICKY
        }
    }

    override fun onRevoke() {
        Log.w(TAG, "VPN permission revoked by system")
        serviceScope.launch {
            disconnectInternal("Permissão VPN revogada")
            stopSelf()
        }
        super.onRevoke()
    }

    override fun onDestroy() {
        unregisterNetworkMonitor()
        statsJob?.cancel()
        runCatching { coreController?.stopLoop() }
        runCatching { vpnInterface?.close() }
        vpnInterface = null
        isTunnelRunning = false
        if (VpnStateHolder.state.value !is VpnState.Error) {
            VpnStateHolder.setState(VpnState.Disconnected, "Serviço encerrado")
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun initCoreEnvIfNeeded() {
        if (coreInitialized.compareAndSet(false, true)) {
            runCatching {
                Seq.setContext(applicationContext)
                val rawAndroidId = Settings.Secure.getString(
                    contentResolver,
                    Settings.Secure.ANDROID_ID
                ).orEmpty()
                val xudpBaseKey = XrayConfigBuilder.deriveXudpBaseKey(rawAndroidId)
                Libv2ray.initCoreEnv(filesDir.absolutePath, xudpBaseKey)
                val version = runCatching { Libv2ray.checkVersionX() }.getOrDefault("Xray-core")
                VpnStateHolder.updateStats { it.copy(coreVersion = version) }
            }.onFailure { err ->
                coreInitialized.set(false)
                Log.e(TAG, "Failed to initialize Xray environment", err)
            }
        }
    }

    private suspend fun connectInternal(isReconnect: Boolean) {
        lifecycleMutex.withLock {
            if (prepare(this@ONetVpnService) != null) {
                VpnStateHolder.setState(VpnState.Error("Permissão VPN não concedida."))
                stopForegroundCompat()
                stopSelf()
                return
            }

            val profile = ProfileRepository(applicationContext).getSelectedProfile()
            activeProfile = profile

            VpnStateHolder.setState(
                if (isReconnect) VpnState.Reconnecting else VpnState.Connecting,
                if (isReconnect) "Reconectando túnel na nova rede..." else "Iniciando ${profile.name}..."
            )
            updateNotification(
                if (isReconnect) "Reconectando..." else "Conectando...",
                "${profile.serverAddress}:${profile.port}"
            )

            // Stop previous loop cleanly before recreating TUN descriptor
            stopCoreAndTunLocked()

            initCoreEnvIfNeeded()
            if (coreController == null) {
                coreController = Libv2ray.newCoreController(coreCallback)
            }

            val tunFd = try {
                establishTunInterface(profile)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to establish TUN interface", e)
                VpnStateHolder.setState(
                    VpnState.Error("Erro ao criar interface TUN: ${e.message ?: e.javaClass.simpleName}")
                )
                stopForegroundCompat()
                stopSelf()
                return
            }

            if (tunFd == null) {
                VpnStateHolder.setState(VpnState.Error("Sistema recusou criar a interface tun0."))
                stopForegroundCompat()
                stopSelf()
                return
            }
            vpnInterface = tunFd

            val resolvedIps = resolveServerIps(profile.serverAddress, profile.dualStackIpv6)
            Log.i(TAG, "Resolved ${profile.serverAddress} -> $resolvedIps")
            val xrayConfig = XrayConfigBuilder.buildClientConfig(
                profile = profile,
                includeTunInbound = true,
                resolvedServerIps = resolvedIps
            )
            try {
                coreController?.startLoop(xrayConfig, tunFd.fd)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start Xray core loop", e)
                stopCoreAndTunLocked()
                VpnStateHolder.setState(
                    VpnState.Error("Falha no núcleo Xray: ${e.message ?: e.javaClass.simpleName}")
                )
                stopForegroundCompat()
                stopSelf()
                return
            }

            if (coreController?.isRunning != true) {
                stopCoreAndTunLocked()
                VpnStateHolder.setState(VpnState.Error("O núcleo Xray não permaneceu ativo."))
                stopForegroundCompat()
                stopSelf()
                return
            }

            isTunnelRunning = true
            VpnStateHolder.updateStats {
                it.copy(
                    connectedSinceMs = if (isReconnect && it.connectedSinceMs != null) {
                        it.connectedSinceMs
                    } else {
                        System.currentTimeMillis()
                    },
                    uplinkBytes = if (isReconnect) it.uplinkBytes else 0L,
                    downlinkBytes = if (isReconnect) it.downlinkBytes else 0L
                )
            }
            VpnStateHolder.setState(
                VpnState.Connected,
                "Conectado · MTU ${profile.mtu} · ${if (profile.dualStackIpv6) "IPv4/IPv6" else "IPv4"}"
            )
            updateNotification(
                "ONet VPN conectada",
                "${profile.name} · ${profile.serverAddress}:${profile.port}"
            )

            if (profile.autoReconnect) {
                registerNetworkMonitor()
            } else {
                unregisterNetworkMonitor()
            }

            startStatsLoop()
            serviceScope.launch { measurePingInternal() }
        }
    }

    private suspend fun disconnectInternal(reason: String) {
        lifecycleMutex.withLock {
            unregisterNetworkMonitor()
            statsJob?.cancel()
            statsJob = null
            stopCoreAndTunLocked()
            activeProfile = null
            VpnStateHolder.resetSessionStats(reason)
            VpnStateHolder.setState(VpnState.Disconnected, reason)
            stopForegroundCompat()
        }
    }

    private fun stopCoreAndTunLocked() {
        isTunnelRunning = false
        runCatching { coreController?.stopLoop() }
            .onFailure { Log.w(TAG, "stopLoop warning", it) }
        runCatching { vpnInterface?.close() }
            .onFailure { Log.w(TAG, "tun close warning", it) }
        vpnInterface = null
    }

    private fun establishTunInterface(profile: VpnProfile): ParcelFileDescriptor? {
        val builder = Builder()
            .setSession("ONet VPN")
            .setMtu(profile.mtu.coerceIn(1200, 1500))
            .addAddress(VPN_IPV4_ADDRESS, 30)
            .addRoute("0.0.0.0", 0)

        // Explicit Dual-Stack IPv4 + IPv6 support for TIM 4G/5G
        if (profile.dualStackIpv6) {
            builder.addAddress(VPN_IPV6_ADDRESS, 126)
            builder.addRoute("::", 0)
        }

        // DNS configuration with fallback defaults
        val dnsCandidates = buildList {
            add(profile.primaryDns.trim())
            add(profile.secondaryDns.trim())
            if (profile.dualStackIpv6) {
                add(VpnProfile.DEFAULT_IPV6_DNS)
            }
        }.filter { it.isNotEmpty() }.distinct()

        var addedDns = 0
        for (dns in dnsCandidates) {
            if (isValidIpAddress(dns)) {
                builder.addDnsServer(dns)
                addedDns++
            }
        }
        if (addedDns == 0) {
            builder.addDnsServer(VpnProfile.DEFAULT_PRIMARY_DNS)
            builder.addDnsServer(VpnProfile.DEFAULT_SECONDARY_DNS)
        }

        // Avoid routing loop by excluding ONet VPN itself
        runCatching {
            builder.addDisallowedApplication(packageName)
        }.onFailure {
            Log.w(TAG, "Could not disallow self package", it)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        return builder.establish()
    }

    private fun isValidIpAddress(value: String): Boolean = runCatching {
        val addr = InetAddress.getByName(value)
        (addr is Inet4Address || addr is Inet6Address) &&
            (value.contains(":") || value.matches(IPV4_REGEX))
    }.getOrDefault(false)

    private fun registerNetworkMonitor() {
        if (networkMonitor != null) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        networkMonitor = NetworkHandoverMonitor(
            connectivityManager = cm,
            scope = serviceScope,
            onUnderlyingNetworksChanged = { networks ->
                runCatching { setUnderlyingNetworks(networks) }
            },
            onNetworkLabelChanged = { label ->
                VpnStateHolder.updateStats { it.copy(activeNetworkLabel = label) }
            },
            onHandover = {
                if (isTunnelRunning && activeProfile?.autoReconnect == true) {
                    serviceScope.launch {
                        connectInternal(isReconnect = true)
                    }
                }
            }
        ).also { it.register() }
    }

    private fun unregisterNetworkMonitor() {
        networkMonitor?.unregister()
        networkMonitor = null
    }

    private fun startStatsLoop() {
        statsJob?.cancel()
        statsJob = serviceScope.launch {
            while (isActive && isTunnelRunning) {
                delay(2000L)
                val raw = runCatching { coreController?.queryAllOutboundTrafficStats() }.getOrNull().orEmpty()
                if (raw.isNotEmpty()) {
                    var deltaUp = 0L
                    var deltaDown = 0L
                    raw.split(";").forEach { entry ->
                        if (entry.isBlank()) return@forEach
                        val parts = entry.split(",")
                        if (parts.size == 3 && parts[0] == "proxy") {
                            val value = parts[2].toLongOrNull() ?: 0L
                            when (parts[1]) {
                                "uplink" -> deltaUp += value
                                "downlink" -> deltaDown += value
                            }
                        }
                    }
                    if (deltaUp > 0L || deltaDown > 0L) {
                        VpnStateHolder.updateStats {
                            it.copy(
                                uplinkBytes = it.uplinkBytes + deltaUp,
                                downlinkBytes = it.downlinkBytes + deltaDown
                            )
                        }
                    }
                }
            }
        }
    }

    private fun resolveServerIps(host: String, dualStackIpv6: Boolean): List<String> {
        val cleanHost = host.trim().removePrefix("[").removeSuffix("]")
        if (cleanHost.isEmpty() || XrayConfigBuilder.isIpLiteral(cleanHost)) {
            return emptyList()
        }
        return runCatching {
            val addresses = InetAddress.getAllByName(cleanHost)
            val ipv4 = mutableListOf<String>()
            val ipv6 = mutableListOf<String>()
            for (addr in addresses) {
                val ip = addr.hostAddress?.substringBefore('%')?.trim().orEmpty()
                if (ip.isEmpty()) continue
                when {
                    addr is Inet4Address -> ipv4 += ip
                    addr is Inet6Address && dualStackIpv6 -> ipv6 += ip
                }
            }
            (ipv4 + ipv6).distinct()
        }.onFailure { err ->
            Log.w(TAG, "Failed to resolve server domain $cleanHost", err)
        }.getOrDefault(emptyList())
    }

    private suspend fun measurePingInternal() {
        val controller = coreController
        VpnStateHolder.updateStats { it.copy(isMeasuringPing = true) }
        var pingError: String? = null
        val result = try {
            if (isTunnelRunning && controller?.isRunning == true) {
                controller.measureDelay(PING_TEST_URL)
            } else {
                initCoreEnvIfNeeded()
                val profile = ProfileRepository(applicationContext).getSelectedProfile()
                val resolvedIps = resolveServerIps(profile.serverAddress, profile.dualStackIpv6)
                val config = XrayConfigBuilder.buildClientConfig(
                    profile = profile,
                    includeTunInbound = false,
                    resolvedServerIps = resolvedIps
                )
                Libv2ray.measureOutboundDelay(config, PING_TEST_URL)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Ping test failed", e)
            pingError = e.message?.take(120) ?: e.javaClass.simpleName
            -1L
        }

        VpnStateHolder.updateStats {
            it.copy(
                pingMs = result.takeIf { ms -> ms > 0L },
                isMeasuringPing = false,
                lastEvent = when {
                    result > 0L -> "Latência atual: ${result} ms"
                    !pingError.isNullOrBlank() -> "Ping falhou: $pingError"
                    else -> "Sem resposta no teste de ping"
                }
            )
        }
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.vpn_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.vpn_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(title: String, text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ONetVpnService::class.java).apply { action = ACTION_DISCONNECT },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openIntent)
            .addAction(0, "Desconectar", disconnectIntent)
            .build()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(title: String, text: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(title, text))
    }

    private fun stopForegroundCompat() {
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    companion object {
        private const val TAG = "ONetVpnService"
        private const val CHANNEL_ID = "onet_vpn_status"
        private const val NOTIFICATION_ID = 1001
        private const val VPN_IPV4_ADDRESS = "10.10.14.1"
        private const val VPN_IPV6_ADDRESS = "fc00::1"
        private const val PING_TEST_URL = "https://www.google.com/generate_204"
        private val IPV4_REGEX = Regex("^(\\d{1,3}\\.){3}\\d{1,3}$")

        const val ACTION_CONNECT = "com.onet.vpn.action.CONNECT"
        const val ACTION_DISCONNECT = "com.onet.vpn.action.DISCONNECT"
        const val ACTION_MEASURE_PING = "com.onet.vpn.action.MEASURE_PING"

        fun start(context: Context) {
            val intent = Intent(context, ONetVpnService::class.java).apply {
                action = ACTION_CONNECT
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ONetVpnService::class.java).apply {
                action = ACTION_DISCONNECT
            }
            context.startService(intent)
        }

        fun measurePing(context: Context) {
            val intent = Intent(context, ONetVpnService::class.java).apply {
                action = ACTION_MEASURE_PING
            }
            context.startService(intent)
        }
    }
}
