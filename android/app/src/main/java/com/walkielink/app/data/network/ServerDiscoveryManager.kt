package com.walkielink.app.data.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.walkielink.app.data.model.DiscoveredServer
import com.walkielink.app.data.model.optCleanString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Discovers local Walkie Link relay servers with zero internet access:
 * 1) Primary: Android NsdManager (mDNS/DNS-SD `_walkielink._tcp.`)
 * 2) Fallback: IPv4 UDP broadcast probe (`port 41234`, `"WALKIE_DISCOVER_V1"`)
 * 3) Mandatory HTTP `/api/health` validation before returning candidates.
 */
class ServerDiscoveryManager(private val appContext: Context) {

    private val wifiManager =
        appContext.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val nsdManager =
        appContext.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager

    suspend fun discoverServers(clientDeviceId: String): List<DiscoveredServer> =
        withContext(Dispatchers.IO) {
            val multicastLock = createMulticastLock()
            val candidatesByEndpoint = ConcurrentHashMap<String, CandidateEndpoint>()

            try {
                try {
                    multicastLock?.acquire()
                } catch (ex: Exception) {
                    Log.w(TAG, "MulticastLock acquire warning: ${ex.message}")
                }

                coroutineScope {
                    // Start NSD mDNS discovery immediately
                    val nsdJob = async {
                        runNsdDiscovery(candidatesByEndpoint, timeoutMs = NSD_WINDOW_MS)
                    }

                    // Trigger UDP broadcast fallback slightly staggered (or parallel) so slow mDNS routers never stall
                    val udpJob = async {
                        delay(350)
                        if (candidatesByEndpoint.isEmpty()) {
                            Log.i(TAG, "Running UDP broadcast discovery fallback...")
                        }
                        runUdpDiscovery(clientDeviceId, candidatesByEndpoint, timeoutMs = UDP_WINDOW_MS)
                    }

                    nsdJob.await()
                    udpJob.await()
                }

                val uniqueCandidates = candidatesByEndpoint.values.toList()
                Log.i(TAG, "Raw discovery candidates=${uniqueCandidates.size}; validating /api/health")

                if (uniqueCandidates.isEmpty()) {
                    return@withContext emptyList()
                }

                val validated = coroutineScope {
                    uniqueCandidates.map { c ->
                        async {
                            validateCandidateHealth(c)
                        }
                    }.awaitAll().filterNotNull()
                }

                // Deduplicate multi-interface hits sharing the same serverId, keeping lowest latency / mDNS preferred
                val deduped = validated
                    .groupBy { it.serverId.ifBlank { it.displayAddress } }
                    .map { (_, group) ->
                        group.minWithOrNull(
                            compareBy<DiscoveredServer>(
                                { if (it.discoveryMethod.contains("mDNS")) 0 else 1 },
                                { it.latencyMs }
                            )
                        )!!
                    }
                    .sortedBy { it.latencyMs }

                Log.i(TAG, "Validated Walkie servers=${deduped.size}: ${deduped.map { it.displayAddress }}")
                deduped
            } finally {
                try {
                    if (multicastLock?.isHeld == true) {
                        multicastLock.release()
                    }
                } catch (_: Exception) {
                }
            }
        }

    suspend fun validateServerHealth(
        host: String,
        port: Int,
        methodLabel: String = "Saved"
    ): DiscoveredServer? = withContext(Dispatchers.IO) {
        validateCandidateHealth(
            CandidateEndpoint(
                host = host,
                port = port,
                method = methodLabel,
                hintName = "Walkie Link"
            )
        )
    }

    private suspend fun runNsdDiscovery(
        sink: ConcurrentHashMap<String, CandidateEndpoint>,
        timeoutMs: Long
    ) {
        val manager = nsdManager ?: return
        val resolvedQueue = ConcurrentLinkedQueue<NsdServiceInfo>()
        val isResolving = AtomicBoolean(false)
        val stopped = AtomicBoolean(false)

        fun pumpResolveQueue() {
            if (stopped.get()) return
            if (!isResolving.compareAndSet(false, true)) return
            val next = resolvedQueue.poll()
            if (next == null) {
                isResolving.set(false)
                return
            }

            try {
                @Suppress("DEPRECATION")
                manager.resolveService(next, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {
                        Log.w(TAG, "NSD resolve failed name=${serviceInfo?.serviceName} code=$errorCode")
                        isResolving.set(false)
                        pumpResolveQueue()
                    }

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo?) {
                        try {
                            if (serviceInfo != null) {
                                val resolvedHost = extractIpv4Host(serviceInfo)
                                val port = serviceInfo.port
                                if (resolvedHost != null && port in 1..65535) {
                                    val key = "$resolvedHost:$port"
                                    sink.putIfAbsent(
                                        key,
                                        CandidateEndpoint(
                                            host = resolvedHost,
                                            port = port,
                                            method = "mDNS",
                                            hintName = serviceInfo.serviceName ?: "Walkie Link"
                                        )
                                    )
                                    Log.i(TAG, "NSD resolved ${serviceInfo.serviceName} -> $key")
                                }
                            }
                        } finally {
                            isResolving.set(false)
                            pumpResolveQueue()
                        }
                    }
                })
            } catch (ex: Exception) {
                Log.w(TAG, "NSD resolve exception: ${ex.message}")
                isResolving.set(false)
                pumpResolveQueue()
            }
        }

        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
                Log.w(TAG, "NSD start failed code=$errorCode")
            }

            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {
                Log.w(TAG, "NSD stop failed code=$errorCode")
            }

            override fun onDiscoveryStarted(serviceType: String?) {
                Log.d(TAG, "NSD discovery started type=$serviceType")
            }

            override fun onDiscoveryStopped(serviceType: String?) {
                Log.d(TAG, "NSD discovery stopped")
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                if (serviceInfo == null || stopped.get()) return
                val type = serviceInfo.serviceType ?: ""
                if (type.contains("walkielink", ignoreCase = true)) {
                    Log.i(TAG, "NSD found service=${serviceInfo.serviceName} type=$type")
                    resolvedQueue.add(serviceInfo)
                    pumpResolveQueue()
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo?) {
                Log.d(TAG, "NSD lost service=${serviceInfo?.serviceName}")
            }
        }

        try {
            manager.discoverServices(NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
            val deadline = SystemClock.elapsedRealtime() + timeoutMs
            while (SystemClock.elapsedRealtime() < deadline) {
                delay(150)
            }
        } catch (ex: Exception) {
            Log.w(TAG, "NSD discover error: ${ex.message}")
        } finally {
            stopped.set(true)
            try {
                manager.stopServiceDiscovery(discoveryListener)
            } catch (_: Exception) {
            }
        }
    }

    private fun extractIpv4Host(info: NsdServiceInfo): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val v4 = info.hostAddresses.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            if (v4?.hostAddress != null) return v4.hostAddress
        }
        @Suppress("DEPRECATION")
        val legacyHost = info.host
        if (legacyHost is Inet4Address && !legacyHost.isLoopbackAddress) {
            return legacyHost.hostAddress
        }
        val rawAddr = legacyHost?.hostAddress ?: return null
        return if (!rawAddr.contains(':') && rawAddr != "127.0.0.1") rawAddr else null
    }

    private fun runUdpDiscovery(
        clientDeviceId: String,
        sink: ConcurrentHashMap<String, CandidateEndpoint>,
        timeoutMs: Long
    ) {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 450
            }

            val probeBytes = JSONObject().apply {
                put("type", "WALKIE_DISCOVER_V1")
                put("clientDeviceId", clientDeviceId)
                put("ts", System.currentTimeMillis())
            }.toString().toByteArray(Charsets.UTF_8)

            val targets = collectBroadcastAddresses()
            val deadline = SystemClock.elapsedRealtime() + timeoutMs
            var nextSendAt = 0L
            val recvBuf = ByteArray(1536)

            while (SystemClock.elapsedRealtime() < deadline) {
                val now = SystemClock.elapsedRealtime()
                if (now >= nextSendAt) {
                    nextSendAt = now + 700L
                    for (addr in targets) {
                        try {
                            socket.send(DatagramPacket(probeBytes, probeBytes.size, addr, UDP_DISCOVERY_PORT))
                        } catch (_: Exception) {
                        }
                    }
                }

                try {
                    val packet = DatagramPacket(recvBuf, recvBuf.size)
                    socket.receive(packet)
                    val raw = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val obj = JSONObject(raw)
                    if (obj.optString("type") == "WALKIE_SERVER_OFFER_V1" &&
                        obj.optString("service") == "walkie-server"
                    ) {
                        val host = obj.optCleanString("host") ?: packet.address?.hostAddress
                        val port = obj.optInt("port", 3000)
                        val name = obj.optCleanString("serverName") ?: "Walkie Link"
                        if (!host.isNullOrBlank() && host != "127.0.0.1" && port in 1..65535) {
                            val key = "$host:$port"
                            sink.putIfAbsent(
                                key,
                                CandidateEndpoint(
                                    host = host,
                                    port = port,
                                    method = "UDP",
                                    hintName = name
                                )
                            )
                            Log.i(TAG, "UDP discovery offer from $key ($name)")
                        }
                    }
                } catch (_: SocketTimeoutException) {
                } catch (_: Exception) {
                }
            }
        } catch (ex: Exception) {
            Log.w(TAG, "UDP discovery error: ${ex.message}")
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun collectBroadcastAddresses(): List<InetAddress> {
        val list = LinkedHashSet<InetAddress>()
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                for (ifAddr in iface.interfaceAddresses) {
                    val bcast = ifAddr.broadcast
                    if (bcast is Inet4Address) {
                        list.add(bcast)
                    }
                }
            }
        } catch (_: Exception) {
        }
        try {
            list.add(InetAddress.getByName("255.255.255.255"))
        } catch (_: Exception) {
        }
        return list.toList()
    }

    private fun validateCandidateHealth(candidate: CandidateEndpoint): DiscoveredServer? {
        val healthUrl = "http://${candidate.host}:${candidate.port}/api/health"
        var conn: HttpURLConnection? = null
        val start = SystemClock.elapsedRealtime()
        return try {
            conn = (URL(healthUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = HEALTH_TIMEOUT_MS
                readTimeout = HEALTH_TIMEOUT_MS
                useCaches = false
            }
            val code = conn.responseCode
            if (code !in 200..299) return null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            if (!json.optBoolean("ok", false)) return null
            if (json.optString("service", "") != "walkie-server") return null

            val elapsed = (SystemClock.elapsedRealtime() - start).coerceAtLeast(1L)
            DiscoveredServer(
                serverId = json.optCleanString("serverId") ?: "${candidate.host}:${candidate.port}",
                serverName = json.optCleanString("serverName") ?: candidate.hintName,
                host = candidate.host,
                port = candidate.port,
                protocolVersion = json.optString("version", "6.0.0"),
                discoveryMethod = candidate.method,
                latencyMs = elapsed
            )
        } catch (ex: Exception) {
            Log.d(TAG, "Health check failed for $healthUrl: ${ex.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun createMulticastLock(): WifiManager.MulticastLock? {
        return try {
            wifiManager?.createMulticastLock("walkielink_discovery")?.apply {
                setReferenceCounted(false)
            }
        } catch (_: Exception) {
            null
        }
    }

    private data class CandidateEndpoint(
        val host: String,
        val port: Int,
        val method: String,
        val hintName: String
    )

    companion object {
        private const val TAG = "WALKIE_DISCOVERY"
        private const val NSD_SERVICE_TYPE = "_walkielink._tcp."
        private const val UDP_DISCOVERY_PORT = 41234
        private const val NSD_WINDOW_MS = 2800L
        private const val UDP_WINDOW_MS = 2200L
        private const val HEALTH_TIMEOUT_MS = 2500
    }
}
