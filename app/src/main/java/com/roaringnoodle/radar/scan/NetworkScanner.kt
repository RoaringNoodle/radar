package com.roaringnoodle.radar.scan

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import com.roaringnoodle.radar.model.Signal
import com.roaringnoodle.radar.model.SignalKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * Devices on the Wi-Fi network you're connected to: TVs, speakers, printers, consoles, the router.
 * Uses mDNS / DNS-SD (how Chromecast and AirPlay announce themselves) and SSDP / UPnP.
 * Devices are merged by IP address, so one TV shows up once.
 */
class NetworkScanner(context: Context, private val hub: SignalHub, private val scope: CoroutineScope) {

    private val appContext = context.applicationContext
    private val nsd = appContext.getSystemService(NsdManager::class.java)
    private val wifi = appContext.getSystemService(WifiManager::class.java)
    private val connectivity = appContext.getSystemService(ConnectivityManager::class.java)

    private val listeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val devices = ConcurrentHashMap<String, LanDevice>()
    private val fetchedDescriptions = ConcurrentHashMap.newKeySet<String>()
    private var resolveQueue = Channel<Pair<NsdServiceInfo, String>>(Channel.UNLIMITED)
    private var jobs = mutableListOf<Job>()

    private class LanDevice(val ip: String) {
        var friendlyName: String? = null
        var model: String? = null
        var manufacturer: String? = null
        val services = linkedSetOf<String>()
        val serviceNames = linkedSetOf<String>()
        var server: String? = null
        var isGateway = false
        var lastSeen = 0L
    }

    fun onWifi(): Boolean {
        val cm = connectivity ?: return false
        return try {
            cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        } catch (e: Exception) {
            false
        }
    }

    fun start() {
        if (jobs.isNotEmpty()) return
        resolveQueue = Channel(Channel.UNLIMITED)
        startDiscovery()
        jobs += scope.launch(Dispatchers.IO) { resolveWorker() }
        jobs += scope.launch(Dispatchers.IO) {
            while (isActive) {
                if (onWifi()) {
                    markGateway()
                    try {
                        ssdpSweep()
                    } catch (_: Exception) {
                    }
                }
                delay(SWEEP_INTERVAL_MS)
            }
        }
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        resolveQueue.close()
        listeners.forEach { l ->
            try {
                nsd?.stopServiceDiscovery(l)
            } catch (_: Exception) {
            }
        }
        listeners.clear()
    }

    // ---- mDNS / DNS-SD -------------------------------------------------------------

    private fun startDiscovery() {
        val manager = nsd ?: return
        for ((type, label) in SERVICE_TYPES) {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onDiscoveryStarted(serviceType: String) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    resolveQueue.trySend(serviceInfo to label)
                }
                override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
            }
            try {
                manager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
                listeners += listener
            } catch (_: Exception) {
            }
        }
    }

    /** Older Android versions only allow one resolve at a time, so resolve one by one. */
    private suspend fun resolveWorker() {
        for ((info, label) in resolveQueue) {
            val resolved = resolve(info)
            @Suppress("DEPRECATION")
            val ip = (resolved?.host as? Inet4Address)?.hostAddress
            if (resolved == null || ip == null) {
                // Couldn't resolve: still show it, keyed by name.
                upsertDevice("name:${info.serviceName}") { d ->
                    d.services += label
                    d.serviceNames += info.serviceName
                }
                continue
            }
            val attrs = try {
                resolved.attributes.mapValues { (_, v) -> v?.let { String(it, Charsets.UTF_8) } }
            } catch (e: Exception) {
                emptyMap()
            }
            upsertDevice(ip) { d ->
                d.services += label
                d.serviceNames += info.serviceName
                val friendly = attrs["fn"] ?: attrs["n"]
                if (!friendly.isNullOrBlank()) d.friendlyName = friendly
                val model = attrs["md"] ?: attrs["model"] ?: attrs["am"] ?: attrs["ty"] ?: attrs["product"]
                if (!model.isNullOrBlank()) d.model = model.trim('(', ')')
            }
            // A name-only entry for the same service can go now that we know its IP.
            if (devices.remove("name:${info.serviceName}") != null) hub.remove("lan:name:${info.serviceName}")
        }
    }

    private suspend fun resolve(info: NsdServiceInfo): NsdServiceInfo? {
        val manager = nsd ?: return null
        return withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                try {
                    @Suppress("DEPRECATION")
                    manager.resolveService(info, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }

                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            if (cont.isActive) cont.resume(serviceInfo)
                        }
                    })
                } catch (e: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    // ---- SSDP / UPnP ---------------------------------------------------------------

    private fun ssdpSweep() {
        val lock = wifi?.createMulticastLock("radar-ssdp")?.apply {
            setReferenceCounted(false)
            acquire()
        }
        try {
            DatagramSocket().use { socket ->
                socket.soTimeout = 1000
                val message = (
                    "M-SEARCH * HTTP/1.1\r\n" +
                        "HOST: 239.255.255.250:1900\r\n" +
                        "MAN: \"ssdp:discover\"\r\n" +
                        "MX: 2\r\n" +
                        "ST: ssdp:all\r\n\r\n"
                    ).toByteArray()
                val group = InetAddress.getByName("239.255.255.250")
                repeat(2) { socket.send(DatagramPacket(message, message.size, group, 1900)) }

                val buffer = ByteArray(4096)
                val deadline = System.currentTimeMillis() + 3500
                val locations = mutableMapOf<String, String>()
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (e: SocketTimeoutException) {
                        continue
                    }
                    val ip = (packet.address as? Inet4Address)?.hostAddress ?: continue
                    val headers = parseHeaders(String(packet.data, 0, packet.length, Charsets.UTF_8))
                    val st = headers["ST"] ?: headers["NT"] ?: ""
                    upsertDevice(ip) { d ->
                        ssdpLabel(st, headers["SERVER"])?.let { d.services += it }
                        headers["SERVER"]?.let { d.server = it }
                    }
                    headers["LOCATION"]?.let { locations.putIfAbsent(ip, it) }
                }
                // Read each device's UPnP description once, for its friendly name and model.
                for ((ip, location) in locations) {
                    if (!fetchedDescriptions.add(ip)) continue
                    fetchDescription(ip, location)
                }
            }
        } finally {
            try {
                lock?.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun parseHeaders(text: String): Map<String, String> =
        text.lineSequence().drop(1).mapNotNull { line ->
            val i = line.indexOf(':')
            if (i <= 0) null else line.substring(0, i).trim().uppercase() to line.substring(i + 1).trim()
        }.toMap()

    private fun ssdpLabel(st: String, server: String?): String? {
        val s = st.lowercase()
        val srv = server?.lowercase() ?: ""
        return when {
            "internetgatewaydevice" in s || "wanconnection" in s || "wandevice" in s -> "Router (UPnP)"
            "zoneplayer" in s -> "Sonos"
            "roku" in s || "roku" in srv -> "Roku"
            "dial-multiscreen" in s -> "Smart TV / cast target"
            "mediarenderer" in s -> "Media player"
            "mediaserver" in s -> "Media server"
            "printer" in s -> "Printer"
            "hue" in srv || "ipbridge" in srv -> "Philips Hue bridge"
            "basic" in s -> null
            else -> null
        }
    }

    private fun fetchDescription(ip: String, location: String) {
        try {
            val url = URL(location)
            // Only follow description links that point back at the device that answered.
            if (url.host != ip || url.protocol != "http") return
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 1500
            conn.readTimeout = 1500
            val xml = conn.inputStream.bufferedReader().use { it.readText().take(64_000) }
            conn.disconnect()
            upsertDevice(ip) { d ->
                xmlTag(xml, "friendlyName")?.let { d.friendlyName = d.friendlyName ?: it }
                xmlTag(xml, "manufacturer")?.let { d.manufacturer = it }
                xmlTag(xml, "modelName")?.let { d.model = d.model ?: it }
            }
        } catch (_: Exception) {
        }
    }

    private fun xmlTag(xml: String, tag: String): String? =
        Regex("<$tag>\\s*([^<]{1,120}?)\\s*</$tag>", RegexOption.IGNORE_CASE)
            .find(xml)?.groupValues?.get(1)
            ?.replace("&amp;", "&")?.replace("&apos;", "'")?.replace("&quot;", "\"")
            ?.takeIf { it.isNotBlank() }

    // ---- Router ----------------------------------------------------------------------

    private fun markGateway() {
        val cm = connectivity ?: return
        val gateway = try {
            val props = cm.getLinkProperties(cm.activeNetwork)
            props?.routes?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
        } catch (e: Exception) {
            null
        } ?: return
        upsertDevice(gateway) { d -> d.isGateway = true }
    }

    // ---- Publishing ------------------------------------------------------------------

    private fun upsertDevice(key: String, change: (LanDevice) -> Unit) {
        val device = devices.getOrPut(key) { LanDevice(key) }
        val signal = synchronized(device) {
            change(device)
            device.lastSeen = System.currentTimeMillis()
            toSignal(key, device)
        }
        hub.upsert(signal)
    }

    private fun toSignal(key: String, d: LanDevice): Signal {
        val isNameOnly = key.startsWith("name:")
        val ip = if (isNameOnly) null else key
        val name = when {
            d.friendlyName != null -> d.friendlyName!!
            d.isGateway -> "Your router"
            d.serviceNames.isNotEmpty() -> cleanServiceName(d.serviceNames.first())
            d.model != null -> d.model!!
            d.services.isNotEmpty() -> d.services.first()
            ip != null -> ip
            else -> "Network device"
        }
        val category = when {
            d.isGateway -> "Router"
            else -> d.services.firstOrNull() ?: "Network device"
        }
        val details = buildList {
            ip?.let { add("IP address" to it) }
            if (d.services.isNotEmpty()) add("Offers" to d.services.joinToString(", "))
            d.manufacturer?.let { add("Manufacturer" to it) }
            d.model?.let { add("Model" to it) }
            d.server?.let { add("Server" to it.take(80)) }
            if (d.isGateway) add("Role" to "Default gateway")
        }
        return Signal(
            id = "lan:$key",
            kind = SignalKind.NETWORK,
            name = name,
            category = category,
            vendor = d.manufacturer,
            lastSeen = d.lastSeen,
            isConnected = d.isGateway,
            details = details,
        )
    }

    /** Chromecasts announce as "Chromecast-3f9a…": drop the long hex tail. */
    private fun cleanServiceName(raw: String): String =
        raw.replace(Regex("[-_][0-9a-fA-F]{12,}$"), "").replace('-', ' ').trim().ifBlank { raw }

    companion object {
        private const val SWEEP_INTERVAL_MS = 45_000L
        private const val RESOLVE_TIMEOUT_MS = 4_000L

        private val SERVICE_TYPES = listOf(
            "_googlecast._tcp" to "Chromecast / Google TV",
            "_airplay._tcp" to "AirPlay",
            "_raop._tcp" to "AirPlay speaker",
            "_spotify-connect._tcp" to "Spotify Connect",
            "_sonos._tcp" to "Sonos",
            "_androidtvremote2._tcp" to "Android TV",
            "_amzn-wplay._tcp" to "Fire TV",
            "_ipp._tcp" to "Printer",
            "_printer._tcp" to "Printer",
            "_hap._tcp" to "HomeKit accessory",
            "_matter._tcp" to "Matter device",
            "_companion-link._tcp" to "Apple device",
            "_smb._tcp" to "File share",
            "_workstation._tcp" to "Computer",
            "_http._tcp" to "Web interface",
        )
    }
}
