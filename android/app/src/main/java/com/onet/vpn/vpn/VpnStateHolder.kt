package com.onet.vpn.vpn

import com.onet.vpn.model.VpnRuntimeStats
import com.onet.vpn.model.VpnState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object VpnStateHolder {
    private val _state = MutableStateFlow<VpnState>(VpnState.Disconnected)
    val state: StateFlow<VpnState> = _state.asStateFlow()

    private val _stats = MutableStateFlow(VpnRuntimeStats())
    val stats: StateFlow<VpnRuntimeStats> = _stats.asStateFlow()

    fun setState(newState: VpnState, event: String? = null) {
        _state.value = newState
        if (event != null) {
            _stats.update { it.copy(lastEvent = event) }
        }
    }

    fun updateStats(transform: (VpnRuntimeStats) -> VpnRuntimeStats) {
        _stats.update(transform)
    }

    fun resetSessionStats(event: String) {
        _stats.update {
            it.copy(
                uplinkBytes = 0L,
                downlinkBytes = 0L,
                connectedSinceMs = null,
                isMeasuringPing = false,
                lastEvent = event
            )
        }
    }
}
