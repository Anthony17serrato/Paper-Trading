package com.papertrading.android

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.papertrading.data.NetworkMonitor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android's view of the network: connected while the default network (Wi-Fi, mobile data,
 * Ethernet, VPN, whichever the system uses) has internet that Android has validated.
 *
 * Listens only while the app is in the foreground ([start] / [stop], driven by the UI's
 * lifecycle). In Doze or App Standby, Android cuts a background app's network and holds back
 * callbacks, so a callback left registered reports stale or wrong state when the app returns.
 * [start] reads the current network first, then follows changes. One instance per process ([get]).
 */
class AndroidNetworkMonitor private constructor(context: Context) : NetworkMonitor {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val _connected = MutableStateFlow(current())
    override val connected: StateFlow<Boolean> = _connected.asStateFlow()
    private var callback: ConnectivityManager.NetworkCallback? = null

    @Synchronized
    override fun start() {
        if (callback != null) return
        _connected.value = current()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                _connected.value = capabilities.hasInternet()
            }

            override fun onLost(network: Network) {
                _connected.value = current()
            }
        }
        manager.registerDefaultNetworkCallback(cb)
        callback = cb
    }

    @Synchronized
    override fun stop() {
        val cb = callback ?: return
        callback = null
        runCatching { manager.unregisterNetworkCallback(cb) }
    }

    private fun current(): Boolean = manager.getNetworkCapabilities(manager.activeNetwork)?.hasInternet() == true

    private fun NetworkCapabilities.hasInternet(): Boolean =
        hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) || hasTransport(NetworkCapabilities.TRANSPORT_VPN))

    companion object {
        @Volatile private var instance: AndroidNetworkMonitor? = null

        fun get(context: Context): AndroidNetworkMonitor =
            instance ?: synchronized(this) { instance ?: AndroidNetworkMonitor(context.applicationContext).also { instance = it } }
    }
}
