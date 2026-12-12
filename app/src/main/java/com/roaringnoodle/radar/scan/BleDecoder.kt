package com.roaringnoodle.radar.scan

import android.bluetooth.le.ScanRecord
import android.os.ParcelUuid
import java.util.UUID

/** What we could work out about a Bluetooth LE advert. */
data class BleInfo(
    val vendor: String? = null,
    val category: String? = null,
    val label: String? = null,
    val isTracker: Boolean = false,
    val notes: List<Pair<String, String>> = emptyList(),
)

/**
 * Reads the public parts of a BLE advert (manufacturer ID, service UUIDs, appearance)
 * to guess what a device is. Nothing here connects to the device.
 */
object BleDecoder {

    fun decode(record: ScanRecord?): BleInfo {
        if (record == null) return BleInfo()
        var vendor: String? = null
        var category: String? = null
        var label: String? = null
        var tracker = false
        val notes = mutableListOf<Pair<String, String>>()

        // Manufacturer-specific data, keyed by Bluetooth SIG company ID
        val msd = record.manufacturerSpecificData
        if (msd != null) {
            for (i in 0 until msd.size()) {
                val companyId = msd.keyAt(i)
                val data = msd.valueAt(i) ?: continue
                val company = COMPANIES[companyId]
                if (vendor == null) vendor = company
                notes += "Manufacturer" to (company ?: String.format("ID 0x%04X", companyId))
                when (companyId) {
                    0x004C -> decodeApple(data)?.let { apple ->
                        label = label ?: apple.label
                        category = category ?: apple.category
                        if (apple.tracker) tracker = true
                        notes += "Apple signal" to apple.label
                    }
                    0x0006 -> if (data.isNotEmpty() && data[0].toInt() == 0x03) {
                        label = label ?: "Windows Swift Pair accessory"
                        category = category ?: "Accessory"
                    } else {
                        category = category ?: "Windows device"
                    }
                }
            }
        }

        // Service UUIDs and service data
        val uuids = buildSet {
            record.serviceUuids?.forEach { add(it.uuid) }
            record.serviceData?.keys?.forEach { add(it.uuid) }
        }
        for (uuid in uuids) {
            val short = shortUuid(uuid) ?: continue
            SERVICES[short]?.let { svc ->
                notes += "Service" to svc.name
                if (category == null) category = svc.category
                if (vendor == null) vendor = svc.vendor
            }
            when (short) {
                0xFEED, 0xFEEC, 0xFD84 -> {
                    tracker = true
                    label = "Tile tracker"
                    category = "Tracker"
                }
                0xFD5A -> {
                    tracker = true
                    label = "Samsung SmartTag"
                    category = "Tracker"
                }
                0xFEAA -> {
                    val frame = record.getServiceData(ParcelUuid(uuid))?.firstOrNull()?.toInt()?.and(0xFF)
                    if (frame == 0x40 || frame == 0x41) {
                        tracker = true
                        label = "Google Find Hub tracker"
                        category = "Tracker"
                    } else {
                        label = label ?: "Eddystone beacon"
                        category = category ?: "Beacon"
                    }
                }
            }
        }

        // GAP "Appearance" field, parsed from the raw advert bytes
        record.bytes?.let { appearance(it) }?.let { looks ->
            notes += "Appearance" to looks
            if (category == null) category = looks
        }

        return BleInfo(vendor, category, label, tracker, notes.distinct())
    }

    private data class AppleSignal(val label: String, val category: String, val tracker: Boolean)

    /** Apple packs several type-length-value messages into its manufacturer data. */
    private fun decodeApple(d: ByteArray): AppleSignal? {
        var best: AppleSignal? = null
        var i = 0
        while (i + 1 < d.size) {
            val type = d[i].toInt() and 0xFF
            val len = d[i + 1].toInt() and 0xFF
            val payload = i + 2
            val found = when (type) {
                0x02 -> AppleSignal("iBeacon", "Beacon", false)
                0x05 -> AppleSignal("AirDrop", "Apple device", false)
                0x07 -> AppleSignal("AirPods / Beats", "Headphones", false)
                0x09 -> AppleSignal("AirPlay target", "Media", false)
                0x0C -> AppleSignal("Handoff", "Apple device", false)
                0x0F -> AppleSignal("Nearby Action", "Apple device", false)
                0x10 -> AppleSignal("iPhone / iPad / Mac", "Apple device", false)
                0x12 -> {
                    // Find My offline-finding advert. Bits 4-5 of the status byte give the device type.
                    val status = d.getOrNull(payload)?.toInt()?.and(0xFF) ?: 0
                    when ((status shr 4) and 0x03) {
                        1 -> AppleSignal("AirTag", "Tracker", true)
                        2 -> AppleSignal("Find My accessory", "Tracker", true)
                        3 -> AppleSignal("AirPods (Find My)", "Headphones", false)
                        else -> AppleSignal("Apple device (Find My)", "Apple device", false)
                    }
                }
                else -> null
            }
            if (found != null && (best == null || found.tracker)) best = found
            i = payload + len
        }
        return best
    }

    private fun appearance(bytes: ByteArray): String? {
        var i = 0
        while (i < bytes.size) {
            val len = bytes[i].toInt() and 0xFF
            if (len == 0 || i + len >= bytes.size) break
            val type = bytes[i + 1].toInt() and 0xFF
            if (type == 0x19 && len >= 3) {
                val value = (bytes[i + 2].toInt() and 0xFF) or ((bytes[i + 3].toInt() and 0xFF) shl 8)
                return APPEARANCE[value shr 6]
            }
            i += len + 1
        }
        return null
    }

    private val BASE_LSB = 0x800000805F9B34FBuL.toLong()

    /** Returns the 16-bit form of a Bluetooth SIG base UUID, or null for custom UUIDs. */
    fun shortUuid(uuid: UUID): Int? {
        if (uuid.leastSignificantBits != BASE_LSB) return null
        val msb = uuid.mostSignificantBits
        if ((msb and 0xFFFFFFFFL) != 0x00001000L) return null
        val value = msb ushr 32
        return if (value <= 0xFFFFL) value.toInt() else null
    }

    private data class Svc(val name: String, val category: String? = null, val vendor: String? = null)

    private val SERVICES = mapOf(
        0x1800 to Svc("Generic Access"),
        0x180A to Svc("Device Information"),
        0x180D to Svc("Heart Rate", "Heart-rate sensor"),
        0x180F to Svc("Battery"),
        0x1808 to Svc("Glucose", "Health sensor"),
        0x1809 to Svc("Health Thermometer", "Thermometer"),
        0x1810 to Svc("Blood Pressure", "Health sensor"),
        0x1812 to Svc("Human Interface Device", "Keyboard / mouse / controller"),
        0x1816 to Svc("Cycling Speed & Cadence", "Cycling sensor"),
        0x1818 to Svc("Cycling Power", "Cycling sensor"),
        0x1819 to Svc("Location & Navigation"),
        0x181A to Svc("Environmental Sensing", "Sensor"),
        0x181D to Svc("Weight Scale", "Scale"),
        0x1826 to Svc("Fitness Machine", "Fitness machine"),
        0xFD5A to Svc("Samsung SmartTag", "Tracker", "Samsung"),
        0xFD6F to Svc("Exposure Notification", "Phone"),
        0xFD84 to Svc("Tile", "Tracker", "Tile"),
        0xFE03 to Svc("Amazon", null, "Amazon"),
        0xFE07 to Svc("Sonos", "Speaker", "Sonos"),
        0xFE0F to Svc("Philips Hue", "Smart light", "Signify"),
        0xFE2C to Svc("Google Fast Pair", "Audio accessory", "Google"),
        0xFE95 to Svc("Xiaomi MiBeacon", null, "Xiaomi"),
        0xFE9F to Svc("Google", null, "Google"),
        0xFEAA to Svc("Eddystone", "Beacon", "Google"),
        0xFEAF to Svc("Nest", "Smart home", "Google"),
        0xFEEC to Svc("Tile", "Tracker", "Tile"),
        0xFEED to Svc("Tile", "Tracker", "Tile"),
    )

    private val APPEARANCE = mapOf(
        1 to "Phone",
        2 to "Computer",
        3 to "Watch",
        5 to "Display",
        6 to "Remote control",
        8 to "Tag",
        9 to "Keyring",
        10 to "Media player",
        12 to "Thermometer",
        13 to "Heart-rate sensor",
        15 to "Keyboard / mouse / controller",
        17 to "Running sensor",
        18 to "Cycling sensor",
    )

    private val COMPANIES = mapOf(
        0x0002 to "Intel",
        0x0006 to "Microsoft",
        0x000A to "Qualcomm",
        0x000D to "Texas Instruments",
        0x000F to "Broadcom",
        0x001D to "Qualcomm",
        0x0030 to "STMicroelectronics",
        0x0046 to "MediaTek",
        0x004C to "Apple",
        0x0057 to "Harman",
        0x0059 to "Nordic Semiconductor",
        0x005D to "Realtek",
        0x0075 to "Samsung",
        0x0078 to "Nike",
        0x0087 to "Garmin",
        0x009E to "Bose",
        0x00C4 to "LG Electronics",
        0x00E0 to "Google",
        0x0118 to "Radius Networks",
        0x012D to "Sony",
        0x0131 to "Cypress",
        0x0157 to "Huami (Amazfit)",
        0x0171 to "Amazon",
        0x01DA to "Logitech",
        0x027D to "Huawei",
        0x02E5 to "Espressif",
        0x038F to "Xiaomi",
        0x0499 to "Ruuvi",
        0x05A7 to "Sonos",
    )
}
