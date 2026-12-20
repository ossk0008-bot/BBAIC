package com.example.core.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import com.example.domain.model.HorizonReading
import com.example.domain.model.PerformanceProfile
import kotlin.math.abs
import kotlin.math.atan2
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/**
 * Provides real-time Horizon Alignment Guidance (Function B) AND smooth roll feed
 * for Samsung-style Horizontal Lock video stabilization (Function C+).
 *
 * Uses SensorManager.remapCoordinateSystem(AXIS_X, AXIS_Z) when held upright like a camera
 * so roll angles stay smooth and accurate instead of flipping near 90° pitch.
 */
class HorizonSensorManager(context: Context) {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    fun readings(
        profile: PerformanceProfile,
        highRateForHorizonLock: Boolean = false
    ): Flow<HorizonReading> = callbackFlow {
        val manager = sensorManager
        if (manager == null) {
            trySend(HorizonReading(isAvailable = false))
            close()
            return@callbackFlow
        }

        val rotationSensor = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val accelSensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val activeSensor = rotationSensor ?: accelSensor

        if (activeSensor == null) {
            trySend(HorizonReading(isAvailable = false))
            close()
            return@callbackFlow
        }

        var smoothedRoll = 0f
        var smoothedPitch = 0f
        val alpha = if (highRateForHorizonLock) 0.28f else 0.16f
        val rotationMatrix = FloatArray(9)
        val remappedMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        var lastEmitNs = 0L
        val minEmitIntervalNs = when {
            highRateForHorizonLock -> 16_000_000L // ~60 Hz for buttery Horizon Lock video
            profile == PerformanceProfile.PRO -> 33_000_000L // ~30 Hz UI
            else -> 50_000_000L // ~20 Hz on 4 GB RAM Standard profile
        }

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val rawRollDeg: Float
                val rawPitchDeg: Float

                if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                    // Remap for upright camera posture (rear lens facing away from user)
                    val ok = SensorManager.remapCoordinateSystem(
                        rotationMatrix,
                        SensorManager.AXIS_X,
                        SensorManager.AXIS_Z,
                        remappedMatrix
                    )
                    val activeMatrix = if (ok) remappedMatrix else rotationMatrix
                    SensorManager.getOrientation(activeMatrix, orientation)
                    rawPitchDeg = Math.toDegrees(orientation[1].toDouble()).toFloat()
                    rawRollDeg = Math.toDegrees(orientation[2].toDouble()).toFloat()
                } else {
                    val ax = event.values[0]
                    val ay = event.values[1]
                    val az = event.values[2]
                    // Works cleanly for both portrait and horizontal holding
                    rawRollDeg = Math.toDegrees(atan2(ax.toDouble(), ay.toDouble())).toFloat()
                    rawPitchDeg = Math.toDegrees(atan2(az.toDouble(), ay.toDouble())).toFloat()
                }

                // Wrap delta safely across -180°/+180° boundary
                val rollDelta = shortestAngleDelta(smoothedRoll, rawRollDeg)
                smoothedRoll += alpha * rollDelta
                smoothedPitch += alpha * (rawPitchDeg - smoothedPitch)

                if (event.timestamp - lastEmitNs < minEmitIntervalNs) return
                lastEmitNs = event.timestamp

                val clampedRoll = smoothedRoll.coerceIn(-45f, 45f)
                val isLevel = abs(smoothedRoll) <= LEVEL_LOCK_THRESHOLD_DEG

                trySend(
                    HorizonReading(
                        rollDegrees = clampedRoll,
                        pitchDegrees = smoothedPitch.coerceIn(-90f, 90f),
                        isLevel = isLevel,
                        isAvailable = true
                    )
                )
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        val samplingPeriod = when {
            highRateForHorizonLock -> SensorManager.SENSOR_DELAY_GAME
            profile == PerformanceProfile.PRO -> SensorManager.SENSOR_DELAY_UI
            else -> SensorManager.SENSOR_DELAY_NORMAL
        }

        // Guard against missing HIGH_SAMPLING_RATE_SENSORS issues on Android 12+
        val safeSampling = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && samplingPeriod == SensorManager.SENSOR_DELAY_FASTEST) {
            SensorManager.SENSOR_DELAY_GAME
        } else samplingPeriod

        manager.registerListener(listener, activeSensor, safeSampling)
        awaitClose { manager.unregisterListener(listener) }
    }.conflate()

    companion object {
        const val LEVEL_LOCK_THRESHOLD_DEG = 1.0f

        internal fun shortestAngleDelta(fromDeg: Float, toDeg: Float): Float {
            var delta = (toDeg - fromDeg) % 360f
            if (delta > 180f) delta -= 360f
            if (delta < -180f) delta += 360f
            return delta
        }
    }
}
