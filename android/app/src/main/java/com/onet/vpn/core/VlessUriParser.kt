package com.onet.vpn.core

import com.onet.vpn.model.VpnProfile
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID

object VlessUriParser {
    private val UUID_REGEX =
        Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private val SUPPORTED_TRANSPORTS = setOf("ws", "tcp", "grpc", "xhttp")
    private val SUPPORTED_SECURITY = setOf("tls", "none", "reality")

    data class ValidationResult(
        val isValid: Boolean,
        val summary: String,
        val errors: List<String>,
        val profile: VpnProfile? = null
    )

    fun parse(rawUri: String): Result<VpnProfile> = runCatching {
        val trimmed = rawUri.trim()
        require(trimmed.startsWith("vless://", ignoreCase = true)) {
            "O link precisa começar com vless://"
        }

        val uri = URI(trimmed)
        val uuid = uri.userInfo?.trim().orEmpty()
        require(UUID_REGEX.matches(uuid)) {
            "UUID inválido. Use o formato RFC 4122 (ex.: xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx)."
        }

        val rawHost = uri.host?.trim().orEmpty()
        require(rawHost.isNotEmpty()) {
            "Endereço do servidor ausente."
        }
        val cleanHost = rawHost.removePrefix("[").removeSuffix("]")

        val port = uri.port
        require(port in 1..65535) {
            "Porta inválida ($port). Informe um valor entre 1 e 65535."
        }

        val params = parseQuery(uri.rawQuery)
        val transport = params["type"]?.lowercase()?.takeIf { it.isNotBlank() } ?: "ws"
        require(transport in SUPPORTED_TRANSPORTS) {
            "Transporte '$transport' não suportado. Use ws, tcp, grpc ou xhttp."
        }

        val security = params["security"]?.lowercase()?.takeIf { it.isNotBlank() }
            ?: if (port == 443) "tls" else "none"
        require(security in SUPPORTED_SECURITY) {
            "Segurança '$security' inválida. Use tls, none ou reality."
        }

        val tlsEnabled = security != "none"
        val defaultPath = if (transport == "xhttp") "/xhttp" else "/ws"
        val rawPath = params["path"]?.takeIf { it.isNotBlank() } ?: defaultPath
        val wsPath = if (rawPath.startsWith("/")) rawPath else "/$rawPath"
        val wsHost = params["host"].orEmpty().trim()
        val sni = params["sni"].orEmpty().trim()
        val fingerprint = params["fp"]?.trim()?.takeIf { it.isNotBlank() } ?: VpnProfile.DEFAULT_FINGERPRINT
        val flow = params["flow"].orEmpty().trim()
        val allowInsecureRaw = params["allowInsecure"]?.lowercase()
        val allowInsecure = when (allowInsecureRaw) {
            "1", "true", "yes" -> true
            else -> false
        }
        val pinnedCertSha256 = params["pcs"]
            ?.takeIf { it.isNotBlank() }
            ?: params["pinnedPeerCertSha256"].orEmpty().trim()

        val remarks = uri.rawFragment
            ?.takeIf { it.isNotBlank() }
            ?.let(::decode)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "ONet $cleanHost:$port"

        VpnProfile(
            id = UUID.randomUUID().toString(),
            name = remarks,
            serverAddress = cleanHost,
            port = port,
            uuid = uuid.lowercase(),
            wsPath = wsPath,
            wsHost = wsHost,
            sni = sni,
            tlsEnabled = tlsEnabled,
            allowInsecure = allowInsecure,
            pinnedPeerCertSha256 = pinnedCertSha256,
            fingerprint = fingerprint,
            transport = transport,
            flow = flow,
            mtu = VpnProfile.DEFAULT_MTU,
            primaryDns = VpnProfile.DEFAULT_PRIMARY_DNS,
            secondaryDns = VpnProfile.DEFAULT_SECONDARY_DNS,
            dualStackIpv6 = true,
            autoReconnect = true
        )
    }

    fun validate(rawUri: String): ValidationResult {
        val trimmed = rawUri.trim()
        if (trimmed.isEmpty()) {
            return ValidationResult(
                isValid = false,
                summary = "Cole um link vless:// para validar.",
                errors = listOf("Link vazio.")
            )
        }
        val errors = mutableListOf<String>()
        if (!trimmed.startsWith("vless://", ignoreCase = true)) {
            errors += "Esquema inválido: deve iniciar com vless://"
        }

        val result = parse(trimmed)
        if (result.isSuccess) {
            val profile = result.getOrThrow()
            val secLabel = if (profile.tlsEnabled) "TLS ativo" else "sem TLS"
            val summary = "Link válido · ${profile.serverAddress}:${profile.port} · ${profile.transport.uppercase()} ($secLabel)"
            return ValidationResult(
                isValid = true,
                summary = summary,
                errors = emptyList(),
                profile = profile
            )
        }

        val causeMsg = result.exceptionOrNull()?.message ?: "Sintaxe vless:// inválida."
        if (errors.none { it.contains(causeMsg, ignoreCase = true) }) {
            errors += causeMsg
        }
        return ValidationResult(
            isValid = false,
            summary = "Falha na validação do link vless://",
            errors = errors
        )
    }

    fun toUri(profile: VpnProfile): String {
        val hostFormatted = if (profile.serverAddress.contains(":") && !profile.serverAddress.startsWith("[")) {
            "[${profile.serverAddress}]"
        } else {
            profile.serverAddress
        }

        val queryParts = mutableListOf(
            "encryption=none",
            "security=${if (profile.tlsEnabled) "tls" else "none"}",
            "type=${encode(profile.transport)}"
        )

        if (profile.transport.equals("ws", ignoreCase = true) ||
            profile.transport.equals("xhttp", ignoreCase = true)
        ) {
            val normalizedPath = if (profile.wsPath.startsWith("/")) profile.wsPath else "/${profile.wsPath}"
            queryParts += "path=${encode(normalizedPath)}"
            if (profile.wsHost.isNotBlank()) {
                queryParts += "host=${encode(profile.wsHost)}"
            }
        }

        if (profile.tlsEnabled) {
            val sniValue = profile.sni.ifBlank { profile.serverAddress }
            queryParts += "sni=${encode(sniValue)}"
            if (profile.fingerprint.isNotBlank()) {
                queryParts += "fp=${encode(profile.fingerprint)}"
            }
            if (profile.pinnedPeerCertSha256.isNotBlank()) {
                queryParts += "pcs=${encode(profile.pinnedPeerCertSha256.trim())}"
            } else if (profile.allowInsecure) {
                queryParts += "allowInsecure=1"
            }
        }

        if (profile.flow.isNotBlank()) {
            queryParts += "flow=${encode(profile.flow)}"
        }

        val fragment = encode(profile.name.ifBlank { "ONet" })
        return "vless://${profile.uuid}@$hostFormatted:${profile.port}?${queryParts.joinToString("&")}#$fragment"
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split("&")
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) {
                    null
                } else {
                    val key = decode(pair.substring(0, idx))
                    val value = decode(pair.substring(idx + 1))
                    key to value
                }
            }
            .toMap()
    }

    private fun decode(value: String): String =
        URLDecoder.decode(value, StandardCharsets.UTF_8.name())

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
}
