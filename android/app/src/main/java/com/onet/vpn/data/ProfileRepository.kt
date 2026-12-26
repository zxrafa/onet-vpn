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
            return defaults
        }

        return runCatching {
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
        fingerprint = obj.optString("fingerprint", "chrome"),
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
        // Mesmo UUID inicial gerado em ./onet-vpn/server/.env como exemplo editável
        const val SAMPLE_UUID = "4ad08bb6-4f7a-4553-a085-a91b19e63a25"

        fun defaultProfiles(): List<VpnProfile> = listOf(
            VpnProfile(
                id = "default-acquacloud-tls",
                name = "AcquaCloud · onet-vpn.acq.lat",
                serverAddress = "onet-vpn.acq.lat",
                port = 443,
                uuid = SAMPLE_UUID,
                wsPath = "/ws",
                wsHost = "onet-vpn.acq.lat",
                sni = "onet-vpn.acq.lat",
                tlsEnabled = true,
                allowInsecure = false,
                fingerprint = "chrome",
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
                fingerprint = "chrome",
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
