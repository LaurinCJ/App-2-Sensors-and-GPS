package com.android.example.sensornav

import android.app.Activity
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.widget.TextView
import kotlin.math.atan2
import kotlin.math.sqrt

class MainActivity : Activity(), SensorEventListener {

    private lateinit var sensorManager: SensorManager

    private var accelerometer: Sensor? = null
    private var magnetometer: Sensor? = null

    private lateinit var sensorStatusTextView: TextView
    private lateinit var accelerometerDataTextView: TextView
    private lateinit var tiltDataTextView: TextView
    private lateinit var shakeStatusTextView: TextView
    private lateinit var magnetometerDataTextView: TextView
    private lateinit var compassDataTextView: TextView

    private val accelerometerValues = FloatArray(3)
    private val magnetometerValues = FloatArray(3)

    private var hasAccelerometerReading = false
    private var hasMagnetometerReading = false

    private var lastShakeTime = 0L
    private val shakeThreshold = 18.0f
    private val shakeCooldownMillis = 900L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        sensorStatusTextView = findViewById(R.id.sensorStatusTextView)
        accelerometerDataTextView = findViewById(R.id.accelerometerDataTextView)
        tiltDataTextView = findViewById(R.id.tiltDataTextView)
        shakeStatusTextView = findViewById(R.id.shakeStatusTextView)
        magnetometerDataTextView = findViewById(R.id.magnetometerDataTextView)
        compassDataTextView = findViewById(R.id.compassDataTextView)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager

        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

        updateSensorAvailabilityText()
    }

    override fun onResume() {
        super.onResume()

        accelerometer?.also { sensor ->
            sensorManager.registerListener(
                this,
                sensor,
                SensorManager.SENSOR_DELAY_UI
            )
        }

        magnetometer?.also { sensor ->
            sensorManager.registerListener(
                this,
                sensor,
                SensorManager.SENSOR_DELAY_UI
            )
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return

        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, accelerometerValues, 0, accelerometerValues.size)
                hasAccelerometerReading = true
                updateAccelerometerUi()
                updateTiltUi()
                updateShakeUi()
            }

            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, magnetometerValues, 0, magnetometerValues.size)
                hasMagnetometerReading = true
                updateMagnetometerUi()
            }
        }

        updateCompassUi()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Not needed for this first sensor display.
    }

    private fun updateSensorAvailabilityText() {
        val accelerometerStatus = if (accelerometer != null) {
            "Accelerometer: available"
        } else {
            "Accelerometer: NOT available"
        }

        val magnetometerStatus = if (magnetometer != null) {
            "Magnetometer: available"
        } else {
            "Magnetometer: NOT available"
        }

        sensorStatusTextView.text = "$accelerometerStatus\n$magnetometerStatus"
    }

    private fun updateAccelerometerUi() {
        val x = accelerometerValues[0]
        val y = accelerometerValues[1]
        val z = accelerometerValues[2]

        accelerometerDataTextView.text =
            "X: ${formatNumber(x)} m/s²\n" +
                    "Y: ${formatNumber(y)} m/s²\n" +
                    "Z: ${formatNumber(z)} m/s²"
    }

    private fun updateTiltUi() {
        val x = accelerometerValues[0]
        val y = accelerometerValues[1]
        val z = accelerometerValues[2]

        val pitchRadians = atan2(-x, sqrt(y * y + z * z))
        val rollRadians = atan2(y, z)

        val pitchDegrees = Math.toDegrees(pitchRadians.toDouble())
        val rollDegrees = Math.toDegrees(rollRadians.toDouble())

        tiltDataTextView.text =
            "Pitch: ${formatNumber(pitchDegrees)}°\n" +
                    "Roll: ${formatNumber(rollDegrees)}°"
    }

    private fun updateShakeUi() {
        val x = accelerometerValues[0]
        val y = accelerometerValues[1]
        val z = accelerometerValues[2]

        val accelerationMagnitude = sqrt(x * x + y * y + z * z)
        val currentTime = System.currentTimeMillis()

        if (
            accelerationMagnitude > shakeThreshold &&
            currentTime - lastShakeTime > shakeCooldownMillis
        ) {
            lastShakeTime = currentTime
            shakeStatusTextView.text = "Shake status: Shake detected!"
        } else if (currentTime - lastShakeTime > shakeCooldownMillis) {
            shakeStatusTextView.text = "Shake status: No shake detected"
        }
    }

    private fun updateMagnetometerUi() {
        val x = magnetometerValues[0]
        val y = magnetometerValues[1]
        val z = magnetometerValues[2]

        magnetometerDataTextView.text =
            "X: ${formatNumber(x)} μT\n" +
                    "Y: ${formatNumber(y)} μT\n" +
                    "Z: ${formatNumber(z)} μT"
    }

    private fun updateCompassUi() {
        if (!hasAccelerometerReading || !hasMagnetometerReading) {
            compassDataTextView.text = "Heading: waiting for both sensors..."
            return
        }

        val rotationMatrix = FloatArray(9)
        val orientationAngles = FloatArray(3)

        val success = SensorManager.getRotationMatrix(
            rotationMatrix,
            null,
            accelerometerValues,
            magnetometerValues
        )

        if (!success) {
            compassDataTextView.text = "Heading: unable to calculate"
            return
        }

        SensorManager.getOrientation(rotationMatrix, orientationAngles)

        val azimuthRadians = orientationAngles[0]
        var azimuthDegrees = Math.toDegrees(azimuthRadians.toDouble()).toFloat()

        if (azimuthDegrees < 0) {
            azimuthDegrees += 360f
        }

        compassDataTextView.text =
            "Heading: ${formatNumber(azimuthDegrees)}° ${headingToDirection(azimuthDegrees)}"
    }

    private fun headingToDirection(degrees: Float): String {
        return when {
            degrees >= 337.5f || degrees < 22.5f -> "N"
            degrees < 67.5f -> "NE"
            degrees < 112.5f -> "E"
            degrees < 157.5f -> "SE"
            degrees < 202.5f -> "S"
            degrees < 247.5f -> "SW"
            degrees < 292.5f -> "W"
            else -> "NW"
        }
    }

    private fun formatNumber(value: Float): String {
        return String.format("%.2f", value)
    }

    private fun formatNumber(value: Double): String {
        return String.format("%.2f", value)
    }
}