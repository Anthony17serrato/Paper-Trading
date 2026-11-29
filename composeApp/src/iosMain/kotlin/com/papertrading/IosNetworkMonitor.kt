package com.papertrading

import com.papertrading.data.NetworkMonitor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.Network.nw_path_get_status
import platform.Network.nw_path_monitor_cancel
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_monitor_t
import platform.Network.nw_path_status_satisfied
import platform.darwin.dispatch_get_main_queue

/**
 * iOS's view of the network (Wi-Fi, cellular, wired): connected while the path is satisfied.
 * Listens only while the app is in the foreground; a cancelled monitor can't restart, so [start]
 * creates a new one (which reports the current path straight away).
 */
class IosNetworkMonitor : NetworkMonitor {
    private val _connected = MutableStateFlow(true)
    override val connected: StateFlow<Boolean> = _connected.asStateFlow()
    private var monitor: nw_path_monitor_t? = null

    override fun start() {
        if (monitor != null) return
        val m = nw_path_monitor_create()
        nw_path_monitor_set_update_handler(m) { path ->
            _connected.value = nw_path_get_status(path) == nw_path_status_satisfied
        }
        nw_path_monitor_set_queue(m, dispatch_get_main_queue())
        nw_path_monitor_start(m)
        monitor = m
    }

    override fun stop() {
        monitor?.let { nw_path_monitor_cancel(it) }
        monitor = null
    }
}
