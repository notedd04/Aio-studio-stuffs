package com.example.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ConnectivityObserver(context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _networkType = MutableStateFlow(readCurrentNetworkType())
    val networkType: StateFlow<NetworkType> = _networkType.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _networkType.value = readCurrentNetworkType()
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            _networkType.value = classifyCapabilities(networkCapabilities)
        }

        override fun onLost(network: Network) {
            _networkType.value = readCurrentNetworkType()
        }
    }

    init {
        runCatching {
            connectivityManager.registerDefaultNetworkCallback(callback)
        }
    }

    fun refresh() {
        _networkType.value = readCurrentNetworkType()
    }

    fun release() {
        runCatching {
            connectivityManager.unregisterNetworkCallback(callback)
        }
    }

    private fun readCurrentNetworkType(): NetworkType {
        val active = connectivityManager.activeNetwork ?: return NetworkType.OFFLINE
        val caps = connectivityManager.getNetworkCapabilities(active) ?: return NetworkType.OFFLINE
        return classifyCapabilities(caps)
    }

    internal fun classifyCapabilities(caps: NetworkCapabilities): NetworkType {
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (!hasInternet) return NetworkType.OFFLINE
        val isUnmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        return if (isUnmetered && isWifi) {
            NetworkType.WIFI_UNMETERED
        } else {
            NetworkType.CELLULAR_METERED
        }
    }
}
