package com.onet.vpn.data

import android.content.Context
import com.onet.vpn.model.VpnProfile
import org.json.JSONArray
import org.json.JSONObject

class ProfileRepository(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadProfiles(): List<VpnProfile> {
        val raw = prefs.getString(KEY_PROFILES, null)
        if (raw.isNullOrBlank()) {
            val defaults = defaultProfiles()
            saveProfiles(defaults)
            setSelectedProfileId(defaults.first().id)
            prefs.edit().putInt(KEY_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION).apply()
            return defaults
        }

        val loaded = runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    add(fromJson(array.getJSONObject(i)))
                }
            }.ifEmpty { defaultProfiles() }
        }.getOrElse {
            val defaults = defaultProfiles()
            saveProfiles(defaults)
            defaults
        }

        return migrateIfNeeded(loaded)
    }

    private fun migrateIfNeeded(profiles: List<VpnProfile>): List<VpnProfile> {
        val savedVersion = prefs.getInt(KEY_SCHEMA_VERSION, 1)
        if (savedVersion >= CURRENT_SCHEMA_VERSION) {
            return profiles
        }

        var changed = false
        val updated = profiles.map { profile ->
            // Upgrade the built-in AcquaCloud WS default profile from 1985-byte PQ chrome ClientHello
            // to compact 517-byte single-packet ios ClientHello for 4G/5G stability.
            if (profile.id == LEGACY_ACQUA_WS_ID &&
                profile.serverAddress.equals(DEFAULT_ACQUA_HOST, ignoreCase = true) &&
                profile.fingerprint.equals("chrome", ignoreCase = true)
            ) {
                changed = true
                profile.copy(fingerprint = VpnProfile.DEFAULT_FINGERPRINT)
            } else {
                profile
            }
        }.toMutableList()

        val hasXhttpDefault = updated.any { it.id == DEFAULT_ACQUA_XHTTP_ID }
        if (!hasXhttpDefault) {
            val xhttpDefault = defaultXhttpProfile()
            updated.add(0, xhttpDefault)
            changed = true
            val selectedId = getSelectedProfileId()
            if (selectedId == null || selectedId == LEGACY_ACQUA_WS_ID) {
                setSelectedProfileId(xhttpDefault.id)
            }
        }

        if (changed) {
            saveProfiles(updated)
        }
        prefs.edit().putInt(KEY_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION).apply()
        return updated
    }

    fun getSelectedProfileId(): String? = prefs.getString(KEY_SELECTED_ID, null)

    fun getSelectedProfile(): VpnProfile {
        val profiles = loadProfiles()
        val selectedId = getSelectedProfileId()
        return profiles.firstOrNull { it.id == selectedId } ?: profiles.first()
    }

    fun setSelectedProfileId(id: String) {
        prefs.edit().putString(KEY_SELECTED_ID, id).apply()
    }

    fun saveProfiles(profiles: List<VpnProfile>) {
        val array = JSONArray()
        profiles.forEach { array.put(toJson(it)) }
        prefs.edit().putString(KEY_PROFILES, array.toString()).apply()
    }

    fun upsertProfile(profile: VpnProfile, select: Boolean = true): List<VpnProfile> {
        val current = loadProfiles().toMutableList()
        val idx = current.indexOfFirst { it.id == profile.id }
        if (idx >= 0) {
            current[idx] = profile
        } else {
            current.add(0, profile)
        }
        saveProfiles(current)
        if (select) {
            setSelectedProfileId(profile.id)
        }
        return current
    }

    fun deleteProfile(id: String): List<VpnProfile> {
        val current = loadProfiles().filterNot { it.id == id }
        val next = current.ifEmpty { defaultProfiles() }
        saveProfiles(next)
        if (getSelectedProfileId() == id) {
            setSelectedProfileId(next.first().id)
        }
        return next
    }

    private fun toJson(profile: VpnProfile): JSONObject = JSONObject()
        .put("id", profile.id)
        .put("name", profile.name)
        .put("serverAddress", profile.serverAddress)
        .put("port", profile.port)
        .put("uuid", profile.uuid)
        .put("wsPath", profile.wsPath)
        .put("wsHost", profile.wsHost)
        .put("sni", profile.sni)
        .put("tlsEnabled", profile.tlsEnabled)
        .put("allowInsecure", profile.allowInsecure)
        .put("pinnedPeerCertSha256", profile.pinnedPeerCertSha256)
        .put("fingerprint", profile.fingerprint)
        .put("transport", profile.transport)
        .put("flow", profile.flow)
        .put("mtu", profile.mtu)
        .put("primaryDns", profile.primaryDns)
        .put("secondaryDns", profile.secondaryDns)
        .put("dualStackIpv6", profile.dualStackIpv6)
        .put("autoReconnect", profile.autoReconnect)

    private fun fromJson(obj: JSONObject): VpnProfile = VpnProfile(
        id = obj.getString("id"),
        name = obj.optString("name", "ONet Profile"),
        serverAddress = obj.optString("serverAddress", ""),
        port = obj.optInt("port", 443),
        uuid = obj.optString("uuid", ""),
        wsPath = obj.optString("wsPath", "/ws"),
        wsHost = obj.optString("wsHost", ""),
        sni = obj.optString("sni", ""),
        tlsEnabled = obj.optBoolean("tlsEnabled", true),
        allowInsecure = obj.optBoolean("allowInsecure", false),
        pinnedPeerCertSha256 = obj.optString("pinnedPeerCertSha256", ""),
        fingerprint = obj.optString("fingerprint", VpnProfile.DEFAULT_FINGERPRINT),
        transport = obj.optString("transport", "ws"),
        flow = obj.optString("flow", ""),
        mtu = obj.optInt("mtu", VpnProfile.DEFAULT_MTU),
        primaryDns = obj.optString("primaryDns", VpnProfile.DEFAULT_PRIMARY_DNS),
        secondaryDns = obj.optString("secondaryDns", VpnProfile.DEFAULT_SECONDARY_DNS),
        dualStackIpv6 = obj.optBoolean("dualStackIpv6", true),
        autoReconnect = obj.optBoolean("autoReconnect", true)
    )

    companion object {
        private const val PREFS_NAME = "onet_vpn_profiles"
        private const val KEY_PROFILES = "profiles_json"
        private const val KEY_SELECTED_ID = "selected_profile_id"
        private const val KEY_SCHEMA_VERSION = "profiles_schema_version"
        private const val CURRENT_SCHEMA_VERSION = 3
        private const val DEFAULT_ACQUA_HOST = "onet-vpn.acq.lat"
        private const val DEFAULT_ACQUA_XHTTP_ID = "default-acquacloud-xhttp"
        private const val LEGACY_ACQUA_WS_ID = "default-acquacloud-tls"

        // Mesmo UUID inicial gerado em ./onet-vpn/server/.env como exemplo editável
        const val SAMPLE_UUID = "4ad08bb6-4f7a-4553-a085-a91b19e63a25"

        fun defaultXhttpProfile(): VpnProfile = VpnProfile(
            id = DEFAULT_ACQUA_XHTTP_ID,
            name = "AcquaCloud · XHTTP H2 (Turbo)",
            serverAddress = DEFAULT_ACQUA_HOST,
            port = 443,
            uuid = SAMPLE_UUID,
            wsPath = "/xhttp",
            wsHost = DEFAULT_ACQUA_HOST,
            sni = DEFAULT_ACQUA_HOST,
            tlsEnabled = true,
            allowInsecure = false,
            fingerprint = VpnProfile.DEFAULT_FINGERPRINT,
            transport = "xhttp",
            mtu = VpnProfile.DEFAULT_MTU,
            primaryDns = VpnProfile.DEFAULT_PRIMARY_DNS,
            secondaryDns = VpnProfile.DEFAULT_SECONDARY_DNS,
            dualStackIpv6 = true,
            autoReconnect = true
        )

        fun defaultProfiles(): List<VpnProfile> = listOf(
            defaultXhttpProfile(),
            VpnProfile(
                id = LEGACY_ACQUA_WS_ID,
                name = "AcquaCloud · WebSocket (TLS)",
                serverAddress = DEFAULT_ACQUA_HOST,
                port = 443,
                uuid = SAMPLE_UUID,
                wsPath = "/ws",
                wsHost = DEFAULT_ACQUA_HOST,
                sni = DEFAULT_ACQUA_HOST,
                tlsEnabled = true,
                allowInsecure = false,
                fingerprint = VpnProfile.DEFAULT_FINGERPRINT,
                transport = "ws",
                mtu = VpnProfile.DEFAULT_MTU,
                primaryDns = VpnProfile.DEFAULT_PRIMARY_DNS,
                secondaryDns = VpnProfile.DEFAULT_SECONDARY_DNS,
                dualStackIpv6 = true,
                autoReconnect = true
            ),
            VpnProfile(
                id = "default-test-10080",
                name = "Teste Rápido · Porta 10080",
                serverAddress = "seu-servidor.acquacloud.com",
                port = 10080,
                uuid = SAMPLE_UUID,
                wsPath = "/ws",
                tlsEnabled = false,
                allowInsecure = false,
                fingerprint = VpnProfile.DEFAULT_FINGERPRINT,
                transport = "ws",
                mtu = VpnProfile.DEFAULT_MTU,
                primaryDns = VpnProfile.DEFAULT_PRIMARY_DNS,
                secondaryDns = VpnProfile.DEFAULT_SECONDARY_DNS,
                dualStackIpv6 = true,
                autoReconnect = true
            )
        )
    }
}
