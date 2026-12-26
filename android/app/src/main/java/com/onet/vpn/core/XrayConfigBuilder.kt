package com.onet.vpn.core

import com.onet.vpn.model.VpnProfile
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Base64

object XrayConfigBuilder {
    const val DEFAULT_SOCKS_PORT = 10808

    fun deriveXudpBaseKey(seed: String): String {
        val material = seed.ifBlank { "onet-vpn-default-key" }.toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(material)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    fun buildClientConfig(profile: VpnProfile, includeTunInbound: Boolean = true): String {
        val root = JSONObject()

        root.put(
            "log",
            JSONObject().put("loglevel", "warning")
        )

        root.put("stats", JSONObject())

        root.put(
            "policy",
            JSONObject()
                .put(
                    "levels",
                    JSONObject().put(
                        "8",
                        JSONObject()
                            .put("handshake", 4)
                            .put("connIdle", 300)
                            .put("uplinkOnly", 1)
                            .put("downlinkOnly", 1)
                    )
                )
                .put(
                    "system",
                    JSONObject()
                        .put("statsOutboundUplink", true)
                        .put("statsOutboundDownlink", true)
                )
        )

        root.put("dns", buildDns(profile))
        root.put("inbounds", buildInbounds(profile, includeTunInbound))
        root.put("outbounds", buildOutbounds(profile))
        root.put("routing", buildRouting())

        return root.toString(2)
    }

    private fun buildDns(profile: VpnProfile): JSONObject {
        val servers = JSONArray()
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

        if (servers.length() == 0) {
            servers.put(VpnProfile.DEFAULT_PRIMARY_DNS)
            servers.put(VpnProfile.DEFAULT_SECONDARY_DNS)
        }

        return JSONObject()
            .put("servers", servers)
            .put("queryStrategy", if (profile.dualStackIpv6) "UseIP" else "UseIPv4")
    }

    private fun buildInbounds(profile: VpnProfile, includeTunInbound: Boolean): JSONArray {
        val inbounds = JSONArray()
        val sniffing = JSONObject()
            .put("enabled", true)
            .put("destOverride", JSONArray().put("http").put("tls").put("quic"))

        if (includeTunInbound) {
            inbounds.put(
                JSONObject()
                    .put("tag", "tun")
                    .put("protocol", "tun")
                    .put(
                        "settings",
                        JSONObject()
                            .put("name", "tun0")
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
                        .put("destOverride", JSONArray().put("http").put("tls").put("quic"))
                )
        )

        return inbounds
    }

    private fun buildOutbounds(profile: VpnProfile): JSONArray {
        val user = JSONObject()
            .put("id", profile.uuid.trim())
            .put("encryption", "none")
            .put("level", 8)
        if (profile.flow.isNotBlank() && profile.transport.equals("tcp", ignoreCase = true)) {
            user.put("flow", profile.flow.trim())
        }

        val vnext = JSONObject()
            .put("address", profile.serverAddress.trim())
            .put("port", profile.port)
            .put("users", JSONArray().put(user))

        val streamSettings = JSONObject()
            .put("network", profile.transport.lowercase())
            .put("security", if (profile.tlsEnabled) "tls" else "none")
            .put(
                "sockopt",
                JSONObject()
                    .put("tcpFastOpen", false)
                    .put("tcpKeepAliveIdle", 100)
            )

        if (profile.transport.equals("ws", ignoreCase = true)) {
            val normalizedPath = if (profile.wsPath.startsWith("/")) profile.wsPath else "/${profile.wsPath}"
            val wsSettings = JSONObject().put("path", normalizedPath)
            if (profile.wsHost.isNotBlank()) {
                wsSettings.put("host", profile.wsHost.trim())
            }
            streamSettings.put("wsSettings", wsSettings)
        }

        if (profile.tlsEnabled) {
            val sni = profile.sni.ifBlank { profile.serverAddress }.trim()
            val tlsSettings = JSONObject()
                .put("serverName", sni)
                .put("alpn", JSONArray().put("http/1.1"))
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
            .put("mux", JSONObject().put("enabled", false))

        val directOutbound = JSONObject()
            .put("tag", "direct")
            .put("protocol", "freedom")
            .put(
                "streamSettings",
                JSONObject().put(
                    "sockopt",
                    JSONObject()
                        .put("domainStrategy", if (profile.dualStackIpv6) "UseIP" else "UseIPv4")
                        .put(
                            "happyEyeballs",
                            JSONObject()
                                .put("tryDelayMs", 250)
                                .put("interleave", 2)
                        )
                )
            )

        val blockOutbound = JSONObject()
            .put("tag", "block")
            .put("protocol", "blackhole")
            .put("settings", JSONObject().put("response", JSONObject().put("type", "http")))

        return JSONArray()
            .put(proxyOutbound)
            .put(directOutbound)
            .put(blockOutbound)
    }

    private fun buildRouting(): JSONObject {
        val inboundTags = JSONArray().put("tun").put("socks")
        val proxyRule = JSONObject()
            .put("type", "field")
            .put("inboundTag", inboundTags)
            .put("outboundTag", "proxy")

        return JSONObject()
            .put("domainStrategy", "AsIs")
            .put("rules", JSONArray().put(proxyRule))
    }
}
