package com.roaringnoodle.radar.model

/** The kinds of things Radar can pick up, with how long each stays on screen. */
enum class SignalKind(
    val label: String,
    val tag: String,
    /** After this long without a new reading the blip starts to fade. */
    val staleAfterMs: Long,
    /** After this long without a new reading the signal is removed. */
    val forgetAfterMs: Long,
) {
    BLUETOOTH("Bluetooth", "BT", 12_000, 60_000),
    WIFI("Wi-Fi", "WIFI", 75_000, 240_000),
    NETWORK("Network", "NET", 150_000, 600_000),
    CELL("Cell", "CELL", 30_000, 120_000),
    NFC("NFC", "NFC", 30_000, 180_000),
}

data class Signal(
    val id: String,
    val kind: SignalKind,
    val name: String,
    val category: String,
    val vendor: String? = null,
    /** Signal strength in dBm, when the radio reports one. */
    val rssi: Int? = null,
    /** Rough distance estimate in metres, or null when it can't be estimated. */
    val distanceM: Double? = null,
    val firstSeen: Long = 0L,
    val lastSeen: Long = 0L,
    val isTracker: Boolean = false,
    val isConnected: Boolean = false,
    val details: List<Pair<String, String>> = emptyList(),
    /** Recent RSSI readings, oldest first. */
    val history: List<Int> = emptyList(),
) {
    fun ageMs(now: Long): Long = (now - lastSeen).coerceAtLeast(0)

    /** 1 = just seen, falling to 0.2 once the signal is stale. */
    fun freshness(now: Long): Float =
        (1f - ageMs(now).toFloat() / kind.staleAfterMs).coerceIn(0.2f, 1f)

    fun isStale(now: Long): Boolean = ageMs(now) > kind.staleAfterMs
}

enum class Constellation(val label: String, val letter: String) {
    GPS("GPS", "G"),
    GLONASS("GLONASS", "R"),
    GALILEO("Galileo", "E"),
    BEIDOU("BeiDou", "C"),
    QZSS("QZSS", "J"),
    SBAS("SBAS", "S"),
    NAVIC("NavIC", "I"),
    UNKNOWN("Other", "?"),
}

data class Satellite(
    val key: String,
    val svid: Int,
    val constellation: Constellation,
    /** Degrees clockwise from true north. */
    val azimuth: Float,
    /** Degrees above the horizon (90 = straight up). */
    val elevation: Float,
    /** Carrier-to-noise density in dB-Hz: higher is a cleaner signal. */
    val cn0: Float,
    val usedInFix: Boolean,
)
