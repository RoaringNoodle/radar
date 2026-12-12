package com.roaringnoodle.radar.model

import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Turns signal strength into a rough distance with a log-distance path-loss model.
 * Walls, bodies and pockets all weaken signals, so treat these as "near / mid / far",
 * not a tape measure.
 */
object Distance {

    fun bluetooth(rssi: Int, txPowerAt0m: Int?): Double {
        // Advertised TX power is measured at 0 m; ~41 dB is lost by 1 m.
        val fromTx = txPowerAt0m?.let { it - 41 }
        val at1m = if (fromTx != null && fromTx in -75..-45) fromTx else -59
        return pathLoss(rssi, at1m, 2.5).coerceIn(0.1, 150.0)
    }

    fun wifi(rssi: Int, frequencyMhz: Int): Double {
        val at1m = if (frequencyMhz >= 4900) -42 else -35
        return pathLoss(rssi, at1m, 3.0).coerceIn(0.3, 300.0)
    }

    private fun pathLoss(rssi: Int, at1m: Int, exponent: Double): Double =
        10.0.pow((at1m - rssi) / (10.0 * exponent))

    fun format(m: Double?): String = when {
        m == null -> "—"
        m < 1.0 -> "<1 m"
        m < 10.0 -> String.format(Locale.US, "%.1f m", m)
        m < 1000.0 -> "${m.roundToInt()} m"
        else -> String.format(Locale.US, "%.1f km", m / 1000.0)
    }
}
