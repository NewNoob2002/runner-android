package com.wycstudios.runner.android.services.keepalive

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class NetworkTransport {
    Wifi,
    Cellular,
    Vpn,
    Ethernet,
    Other,
}

data class NetworkSnapshot(
    val networkId: Long,
    val transports: Set<NetworkTransport>,
    val validated: Boolean,
)

sealed interface NetworkTransition {
    data object None : NetworkTransition
    data object Lost : NetworkTransition
    data object Recovered : NetworkTransition
    data class Switched(val forceReconnect: Boolean) : NetworkTransition
}

/**
 * Pure classifier tracking network handle and transport transitions (Wi-Fi ↔ cellular/VPN)
 * without triggering spurious reconnects on initial callback registration.
 */
class NetworkTransitionClassifier {
    private var initialized: Boolean = false
    private var current: NetworkSnapshot? = null
    private var lost: Boolean = false

    fun onNetworkAvailable(next: NetworkSnapshot): NetworkTransition {
        if (!initialized) {
            initialized = true
            current = next
            lost = false
            return NetworkTransition.None
        }
        val prev = current
        current = next
        if (lost || prev == null) {
            lost = false
            return NetworkTransition.Recovered
        }
        if (prev.networkId != next.networkId) {
            return NetworkTransition.Switched(forceReconnect = true)
        }
        if (prev.transports != next.transports) {
            val vpnChanged = (NetworkTransport.Vpn in prev.transports) != (NetworkTransport.Vpn in next.transports)
            return NetworkTransition.Switched(forceReconnect = vpnChanged)
        }
        if (!prev.validated && next.validated) {
            return NetworkTransition.Recovered
        }
        return NetworkTransition.None
    }

    fun onNetworkLost(networkId: Long): NetworkTransition {
        val prev = current
        if (!initialized) {
            initialized = true
            lost = true
            return NetworkTransition.Lost
        }
        if (prev == null || prev.networkId != networkId) {
            return NetworkTransition.None
        }
        current = null
        lost = true
        return NetworkTransition.Lost
    }
}

/**
 * Latches `forceReconnect` across coalesced callbacks within a debounce window so an
 * `onCapabilitiesChanged` (`forceReconnect = false`) immediately following `onAvailable`
 * (`forceReconnect = true`) never downgrades a required reconnect.
 */
internal class NetworkHandoffCoalescer {
    private val classifier = NetworkTransitionClassifier()
    private var hasPending: Boolean = false
    private var pendingForceReconnect: Boolean = false

    fun onSnapshot(snapshot: NetworkSnapshot): Boolean? {
        val force = when (val transition = classifier.onNetworkAvailable(snapshot)) {
            NetworkTransition.None, NetworkTransition.Lost -> return null
            NetworkTransition.Recovered -> true
            is NetworkTransition.Switched -> transition.forceReconnect
        }
        hasPending = true
        pendingForceReconnect = pendingForceReconnect || force
        return pendingForceReconnect
    }

    fun onLost(networkId: Long): Boolean {
        val lost = classifier.onNetworkLost(networkId) is NetworkTransition.Lost
        if (lost) resetPending()
        return lost
    }

    fun consumePending(): Boolean? {
        if (!hasPending) return null
        val force = pendingForceReconnect
        resetPending()
        return force
    }

    fun resetPending() {
        hasPending = false
        pendingForceReconnect = false
    }
}

/**
 * Monitors Android default network changes via [ConnectivityManager.NetworkCallback] and notifies
 * [onReconnectNeeded] after a short settle debounce so Wi-Fi ↔ cellular/VPN transitions recover
 * cleanly without dropping retained drafts.
 */
class NetworkMonitor(
    context: Context,
    private val scope: CoroutineScope,
    private val onReconnectNeeded: (forceReconnect: Boolean) -> Unit,
    private val debounceMs: Long = 500L,
) {
    private val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
    private val lock = Any()
    private val coalescer = NetworkHandoffCoalescer()
    private var debounceJob: Job? = null
    private var registered: Boolean = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val caps = connectivityManager?.getNetworkCapabilities(network)
            handleSnapshot(snapshotOf(network, caps))
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            handleSnapshot(snapshotOf(network, networkCapabilities))
        }

        override fun onLost(network: Network) {
            synchronized(lock) {
                if (coalescer.onLost(network.networkHandle)) {
                    debounceJob?.cancel()
                    debounceJob = null
                }
            }
        }
    }

    fun start() {
        synchronized(lock) {
            if (registered || connectivityManager == null) return
            val started = runCatching {
                connectivityManager.registerDefaultNetworkCallback(callback)
            }.isSuccess
            registered = started
        }
    }

    fun stop() {
        synchronized(lock) {
            if (!registered || connectivityManager == null) return
            debounceJob?.cancel()
            debounceJob = null
            coalescer.resetPending()
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
            registered = false
        }
    }

    private fun handleSnapshot(snapshot: NetworkSnapshot) {
        synchronized(lock) {
            coalescer.onSnapshot(snapshot) ?: return
            debounceJob?.cancel()
            debounceJob = scope.launch {
                delay(debounceMs)
                val force = synchronized(lock) {
                    debounceJob = null
                    coalescer.consumePending()
                } ?: return@launch
                onReconnectNeeded(force)
            }
        }
    }

    private fun snapshotOf(network: Network, caps: NetworkCapabilities?): NetworkSnapshot {
        val transports = LinkedHashSet<NetworkTransport>()
        if (caps != null) {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) transports.add(NetworkTransport.Wifi)
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) transports.add(NetworkTransport.Cellular)
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) transports.add(NetworkTransport.Vpn)
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) transports.add(NetworkTransport.Ethernet)
        }
        if (transports.isEmpty()) transports.add(NetworkTransport.Other)
        val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        return NetworkSnapshot(
            networkId = network.networkHandle,
            transports = transports,
            validated = validated,
        )
    }
}
