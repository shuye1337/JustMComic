package com.justmcomic.app.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class NetworkKind {
    WIFI_UNMETERED,
    CELLULAR_METERED,
    OFFLINE,
}

data class NetworkState(
    val kind: NetworkKind = NetworkKind.WIFI_UNMETERED,
    val generation: Long = 0L,
)

/**
 * Observes default network connectivity and unmetered status (API 24+ compatible)
 * to drive adaptive reader preloading and reset stale route penalties on network switches.
 */
class NetworkMonitor(context: Context) {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    @Volatile
    private var lastNetworkHandle: Long? = null

    private val _state = MutableStateFlow(readInitialState())
    val state: StateFlow<NetworkState> = _state.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            updateState(network, connectivityManager?.getNetworkCapabilities(network))
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            updateState(network, networkCapabilities)
        }

        override fun onLost(network: Network) {
            val active = runCatching { connectivityManager?.activeNetwork }.getOrNull()
            if (active == null) {
                emit(null, NetworkKind.OFFLINE)
            } else if (active != network) {
                updateState(active, connectivityManager?.getNetworkCapabilities(active))
            }
        }
    }

    init {
        runCatching {
            connectivityManager?.registerDefaultNetworkCallback(callback)
        }
    }

    private fun readInitialState(): NetworkState {
        val cm = connectivityManager ?: return NetworkState(NetworkKind.WIFI_UNMETERED, 0L)
        return runCatching {
            val active = cm.activeNetwork ?: return NetworkState(NetworkKind.OFFLINE, 0L)
            lastNetworkHandle = active.networkHandle
            NetworkState(classify(cm.getNetworkCapabilities(active)), 0L)
        }.getOrDefault(NetworkState(NetworkKind.WIFI_UNMETERED, 0L))
    }

    private fun updateState(network: Network, capabilities: NetworkCapabilities?) {
        val kind = classify(capabilities)
        emit(network.networkHandle, kind)
    }

    private fun emit(networkHandle: Long?, kind: NetworkKind) {
        val prev = _state.value
        val handleChanged = networkHandle != lastNetworkHandle
        lastNetworkHandle = networkHandle
        if (prev.kind != kind || handleChanged) {
            _state.value = NetworkState(
                kind = kind,
                generation = prev.generation + 1L,
            )
        }
    }

    private fun classify(capabilities: NetworkCapabilities?): NetworkKind {
        if (capabilities == null) return NetworkKind.OFFLINE
        val hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (!hasInternet) return NetworkKind.OFFLINE
        val isUnmetered = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        return if (isUnmetered) NetworkKind.WIFI_UNMETERED else NetworkKind.CELLULAR_METERED
    }
}
