package com.onet.vpn.core

import com.onet.vpn.model.VpnProfile
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Base64

object XrayConfigBuilder {
    const val DEFAULT_SOCKS_PORT = 10808
    private const val DEFAULT_WS_EARLY_DATA = 2048

    fun deriveXudpBaseKey(seed: String): String {
        val material = seed.ifBlank { "onet-vpn-default-key" }.toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(material)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    fun buildClientConfig(
        profile: VpnProfile,
        includeTunInbound: Boolean = true,
        resolvedServerIps: List<String> = emptyList(),
        errorLogPath: String? = null
    ): String {
        val root = JSONObject()

        val logObj = JSONObject().put("loglevel", "warning")
        if (!errorLogPath.isNullOrBlank()) {
            logObj.put("error", errorLogPath)
        }
        root.put("log", logObj)

        root.put("stats", JSONObject())

        root.put(
            "policy",
            JSONObject()
                .put(
                    "levels",
                    JSONObject().put(
                        "8",
                        JSONObject()
                            .put("handshake", 6)
                            .put("connIdle", 300)
                            .put("uplinkOnly", 2)
                            .put("downlinkOnly", 2)
                            .put("bufferSize", 512)
                    )
                )
                .put(
                    "system",
                    JSONObject()
                        .put("statsOutboundUplink", true)
                        .put("statsOutboundDownlink", true)
                )
        )

        root.put("dns", buildDns(profile, resolvedServerIps))
        root.put("inbounds", buildInbounds(profile, includeTunInbound))
        root.put("outbounds", buildOutbounds(profile))
        root.put("routing", buildRouting(includeTunInbound))

        return root.toString(2)
    }

    fun isIpLiteral(value: String): Boolean {
        val trimmed = value.trim().removePrefix("[").removeSuffix("]")
        if (trimmed.isEmpty()) return false
        if (trimmed.contains(":")) return true
        val parts = trimmed.split(".")
        return parts.size == 4 && parts.all { part ->
            val num = part.toIntOrNull()
            num != null && num in 0..255
        }
    }

    internal fun withWsEarlyData(path: String): String {
        val normalized = if (path.startsWith("/")) path else "/$path"
        return if (normalized.contains("ed=", ignoreCase = true)) {
            normalized
        } else if (normalized.contains("?")) {
            "$normalized&ed=$DEFAULT_WS_EARLY_DATA"
        } else {
            "$normalized?ed=$DEFAULT_WS_EARLY_DATA"
        }
    }

    private fun buildDns(profile: VpnProfile, resolvedServerIps: List<String>): JSONObject {
        val servers = JSONArray()
        val serverHost = profile.serverAddress.trim()
        val isDomain = serverHost.isNotEmpty() && !isIpLiteral(serverHost)
        val primaryDns = profile.primaryDns.trim().ifBlank { VpnProfile.DEFAULT_PRIMARY_DNS }

        // Direct resolvers exclusively for the VPN server domain (fallback if dns.hosts is empty)
        if (isDomain) {
            servers.put(
                JSONObject()
                    .put("address", primaryDns)
                    .put("domains", JSONArray().put("full:$serverHost"))
                    .put("skipFallback", true)
                    .put("tag", "dns-direct")
            )
            if (profile.dualStackIpv6) {
                servers.put(
                    JSONObject()
                        .put("address", VpnProfile.DEFAULT_IPV6_DNS)
                        .put("domains", JSONArray().put("full:$serverHost"))
                        .put("skipFallback", true)
                        .put("tag", "dns-direct-v6")
                )
            }
        }

        // Primary remote resolver: DoH by IP literal over proxy (zero UDP loss on 5G, zero DNS loop)
        servers.put("https://1.1.1.1/dns-query")

        // Fallback UDP resolvers over proxy
        val candidates = mutableListOf(
            profile.primaryDns.trim(),
            profile.secondaryDns.trim()
        )
        if (profile.dualStackIpv6) {
            candidates += VpnProfile.DEFAULT_IPV6_DNS
        }
        candidates
            .filter { it.isNotEmpty() }
            .distinct()
            .forEach { servers.put(it) }

        val hosts = JSONObject()
            // Well-known Android Private DNS domains (prevents DNS bootstrap stalls on Android 14-16)
            .put("one.one.one.one", JSONArray().put("1.1.1.1").put("1.0.0.1").put("2606:4700:4700::1111").put("2606:4700:4700::1001"))
            .put("1dot1dot1dot1.cloudflare-dns.com", JSONArray().put("1.1.1.1").put("1.0.0.1").put("2606:4700:4700::1111").put("2606:4700:4700::1001"))
            .put("cloudflare-dns.com", JSONArray().put("1.1.1.1").put("1.0.0.1").put("2606:4700:4700::1111").put("2606:4700:4700::1001"))
            .put("dns.google", JSONArray().put("8.8.8.8").put("8.8.4.4").put("2001:4860:4860::8888").put("2001:4860:4860::8844"))
            .put("dns.quad9.net", JSONArray().put("9.9.9.9").put("149.112.112.112").put("2620:fe::fe").put("2620:fe::9"))

        val cleanIps = resolvedServerIps.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (isDomain && cleanIps.isNotEmpty()) {
            val hostArray = JSONArray()
            cleanIps.forEach { hostArray.put(it) }
            hosts.put(serverHost, hostArray)
        }

        return JSONObject()
            .put("tag", "dns-module")
            .put("hosts", hosts)
            .put("servers", servers)
            .put("queryStrategy", if (profile.dualStackIpv6) "UseIP" else "UseIPv4")
    }

    private fun buildInbounds(profile: VpnProfile, includeTunInbound: Boolean): JSONArray {
        val inbounds = JSONArray()
        // routeOnly=true prevents breaking IP+SNI connections (such as Android Private DNS 1.1.1.1:853)
        val sniffing = JSONObject()
            .put("enabled", true)
            .put("routeOnly", true)
            .put("destOverride", JSONArray().put("http").put("tls").put("quic"))

        if (includeTunInbound) {
            inbounds.put(
                JSONObject()
                    .put("tag", "tun")
                    .put("protocol", "tun")
                    .put(
                        "settings",
                        JSONObject()
                            .put("name", "xray0")
                            .put("MTU", profile.mtu.coerceIn(1200, 1500))
                            .put("userLevel", 8)
                    )
                    .put("sniffing", sniffing)
            )
        }

        inbounds.put(
            JSONObject()
                .put("tag", "socks")
                .put("listen", "127.0.0.1")
                .put("port", DEFAULT_SOCKS_PORT)
                .put("protocol", "socks")
                .put(
                    "settings",
                    JSONObject()
                        .put("auth", "noauth")
                        .put("udp", true)
                        .put("userLevel", 8)
                )
                .put(
                    "sniffing",
                    JSONObject()
                        .put("enabled", true)
                        .put("routeOnly", true)
                        .put("destOverride", JSONArray().put("http").put("tls").put("quic"))
                )
        )

        return inbounds
    }

    private fun buildOutbounds(profile: VpnProfile): JSONArray {
        val transport = profile.transport.trim().lowercase().ifBlank { "ws" }
        val user = JSONObject()
            .put("id", profile.uuid.trim())
            .put("encryption", "none")
            .put("level", 8)
        if (profile.flow.isNotBlank() && transport == "tcp") {
            user.put("flow", profile.flow.trim())
        }

        val vnext = JSONObject()
            .put("address", profile.serverAddress.trim())
            .put("port", profile.port)
            .put("users", JSONArray().put(user))

        val domainStrategy = if (profile.dualStackIpv6) "UseIP" else "UseIPv4"
        val streamSettings = JSONObject()
            .put("network", transport)
            .put("security", if (profile.tlsEnabled) "tls" else "none")
            .put(
                "sockopt",
                JSONObject()
                    .put("tcpFastOpen", false)
                    .put("tcpNoDelay", true)
                    .put("tcpKeepAliveIdle", 45)
                    .put("tcpKeepAliveInterval", 30)
                    .put("domainStrategy", domainStrategy)
                    .put(
                        "happyEyeballs",
                        JSONObject()
                            .put("tryDelayMs", 150)
                            .put("interleave", 1)
                    )
            )

        val wsHostValue = profile.wsHost.ifBlank { profile.sni.ifBlank { profile.serverAddress } }.trim()
        val normalizedPath = if (profile.wsPath.startsWith("/")) profile.wsPath else "/${profile.wsPath}"

        when (transport) {
            "ws" -> {
                val wsSettings = JSONObject().put("path", withWsEarlyData(normalizedPath))
                if (wsHostValue.isNotBlank()) {
                    wsSettings.put("host", wsHostValue)
                }
                streamSettings.put("wsSettings", wsSettings)
            }

            "xhttp" -> {
                val xhttpSettings = JSONObject()
                    .put("path", normalizedPath)
                    .put("mode", "auto")
                if (wsHostValue.isNotBlank()) {
                    xhttpSettings.put("host", wsHostValue)
                }
                streamSettings.put("xhttpSettings", xhttpSettings)
            }

            "grpc" -> {
                val grpcSettings = JSONObject()
                    .put("serviceName", normalizedPath.removePrefix("/"))
                    .put("multiMode", true)
                streamSettings.put("grpcSettings", grpcSettings)
            }
        }

        if (profile.tlsEnabled) {
            val sni = profile.sni.ifBlank { profile.serverAddress }.trim()
            val alpn = JSONArray()
            if (transport == "xhttp" || transport == "grpc") {
                alpn.put("h2").put("http/1.1")
            } else {
                alpn.put("http/1.1")
            }
            val tlsSettings = JSONObject()
                .put("serverName", sni)
                .put("alpn", alpn)
            if (profile.pinnedPeerCertSha256.isNotBlank()) {
                tlsSettings.put("pinnedPeerCertSha256", profile.pinnedPeerCertSha256.trim())
            }
            if (profile.fingerprint.isNotBlank()) {
                tlsSettings.put("fingerprint", profile.fingerprint.trim())
            }
            streamSettings.put("tlsSettings", tlsSettings)
        }

        val proxyOutbound = JSONObject()
            .put("tag", "proxy")
            .put("protocol", "vless")
            .put("settings", JSONObject().put("vnext", JSONArray().put(vnext)))
            .put("streamSettings", streamSettings)

        if (transport != "xhttp") {
            proxyOutbound.put("mux", JSONObject().put("enabled", false))
        }

        val directOutbound = JSONObject()
            .put("tag", "direct")
            .put("protocol", "freedom")
            .put(
                "streamSettings",
                JSONObject().put(
                    "sockopt",
                    JSONObject()
                        .put("domainStrategy", domainStrategy)
                        .put("tcpNoDelay", true)
                        .put("tcpKeepAliveIdle", 45)
                        .put(
                            "happyEyeballs",
                            JSONObject()
                                .put("tryDelayMs", 150)
                                .put("interleave", 1)
                        )
                )
            )

        val blockOutbound = JSONObject()
            .put("tag", "block")
            .put("protocol", "blackhole")
            .put("settings", JSONObject().put("response", JSONObject().put("type", "http")))

        val dnsOutbound = JSONObject()
            .put("tag", "dns-out")
            .put("protocol", "dns")

        return JSONArray()
            .put(proxyOutbound)
            .put(directOutbound)
            .put(blockOutbound)
            .put(dnsOutbound)
    }

    private fun buildRouting(includeTunInbound: Boolean): JSONObject {
        val rules = JSONArray()

        if (includeTunInbound) {
            // Hijack port-53 DNS packets from Android TUN into Xray's cached DoH DNS module
            rules.put(
                JSONObject()
                    .put("type", "field")
                    .put("inboundTag", JSONArray().put("tun"))
                    .put("port", "53")
                    .put("outboundTag", "dns-out")
            )
        }

        rules.put(
            JSONObject()
                .put("type", "field")
                .put("inboundTag", JSONArray().put("dns-direct").put("dns-direct-v6"))
                .put("outboundTag", "direct")
        )

        rules.put(
            JSONObject()
                .put("type", "field")
                .put("inboundTag", JSONArray().put("dns-module"))
                .put("outboundTag", "proxy")
        )

        rules.put(
            JSONObject()
                .put("type", "field")
                .put("inboundTag", JSONArray().put("tun").put("socks"))
                .put("outboundTag", "proxy")
        )

        return JSONObject()
            .put("domainStrategy", "AsIs")
            .put("rules", rules)
    }
}
