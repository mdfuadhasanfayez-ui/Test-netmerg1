package com.example.netmerge

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DualNetworkState(
    val wifiNetwork: Network? = null,
    val cellularNetwork: Network? = null
)

/**
 * Keeps both Wi-Fi and Cellular Network handles alive simultaneously
 * so HTTP sockets can be explicitly bound to each interface.
 */
class DualNetworkManager(context: Context) {

    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _state = MutableStateFlow(DualNetworkState())
    val state: StateFlow<DualNetworkState> = _state.asStateFlow()

    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _state.value = _state.value.copy(wifiNetwork = network)
        }

        override fun onLost(network: Network) {
            if (_state.value.wifiNetwork == network) {
                _state.value = _state.value.copy(wifiNetwork = null)
            }
        }
    }

    private val cellularCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _state.value = _state.value.copy(cellularNetwork = network)
        }

        override fun onLost(network: Network) {
            if (_state.value.cellularNetwork == network) {
                _state.value = _state.value.copy(cellularNetwork = null)
            }
        }
    }

    fun start() {
        val wifiReq = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        val cellReq = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        try {
            cm.requestNetwork(wifiReq, wifiCallback)
        } catch (_: Exception) { }

        try {
            cm.requestNetwork(cellReq, cellularCallback)
        } catch (_: Exception) { }
    }

    fun stop() {
        try { cm.unregisterNetworkCallback(wifiCallback) } catch (_: Exception) { }
        try { cm.unregisterNetworkCallback(cellularCallback) } catch (_: Exception) { }
    }
}
