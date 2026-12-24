package io.github.mabdulwahed.notati.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper

class PhoneNetwork(context: Context) : Network {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    override val online get() = manager.getNetworkCapabilities(manager.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    override val metered get() = manager.isActiveNetworkMetered

    /** Calls `onConnected` on the main thread whenever there is a network, for as long as `work` goes on. */
    suspend fun <T> watch(onConnected: () -> Unit, work: suspend () -> T): T {
        val callback = object : ConnectivityManager.NetworkCallback() { override fun onAvailable(network: android.net.Network) = onConnected() }
        manager.registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper()))
        try { return work() } finally { manager.unregisterNetworkCallback(callback) }
    }
}
