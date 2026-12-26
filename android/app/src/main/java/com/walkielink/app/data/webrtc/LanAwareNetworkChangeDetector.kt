package com.walkielink.app.data.webrtc

import android.content.Context
import android.util.Log
import org.webrtc.NetworkChangeDetector
import org.webrtc.NetworkChangeDetectorFactory
import org.webrtc.NetworkMonitorAutoDetect
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Wraps WebRTC's default NetworkMonitorAutoDetect so local Wi-Fi / Android Mobile Hotspot
 * interfaces (e.g. ap0, swlan0, wlan1) that ConnectivityManager omits from validated networks
 * are still exposed to WebRTC's ICE host candidate gatherer.
 */
class LanAwareNetworkChangeDetectorFactory : NetworkChangeDetectorFactory {
    override fun create(
        observer: NetworkChangeDetector.Observer,
        context: Context
    ): NetworkChangeDetector {
        val delegate = NetworkMonitorAutoDetect(observer, context)
        return LanAwareNetworkChangeDetector(delegate)
    }
}

private class LanAwareNetworkChangeDetector(
    private val delegate: NetworkMonitorAutoDetect
) : NetworkChangeDetector {

    override fun getCurrentConnectionType(): NetworkChangeDetector.ConnectionType {
        val baseType = delegate.currentConnectionType
        if (baseType == NetworkChangeDetector.ConnectionType.CONNECTION_NONE &&
            discoverLocalLanInterfaces(existingIps = emptySet()).isNotEmpty()
        ) {
            return NetworkChangeDetector.ConnectionType.CONNECTION_WIFI
        }
        return baseType
    }

    override fun supportNetworkCallback(): Boolean = delegate.supportNetworkCallback()

    override fun getActiveNetworkList(): List<NetworkChangeDetector.NetworkInformation>? {
        val baseList = delegate.activeNetworkList?.toMutableList() ?: mutableListOf()
        val existingIps = HashSet<String>()

        for (info in baseList) {
            for (ip in info.ipAddresses) {
                val host = try {
                    java.net.InetAddress.getByAddress(ip.address).hostAddress
                } catch (_: Exception) {
                    null
                }
                if (host != null) {
                    existingIps.add(host)
                }
            }
        }

        val missingLan = discoverLocalLanInterfaces(existingIps)
        if (missingLan.isNotEmpty()) {
            baseList.addAll(missingLan)
        }
        return baseList
    }

    override fun destroy() {
        delegate.destroy()
    }

    private fun discoverLocalLanInterfaces(
        existingIps: Set<String>
    ): List<NetworkChangeDetector.NetworkInformation> {
        val discovered = mutableListOf<NetworkChangeDetector.NetworkInformation>()

        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            var index = 1L
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue

                val nameLower = iface.name.lowercase()
                if (IGNORED_IFACE_PREFIXES.any { nameLower.startsWith(it) }) {
                    continue
                }

                val addrs = iface.inetAddresses
                val lanIpv4Bytes = mutableListOf<NetworkChangeDetector.IPAddress>()
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && addr.isSiteLocalAddress) {
                        val ipStr = addr.hostAddress ?: continue
                        if (!existingIps.contains(ipStr)) {
                            lanIpv4Bytes.add(NetworkChangeDetector.IPAddress(addr.address))
                            Log.i(
                                TAG,
                                "Exposing unadvertised LAN/hotspot interface=${iface.name} ip=$ipStr to WebRTC ICE"
                            )
                        }
                    }
                }

                if (lanIpv4Bytes.isNotEmpty()) {
                    val syntheticHandle = SYNTHETIC_HANDLE_BASE + index
                    index += 1L
                    discovered.add(
                        NetworkChangeDetector.NetworkInformation(
                            iface.name,
                            NetworkChangeDetector.ConnectionType.CONNECTION_WIFI,
                            NetworkChangeDetector.ConnectionType.CONNECTION_NONE,
                            syntheticHandle,
                            lanIpv4Bytes.toTypedArray(),
                            NetworkChangeDetector.NetworkSlice.NO_SLICE
                        )
                    )
                }
            }
        } catch (ex: Exception) {
            Log.w(TAG, "LAN interface scan failed: ${ex.message}")
        }

        return discovered
    }

    companion object {
        private const val TAG = "WALKIE_WEBRTC"
        private const val SYNTHETIC_HANDLE_BASE = 0x57414C4B0000L
        private val IGNORED_IFACE_PREFIXES = listOf(
            "rmnet",
            "v4-rmnet",
            "ccmni",
            "tun",
            "ppp",
            "dummy"
        )
    }
}
