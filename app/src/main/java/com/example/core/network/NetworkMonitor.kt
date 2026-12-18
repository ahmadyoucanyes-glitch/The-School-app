package com.example.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

class NetworkMonitor(context: Context) {
  private val connectivityManager =
    context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

  fun isCurrentlyOnline(): Boolean {
    val network = connectivityManager.activeNetwork ?: return false
    val caps = connectivityManager.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
      caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
  }

  val isOnlineFlow: Flow<Boolean> =
    callbackFlow {
        fun emitCurrent() {
          val net = connectivityManager.activeNetwork
          val caps = net?.let { connectivityManager.getNetworkCapabilities(it) }
          val online =
            caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
          trySend(online)
        }

        emitCurrent()
        val callback =
          object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = emitCurrent()

            override fun onLost(network: Network) = emitCurrent()

            override fun onCapabilitiesChanged(
              network: Network,
              networkCapabilities: NetworkCapabilities,
            ) = emitCurrent()
          }

        val request =
          NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        connectivityManager.registerNetworkCallback(request, callback)
        awaitClose { connectivityManager.unregisterNetworkCallback(callback) }
      }
      .distinctUntilChanged()
}
