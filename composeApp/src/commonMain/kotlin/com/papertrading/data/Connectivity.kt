package com.papertrading.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The platform's own view of the network: true while the device has a working internet connection
 * over any transport (Wi-Fi, mobile data, Ethernet, VPN). Android reports a *validated* network;
 * iOS reports a satisfied path. Updates the moment the network changes.
 */
interface NetworkMonitor {
    val connected: StateFlow<Boolean>
}

/**
 * Whether the app can reach the internet. The app needs a connection, so the UI shows a banner and
 * pauses trading while offline.
 *
 * With a [network] monitor (Android, iOS) the platform decides: it counts mobile data, notices a
 * lost connection immediately, and isn't fooled by one slow request. Without one (desktop preview,
 * tests) it falls back to the app's own requests, and only calls it offline after
 * [FAILURES_FOR_OFFLINE] network failures in a row, since mobile requests fail now and then.
 */
class Connectivity(private val network: NetworkMonitor? = null) {
    private var failures = 0
    private val fromRequests = MutableStateFlow(true)

    val online: StateFlow<Boolean> = network?.connected ?: fromRequests.asStateFlow()

    /** The server answered (whatever the status). */
    fun reachable() {
        failures = 0
        fromRequests.value = true
    }

    /** A request never got an answer. */
    fun unreachable() {
        failures++
        if (failures >= FAILURES_FOR_OFFLINE) fromRequests.value = false
    }

    companion object {
        const val FAILURES_FOR_OFFLINE = 2
    }
}
