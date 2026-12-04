package app.rokupad.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import java.net.Inet4Address

/**
 * Android-side network helpers: find the Wi-Fi network, the phone's own
 * IPv4 address on it, and hold a MulticastLock while SSDP runs.
 */
class WifiHelper(context: Context) {
    private val app = context.applicationContext
    private val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager

    /** The Wi-Fi (or Ethernet) network, even if a VPN or mobile data is the default route. */
    @Suppress("DEPRECATION")
    fun lanNetwork(): Network? {
        val all = cm.allNetworks
        for (n in all) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return n
        }
        return null
    }

    fun isOnLan(): Boolean = lanNetwork() != null

    /** Phone's IPv4 and prefix length on the LAN, e.g. ("192.168.1.23", 24). */
    fun ownIpv4(): Pair<String, Int>? {
        val n = lanNetwork() ?: return null
        val lp: LinkProperties = cm.getLinkProperties(n) ?: return null
        for (la in lp.linkAddresses) {
            val a = la.address
            if (a is Inet4Address && !a.isLoopbackAddress) return (a.hostAddress ?: continue) to la.prefixLength
        }
        return null
    }

    fun vpnActive(): Boolean {
        val n = cm.activeNetwork ?: return false
        return cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    }

    private var lock: WifiManager.MulticastLock? = null

    @Synchronized fun acquireMulticast() {
        if (lock == null) {
            lock = wifi.createMulticastLock("rokupad-ssdp").apply { setReferenceCounted(false) }
        }
        try { lock?.acquire() } catch (_: RuntimeException) { }
    }

    @Synchronized fun releaseMulticast() {
        try { if (lock?.isHeld == true) lock?.release() } catch (_: RuntimeException) { }
    }
}
