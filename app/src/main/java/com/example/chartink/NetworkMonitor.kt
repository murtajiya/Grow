package com.example.chartink

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper

/** Reports whether the device has an internet-capable default network. Callbacks arrive on the main thread. */
class NetworkMonitor(context: Context, private val onChange: (Boolean) -> Unit) {
    private val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var registered = false

    var online: Boolean = currentlyOnline()
        private set

    private fun currentlyOnline(): Boolean {
        val mgr = cm ?: return true
        return try {
            val caps = mgr.getNetworkCapabilities(mgr.activeNetwork ?: return false) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Throwable) {
            true
        }
    }

    private fun update(value: Boolean) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { update(value) }
            return
        }
        if (value != online) {
            online = value
            onChange(value)
        }
    }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
            update(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))

        override fun onLost(network: Network) = update(false)
    }

    fun start() {
        if (registered) return
        val mgr = cm ?: return
        online = currentlyOnline()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                mgr.registerDefaultNetworkCallback(callback, handler)
            } else {
                mgr.registerDefaultNetworkCallback(callback)
            }
            registered = true
        } catch (_: Exception) {
            registered = false
        }
    }

    fun stop() {
        if (!registered) return
        val mgr = cm ?: return
        try {
            mgr.unregisterNetworkCallback(callback)
        } catch (_: IllegalArgumentException) {
            // already unregistered
        }
        registered = false
    }
}
