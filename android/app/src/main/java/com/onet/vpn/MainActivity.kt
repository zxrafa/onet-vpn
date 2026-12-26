package com.onet.vpn

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.onet.vpn.ui.ONetApp
import com.onet.vpn.ui.theme.ONetTheme
import com.onet.vpn.vpn.NetworkHandoverMonitor
import com.onet.vpn.vpn.ONetVpnService
import com.onet.vpn.vpn.VpnStateHolder

class MainActivity : ComponentActivity() {

    private var pendingConnect = false

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            ONetVpnService.start(this)
        } else {
            VpnStateHolder.updateStats {
                it.copy(lastEvent = "Permissão de VPN cancelada pelo usuário")
            }
        }
        pendingConnect = false
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        if (pendingConnect) {
            launchVpnPermissionOrStart()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val cm = getSystemService(ConnectivityManager::class.java)
        if (cm != null) {
            VpnStateHolder.updateStats {
                it.copy(
                    activeNetworkLabel = NetworkHandoverMonitor.currentNetworkLabel(cm),
                    networkWarning = NetworkHandoverMonitor.currentNetworkWarning(cm)
                )
            }
        }

        setContent {
            ONetTheme {
                ONetApp(
                    onRequestConnect = { requestConnect() },
                    onRequestDisconnect = { ONetVpnService.stop(this) },
                    onRequestPing = { ONetVpnService.measurePing(this) },
                    onRequestDiagnostic = { ONetVpnService.runDiagnostic(this) }
                )
            }
        }
    }

    private fun requestConnect() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingConnect = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        launchVpnPermissionOrStart()
    }

    private fun launchVpnPermissionOrStart() {
        val prepareIntent: Intent? = VpnService.prepare(this)
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            ONetVpnService.start(this)
        }
    }
}
