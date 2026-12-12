package com.roaringnoodle.radar.scan

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.roaringnoodle.radar.model.Distance
import com.roaringnoodle.radar.model.Signal
import com.roaringnoodle.radar.model.SignalKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Wi-Fi access points around you. Android only lets a foreground app scan four times
 * every two minutes, so this layer refreshes about every 30 seconds.
 */
class WifiScanner(context: Context, private val hub: SignalHub, private val scope: CoroutineScope) {

    private val appContext = context.applicationContext
    private val wifi = appContext.getSystemService(WifiManager::class.java)
    private var job: Job? = null
    private var registered = false

    /** True when Android refused our last scan request because of throttling. */
    @Volatile var throttled = false
        private set

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            publish()
        }
    }

    fun start() {
        if (job != null || wifi == null) return
        if (!registered) {
            ContextCompat.registerReceiver(
                appContext,
                receiver,
                IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            registered = true
        }
        publish()
        job = scope.launch {
            while (isActive) {
                requestScan()
                delay(SCAN_INTERVAL_MS)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        if (registered) {
            try {
                appContext.unregisterReceiver(receiver)
            } catch (_: Exception) {
            }
            registered = false
        }
    }

    @Suppress("DEPRECATION")
    private fun requestScan() {
        val accepted = try {
            wifi?.startScan() == true
        } catch (e: SecurityException) {
            false
        }
        throttled = !accepted
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun publish() {
        val manager = wifi ?: return
        val results: List<ScanResult> = try {
            manager.scanResults ?: emptyList()
        } catch (e: SecurityException) {
            return
        }
        val connectedBssid = try {
            manager.connectionInfo?.bssid
        } catch (e: Exception) {
            null
        }
        val now = System.currentTimeMillis()
        val bootMicros = SystemClock.elapsedRealtime() * 1000
        hub.upsertAll(results.mapNotNull { r -> toSignal(r, now, bootMicros, connectedBssid) })
    }

    @Suppress("DEPRECATION")
    private fun toSignal(r: ScanResult, now: Long, bootMicros: Long, connectedBssid: String?): Signal? {
        val bssid = r.BSSID ?: return null
        // timestamp is microseconds since boot; cached results can be a minute or two old.
        val ageMs = ((bootMicros - r.timestamp) / 1000).coerceAtLeast(0)
        val seenAt = now - ageMs
        val ssid = r.SSID?.trim('"')?.takeIf { it.isNotBlank() && !it.all { c -> c == '\u0000' } }
        val name = ssid ?: "Hidden network"
        val band = band(r.frequency)
        val connected = connectedBssid != null && bssid.equals(connectedBssid, ignoreCase = true)

        val details = buildList {
            add("BSSID" to bssid)
            add("Band" to band)
            channel(r.frequency)?.let { add("Channel" to it.toString()) }
            add("Frequency" to "${r.frequency} MHz")
            width(r.channelWidth)?.let { add("Channel width" to it) }
            add("Security" to security(r.capabilities ?: ""))
            if (Build.VERSION.SDK_INT >= 30) standard(r.wifiStandard)?.let { add("Standard" to it) }
            if (connected) add("Status" to "Connected")
        }

        return Signal(
            id = "wifi:$bssid",
            kind = SignalKind.WIFI,
            name = name,
            category = category(ssid),
            vendor = band,
            rssi = r.level,
            distanceM = Distance.wifi(r.level, r.frequency),
            lastSeen = seenAt,
            isConnected = connected,
            details = details,
        )
    }

    private fun category(ssid: String?): String {
        val s = ssid?.lowercase() ?: return "Hidden access point"
        return when {
            s.startsWith("direct-") -> "Wi-Fi Direct (printer / TV)"
            listOf("iphone", "androidap", "galaxy", "pixel", "redmi", "oneplus", "hotspot").any { it in s } -> "Phone hotspot"
            else -> "Access point"
        }
    }

    private fun band(f: Int): String = when (f) {
        in 2400..2500 -> "2.4 GHz"
        in 4900..5900 -> "5 GHz"
        in 5925..7125 -> "6 GHz"
        in 57000..71000 -> "60 GHz"
        else -> "$f MHz"
    }

    private fun channel(f: Int): Int? = when (f) {
        2484 -> 14
        in 2412..2472 -> (f - 2407) / 5
        in 4900..5900 -> (f - 5000) / 5
        in 5925..7125 -> (f - 5950) / 5
        else -> null
    }

    private fun width(w: Int): String? = when (w) {
        0 -> "20 MHz"
        1 -> "40 MHz"
        2 -> "80 MHz"
        3 -> "160 MHz"
        4 -> "80+80 MHz"
        5 -> "320 MHz"
        else -> null
    }

    private fun standard(s: Int): String? = when (s) {
        1 -> "802.11a/b/g"
        4 -> "Wi-Fi 4 (802.11n)"
        5 -> "Wi-Fi 5 (802.11ac)"
        6 -> "Wi-Fi 6 (802.11ax)"
        7 -> "802.11ad"
        8 -> "Wi-Fi 7 (802.11be)"
        else -> null
    }

    private fun security(caps: String): String = when {
        "SAE" in caps || "WPA3" in caps -> "WPA3"
        "OWE" in caps -> "Enhanced Open"
        "RSN" in caps || "WPA2" in caps -> "WPA2"
        "WPA" in caps -> "WPA"
        "WEP" in caps -> "WEP (insecure)"
        else -> "Open"
    }

    companion object {
        private const val SCAN_INTERVAL_MS = 30_000L
    }
}
