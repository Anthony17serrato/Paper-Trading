package com.papertrading.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest

/**
 * The platform's own view of the network: true while the device has a working internet connection
 * over any transport (Wi-Fi, mobile data, Ethernet, VPN). Android reports a *validated* network;
 * iOS reports a satisfied path.
 *
 * It only listens while the app is in the foreground ([start] / [stop]). In the background the OS
 * defers or cuts the app's network (Android Doze, App Standby), so a background reading is stale or
 * wrong. [start] re-reads the current network straight away.
 */
interface NetworkMonitor {
    val connected: StateFlow<Boolean>

    /** The app came to the foreground: read the network now and follow its changes. */
    fun start() {}

    /** The app left the foreground: stop listening. */
    fun stop() {}
}

/**
 * Whether the app can reach the internet. The app needs a connection, so the UI shows a banner and
 * pauses trading while offline.
 *
 * With a [network] monitor (Android, iOS) the platform decides: it counts mobile data and isn't
 * fooled by one slow request. Coming back online is reported immediately; going offline only once
 * it has lasted [OFFLINE_GRACE_MILLIS], because a network is briefly unvalidated while switching
 * (Wi-Fi to mobile data) or right after the phone wakes from Doze. Without a monitor (desktop
 * preview, tests) it falls back to the app's own requests, and only calls it offline after
 * [FAILURES_FOR_OFFLINE] network failures in a row, since mobile requests fail now and then.
 */
class Connectivity(private val network: NetworkMonitor? = null, scope: CoroutineScope? = null) {
    private var failures = 0
    private val fromRequests = MutableStateFlow(true)

    @OptIn(ExperimentalCoroutinesApi::class)
    val online: StateFlow<Boolean> = when {
        network == null -> fromRequests.asStateFlow()
        scope == null -> network.connected
        else -> network.connected
            .transformLatest { connected ->
                if (!connected) delay(OFFLINE_GRACE_MILLIS)
                emit(connected)
            }
            .stateIn(scope, SharingStarted.Eagerly, network.connected.value)
    }

    /** The app came to the foreground. */
    fun foreground() {
        network?.start()
    }

    /** The app went to the background. */
    fun background() {
        network?.stop()
    }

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
        const val OFFLINE_GRACE_MILLIS = 3_000L
    }
}
