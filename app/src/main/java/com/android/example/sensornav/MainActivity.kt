package com.android.example.sensornav

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController

class MainActivity : Activity(), SensorEventListener, GeoBalanceGameView.GameListener {

    private lateinit var sensorManager: SensorManager
    private lateinit var fusedLocationClient: FusedLocationProviderClient

    private lateinit var geoBalanceGameView: GeoBalanceGameView
    private lateinit var targetInfoTextView: TextView
    private lateinit var headingInfoTextView: TextView
    private lateinit var scoreTextView: TextView
    private lateinit var gameStatusTextView: TextView
    private lateinit var setCurrentPositionButton: Button
    private lateinit var startGameButton: Button
    private lateinit var debugInfoTextView: TextView

    private var accelerometer: Sensor? = null
    private var magnetometer: Sensor? = null

    private val accelerometerValues = FloatArray(3)
    private val magnetometerValues = FloatArray(3)

    private var hasAccelerometerReading = false
    private var hasMagnetometerReading = false

    private var currentHeadingDegrees = 0f
    private var smoothedHeadingDegrees = 0f
    private var requiredHeadingDegrees = 0f
    private var hasSmoothedHeading = false

    private var currentLocation: Location? = null
    private var isCurrentPositionSet = false

    private val locationPermissionRequestCode = 1001

    private val nullIslandLocation = Location("Null Island").apply {
        latitude = 0.0
        longitude = 0.0
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        hideSystemBars()

        geoBalanceGameView = findViewById(R.id.geoBalanceGameView)
        targetInfoTextView = findViewById(R.id.targetInfoTextView)
        headingInfoTextView = findViewById(R.id.headingInfoTextView)
        scoreTextView = findViewById(R.id.scoreTextView)
        gameStatusTextView = findViewById(R.id.gameStatusTextView)
        setCurrentPositionButton = findViewById(R.id.setCurrentPositionButton)
        startGameButton = findViewById(R.id.startGameButton)
        debugInfoTextView = findViewById(R.id.debugInfoTextView)

        geoBalanceGameView.setGameListener(this)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

        startGameButton.isEnabled = false

        setCurrentPositionButton.setOnClickListener {
            handleSetCurrentPositionClick()
        }

        startGameButton.setOnClickListener {
            startGeoBalanceGame()
        }

        updateInitialStatusText()
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()

        accelerometer?.also { sensor ->
            sensorManager.registerListener(
                this,
                sensor,
                SensorManager.SENSOR_DELAY_GAME
            )
        }

        magnetometer?.also { sensor ->
            sensorManager.registerListener(
                this,
                sensor,
                SensorManager.SENSOR_DELAY_GAME
            )
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)

        if (geoBalanceGameView.isGameRunning()) {
            geoBalanceGameView.cancelGame()
            resetForNewAttempt("Game paused. Set current position again before starting.")
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return

        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(
                    event.values,
                    0,
                    accelerometerValues,
                    0,
                    accelerometerValues.size
                )

                hasAccelerometerReading = true

                geoBalanceGameView.setTiltFromAccelerometer(
                    accelerometerValues[0],
                    accelerometerValues[1]
                )
            }

            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(
                    event.values,
                    0,
                    magnetometerValues,
                    0,
                    magnetometerValues.size
                )

                hasMagnetometerReading = true
            }
        }

        updateCompassHeading()
        updateDebugText()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No action needed for this project.
    }

    private fun updateInitialStatusText() {
        val accelerometerStatus = if (accelerometer != null) {
            "Accelerometer available"
        } else {
            "Accelerometer NOT available"
        }

        val magnetometerStatus = if (magnetometer != null) {
            "Magnetometer available"
        } else {
            "Magnetometer NOT available"
        }

        targetInfoTextView.text =
            "Target: Null Island (0.000000°, 0.000000°). Set current position to calculate bearing."

        headingInfoTextView.text = "Current heading: -- | Target heading: --"

        gameStatusTextView.text =
            "Set current position to unlock Start Game. Keep the blue dot in the bullseye, avoid red enemies, and point within ±8° of the target heading for bonus points."

        debugInfoTextView.text = "Debug: $accelerometerStatus | $magnetometerStatus"
    }

    private fun handleSetCurrentPositionClick() {
        if (geoBalanceGameView.isGameRunning()) {
            Toast.makeText(this, "Finish the current game first.", Toast.LENGTH_SHORT).show()
            return
        }

        if (!hasLocationPermission()) {
            gameStatusTextView.text = "Requesting location permission..."
            requestPermissions(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ),
                locationPermissionRequestCode
            )
            return
        }

        requestCurrentPositionForChallenge()
    }

    private fun startGeoBalanceGame() {
        if (!isCurrentPositionSet) {
            Toast.makeText(this, "Set current position before starting.", Toast.LENGTH_SHORT).show()
            return
        }

        isCurrentPositionSet = false
        startGameButton.isEnabled = false
        setCurrentPositionButton.isEnabled = false

        scoreTextView.text = "Score: 0 | Time: 0.0s | Heading bonus: inactive"

        gameStatusTextView.text =
            "Game running. Stay in the bullseye, avoid enemies, and point toward ${formatHeading(requiredHeadingDegrees)}°."

        geoBalanceGameView.startGame(requiredHeadingDegrees)
    }

    private fun resetForNewAttempt(message: String) {
        isCurrentPositionSet = false
        startGameButton.isEnabled = false
        setCurrentPositionButton.isEnabled = true

        gameStatusTextView.text = message
    }

    private fun hasLocationPermission(): Boolean {
        val fineLocationGranted =
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

        val coarseLocationGranted =
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        return fineLocationGranted || coarseLocationGranted
    }

    @SuppressLint("MissingPermission")
    private fun requestCurrentPositionForChallenge() {
        gameStatusTextView.text = "Getting current position..."

        fusedLocationClient.getCurrentLocation(
            Priority.PRIORITY_HIGH_ACCURACY,
            null
        ).addOnSuccessListener { location ->
            if (location != null) {
                applyCurrentPosition(location)
            } else {
                gameStatusTextView.text =
                    "Current position was null. Trying last known position..."
                requestLastKnownPositionFallback()
            }
        }.addOnFailureListener { exception ->
            gameStatusTextView.text =
                "Location request failed: ${exception.message}"
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestLastKnownPositionFallback() {
        fusedLocationClient.lastLocation
            .addOnSuccessListener { location ->
                if (location != null) {
                    applyCurrentPosition(location)
                } else {
                    gameStatusTextView.text =
                        "No current or last known position available. Set an emulator location or try again."
                }
            }
            .addOnFailureListener { exception ->
                gameStatusTextView.text =
                    "Last known position failed: ${exception.message}"
            }
    }

    private fun applyCurrentPosition(location: Location) {
        currentLocation = location

        requiredHeadingDegrees = normalizeHeading(location.bearingTo(nullIslandLocation))
        geoBalanceGameView.setHeading(currentHeadingDegrees)

        isCurrentPositionSet = true
        startGameButton.isEnabled = true

        val distanceKilometers = location.distanceTo(nullIslandLocation) / 1000.0

        targetInfoTextView.text =
            "Target: Null Island (0.000000°, 0.000000°)\n" +
                    "Current position: ${formatCoordinate(location.latitude)}, ${formatCoordinate(location.longitude)}\n" +
                    "Distance to target: ${formatNumber(distanceKilometers)} km\n" +
                    "Required heading: ${formatHeading(requiredHeadingDegrees)}° ${headingToDirection(requiredHeadingDegrees)}"

        gameStatusTextView.text =
            "Position set. Start Game is now available. Each new attempt requires setting position again."

        updateHeadingText()
        updateDebugText()
    }

    private fun updateCompassHeading() {
        if (!hasAccelerometerReading || !hasMagnetometerReading) {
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
            return
        }

        SensorManager.getOrientation(rotationMatrix, orientationAngles)

        val azimuthRadians = orientationAngles[0]
        val rawHeadingDegrees = normalizeHeading(
            Math.toDegrees(azimuthRadians.toDouble()).toFloat()
        )

        currentHeadingDegrees = rawHeadingDegrees

        smoothedHeadingDegrees = if (!hasSmoothedHeading) {
            hasSmoothedHeading = true
            rawHeadingDegrees
        } else {
            smoothHeading(smoothedHeadingDegrees, rawHeadingDegrees, 0.12f)
        }

        geoBalanceGameView.setHeading(smoothedHeadingDegrees)
        updateHeadingText()
    }

    private fun updateHeadingText() {
        val headingError = calculateHeadingError(
            smoothedHeadingDegrees,
            requiredHeadingDegrees
        )

        val bonusText = if (headingError <= 8f) {
            "BONUS READY"
        } else {
            "bonus inactive"
        }

        headingInfoTextView.text =
            "Current heading: ${formatHeading(smoothedHeadingDegrees)}° ${headingToDirection(smoothedHeadingDegrees)} | " +
                    "Target heading: ${formatHeading(requiredHeadingDegrees)}° ${headingToDirection(requiredHeadingDegrees)} | " +
                    "Error: ${formatHeading(headingError)}° | $bonusText"
    }

    private fun updateDebugText() {
        val location = currentLocation

        val locationText = if (location != null) {
            "Lat ${formatCoordinate(location.latitude)}, Lon ${formatCoordinate(location.longitude)}, Accuracy ${formatNumber(location.accuracy)} m"
        } else {
            "Location not set"
        }

        debugInfoTextView.text =
            "Debug: Accel X ${formatNumber(accelerometerValues[0])}, Y ${formatNumber(accelerometerValues[1])}, Z ${formatNumber(accelerometerValues[2])} | " +
                    "Mag X ${formatNumber(magnetometerValues[0])}, Y ${formatNumber(magnetometerValues[1])}, Z ${formatNumber(magnetometerValues[2])}\n" +
                    locationText
    }

    override fun onGameTick(
        score: Int,
        elapsedSeconds: Float,
        headingBonusActive: Boolean,
        enemiesOnScreen: Int
    ) {
        val bonusText = if (headingBonusActive) {
            "ACTIVE"
        } else {
            "inactive"
        }

        scoreTextView.text =
            "Score: $score | Time: ${formatNumber(elapsedSeconds)}s | Heading bonus: $bonusText | Enemies: $enemiesOnScreen"
    }

    override fun onGameOver(finalScore: Int) {
        scoreTextView.text = "Final Score: $finalScore"

        resetForNewAttempt(
            "Game over. Final score: $finalScore. Set current position again to play another round."
        )
    }

    @Suppress("DEPRECATION")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode == locationPermissionRequestCode) {
            val permissionGranted = grantResults.any {
                it == PackageManager.PERMISSION_GRANTED
            }

            if (permissionGranted) {
                requestCurrentPositionForChallenge()
            } else {
                gameStatusTextView.text =
                    "Location permission denied. The GPS-based target heading cannot be calculated."
            }
        }
    }

    private fun calculateHeadingError(current: Float, target: Float): Float {
        return abs(((current - target + 540f) % 360f) - 180f)
    }

    private fun normalizeHeading(value: Float): Float {
        var result = value % 360f

        if (result < 0f) {
            result += 360f
        }

        return result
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

    private fun formatHeading(value: Float): String {
        return String.format("%.0f", value)
    }

    private fun formatNumber(value: Float): String {
        return String.format("%.2f", value)
    }

    private fun formatNumber(value: Double): String {
        return String.format("%.2f", value)
    }

    private fun formatCoordinate(value: Double): String {
        return String.format("%.6f", value)
    }

    private fun smoothHeading(previous: Float, current: Float, smoothingFactor: Float): Float {
        val difference = ((current - previous + 540f) % 360f) - 180f
        return normalizeHeading(previous + difference * smoothingFactor)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)

        if (hasFocus) {
            hideSystemBars()
        }
    }

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.hide(
                    WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars()
                )

                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }
}