package com.roaringnoodle.radar.scan

import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import com.roaringnoodle.radar.model.Distance
import com.roaringnoodle.radar.model.Signal
import com.roaringnoodle.radar.model.SignalKind
import java.util.concurrent.ConcurrentHashMap

/** Continuous Bluetooth LE scan. This is the "live" layer: adverts arrive many times a second. */
class BleScanner(context: Context, private val hub: SignalHub) {

    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val names = ConcurrentHashMap<String, String>()

    @Volatile private var scanning = false
    @Volatile private var startedAt = 0L
    @Volatile private var lastAttempt = 0L
    @Volatile var lastError: Int? = null
        private set

    val isSupported: Boolean get() = adapter != null

    fun isEnabled(): Boolean = try {
        adapter?.isEnabled == true
    } catch (e: SecurityException) {
        false
    }

    val isScanning: Boolean get() = scanning

    /** Starts the scan if it isn't running, and restarts it every 25 min (Android quietly
     *  downgrades unfiltered scans that run longer than 30 min). Safe to call every second. */
    @SuppressLint("MissingPermission")
    fun maintain() {
        val now = System.currentTimeMillis()
        if (!isEnabled()) {
            scanning = false
            return
        }
        if (scanning && now - startedAt < RESTART_AFTER_MS) return
        // Android blocks apps that start scans more than 5 times in 30 s, so back off.
        if (now - lastAttempt < RETRY_GAP_MS) return
        lastAttempt = now
        val scanner = adapter?.bluetoothLeScanner ?: return
        try {
            if (scanning) scanner.stopScan(callback)
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setReportDelay(0)
                .build()
            scanner.startScan(null, settings, callback)
            scanning = true
            startedAt = now
            lastError = null
        } catch (e: SecurityException) {
            scanning = false
        } catch (e: IllegalStateException) {
            scanning = false
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        if (!scanning) return
        try {
            adapter?.bluetoothLeScanner?.stopScan(callback)
        } catch (_: Exception) {
        }
        scanning = false
    }

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = handle(result)

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach(::handle)
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            lastError = errorCode
        }
    }

    @SuppressLint("MissingPermission")
    private fun handle(result: ScanResult) {
        val now = System.currentTimeMillis()
        val device = result.device
        val address = device.address ?: return
        val record = result.scanRecord
        val info = BleDecoder.decode(record)

        val advertisedName = record?.deviceName?.takeIf { it.isNotBlank() } ?: safeName(device)
        if (advertisedName != null) names[address] = advertisedName
        val knownName = names[address]

        val txPower = record?.txPowerLevel?.takeIf { it != Int.MIN_VALUE }
            ?: result.txPower.takeIf { it != ScanResult.TX_POWER_NOT_PRESENT }

        val category = info.category ?: classCategory(device) ?: "Bluetooth device"
        val name = knownName
            ?: info.label
            ?: info.vendor?.let { "$it device" }
            ?: "Unknown device"

        val details = buildList {
            add("Address" to address)
            if (knownName != null && info.label != null) add("Looks like" to info.label)
            add("Connectable" to if (result.isConnectable) "Yes" else "No")
            if (txPower != null) add("TX power" to "$txPower dBm")
            addAll(info.notes)
        }

        hub.upsert(
            Signal(
                id = "ble:$address",
                kind = SignalKind.BLUETOOTH,
                name = name,
                category = category,
                vendor = info.vendor,
                rssi = result.rssi,
                distanceM = Distance.bluetooth(result.rssi, txPower),
                lastSeen = now,
                isTracker = info.isTracker,
                details = details,
            )
        )
    }

    @SuppressLint("MissingPermission")
    private fun safeName(device: BluetoothDevice): String? = try {
        device.name?.takeIf { it.isNotBlank() }
    } catch (e: SecurityException) {
        null
    }

    @SuppressLint("MissingPermission")
    private fun classCategory(device: BluetoothDevice): String? = try {
        when (device.bluetoothClass?.majorDeviceClass) {
            BluetoothClass.Device.Major.AUDIO_VIDEO -> "Audio"
            BluetoothClass.Device.Major.PHONE -> "Phone"
            BluetoothClass.Device.Major.COMPUTER -> "Computer"
            BluetoothClass.Device.Major.WEARABLE -> "Wearable"
            BluetoothClass.Device.Major.PERIPHERAL -> "Keyboard / mouse / controller"
            BluetoothClass.Device.Major.HEALTH -> "Health device"
            BluetoothClass.Device.Major.IMAGING -> "Printer / camera"
            BluetoothClass.Device.Major.TOY -> "Toy"
            BluetoothClass.Device.Major.NETWORKING -> "Network device"
            else -> null
        }
    } catch (e: SecurityException) {
        null
    }

    companion object {
        private const val RESTART_AFTER_MS = 25 * 60 * 1000L
        private const val RETRY_GAP_MS = 7_000L
    }
}
