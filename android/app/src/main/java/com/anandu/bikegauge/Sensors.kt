package com.anandu.bikegauge

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Phone compass heading + lean estimate from the rotation-vector sensor.
 *
 * Both assume the phone is mounted upright on the bars, screen facing the
 * rider. Lean is roll relative to a user-calibrated zero (phone mount is
 * never perfectly vertical), smoothed with a low-pass filter. This is a
 * display estimate, not a measurement instrument: vibration and mount flex
 * will move it. Updates are throttled and only sent on real change.
 */
class Sensors(
    context: Context,
    private val prefs: Prefs,
    private val onCompass: (Int) -> Unit,
    private val onLean: (Int) -> Unit
) : SensorEventListener {

    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor: Sensor? =
        sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private var lastCompass = -999
    private var lastLean = -999
    private var lastSentMs = 0L
    private var smoothedRoll = 0f
    private var haveRoll = false

    /** Latest raw roll, for the "calibrate lean zero" button. */
    @Volatile var currentRollDeg: Float = 0f
        private set

    fun start() {
        rotationSensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    fun stop() = sm.unregisterListener(this)

    fun calibrateLeanZero() {
        prefs.leanZeroOffset = currentRollDeg
        lastLean = -999  // force next send
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
        val matrix = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(matrix, event.values)
        val orientation = FloatArray(3)
        SensorManager.getOrientation(matrix, orientation)
        // azimuth, pitch, roll in radians.
        val heading = ((Math.toDegrees(orientation[0].toDouble()) + 360) % 360).roundToInt()
        val rollDeg = Math.toDegrees(orientation[2].toDouble()).toFloat()
        currentRollDeg = rollDeg
        smoothedRoll = if (!haveRoll) rollDeg else smoothedRoll * 0.8f + rollDeg * 0.2f
        haveRoll = true
        val lean = (smoothedRoll - prefs.leanZeroOffset).roundToInt()
            .coerceIn(-60, 60)

        val now = System.currentTimeMillis()
        if (now - lastSentMs < 400) return
        var sent = false
        if (prefs.showCompass && abs(heading - lastCompass) >= 5) {
            lastCompass = heading; onCompass(heading); sent = true
        }
        if (prefs.showLean && abs(lean - lastLean) >= 2) {
            lastLean = lean; onLean(lean); sent = true
        }
        if (sent) lastSentMs = now
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
