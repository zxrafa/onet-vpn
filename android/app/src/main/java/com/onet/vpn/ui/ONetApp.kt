package com.onet.vpn.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.onet.vpn.core.VlessUriParser
import com.onet.vpn.data.ProfileRepository
import com.onet.vpn.model.VpnProfile
import com.onet.vpn.model.VpnRuntimeStats
import com.onet.vpn.model.VpnState
import com.onet.vpn.ui.components.GlassCard
import com.onet.vpn.ui.components.PowerOrbButton
import com.onet.vpn.ui.components.StatusPill
import com.onet.vpn.ui.theme.LocalONetPalette
import com.onet.vpn.vpn.VpnStateHolder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ONetApp(
    onRequestConnect: () -> Unit,
    onRequestDisconnect: () -> Unit,
    onRequestPing: () -> Unit,
    onRequestDiagnostic: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalONetPalette.current
    val repository = remember { ProfileRepository(context) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val vpnState by VpnStateHolder.state.collectAsStateWithLifecycle()
    val runtimeStats by VpnStateHolder.stats.collectAsStateWithLifecycle()

    var profiles by remember { mutableStateOf(repository.loadProfiles()) }
    var selectedProfile by remember { mutableStateOf(repository.getSelectedProfile()) }
    var currentTab by remember { mutableIntStateOf(0) }

    var showImportSheet by remember { mutableStateOf(false) }
    var importUriText by remember { mutableStateOf("") }
    var importValidation by remember { mutableStateOf<VlessUriParser.ValidationResult?>(null) }

    var validationDialogResult by remember { mutableStateOf<VlessUriParser.ValidationResult?>(null) }

    val qrLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents?.trim()
        if (!contents.isNullOrEmpty()) {
            importUriText = contents
            val validation = VlessUriParser.validate(contents)
            importValidation = validation
            showImportSheet = true
        }
    }

    fun showMessage(msg: String) {
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    fun refreshProfiles(selectId: String? = null) {
        profiles = repository.loadProfiles()
        if (selectId != null) {
            repository.setSelectedProfileId(selectId)
        }
        selectedProfile = repository.getSelectedProfile()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(palette.backgroundTop, palette.backgroundBottom)
                )
            )
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(bottom = 86.dp)
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .statusBarsPadding()
            ) {
                if (currentTab == 0) {
                    HomeScreen(
                        vpnState = vpnState,
                        stats = runtimeStats,
                        profiles = profiles,
                        selectedProfile = selectedProfile,
                        onToggleConnection = {
                            when (vpnState) {
                                is VpnState.Connected,
                                is VpnState.Connecting,
                                is VpnState.Reconnecting -> onRequestDisconnect()
                                else -> onRequestConnect()
                            }
                        },
                        onSelectProfile = { profile ->
                            repository.setSelectedProfileId(profile.id)
                            selectedProfile = profile
                            showMessage("Perfil selecionado: ${profile.name}")
                        },
                        onMeasurePing = onRequestPing,
                        onPasteLink = {
                            val clip = readClipboard(context)
                            importUriText = clip
                            importValidation = if (clip.isNotBlank()) VlessUriParser.validate(clip) else null
                            showImportSheet = true
                        },
                        onScanQr = {
                            val options = ScanOptions().apply {
                                setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                setPrompt("Aponte para o QR Code vless://")
                                setBeepEnabled(false)
                                setOrientationLocked(true)
                            }
                            qrLauncher.launch(options)
                        },
                        onValidateActive = {
                            val uri = VlessUriParser.toUri(selectedProfile)
                            validationDialogResult = VlessUriParser.validate(uri)
                        },
                        onCopyError = { errText ->
                            copyToClipboard(context, "ONet Error", errText)
                            showMessage("Erro copiado")
                        },
                        onRunDiagnostic = onRequestDiagnostic,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    SettingsScreen(
                        profile = selectedProfile,
                        onSave = { updated ->
                            repository.upsertProfile(updated, select = true)
                            refreshProfiles(updated.id)
                            showMessage("Configuração salva")
                        },
                        onDuplicateAsNew = { updated ->
                            val copy = updated.copy(
                                id = UUID.randomUUID().toString(),
                                name = "${updated.name} (Cópia)"
                            )
                            repository.upsertProfile(copy, select = true)
                            refreshProfiles(copy.id)
                            showMessage("Novo perfil criado: ${copy.name}")
                        },
                        onDelete = { id ->
                            if (profiles.size <= 1) {
                                showMessage("Mantenha pelo menos um perfil.")
                            } else {
                                repository.deleteProfile(id)
                                refreshProfiles()
                                showMessage("Perfil removido")
                            }
                        },
                        onCopyUri = { updated ->
                            val uri = VlessUriParser.toUri(updated)
                            copyToClipboard(context, "ONet VLESS", uri)
                            showMessage("Link vless:// copiado")
                        },
                        onValidateUri = { updated ->
                            val uri = VlessUriParser.toUri(updated)
                            validationDialogResult = VlessUriParser.validate(uri)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(82.dp))
            }
        }

        // Floating glass bottom navigation bar
        FloatingGlassNavBar(
            currentTab = currentTab,
            onTabSelected = { currentTab = it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 14.dp)
        )
    }

    if (showImportSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showImportSheet = false },
            sheetState = sheetState,
            containerColor = palette.glassSurfaceElevated,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Importar link vless://",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary
                )
                Text(
                    text = "Cole o link gerado pelo setup-vps.sh ou pelo painel 3x-ui. O app valida a sintaxe antes de importar.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )

                OutlinedTextField(
                    value = importUriText,
                    onValueChange = {
                        importUriText = it
                        importValidation = null
                    },
                    label = { Text("URI vless://") },
                    placeholder = { Text("vless://uuid@servidor:443?type=ws&security=tls#ONet") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 5,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    shape = RoundedCornerShape(16.dp),
                    colors = onetTextFieldColors()
                )

                importValidation?.let { res ->
                    ValidationBanner(result = res)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val clip = readClipboard(context)
                            importUriText = clip
                            importValidation = VlessUriParser.validate(clip)
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Colar")
                    }

                    OutlinedButton(
                        onClick = { importValidation = VlessUriParser.validate(importUriText) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Validar")
                    }
                }

                Button(
                    onClick = {
                        val check = VlessUriParser.validate(importUriText)
                        importValidation = check
                        val imported = check.profile
                        if (check.isValid && imported != null) {
                            repository.upsertProfile(imported, select = true)
                            refreshProfiles(imported.id)
                            showImportSheet = false
                            importUriText = ""
                            importValidation = null
                            showMessage("Perfil importado: ${imported.name}")
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                ) {
                    Text("Validar e Importar", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    validationDialogResult?.let { result ->
        AlertDialog(
            onDismissRequest = { validationDialogResult = null },
            containerColor = palette.glassSurfaceElevated,
            shape = RoundedCornerShape(24.dp),
            icon = {
                Icon(
                    imageVector = if (result.isValid) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = if (result.isValid) palette.connected else palette.error,
                    modifier = Modifier.size(30.dp)
                )
            },
            title = {
                Text(
                    text = if (result.isValid) "Sintaxe válida" else "Sintaxe inválida",
                    color = palette.textPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(result.summary, color = palette.textPrimary)
                    if (result.errors.isNotEmpty()) {
                        result.errors.forEach { err ->
                            Text("• $err", color = palette.error, style = MaterialTheme.typography.bodyMedium)
                        }
                    } else {
                        result.profile?.let { p ->
                            Text(
                                text = "UUID: ${p.uuid.take(8)}…${p.uuid.takeLast(4)}\nPath WS: ${p.wsPath}\nMTU: ${p.mtu} · DNS: ${p.primaryDns}, ${p.secondaryDns}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { validationDialogResult = null }) {
                    Text("Fechar", color = palette.accent)
                }
            }
        )
    }

    runtimeStats.diagnosticReport?.let { report ->
        AlertDialog(
            onDismissRequest = {
                VpnStateHolder.updateStats { it.copy(diagnosticReport = null) }
            },
            containerColor = palette.glassSurfaceElevated,
            shape = RoundedCornerShape(24.dp),
            icon = {
                Icon(
                    imageVector = Icons.Rounded.NetworkCheck,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(28.dp)
                )
            },
            title = {
                Text("Diagnóstico de Rede", color = palette.textPrimary)
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = report,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = palette.textPrimary
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        copyToClipboard(context, "ONet Diagnóstico", report)
                        showMessage("Diagnóstico copiado")
                    }
                ) {
                    Text("Copiar", color = palette.accent)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        VpnStateHolder.updateStats { it.copy(diagnosticReport = null) }
                    }
                ) {
                    Text("Fechar", color = palette.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun HomeScreen(
    vpnState: VpnState,
    stats: VpnRuntimeStats,
    profiles: List<VpnProfile>,
    selectedProfile: VpnProfile,
    onToggleConnection: () -> Unit,
    onSelectProfile: (VpnProfile) -> Unit,
    onMeasurePing: () -> Unit,
    onPasteLink: () -> Unit,
    onScanQr: () -> Unit,
    onValidateActive: () -> Unit,
    onCopyError: (String) -> Unit,
    onRunDiagnostic: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalONetPalette.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(stats.connectedSinceMs, vpnState) {
        if (vpnState is VpnState.Connected && stats.connectedSinceMs != null) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    val statusText = when (vpnState) {
        is VpnState.Connected -> "Protegido"
        is VpnState.Connecting -> "Conectando"
        is VpnState.Reconnecting -> "Reconectando"
        is VpnState.Error -> "Erro"
        is VpnState.Disconnected -> "Desconectado"
    }
    val statusColor = when (vpnState) {
        is VpnState.Connected -> palette.connected
        is VpnState.Connecting, is VpnState.Reconnecting -> palette.connecting
        is VpnState.Error -> palette.error
        is VpnState.Disconnected -> palette.textSecondary
    }

    val elapsedSeconds = if (vpnState is VpnState.Connected && stats.connectedSinceMs != null) {
        ((nowMs - stats.connectedSinceMs) / 1000L).coerceAtLeast(0L)
    } else {
        0L
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Editorial top header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "ONet VPN",
                    style = MaterialTheme.typography.headlineLarge,
                    color = palette.textPrimary
                )
                Text(
                    text = stats.coreVersion.ifBlank { "Xray-core integrado" },
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textSecondary
                )
            }
            StatusPill(label = statusText, dotColor = statusColor)
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusPill(
                label = stats.activeNetworkLabel,
                dotColor = palette.accent,
                icon = Icons.Rounded.Wifi
            )
            StatusPill(
                label = "${selectedProfile.transport.uppercase()} · MTU ${selectedProfile.mtu}",
                dotColor = palette.connected,
                icon = Icons.Rounded.Shield
            )
        }

        stats.networkWarning?.let { warning ->
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onRunDiagnostic),
                shape = RoundedCornerShape(14.dp),
                color = palette.connecting.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, palette.connecting.copy(alpha = 0.38f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = palette.connecting,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = warning,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textPrimary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        PowerOrbButton(
            vpnState = vpnState,
            onClick = onToggleConnection
        )

        if (vpnState is VpnState.Error) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                shape = RoundedCornerShape(16.dp),
                color = palette.error.copy(alpha = 0.1f),
                border = BorderStroke(1.dp, palette.error.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Detalhes do erro",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.error
                        )
                        TextButton(
                            onClick = { onCopyError(vpnState.message) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copiar erro",
                                tint = palette.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Copiar", color = palette.error, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Text(
                        text = vpnState.message,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        color = palette.error
                    )
                }
            }
        } else {
            val isPingFailure = stats.lastEvent.startsWith("Ping falhou", ignoreCase = true)
            Text(
                text = if (isPingFailure) "${stats.lastEvent} (toque para diagnóstico)" else stats.lastEvent,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isPingFailure) palette.connecting else palette.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = if (isPingFailure) {
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onRunDiagnostic)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                } else {
                    Modifier
                }
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Telemetry row: Ping & Traffic/Duration
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GlassCard(
                modifier = Modifier.weight(1f),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(16.dp),
                onClick = onMeasurePing
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Latência", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    if (stats.isMeasuringPing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.accent)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.NetworkCheck,
                            contentDescription = "Medir ping",
                            tint = palette.accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stats.pingMs?.let { "$it ms" } ?: "— ms",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary
                )
                Text(
                    text = "Toque para testar",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
            }

            GlassCard(
                modifier = Modifier.weight(1f),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Sessão", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    Icon(
                        imageVector = Icons.Rounded.SwapVert,
                        contentDescription = null,
                        tint = palette.connected,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (elapsedSeconds > 0L) formatDuration(elapsedSeconds) else "00:00",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary
                )
                Text(
                    text = "↓ ${formatBytes(stats.downlinkBytes)}  ↑ ${formatBytes(stats.uplinkBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Quick actions card
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 22.dp,
            contentPadding = PaddingValues(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickActionButton(
                    icon = Icons.Rounded.ContentPaste,
                    label = "Colar",
                    onClick = onPasteLink,
                    modifier = Modifier.weight(1f)
                )
                QuickActionButton(
                    icon = Icons.Rounded.QrCodeScanner,
                    label = "QR Code",
                    onClick = onScanQr,
                    modifier = Modifier.weight(1f)
                )
                QuickActionButton(
                    icon = Icons.Rounded.VerifiedUser,
                    label = "Validar",
                    onClick = onValidateActive,
                    modifier = Modifier.weight(1f)
                )
                QuickActionButton(
                    icon = if (stats.isRunningDiagnostic) Icons.Rounded.Refresh else Icons.Rounded.NetworkCheck,
                    label = if (stats.isRunningDiagnostic) "Testando" else "Diagnóstico",
                    onClick = onRunDiagnostic,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Profiles list
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Perfis disponíveis",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary
                )
                Text(
                    text = "${profiles.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textSecondary
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            profiles.forEachIndexed { index, profile ->
                val isSelected = profile.id == selectedProfile.id
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onSelectProfile(profile) },
                    shape = RoundedCornerShape(16.dp),
                    color = if (isSelected) {
                        palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.09f)
                    } else {
                        Color.Transparent
                    },
                    border = if (isSelected) BorderStroke(1.dp, palette.accent.copy(alpha = 0.35f)) else null
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = profile.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${profile.serverAddress}:${profile.port} · ${profile.transport.uppercase()} ${if (profile.tlsEnabled) "TLS" else "Plain"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Selecionado",
                                tint = palette.accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                if (index < profiles.lastIndex) {
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    profile: VpnProfile,
    onSave: (VpnProfile) -> Unit,
    onDuplicateAsNew: (VpnProfile) -> Unit,
    onDelete: (String) -> Unit,
    onCopyUri: (VpnProfile) -> Unit,
    onValidateUri: (VpnProfile) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalONetPalette.current

    var name by remember(profile.id) { mutableStateOf(profile.name) }
    var server by remember(profile.id) { mutableStateOf(profile.serverAddress) }
    var portText by remember(profile.id) { mutableStateOf(profile.port.toString()) }
    var uuid by remember(profile.id) { mutableStateOf(profile.uuid) }
    var transport by remember(profile.id) { mutableStateOf(profile.transport.lowercase().ifBlank { "ws" }) }
    var wsPath by remember(profile.id) { mutableStateOf(profile.wsPath) }
    var sni by remember(profile.id) { mutableStateOf(profile.sni) }
    var tlsEnabled by remember(profile.id) { mutableStateOf(profile.tlsEnabled) }
    var fingerprint by remember(profile.id) { mutableStateOf(profile.fingerprint.ifBlank { VpnProfile.DEFAULT_FINGERPRINT }) }
    var pinnedCertSha256 by remember(profile.id) { mutableStateOf(profile.pinnedPeerCertSha256) }
    var mtuText by remember(profile.id) { mutableStateOf(profile.mtu.toString()) }
    var primaryDns by remember(profile.id) { mutableStateOf(profile.primaryDns) }
    var secondaryDns by remember(profile.id) { mutableStateOf(profile.secondaryDns) }
    var dualStackIpv6 by remember(profile.id) { mutableStateOf(profile.dualStackIpv6) }
    var autoReconnect by remember(profile.id) { mutableStateOf(profile.autoReconnect) }

    fun buildEditedProfile(): VpnProfile {
        val cleanServer = server.trim()
        val updatedWsHost = if (profile.wsHost.isBlank() || profile.wsHost == profile.serverAddress) {
            cleanServer
        } else {
            profile.wsHost
        }
        return profile.copy(
            name = name.trim().ifBlank { "ONet Profile" },
            serverAddress = cleanServer,
            port = portText.toIntOrNull()?.coerceIn(1, 65535) ?: profile.port,
            uuid = uuid.trim().lowercase(),
            transport = transport,
            wsPath = wsPath.trim().let { if (it.startsWith("/")) it else "/$it" },
            wsHost = updatedWsHost,
            sni = sni.trim(),
            tlsEnabled = tlsEnabled,
            allowInsecure = false,
            fingerprint = fingerprint.trim(),
            pinnedPeerCertSha256 = pinnedCertSha256.trim(),
            mtu = mtuText.toIntOrNull()?.coerceIn(1200, 1500) ?: VpnProfile.DEFAULT_MTU,
            primaryDns = primaryDns.trim().ifBlank { VpnProfile.DEFAULT_PRIMARY_DNS },
            secondaryDns = secondaryDns.trim().ifBlank { VpnProfile.DEFAULT_SECONDARY_DNS },
            dualStackIpv6 = dualStackIpv6,
            autoReconnect = autoReconnect
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Configuração",
                    style = MaterialTheme.typography.headlineLarge,
                    color = palette.textPrimary
                )
                Text(
                    text = "Edição rápida sem recompilar o app",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textSecondary
                )
            }
            IconButton(onClick = { onDelete(profile.id) }) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remover perfil", tint = palette.error)
            }
        }

        GlassCard(cornerRadius = 24.dp) {
            Text("Servidor VLESS", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nome do perfil") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = onetTextFieldColors()
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = server,
                    onValueChange = { server = it },
                    label = { Text("Servidor (Host/IP)") },
                    modifier = Modifier.weight(2f),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = onetTextFieldColors()
                )
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                    label = { Text("Porta") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(14.dp),
                    colors = onetTextFieldColors()
                )
            }
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = uuid,
                onValueChange = { uuid = it },
                label = { Text("UUID") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                shape = RoundedCornerShape(14.dp),
                colors = onetTextFieldColors()
            )
            Spacer(modifier = Modifier.height(10.dp))

            Text("Transporte", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("xhttp" to "XHTTP H2", "ws" to "WebSocket", "tcp" to "TCP").forEach { (key, label) ->
                    FilterChip(
                        selected = transport == key,
                        onClick = {
                            if (key == "xhttp" && wsPath == "/ws") wsPath = "/xhttp"
                            if (key == "ws" && wsPath == "/xhttp") wsPath = "/ws"
                            transport = key
                        },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.accent.copy(alpha = 0.14f),
                            selectedLabelColor = palette.accent
                        )
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = wsPath,
                    onValueChange = { wsPath = it },
                    label = { Text(if (transport == "xhttp") "Path XHTTP" else "Path WS") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = onetTextFieldColors()
                )
                OutlinedTextField(
                    value = sni,
                    onValueChange = { sni = it },
                    label = { Text("SNI (TLS)") },
                    modifier = Modifier.weight(1.4f),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = onetTextFieldColors()
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = palette.glassBorder)
            Spacer(modifier = Modifier.height(8.dp))

            SwitchSettingRow(
                title = "TLS ativo",
                subtitle = "Recomendado na porta 443",
                checked = tlsEnabled,
                onCheckedChange = { tlsEnabled = it }
            )
            if (tlsEnabled) {
                Spacer(modifier = Modifier.height(6.dp))
                Text("Fingerprint TLS (uTLS)", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("ios" to "iOS (517B)", "edge" to "Edge", "chrome" to "Chrome").forEach { (fpKey, fpLabel) ->
                        FilterChip(
                            selected = fingerprint.equals(fpKey, ignoreCase = true),
                            onClick = { fingerprint = fpKey },
                            label = { Text(fpLabel) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = palette.accent.copy(alpha = 0.14f),
                                selectedLabelColor = palette.accent
                            )
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = pinnedCertSha256,
                    onValueChange = { pinnedCertSha256 = it },
                    label = { Text("Cert SHA-256 (opcional · pcs)") },
                    placeholder = { Text("Deixe vazio para Let's Encrypt") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    shape = RoundedCornerShape(14.dp),
                    colors = onetTextFieldColors()
                )
            }
        }

        GlassCard(cornerRadius = 24.dp) {
            Text("Otimização Rede Móvel (TIM 4G/5G)", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = mtuText,
                onValueChange = { mtuText = it.filter(Char::isDigit).take(4) },
                label = { Text("MTU (padrão 1400)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(14.dp),
                colors = onetTextFieldColors()
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("1280", "1400", "1500").forEach { preset ->
                    FilterChip(
                        selected = mtuText == preset,
                        onClick = { mtuText = preset },
                        label = { Text(if (preset == "1400") "1400 (TIM)" else preset) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.accent.copy(alpha = 0.14f),
                            selectedLabelColor = palette.accent
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = primaryDns,
                    onValueChange = { primaryDns = it },
                    label = { Text("DNS Primário") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = onetTextFieldColors()
                )
                OutlinedTextField(
                    value = secondaryDns,
                    onValueChange = { secondaryDns = it },
                    label = { Text("DNS Secundário") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = onetTextFieldColors()
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = palette.glassBorder)
            Spacer(modifier = Modifier.height(8.dp))

            SwitchSettingRow(
                title = "Dual-Stack IPv4 + IPv6",
                subtitle = "Evita queda de rota e vazamento DNS na TIM",
                checked = dualStackIpv6,
                onCheckedChange = { dualStackIpv6 = it }
            )
            SwitchSettingRow(
                title = "Reconexão automática",
                subtitle = "Reinicia túnel ao alternar Wi-Fi ↔ Dados Móveis",
                checked = autoReconnect,
                onCheckedChange = { autoReconnect = it }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = { onValidateUri(buildEditedProfile()) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Validar")
            }
            OutlinedButton(
                onClick = { onCopyUri(buildEditedProfile()) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Copiar URI")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = { onDuplicateAsNew(buildEditedProfile()) },
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Salvar Novo")
            }
            Button(
                onClick = { onSave(buildEditedProfile()) },
                modifier = Modifier
                    .weight(1.2f)
                    .height(50.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
            ) {
                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Salvar", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun QuickActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalONetPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(palette.pillNeutralBg.copy(alpha = 0.72f))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = palette.accent,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalONetPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = palette.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = palette.accent
            )
        )
    }
}

@Composable
private fun ValidationBanner(result: VlessUriParser.ValidationResult) {
    val palette = LocalONetPalette.current
    val tint = if (result.isValid) palette.connected else palette.error
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = tint.copy(alpha = 0.1f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (result.isValid) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
            Column {
                Text(result.summary, style = MaterialTheme.typography.labelMedium, color = tint)
                result.errors.firstOrNull()?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = tint)
                }
            }
        }
    }
}

@Composable
private fun FloatingGlassNavBar(
    currentTab: Int,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalONetPalette.current
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = palette.glassSurfaceElevated,
        border = BorderStroke(1.dp, palette.glassBorder),
        shadowElevation = if (palette.isDark) 8.dp else 12.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavTabItem(
                selected = currentTab == 0,
                icon = Icons.Rounded.Home,
                label = "Início",
                onClick = { onTabSelected(0) }
            )
            NavTabItem(
                selected = currentTab == 1,
                icon = Icons.Rounded.Tune,
                label = "Configuração",
                onClick = { onTabSelected(1) }
            )
        }
    }
}

@Composable
private fun NavTabItem(
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val palette = LocalONetPalette.current
    val bgColor = if (selected) palette.accent.copy(alpha = if (palette.isDark) 0.2f else 0.12f) else Color.Transparent
    val contentColor = if (selected) palette.accent else palette.textSecondary

    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, contentDescription = label, tint = contentColor, modifier = Modifier.size(20.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = contentColor
        )
    }
}

@Composable
private fun onetTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = LocalONetPalette.current.accent,
    unfocusedBorderColor = LocalONetPalette.current.glassBorder,
    focusedLabelColor = LocalONetPalette.current.accent,
    cursorColor = LocalONetPalette.current.accent
)

private fun readClipboard(context: Context): String {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return ""
    val item = clipboard.primaryClip?.getItemAt(0) ?: return ""
    return item.coerceToText(context)?.toString()?.trim().orEmpty()
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun formatDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}
