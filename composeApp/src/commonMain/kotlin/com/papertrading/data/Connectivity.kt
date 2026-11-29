package com.papertrading.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the app can reach the internet, judged by its own requests: any network failure (no
 * route, DNS, timeout) marks it offline; any response at all, even an HTTP error, marks it online.
 * The app requires a connection, so the UI shows a banner and pauses trading while offline.
 */
class Connectivity {
    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online.asStateFlow()

    /** The server answered (whatever the status). */
    fun reachable() {
        _online.value = true
    }

    /** The request never got an answer. */
    fun unreachable() {
        _online.value = false
    }
}
