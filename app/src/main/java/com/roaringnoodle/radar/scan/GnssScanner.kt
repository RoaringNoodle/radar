package com.roaringnoodle.radar.scan

import android.annotation.SuppressLint
import android.content.Context
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.roaringnoodle.radar.model.Constellation
import com.roaringnoodle.radar.model.Satellite

/** Navigation satellites overhead. Unlike everything else, these come with real directions. */
class GnssScanner(context: Context, private val hub: SignalHub) {

    private val locationManager = context.applicationContext.getSystemService(LocationManager::class.java)
    private var started = false

    fun providerEnabled(): Boolean = try {
        locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
    } catch (e: Exception) {
        false
    }

    private val callback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            val list = (0 until status.satelliteCount).map { i ->
                val constellation = constellation(status.getConstellationType(i))
                val svid = status.getSvid(i)
                Satellite(
                    key = "${constellation.letter}$svid",
                    svid = svid,
                    constellation = constellation,
                    azimuth = status.getAzimuthDegrees(i),
                    elevation = status.getElevationDegrees(i),
                    cn0 = status.getCn0DbHz(i),
                    usedInFix = status.usedInFix(i),
                )
            }.distinctBy { it.key }
            hub.setSatellites(list)
        }
    }

    // A full listener (not a lambda): Android 10 and lower call onStatusChanged too.
    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {}

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

        override fun onProviderEnabled(provider: String) {}

        override fun onProviderDisabled(provider: String) {}
    }

    /** Starts listening if GPS is on; stops if it was switched off. Safe to call every second. */
    @SuppressLint("MissingPermission")
    fun maintain() {
        val lm = locationManager ?: return
        val enabled = providerEnabled()
        if (started && !enabled) {
            stop()
            return
        }
        if (started || !enabled) return
        try {
            lm.registerGnssStatusCallback(callback, Handler(Looper.getMainLooper()))
            // GNSS status only flows while something is asking for location.
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2_000L, 0f, listener, Looper.getMainLooper())
            started = true
        } catch (_: SecurityException) {
        } catch (_: IllegalArgumentException) {
        }
    }

    fun stop() {
        if (!started) return
        try {
            locationManager?.unregisterGnssStatusCallback(callback)
            locationManager?.removeUpdates(listener)
        } catch (_: Exception) {
        }
        started = false
        hub.setSatellites(emptyList())
    }

    private fun constellation(type: Int): Constellation = when (type) {
        GnssStatus.CONSTELLATION_GPS -> Constellation.GPS
        GnssStatus.CONSTELLATION_GLONASS -> Constellation.GLONASS
        GnssStatus.CONSTELLATION_GALILEO -> Constellation.GALILEO
        GnssStatus.CONSTELLATION_BEIDOU -> Constellation.BEIDOU
        GnssStatus.CONSTELLATION_QZSS -> Constellation.QZSS
        GnssStatus.CONSTELLATION_SBAS -> Constellation.SBAS
        GnssStatus.CONSTELLATION_IRNSS -> Constellation.NAVIC
        else -> Constellation.UNKNOWN
    }
}
