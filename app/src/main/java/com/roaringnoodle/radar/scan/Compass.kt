package com.roaringnoodle.radar.scan

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Which way the top of the phone points, in degrees from magnetic north. */
class Compass(context: Context) : SensorEventListener {

    private val sensors = context.applicationContext.getSystemService(SensorManager::class.java)
    private val rotation = FloatArray(9)
    private val orientation = FloatArray(3)
    private var registered = false

    private val _heading = MutableStateFlow(0f)
    val heading: StateFlow<Float> = _heading.asStateFlow()

    val isSupported: Boolean
        get() = sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null

    fun start() {
        if (registered) return
        val manager = sensors ?: return
        val sensor = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: return
        registered = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        if (!registered) return
        sensors?.unregisterListener(this)
        registered = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rotation, event.values)
        SensorManager.getOrientation(rotation, orientation)
        val target = ((Math.toDegrees(orientation[0].toDouble()) + 360.0) % 360.0).toFloat()
        val current = _heading.value
        var diff = target - current
        if (diff > 180f) diff -= 360f
        if (diff < -180f) diff += 360f
        // Light smoothing so the sky view doesn't jitter.
        _heading.value = (current + diff * 0.18f + 360f) % 360f
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
