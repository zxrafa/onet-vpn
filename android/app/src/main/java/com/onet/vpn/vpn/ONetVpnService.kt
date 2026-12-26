package com.onet.vpn.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.system.OsConstants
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
import libv2ray.ProcessFinder
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean

class ONetVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()
    private val coreInitialized = AtomicBoolean(false)

    private var coreController: CoreController? = null
    private var processFinder: XrayProcessFinder? = null
    private var vpnInterface: ParcelFileDescriptor? = null
    private var activeProfile: VpnProfile? = null
    private var networkMonitor: NetworkHandoverMonitor? = null
    private var statsJob: Job? = null
    private var isTunnelRunning = false

    private val errorLogFile: File
        get() = File(filesDir, XRAY_ERROR_LOG_NAME)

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

    private class XrayProcessFinder(context: Context) : ProcessFinder {
        private val cm: ConnectivityManager? = context.getSystemService(ConnectivityManager::class.java)

        override fun findProcessByConnection(
            network: String?,
            srcIP: String?,
            srcPort: Long,
            destIP: String?,
            destPort: Long
        ): Long {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return -1L
            val manager = cm ?: return -1L
            if (srcIP.isNullOrBlank() || destIP.isNullOrBlank() || destPort == 0L) return -1L
            val proto = when (network) {
                "tcp" -> OsConstants.IPPROTO_TCP
                "udp" -> OsConstants.IPPROTO_UDP
                else -> return -1L
            }
            return runCatching {
                manager.getConnectionOwnerUid(
                    proto,
                    InetSocketAddress(srcIP, srcPort.toInt()),
                    InetSocketAddress(destIP, destPort.toInt())
                ).toLong()
            }.getOrDefault(-1L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        initCoreEnvIfNeeded()
        val cm = getSystemService(ConnectivityManager::class.java)
        if (cm != null) {
            VpnStateHolder.updateStats {
                it.copy(
                    activeNetworkLabel = NetworkHandoverMonitor.currentNetworkLabel(cm),
                    networkWarning = NetworkHandoverMonitor.currentNetworkWarning(cm)
                )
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

            ACTION_RUN_DIAGNOSTIC -> {
                serviceScope.launch { runDiagnosticInternal() }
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

    private fun ensureController(): CoreController {
        val existing = coreController
        if (existing != null) return existing
        return Libv2ray.newCoreController(coreCallback).also { controller ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val finder = processFinder ?: XrayProcessFinder(applicationContext).also {
                    processFinder = it
                }
                runCatching { controller.registerProcessFinder(finder) }
            }
            coreController = controller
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
                if (isReconnect) "Reconectando túnel na nova rede..." else "Resolvendo servidor ${profile.serverAddress}..."
            )
            updateNotification(
                if (isReconnect) "Reconectando..." else "Conectando...",
                "${profile.serverAddress}:${profile.port}"
            )

            // Stop previous loop cleanly before recreating TUN descriptor
            stopCoreAndTunLocked()

            initCoreEnvIfNeeded()
            val controller = ensureController()

            // 1. Discover physical network & resolve server IPs BEFORE establishing TUN
            val cm = getSystemService(ConnectivityManager::class.java)
            val physicalNetwork = cm?.let { NetworkHandoverMonitor.findPhysicalNetwork(it) }
            if (cm != null) {
                val caps = physicalNetwork?.let { cm.getNetworkCapabilities(it) }
                VpnStateHolder.updateStats {
                    it.copy(
                        activeNetworkLabel = NetworkHandoverMonitor.describeCapabilities(caps),
                        networkWarning = NetworkHandoverMonitor.detectWarning(caps)
                    )
                }
            }

            val resolved = resolveServerIps(profile.serverAddress, profile.dualStackIpv6, physicalNetwork)
            Log.i(TAG, "Resolved ${profile.serverAddress} via ${resolved.source} -> ${resolved.ips}")

            // 2. Establish TUN interface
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
                VpnStateHolder.setState(VpnState.Error("Sistema recusou criar a interface TUN."))
                stopForegroundCompat()
                stopSelf()
                return
            }
            vpnInterface = tunFd

            // 3. Bind underlying physical network immediately BEFORE starting Xray core
            if (physicalNetwork != null) {
                runCatching { setUnderlyingNetworks(arrayOf(physicalNetwork)) }
            }

            // 4. Prepare fresh error log & start Xray core loop
            resetErrorLog()
            val xrayConfig = XrayConfigBuilder.buildClientConfig(
                profile = profile,
                includeTunInbound = true,
                resolvedServerIps = resolved.ips,
                errorLogPath = errorLogFile.absolutePath
            )
            try {
                controller.startLoop(xrayConfig, tunFd.fd)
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

            if (!controller.isRunning) {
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
            val transportLabel = profile.transport.uppercase()
            VpnStateHolder.setState(
                VpnState.Connected,
                "Conectado · $transportLabel · MTU ${profile.mtu} · ${if (profile.dualStackIpv6) "IPv4/IPv6" else "IPv4"}"
            )
            updateNotification(
                "ONet VPN conectada",
                "${profile.name} · ${profile.serverAddress}:${profile.port}"
            )

            // Always monitor physical network so underlyingNetworks stays fresh; handover reloads only if autoReconnect=true
            registerNetworkMonitor(initialNetwork = physicalNetwork)
            startStatsLoop()
            serviceScope.launch {
                delay(350L)
                measurePingInternal()
            }
        }
    }

    /**
     * Reloads Xray core in place when the upstream network switches (e.g. Wi-Fi <-> 5G),
     * keeping the existing TUN descriptor alive for seamless handover like v2rayNG.
     */
    private suspend fun reloadCoreInPlace(newNetwork: Network) {
        lifecycleMutex.withLock {
            if (!isTunnelRunning) return
            val profile = activeProfile ?: return
            val tunFd = vpnInterface
            if (tunFd == null) {
                serviceScope.launch { connectInternal(isReconnect = true) }
                return
            }

            VpnStateHolder.setState(VpnState.Reconnecting, "Atualizando rota na nova rede...")
            runCatching { setUnderlyingNetworks(arrayOf(newNetwork)) }

            val resolved = resolveServerIps(profile.serverAddress, profile.dualStackIpv6, newNetwork)
            Log.i(TAG, "Handover resolved ${profile.serverAddress} via ${resolved.source} -> ${resolved.ips}")

            val controller = ensureController()
            runCatching { controller.stopLoop() }

            resetErrorLog()
            val xrayConfig = XrayConfigBuilder.buildClientConfig(
                profile = profile,
                includeTunInbound = true,
                resolvedServerIps = resolved.ips,
                errorLogPath = errorLogFile.absolutePath
            )
            try {
                controller.startLoop(xrayConfig, tunFd.fd)
                if (!controller.isRunning) {
                    throw IllegalStateException("Core stopped after handover")
                }
                VpnStateHolder.setState(
                    VpnState.Connected,
                    "Reconectado · ${profile.transport.uppercase()} · MTU ${profile.mtu}"
                )
                serviceScope.launch {
                    delay(350L)
                    measurePingInternal()
                }
            } catch (e: Exception) {
                Log.w(TAG, "In-place handover reload failed; falling back to full reconnect", e)
                serviceScope.launch { connectInternal(isReconnect = true) }
            }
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

        // Route all public IPv4 ranges while bypassing private/LAN/carrier-local subnets (v2rayNG ROUTED_IP_LIST)
        for (cidr in ROUTED_IPV4_LIST) {
            val parts = cidr.split('/')
            builder.addRoute(parts[0], parts[1].toInt())
        }

        // Explicit Dual-Stack IPv4 + IPv6 support for TIM 4G/5G (bypassing fe80::/10 link-local)
        if (profile.dualStackIpv6) {
            builder.addAddress(VPN_IPV6_ADDRESS, 126)
            builder.addRoute("2000::", 3)
            builder.addRoute("fc00::", 18)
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

    private fun registerNetworkMonitor(initialNetwork: Network? = null) {
        if (networkMonitor != null) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        networkMonitor = NetworkHandoverMonitor(
            connectivityManager = cm,
            scope = serviceScope,
            onUnderlyingNetworksChanged = { networks ->
                runCatching { setUnderlyingNetworks(networks) }
            },
            onNetworkStatusChanged = { label, warning ->
                VpnStateHolder.updateStats {
                    it.copy(activeNetworkLabel = label, networkWarning = warning)
                }
            },
            onHandover = { newNetwork ->
                if (isTunnelRunning && activeProfile?.autoReconnect == true) {
                    serviceScope.launch {
                        reloadCoreInPlace(newNetwork)
                    }
                }
            }
        ).also { it.register(initialNetwork) }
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

    private data class ResolvedResult(
        val ips: List<String>,
        val source: String
    )

    private fun resolveServerIps(
        host: String,
        dualStackIpv6: Boolean,
        physicalNetwork: Network?
    ): ResolvedResult {
        val cleanHost = host.trim().removePrefix("[").removeSuffix("]")
        if (cleanHost.isEmpty() || XrayConfigBuilder.isIpLiteral(cleanHost)) {
            return ResolvedResult(emptyList(), "ip-literal")
        }

        // Tier 1: Resolve explicitly on the physical non-VPN network
        if (physicalNetwork != null) {
            val netIps = runCatching {
                extractOrderedIps(physicalNetwork.getAllByName(cleanHost), dualStackIpv6)
            }.getOrDefault(emptyList())
            if (netIps.isNotEmpty()) {
                return ResolvedResult(netIps, "network-dns")
            }
        }

        // Tier 2: System default resolver
        val sysIps = runCatching {
            extractOrderedIps(InetAddress.getAllByName(cleanHost), dualStackIpv6)
        }.getOrDefault(emptyList())
        if (sysIps.isNotEmpty()) {
            return ResolvedResult(sysIps, "system-dns")
        }

        // Tier 3: Direct DoH JSON lookup over physical network (Cloudflare 1.1.1.1 / Google 8.8.8.8)
        val dohIps = resolveViaDoh(cleanHost, dualStackIpv6, physicalNetwork)
        if (dohIps.isNotEmpty()) {
            return ResolvedResult(dohIps, "doh-fallback")
        }

        return ResolvedResult(emptyList(), "failed")
    }

    private fun extractOrderedIps(addresses: Array<InetAddress>, dualStackIpv6: Boolean): List<String> {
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
        return (ipv4 + ipv6).distinct()
    }

    private fun resolveViaDoh(
        host: String,
        dualStackIpv6: Boolean,
        network: Network?
    ): List<String> {
        val encoded = runCatching { URLEncoder.encode(host, "UTF-8") }.getOrDefault(host)
        val endpoints = listOf(
            "https://1.1.1.1/dns-query?name=$encoded&type=",
            "https://8.8.8.8/resolve?name=$encoded&type="
        )
        val recordTypes = if (dualStackIpv6) listOf("A", "AAAA") else listOf("A")
        val collected = mutableListOf<String>()

        for (base in endpoints) {
            for (type in recordTypes) {
                runCatching {
                    val url = URL(base + type)
                    val conn = (network?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
                    conn.connectTimeout = 3500
                    conn.readTimeout = 3500
                    conn.setRequestProperty("Accept", "application/dns-json")
                    conn.instanceFollowRedirects = false
                    try {
                        if (conn.responseCode == 200) {
                            val body = conn.inputStream.bufferedReader().use { it.readText() }
                            val answers = JSONObject(body).optJSONArray("Answer") ?: return@runCatching
                            for (i in 0 until answers.length()) {
                                val data = answers.getJSONObject(i).optString("data").trim()
                                if (XrayConfigBuilder.isIpLiteral(data)) {
                                    collected += data
                                }
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                }
            }
            if (collected.isNotEmpty()) break
        }
        return collected.distinct()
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
                val cm = getSystemService(ConnectivityManager::class.java)
                val physicalNet = cm?.let { NetworkHandoverMonitor.findPhysicalNetwork(it) }
                val resolved = resolveServerIps(profile.serverAddress, profile.dualStackIpv6, physicalNet)
                val config = XrayConfigBuilder.buildClientConfig(
                    profile = profile,
                    includeTunInbound = false,
                    resolvedServerIps = resolved.ips
                )
                Libv2ray.measureOutboundDelay(config, PING_TEST_URL)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Ping test failed", e)
            pingError = e.message?.take(140) ?: e.javaClass.simpleName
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

    private suspend fun runDiagnosticInternal() {
        VpnStateHolder.updateStats { it.copy(isRunningDiagnostic = true) }
        val sb = StringBuilder()
        val profile = ProfileRepository(applicationContext).getSelectedProfile()
        val cm = getSystemService(ConnectivityManager::class.java)
        val physicalNet = cm?.let { NetworkHandoverMonitor.findPhysicalNetwork(it) }

        sb.appendLine("ONet VPN · Diagnóstico de Rede")
        sb.appendLine("Perfil: ${profile.name}")
        sb.appendLine("Servidor: ${profile.serverAddress}:${profile.port} (${profile.transport.uppercase()} ${if (profile.tlsEnabled) "TLS" else "Plain"} · fp=${profile.fingerprint.ifBlank { "none" }})")
        sb.appendLine("Túnel ativo: ${if (isTunnelRunning) "SIM" else "NÃO"}")
        sb.appendLine()

        // 1. Physical network status
        if (cm == null || physicalNet == null) {
            sb.appendLine("[1] Rede física: NENHUMA REDE ATIVA")
        } else {
            val caps = cm.getNetworkCapabilities(physicalNet)
            val label = NetworkHandoverMonitor.describeCapabilities(caps)
            val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            val captive = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) == true
            val linkProps = cm.getLinkProperties(physicalNet)
            val hasV4 = linkProps?.linkAddresses?.any { it.address is Inet4Address } == true
            val hasV6 = linkProps?.linkAddresses?.any { it.address is Inet6Address } == true
            sb.appendLine("[1] Rede física: $label (${if (hasV4) "IPv4" else "-"}/${if (hasV6) "IPv6" else "-"})")
            sb.appendLine("    Internet validada: ${if (validated) "SIM" else "NÃO"} | Portal cativo: ${if (captive) "SIM (BLOQUEIO/LOGIN OPERADORA!)" else "NÃO"}")
            if (captive) {
                sb.appendLine("    ⚠ A operadora ativou portal cativo (ícone '?' no sinal). Sem acesso liberado à rede, o servidor não recebe pacotes.")
            }
        }

        // 2. DNS resolution
        val resolved = resolveServerIps(profile.serverAddress, profile.dualStackIpv6, physicalNet)
        sb.appendLine("[2] DNS (${resolved.source}): ${if (resolved.ips.isEmpty()) "FALHOU (0 IPs)" else resolved.ips.joinToString(", ")}")

        // 3. Direct reachability to server (bypasses VPN because our app is disallowed)
        val directResult = testDirectServerReachability(profile, physicalNet)
        sb.appendLine("[3] Acesso direto ao servidor: $directResult")

        // 4. VLESS tunnel probe
        val tunnelResult = try {
            val ms = if (isTunnelRunning && coreController?.isRunning == true) {
                coreController!!.measureDelay(PING_TEST_URL)
            } else {
                initCoreEnvIfNeeded()
                val cfg = XrayConfigBuilder.buildClientConfig(
                    profile = profile,
                    includeTunInbound = false,
                    resolvedServerIps = resolved.ips
                )
                Libv2ray.measureOutboundDelay(cfg, PING_TEST_URL)
            }
            if (ms > 0L) "OK (${ms} ms via Google 204)" else "Sem resposta ($ms)"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "FALHOU: ${e.message ?: e.javaClass.simpleName}"
        }
        sb.appendLine("[4] Túnel VLESS: $tunnelResult")

        // 5. Recent Xray core errors
        val logTail = readErrorLogTail(12)
        if (logTail.isNotBlank()) {
            sb.appendLine()
            sb.appendLine("[5] Últimos logs Xray:")
            sb.appendLine(logTail)
        }

        VpnStateHolder.updateStats {
            it.copy(
                isRunningDiagnostic = false,
                diagnosticReport = sb.toString().trim()
            )
        }
    }

    private fun testDirectServerReachability(profile: VpnProfile, network: Network?): String {
        val host = profile.serverAddress.trim()
        val port = profile.port
        val start = System.currentTimeMillis()

        if (profile.tlsEnabled) {
            return runCatching {
                val url = URL("https://$host:$port/health")
                val conn = (network?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
                conn.connectTimeout = 5000
                conn.readTimeout = 5000
                conn.instanceFollowRedirects = false
                try {
                    val code = conn.responseCode
                    val ms = System.currentTimeMillis() - start
                    val loc = conn.getHeaderField("Location")
                    if (code in 300..399 && !loc.isNullOrBlank()) {
                        "HTTP $code em ${ms}ms -> REDIRECIONADO (Portal Cativo?): $loc"
                    } else {
                        "HTTP $code em ${ms}ms (servidor alcançável!)"
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrElse { err ->
                val ms = System.currentTimeMillis() - start
                "FALHOU em ${ms}ms: ${err.javaClass.simpleName}: ${err.message}"
            }
        }

        return runCatching {
            val socket = network?.socketFactory?.createSocket() ?: Socket()
            socket.use { s ->
                s.connect(InetSocketAddress(host, port), 5000)
            }
            "TCP conectado em ${System.currentTimeMillis() - start}ms"
        }.getOrElse { err ->
            "FALHOU TCP: ${err.javaClass.simpleName}: ${err.message}"
        }
    }

    private fun resetErrorLog() {
        runCatching {
            errorLogFile.writeText("")
        }
    }

    private fun readErrorLogTail(maxLines: Int): String = runCatching {
        if (!errorLogFile.exists()) return ""
        val lines = errorLogFile.readLines().filter { it.isNotBlank() }
        if (lines.isEmpty()) "" else lines.takeLast(maxLines).joinToString("\n")
    }.getOrDefault("")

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
        private const val XRAY_ERROR_LOG_NAME = "xray-error.log"
        private const val VPN_IPV4_ADDRESS = "10.10.14.1"
        private const val VPN_IPV6_ADDRESS = "fc00::10:10:14:1"
        private const val PING_TEST_URL = "https://www.google.com/generate_204"
        private val IPV4_REGEX = Regex("^(\\d{1,3}\\.){3}\\d{1,3}$")

        // Public IPv4 route table bypassing LAN/private subnets (10/8, 172.16/12, 192.168/16, 169.254/16, 224/4)
        private val ROUTED_IPV4_LIST = listOf(
            "0.0.0.0/5",
            "8.0.0.0/7",
            "11.0.0.0/8",
            "12.0.0.0/6",
            "16.0.0.0/4",
            "32.0.0.0/3",
            "64.0.0.0/2",
            "128.0.0.0/3",
            "160.0.0.0/5",
            "168.0.0.0/6",
            "172.0.0.0/12",
            "172.32.0.0/11",
            "172.64.0.0/10",
            "172.128.0.0/9",
            "173.0.0.0/8",
            "174.0.0.0/7",
            "176.0.0.0/4",
            "192.0.0.0/9",
            "192.128.0.0/11",
            "192.160.0.0/13",
            "192.169.0.0/16",
            "192.170.0.0/15",
            "192.172.0.0/14",
            "192.176.0.0/12",
            "192.192.0.0/10",
            "193.0.0.0/8",
            "194.0.0.0/7",
            "196.0.0.0/6",
            "200.0.0.0/5",
            "208.0.0.0/4",
            "240.0.0.0/4"
        )

        const val ACTION_CONNECT = "com.onet.vpn.action.CONNECT"
        const val ACTION_DISCONNECT = "com.onet.vpn.action.DISCONNECT"
        const val ACTION_MEASURE_PING = "com.onet.vpn.action.MEASURE_PING"
        const val ACTION_RUN_DIAGNOSTIC = "com.onet.vpn.action.RUN_DIAGNOSTIC"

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

        fun runDiagnostic(context: Context) {
            val intent = Intent(context, ONetVpnService::class.java).apply {
                action = ACTION_RUN_DIAGNOSTIC
            }
            context.startService(intent)
        }
    }
}
